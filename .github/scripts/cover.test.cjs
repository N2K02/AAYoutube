'use strict';
// cover.js: the copy of the sound, and how the player and the copy change over.
const test = require('node:test');
const assert = require('node:assert/strict');
const fs = require('node:fs');
const vm = require('node:vm');

const source = fs.readFileSync('app/src/main/assets/cover.js', 'utf8');
const bytes = (...parts) => Uint8Array.from(parts.flatMap(p => typeof p === 'string' ? [...Buffer.from(p, 'latin1')] : p));
const box = (type, size) => bytes([0, 0, size >> 8, size & 255], type, Array(size - 8).fill(type.charCodeAt(0)));
const MP4 = { type: 'audio/mp4; codecs="mp4a.40.2"', header: [box('ftyp', 24), box('free', 12), box('moov', 200)],
  segment: n => [box('styp', 16), box('sidx', 40), box('moof', 90 + n), box('mdat', 700 + n)] };
const ebml = (id, size, fill = 7) => bytes(id, [0x40 | size >> 8, size & 255], Array(size).fill(fill));
const WEBM = { type: 'audio/webm; codecs="opus"',
  header: [ebml([0x1A, 0x45, 0xDF, 0xA3], 30), bytes([0x18, 0x53, 0x80, 0x67, 1, 255, 255, 255, 255, 255, 255, 255]), ebml([0x15, 0x49, 0xA9, 0x66], 40), ebml([0x16, 0x54, 0xAE, 0x6B], 90)],
  segment: n => [ebml([0x1F, 0x43, 0xB6, 0x75], 600 + n)] };
const joined = list => Buffer.concat(list.map(x => Buffer.from(x)));

const four = n => [n >>> 24 & 255, n >>> 16 & 255, n >>> 8 & 255, n & 255];
const atom = (type, ...parts) => { const body = joined(parts.map(x => Uint8Array.from(x))); return joined([bytes(four(body.length + 8), type), body]); };
/** A picture's stream as it is on the wire: a clock of 1000 a second, and pieces of five seconds. */
const FILM = {
  header: new Uint8Array(joined([atom('ftyp', Array(16).fill(1)), atom('moov', atom('trak', atom('mdia', atom('mdhd', [0, 0, 0, 0], Array(8).fill(0), four(1000), four(0)))),
    atom('mvex', atom('trex', [0, 0, 0, 0], four(1), four(1), four(5000), four(0), four(0))))])),
  segment: size => new Uint8Array(joined([atom('moof', atom('traf', atom('tfhd', [0, 0, 0, 0], four(1)), atom('trun', [0, 0, 0, 0], four(1)))), atom('mdat', Buffer.alloc(size))])) };

/** A page with media elements on one clock; [advance] moves it, runs the timers and plays what plays. */
function page(options = {}) {
  const clock = { t: 1000 }, timers = [], windowListeners = new Map(), logs = [], created = [];
  let serial = 0;
  class Media {
    constructor(tag) {
      Object.assign(this, { tagName: tag, paused: true, ended: false, seeking: false, readyState: 4, duration: 300, currentTime: 0, currentSrc: '', src: '',
        volume_: 1, rate_: 1, buffered_: [], videoWidth: 256, videoHeight: 144 });
      this.buffered = { get length() { return self.buffered_.length; }, start: i => self.buffered_[i][0], end: i => self.buffered_[i][1] };
      const self = this;
    }
    get volume() { return this.volume_; } set volume(x) { this.volume_ = x; emit('volumechange', this); }
    get playbackRate() { return this.rate_; } set playbackRate(x) { this.rate_ = x; emit('ratechange', this); }
    play() { this.paused = false; if (options.refuse && this.tagName === 'AUDIO') { this.paused = true; return Promise.reject(Object.assign(new Error('no'), { name: 'NotAllowedError' })); } return Promise.resolve(); }
    pause() { this.paused = true; }
    load() {}
    removeAttribute() {}
  }
  const heard = [];
  function emit(type, target) {
    let stopped = false;
    for (const fn of windowListeners.get(type) || []) { fn({ type, target, stopImmediatePropagation() { stopped = true; } }); if (stopped) return; }
    heard.push([type, target.tagName]);
  }
  class Emitter { constructor() { this.on = {}; } addEventListener(t, fn) { (this.on[t] = this.on[t] || []).push(fn); } fire(t) { for (const fn of this.on[t] || []) fn({}); } }
  class SourceBuffer extends Emitter {
    constructor(source) { super(); this.source = source; this.data = []; this.timestampOffset = 0; }
    get buffered() { const b = this.source.range; return { length: b ? 1 : 0, start: () => b[0], end: () => b[1] }; }
    appendBuffer(d) { if (options.full) throw Object.assign(new Error('full'), { name: 'QuotaExceededError' }); this.data.push(Buffer.from(d.buffer ? d : new Uint8Array(d))); later(() => this.fire('updateend'), 1); }
    abort() {} changeType() {}
  }
  class MediaSource extends Emitter {
    constructor() { super(); this.readyState = 'open'; this.buffers = []; this.range = [0, options.copied === undefined ? 90 : options.copied]; created.push(this); }
    addSourceBuffer() { const b = new SourceBuffer(this); this.buffers.push(b); return b; }
  }
  const later = (fn, ms, every) => { timers.push({ id: ++serial, at: clock.t + ms, fn, every }); return serial; };
  const clear = id => { const i = timers.findIndex(t => t.id === id); if (i >= 0) timers.splice(i, 1); };
  const elements = [];
  const URL = { n: 0, createObjectURL(s) { s.url = 'blob:' + ++URL.n; later(() => { if (elements.some(e => e.src === s.url)) s.fire('sourceopen'); }, 1); return s.url; }, revokeObjectURL() {} };
  const window = { MediaSource, SourceBuffer, __AAY_BROWSE: !!options.browse,
    addEventListener(t, fn) { windowListeners.set(t, [...windowListeners.get(t) || [], fn]); } };
  window.top = window.self = window;
  const classes = new Set(), drawn = [];
  const box_ = { children: [], insertBefore(k, next) { this.removeChild(k); const i = next ? this.children.indexOf(next) : -1; this.children.splice(i < 0 ? this.children.length : i, 0, k); k.parentNode = this; link(); },
    removeChild(k) { this.children = this.children.filter(x => x !== k); k.parentNode = null; link(); } };
  const link = () => box_.children.forEach((x, i) => { x.nextSibling = box_.children[i + 1] || null; x.previousSibling = box_.children[i - 1] || null; });
  window.getComputedStyle = () => ({ position: 'absolute', objectFit: 'contain', objectPosition: '50% 50%', transform: 'none', transformOrigin: '0 0', zIndex: 'auto' });
  window.requestAnimationFrame = fn => later(fn, 16);
  const canvas = () => ({ tagName: 'CANVAS', width: 0, height: 0, style: { set: {}, setProperty(n, v) { this.set[n] = v; } }, getContext: () => ({ drawImage: from => drawn.push([clock.t, from.tagName === 'VIDEO' && from !== video ? 'copy' : 'player', from.currentTime]) }) });
  const document = { documentElement: { classList: { add: x => classes.add(x), remove: x => classes.delete(x) } }, createElement: tag => { if (tag === 'canvas') return canvas(); const e = new Media(tag.toUpperCase()); elements.push(e); e.buffered_ = [[0, options.copied === undefined ? 90 : options.copied]]; return e; } };
  vm.runInNewContext(source, { window, document, location: { hostname: 'm.youtube.com' }, HTMLMediaElement: Media, URL, performance: { now: () => clock.t }, Date: { now: () => clock.t },
    console: { log: x => logs.push(x) }, setTimeout: later, setInterval: (fn, ms) => later(fn, ms, ms), clearInterval: clear, clearTimeout: clear,
    ArrayBuffer, Uint8Array, WeakMap, WeakSet, Map, Object, Math, String, Error }, { filename: 'cover.js' });
  const video = new Media('VIDEO');
  Object.assign(video, { videoWidth: 256, videoHeight: 144, offsetLeft: 0, offsetTop: 0, offsetWidth: 400, offsetHeight: 225 });
  box_.children.push(video); video.parentNode = box_; video.nextSibling = null;
  elements.push(video);
  const self = {
    window, logs, elements, created, heard, emit, clock, cover: window.__aayCover, video, box: box_, classes, drawn,
    audio: () => elements.filter(e => e.tagName === 'AUDIO').at(-1),
    /** The player feeds its video element like YouTube: in pieces of [size] bytes. */
    feed(kind, segments, size = 333, v = video) {
      const s = new window.MediaSource(), url = URL.createObjectURL(s), b = s.addSourceBuffer(kind.type);
      v.src = v.currentSrc = url; v.buffered_ = [[0, 90]];
      const all = joined([...kind.header, ...segments.flatMap(kind.segment)]);
      for (let i = 0; i < all.length; i += size) b.appendBuffer(Uint8Array.from(all.subarray(i, i + size)));
      return { source: s, buffer: b, all };
    },
    /** The picture of the same stream: [kbps] over pieces of 5 s. */
    film(source, kbps, pieces = 12) {
      const b = source.addSourceBuffer('video/mp4; codecs="avc1.4d400c"');
      b.appendBuffer(FILM.header); for (let i = 0; i < pieces; i++) b.appendBuffer(FILM.segment(kbps * 625));
      return b;
    },
    async advance(ms, each) {
      for (const end = clock.t + ms; clock.t < end;) {
        clock.t += 5;
        if (self.stall) { const ms = self.stall(); for (const e of ms ? elements : []) if (!e.paused && e.readyState >= 3) e.currentTime += ms / 1000 * e.rate_; clock.t += ms; }
        for (const e of elements) if (!e.paused && !e.seeking && e.readyState >= 3) {
          // A new speed is heard, and shown by the clock, only once the sound that is on its way out is through.
          (e.rates = e.rates || []).push(e.rate_);
          if (e.rates.length > (options.delay || 0) / 5 + 1) e.rates.shift();
          e.currentTime += 0.005 * e.rates[0];
        }
        for (const t of timers.filter(t => t.at <= clock.t)) { if (!timers.includes(t)) continue; if (t.every) t.at = clock.t + t.every; else clear(t.id); t.fn(); }
        if (each) each();
        await null;
      }
    },
  };
  return self;
}

for (const [name, kind] of [['MP4', MP4], ['WebM', WEBM]]) {
  test(`the copy holds whole ${name} pieces, however the player was fed`, () => {
    const { Tape } = page().cover;
    for (const size of [1, 7, 64, 5000]) {
      const tape = new Tape(kind.type), all = joined([...kind.header, ...[1, 2, 3].flatMap(kind.segment)]);
      for (let i = 0; i < all.length; i += size) tape.push(Uint8Array.from(all.subarray(i, i + size)), 0);
      const units = tape.playable();
      assert.equal(units.length, 3, `${size} bytes at a time`);
      assert.deepEqual(Buffer.from(units[0].init.data), joined(kind.header));
      [1, 2, 3].forEach((n, i) => assert.deepEqual(Buffer.from(units[i].data), joined(kind.segment(n))));
    }
  });

  test(`${name}: an unfinished piece is left out, and an abort starts a new one`, () => {
    const { Tape } = page().cover, tape = new Tape(kind.type), piece = joined(kind.segment(1));
    tape.push(Uint8Array.from(joined([...kind.header, ...kind.segment(5)])), 0);
    tape.push(Uint8Array.from(piece.subarray(0, 100)), 0);
    assert.equal(tape.playable().length, 1);
    tape.splitter.reset();
    tape.push(Uint8Array.from(piece), 0);
    assert.equal(tape.playable().length, 2);
  });
}

test('a WebM cluster of unknown size ends where the next one starts', () => {
  const { Tape } = page().cover, tape = new Tape(WEBM.type);
  const open = bytes([0x1F, 0x43, 0xB6, 0x75, 1, 255, 255, 255, 255, 255, 255, 255]), block = ebml([0xA3], 50);
  tape.push(Uint8Array.from(joined([...WEBM.header, open, block, block, open, block, open])), 0);
  assert.deepEqual(Array.from(tape.playable(), u => u.data.length), [open.length + 2 * block.length, open.length + block.length]);
});

test('something unknown is not guessed at: there is no copy then', () => {
  const { Tape } = page().cover;
  for (const kind of [MP4, WEBM]) {
    const tape = new Tape(kind.type);
    tape.push(Uint8Array.from(joined([...kind.header, ...kind.segment(1)])), 0);
    tape.push(bytes([0, 0, 0, 2, 1, 2, 3, 4, 5, 6, 7, 8]), 0);
    assert.equal(tape.playable().length, 0);
  }
});

test('the copy never grows past its limit and keeps the newest, with their own header and place', () => {
  const { Tape } = page().cover, tape = new Tape(MP4.type), big = Array.from({ length: 12 }, () => bytes([0, 9, 0, 0], 'mdat', Array(9 * 65536 - 8).fill(1)));
  tape.push(Uint8Array.from(joined(MP4.header)), 0);
  big.forEach((b, i) => { tape.push(box('moof', 80), i); tape.push(b, i); });
  assert.ok(tape.bytes <= 5e6 && tape.units.length === 8, `${tape.bytes} bytes in ${tape.units.length}`);
  assert.equal(tape.playable().at(-1).offset, 11);
  tape.retype(WEBM.type);
  tape.push(Uint8Array.from(joined([...WEBM.header, ...WEBM.segment(1)])), 0);
  assert.equal(tape.playable().length, 1, 'one track can play only one type');
});

test('the player gets its data and errors as always, and only sound is copied', () => {
  const p = page(), { buffer, all } = p.feed(MP4, [1, 2]);
  assert.deepEqual(Buffer.concat(buffer.data), all);
  p.video.paused = false; p.video.currentTime = 10;
  assert.equal(p.cover.ready(p.video), '');
  const other = page();
  other.feed({ ...MP4, type: 'video/mp4; codecs="avc1.42c01f"' }, [1, 2]);
  other.video.paused = false;
  assert.equal(other.cover.ready(other.video), 'no copy');
  assert.throws(() => page({ full: true }).feed(MP4, [1]), { name: 'QuotaExceededError' });
});

test('when a cover may start', () => {
  const p = page();
  assert.equal(p.cover.ready(p.video), 'not playing');
  p.video.paused = false;
  assert.equal(p.cover.ready(p.video), 'no copy');
  const { source, buffer } = p.feed(MP4, [1, 2]);
  assert.equal(p.cover.ready(p.video), '');
  p.video.buffered_ = [[0, 12]];
  assert.equal(p.cover.ready(p.video), '', 'a large picture is loaded piece by piece, the sound is there already');
  Object.defineProperty(buffer, 'buffered', { value: { length: 1, start: () => 0, end: () => 12 } });
  assert.equal(p.cover.ready(p.video), 'little loaded');
  assert.equal(p.cover.ready(p.video, 10), '', 'enough where somebody waits for the picture');
  p.video.buffered_ = [[0, 90]];
  source.fire('sourceclose');
  assert.equal(p.cover.ready(p.video), 'no copy', 'a stream that is gone is forgotten');
  assert.equal(page({ browse: true }).cover, undefined);
});

/** Plays, then changes the stream under cover: the player is away for [gone] ms and comes back [late] seconds behind. */
async function change(p, { gone = 900, late = 0, paused = false, looks = false, film = null, fed = false } = {}) {
  if (!fed) {
    const { source } = p.feed(MP4, [1, 2, 3]);
    if (film) p.film(source, film);
    p.video.paused = false; p.video.currentTime = 40;
  }
  const seen = { least: 1, levels: [], how: '' };
  const loud = () => { const a = p.audio(); return (p.video.paused || p.video.readyState < 3 ? 0 : p.video.volume_) + (a && !a.paused && p.cover.busy ? a.volume_ : 0); };
  const why = p.cover.start(() => p.video, () => {
    const at = p.video.currentTime;
    p.video.readyState = 1; p.video.paused = paused;
    p.video.src = p.video.currentSrc = 'blob:new';
    p.emit('loadstart', p.video);
    seen.back = p.clock.t + gone; seen.at = at - late;
  }, (how, heard) => { seen.how = how; seen.heard = heard; }, p.same, null, 0, looks && { since: 0, image: looks.image || null, minHeight: looks.minHeight || 0 });
  assert.equal(why, '');
  seen.step = () => {
    if (seen.back && p.clock.t >= seen.back) { seen.back = 0; p.video.currentTime = seen.at; p.video.readyState = 4; }
    seen.least = Math.min(seen.least, loud());
    const a = p.audio(), v = p.video;
    seen.levels.push([p.clock.t, v.paused || v.readyState < 3 ? 0 : v.volume_, a && !a.paused ? a.volume_ : 0]);
  };
  return seen;
}

/** As loud as the song at every moment, also as Android plays it: each of the two gets its new volume only with its
 *  next piece of sound, 93 ms long, at a moment of its own. The two may add up in full or, some ms apart, in power. */
function evenly(seen, level = 1) {
  const at = t => { let i = seen.levels.findIndex(l => l[0] > t); return seen.levels[i < 0 ? seen.levels.length - 1 : Math.max(0, i - 1)]; };
  const first = seen.levels[0][0], last = seen.levels.at(-1)[0], PIECE = 93;
  for (let first1 = 0; first1 < PIECE; first1 += 13) for (let first2 = 0; first2 < PIECE; first2 += 13) {
    const full = [], power = [];
    for (let t = first; t < last; t += 5) {
      const v = at(Math.floor((t - first1) / PIECE) * PIECE + first1)[1] / level, a = at(Math.floor((t - first2) / PIECE) * PIECE + first2)[2] / level;
      full.push((v + a) ** 2); power.push(v * v + a * a);
    }
    const heard = list => list.slice(20).map((_, i) => Math.sqrt(list.slice(i, i + 20).reduce((x, y) => x + y) / 20));  // in 0.1 s
    const most = Math.max(...heard(full)), least = Math.min(...heard(power));
    assert.ok(most < 1.42, `up to ${most} times as loud`);
    assert.ok(least > 0.7, `down to ${least} times as loud`);
  }
}

test('a change of stream is never silent, and the player ends where the sound was, as it was', async () => {
  for (const late of [0, 0.4, 3]) {
    const p = page();
    p.video.volume_ = 0.8;
    const seen = await change(p, { late });
    await p.advance(7000, seen.step);
    assert.equal(seen.how, 'done', p.logs.join('; '));
    evenly(seen, 0.8);
    assert.ok(Math.abs(p.video.currentTime - 47) < 0.03, `${p.video.currentTime} instead of 47`);
    assert.deepEqual([p.video.volume, p.video.playbackRate], [0.8, 1]);
    assert.equal(Object.getOwnPropertyDescriptor(p.video, 'volume'), undefined, 'nothing is left on the player');
    assert.equal(p.audio().paused, true);
    assert.equal(p.heard.filter(([type, tag]) => tag === 'VIDEO' && /change/.test(type)).length, 0, 'YouTube notices no volume or speed');
  }
});

test('a page that is busy during the change-over makes it neither louder nor quieter', async () => {
  for (const stall of [30, 90]) {
    const p = page(), seen = await change(p);
    p.stall = () => p.audio().volume_ > 0.1 && p.audio().volume_ < 0.9 ? stall : 0;
    await p.advance(7000, seen.step);
    assert.equal(seen.how, 'done', p.logs.join('; '));
    evenly(seen);
  }
});

test('stop() silences the copy at once, and lets it go only when Android has played what was left', async () => {
  const p = page(), seen = await change(p, { gone: 3000 });
  await p.advance(2000, seen.step);
  const copy = p.audio();
  assert.ok(copy.volume_ > 0.99);
  p.cover.stop('next');
  assert.ok(copy.volume_ > 0 && copy.volume_ < 0.001);
  await p.advance(200);
  assert.equal(copy.paused, false);
  await p.advance(200);
  assert.equal(copy.paused, true);
});

test('on a phone, where a new speed is heard only later, the two still meet', async () => {
  for (const delay of [100, 300, 500]) for (const late of [0.12, 0.6]) {
    const p = page({ delay }), seen = await change(p, { late });
    let apart = 0, was = false;
    await p.advance(15000, () => {
      seen.step();
      const both = !!p.audio() && p.video.volume_ > 0.1 && p.audio().volume_ > 0.1 && p.cover.busy;
      if (both) apart = Math.max(apart, Math.abs(p.video.currentTime - p.audio().currentTime));
      was = was || both;
    });
    assert.equal(seen.how, 'done', p.logs.join('; '));
    assert.ok(was && apart < 0.03, `delay ${delay}, late ${late}: ${apart} s apart when heard together`);
    assert.ok(Math.abs(p.video.currentTime - 55) < 0.05, `delay ${delay}, late ${late}: ${p.video.currentTime} instead of 55; ${p.logs.join('; ')}`);
  }
});

test('the copy holds the same sound: the last header and every whole piece', async () => {
  const p = page(), seen = await change(p);
  await p.advance(300, seen.step);
  assert.deepEqual(Buffer.concat(p.created.at(-1).buffers[0].data), joined([...MP4.header, ...[1, 2, 3].flatMap(MP4.segment)]));
});

test('at another speed both keep it, and a speed set meanwhile counts for both', async () => {
  const p = page();
  p.video.rate_ = 1.5;
  const seen = await change(p, { gone: 2500 });
  await p.advance(2000, seen.step);
  assert.equal(p.audio().rate_, 1.5);
  p.video.playbackRate = 2;
  assert.equal(p.video.playbackRate, 2);
  await p.advance(100, seen.step);
  assert.equal(p.audio().rate_, 2);
  await p.advance(6000, seen.step);
  assert.equal(seen.how, 'done');
  assert.equal(p.video.rate_, 2);
});

test('the player says where the sound is while it loads', async () => {
  const p = page(), seen = await change(p, { gone: 3000 });
  assert.equal(p.cover.heardAt(), null);
  await p.advance(2500, seen.step);
  assert.ok(Math.abs(p.cover.heardAt() - 42.5) < 0.05, String(p.cover.heardAt()));
});

test('nothing changes when the copy cannot play or is too short', async () => {
  for (const options of [{ refuse: true }, { copied: 45 }]) {
    const p = page(options), seen = await change(p);
    let changed = false;
    await p.advance(5000, () => { changed = changed || p.video.currentSrc === 'blob:new'; });
    assert.equal(seen.how, 'loading', p.logs.join('; '));
    assert.equal(changed, false);
    assert.equal(p.video.volume_, 1);
  }
});

test('stop(): the player alone is heard at once, from where the sound was', async () => {
  const p = page(), seen = await change(p, { gone: 1500, late: 2 });
  await p.advance(2300, seen.step);
  p.cover.stop('pause');
  assert.equal(seen.how, 'stopped');
  assert.equal(p.cover.busy, false);
  assert.equal(p.video.volume_, 1);
  assert.ok(Math.abs(p.video.currentTime - 42.3) < 0.5, String(p.video.currentTime));
  const q = page(), other = await change(q, { gone: 1500, late: 2 });
  await q.advance(2300, other.step);
  q.video.currentTime = 200;
  q.cover.stop('the user jumps', true);
  assert.equal(q.video.currentTime, 200, 'the user\'s own place counts');
});

test('another app takes the sound from both: the cover ends and leaves the player its volume', async () => {
  const p = page(), seen = await change(p, { gone: 3000 });
  await p.advance(2000, seen.step);
  p.audio().paused = true; p.video.paused = true;
  await p.advance(100);
  assert.equal(seen.how, 'covering');
  assert.equal(p.video.volume_, 1);
});

test('another video ends the cover without moving it', async () => {
  const p = page();
  let same = true;
  p.same = () => same;
  const seen = await change(p, { gone: 3000 });
  await p.advance(2000, seen.step);
  same = false; p.video.currentTime = 0;
  await p.advance(100);
  assert.equal(p.cover.busy, false);
  assert.ok(p.video.currentTime < 1);
});

test('when the player does not come back, the copy plays to its end and the player gets its place', async () => {
  const p = page({ copied: 60 }), seen = await change(p, { gone: 60000 });
  await p.advance(21000, seen.step);
  assert.equal(seen.how, 'covering');
  assert.ok(Math.abs(p.video.currentTime - 59.7) < 0.3, String(p.video.currentTime));
  assert.equal(p.video.volume_, 1);
});

test('a new element of the player is as silent as the old one, from its first moment', async () => {
  const p = page(), seen = await change(p, { gone: 3000 });
  await p.advance(2000, seen.step);
  const next = Object.assign(p.audio().constructor ? new (p.video.constructor)('VIDEO') : {}, { currentTime: 38, paused: false, readyState: 4, src: 'blob:x', currentSrc: 'blob:x' });
  const old = p.video;
  p.elements.push(next); p.video = next;
  p.emit('loadstart', next);
  assert.ok(next.volume_ > 0 && next.volume_ < 0.001, 'unheard, but not muted to the browser');
  assert.equal(next.volume, 1);
  assert.equal(old.volume_, 1, 'the old one gets its own back');
  assert.equal(old.paused, true, 'a replaced element cannot be heard alongside the copy');
  await p.advance(4000);
  assert.equal(seen.how, 'done', p.logs.join('; '));
  assert.equal(next.volume_, 1);
});

test('an interruption of the same stream is covered for as long as it lasts', async () => {
  const p = page();
  p.feed(MP4, [1, 2, 3]);
  p.video.paused = false; p.video.currentTime = 40;
  let over = false, how = '', least = 1;
  assert.equal(p.cover.start(() => p.video, () => {}, h => { how = h; }, null, () => !over), '');
  await p.advance(6000);
  assert.ok(p.cover.heardAt() > 45, 'it waits');
  p.video.paused = true;
  await p.advance(180);
  p.video.paused = false; over = true;
  await p.advance(4000, () => { least = Math.min(least, p.video.volume_ + (p.cover.busy ? p.audio().volume_ : 0)); });
  assert.equal(how, 'done', p.logs.join('; '));
  assert.ok(least >= 0.99);
  assert.ok(Math.abs(p.video.currentTime - 50.18) < 0.03, String(p.video.currentTime));
});

/** Pieces of five seconds, with the times that MP4 and WebM give them. */
const u32 = x => [x >>> 24, x >> 16 & 255, x >> 8 & 255, x & 255];
const wrap = (type, ...inside) => { const d = [].concat(...inside.map(x => [...x])); return bytes(u32(d.length + 8), type, d); };
const elem = (id, d) => bytes(id, [0x10 | d.length >> 24, d.length >> 16 & 255, d.length >> 8 & 255, d.length & 255], [...d]);
const TIMED = {
  mp4: { type: 'audio/mp4', header: [wrap('ftyp', []), wrap('moov', wrap('trak', wrap('mdia', wrap('mdhd', [0, 0, 0, 0, ...u32(0), ...u32(0), ...u32(44100), ...u32(0)]))),
    wrap('mvex', wrap('trex', [0, 0, 0, 0, ...u32(1), ...u32(1), ...u32(1050), ...u32(0), ...u32(0)])))],
  // 210 frames of 1050 samples: 5 s
  segment: size => [wrap('moof', wrap('traf', wrap('tfhd', [0, 2, 0, 0, ...u32(1)]), wrap('trun', [0, 0, 0, 1, ...u32(210), ...u32(0)]))), wrap('mdat', Array(size).fill(1))] },
  webm: { type: 'audio/webm', header: [WEBM.header[0], WEBM.header[1], elem([0x15, 0x49, 0xA9, 0x66], elem([0x2A, 0xD7, 0xB1], [0x0F, 0x42, 0x40])), WEBM.header[3]],
  segment: size => [elem([0x1F, 0x43, 0xB6, 0x75], [...elem([0xE7], [0]), ...[].concat(...Array.from({ length: 250 }, (_, i) =>
    [...elem([0xA3], [0x81, i * 20 >> 8, i * 20 & 255, 0x80, ...Array(Math.round(size / 250)).fill(1)])]))])] },
};

for (const [name, kind] of Object.entries(TIMED)) {
  test(`the rate of ${name} sound comes from the pieces that are kept, by their own length`, () => {
    const p = page();
    assert.equal(p.cover.soundRate(p.video), 0);
    const { source, buffer } = p.feed(kind, [80000, 80000, 80000]);
    const rate = p.cover.soundRate(p.video);
    assert.ok(Math.abs(rate - 130) < 5, `${rate}`);
    source.range = [40, 47]; // the browser dropped the old part, or the user jumped: that is not about these pieces
    assert.equal(p.cover.soundRate(p.video), rate);
    for (let i = 0; i < 80; i++) for (const part of kind.segment(80000)) buffer.appendBuffer(Uint8Array.from(part)); // more than is kept
    assert.ok(Math.abs(p.cover.soundRate(p.video) - rate) <= 1, `${p.cover.soundRate(p.video)}`);
  });
}

test('pieces without a time say nothing about the rate', () => {
  const p = page();
  p.feed(MP4, Array(200).fill(1));
  assert.equal(p.cover.soundRate(p.video), 0);
});

test('all copies together stay below one limit, and the piece that is arriving counts too', () => {
  const p = page(), big = [500000, 500000, 500000, 500000, 500000, 500000];
  const first = p.feed(TIMED.mp4, big, 65536);
  assert.ok(p.cover.stats().all > 3e6);
  const next = new (first.source.constructor)();
  const buffer = next.addSourceBuffer(TIMED.mp4.type);
  let most = 0;
  for (const part of [...TIMED.mp4.header, ...big.flatMap(TIMED.mp4.segment), wrap('mdat', Array(7e6).fill(1))])
    for (let i = 0; i < part.length; i += 65536) { buffer.appendBuffer(Uint8Array.from(part.subarray(i, i + 65536))); most = Math.max(most, p.cover.stats().all); }
  assert.ok(most <= 5e6, `${most}`);
  assert.ok(most > 4e6, `${most}`);
});

test('the copy goes with its stream, even if the player keeps the buffer and feeds it on', () => {
  const p = page(), { source, buffer } = p.feed(TIMED.webm, [80000, 80000]);
  assert.ok(p.cover.stats(p.video).all > 1e5);
  source.fire('sourceclose');
  assert.equal(p.cover.stats(p.video).all, 0);
  buffer.appendBuffer(Uint8Array.from(joined(TIMED.webm.segment(80000))));
  assert.equal(p.cover.stats(p.video).all, 0);
});

test('events of the old stream that come late do not take the new one its copy', () => {
  const p = page();
  p.feed(MP4, [1, 2]);
  p.video.paused = false;
  p.feed(MP4, [3, 4]);
  p.emit('emptied', p.video); p.emit('loadstart', p.video);
  assert.equal(p.cover.ready(p.video), '');
});

test('nothing arrives after the change: the copy is heard to its end, and then says how far', async () => {
  const p = page(), seen = await change(p, { gone: 1e9 });
  await p.advance(35000, seen.step);
  assert.equal(p.cover.busy, true, p.logs.join('; '));
  assert.ok(seen.least > 0.6, 'never silent: ' + seen.least);
  assert.ok(Math.abs(p.cover.heardAt() - 75) < 0.5, String(p.cover.heardAt()));
  await p.advance(16000);
  assert.equal(seen.how, 'covering');
  assert.ok(Math.abs(seen.heard - 89.7) < 0.5 && Math.abs(p.video.currentTime - seen.heard) < 0.1, `${seen.heard}, ${p.video.currentTime}`);
});

test('a stream that arrives late, or is loaded once more meanwhile, is met by the copy', async () => {
  for (const again of [false, true]) {
    const p = page(), seen = await change(p, { gone: 32000 });
    await p.advance(20000, seen.step);
    if (again) { p.video.src = p.video.currentSrc = 'blob:newer'; p.emit('loadstart', p.video); seen.at = p.cover.heardAt() + 13; }
    await p.advance(25000, seen.step);
    assert.equal(seen.how, 'done', p.logs.join('; '));
    evenly(seen);
  }
});

test('somebody looks: the last picture moves on in front of the player until the new one is where the sound is', async () => {
  for (const film of [60, null]) {
    const p = page(), seen = await change(p, { looks: true, film, gone: 1500, late: 1 });
    let most = 0, away = 0;
    await p.advance(9000, () => {
      seen.step();
      most = Math.max(most, p.box.children.length);
      const still = p.box.children[1];
      // From the change on there is no moment without it while the player has no picture.
      if (p.video.readyState < 2 && p.video.src === 'blob:new' && !(still && still.tagName === 'CANVAS' && still.style.set.opacity !== '0')) away++;
    });
    assert.equal(seen.how, 'done', p.logs.join('; '));
    assert.equal(away, 0);
    assert.equal(most, 2);
    assert.deepEqual([p.box.children.length, p.classes.size], [1, 0], 'nothing is left of it');
    const copies = p.drawn.filter(d => d[1] === 'copy');
    if (film) {
      assert.ok(copies.length > 50, `it moves: ${copies.length}`);
      assert.ok(copies.every((d, i) => !i || d[2] >= copies[i - 1][2] - 0.4) && copies.at(-1)[2] > 41, 'forwards');
    } else assert.equal(copies.length, 0, 'it stands still');
    evenly(seen);
  }
});

test('nobody looks: no picture is made', async () => {
  const p = page(), seen = await change(p, { film: 60 });
  await p.advance(7000, seen.step);
  assert.equal(seen.how, 'done');
  assert.equal(p.drawn.length, 0);
});

test('the user stops everything meanwhile: the last picture goes as soon as the player has one', async () => {
  const p = page(), seen = await change(p, { looks: true, film: 60, gone: 3000 });
  await p.advance(2500, seen.step);
  assert.equal(p.box.children.length, 2);
  p.cover.stop('pause');
  assert.equal(p.box.children.length, 2, 'the player is still black');
  await p.advance(3000, seen.step);
  assert.deepEqual([p.box.children.length, p.classes.size], [1, 0]);
});

test('another video meanwhile: it is not covered by the picture of the last one', async () => {
  const p = page(); let same = true; p.same = () => same;
  const seen = await change(p, { looks: true, film: 60, gone: 6000 });
  await p.advance(2500, seen.step);
  assert.equal(p.box.children.length, 2);
  same = false;
  await p.advance(250, seen.step);
  assert.deepEqual([p.box.children.length, p.classes.size], [1, 0]);
});

test('a small picture is kept, a large one is not, and all copies stay below the one limit', () => {
  const kept = (kbps, pieces) => { const p = page(); const { source } = p.feed(MP4, [1, 2]); const before = p.cover.stats(p.video).all; p.film(source, kbps, pieces); return p.cover.stats(p.video).all - before; };
  assert.ok(kept(60, 10) > 370000);
  assert.ok(kept(60, 200) <= 1e6 && kept(60, 200) > 9e5, String(kept(60, 200)));
  assert.equal(kept(1500, 10), 0);
});

/** The car's music mode: a small stream plays, and a copy waits next to it. */
async function waiting(p, ms = 9000) {
  const fed = p.feed(MP4, [1, 2, 3]);
  Object.assign(p.video, { currentTime: 30, readyState: 4, paused: false });
  let wanted = true;
  p.cover.standby(() => p.video, () => wanted);
  await p.advance(ms);
  return { fed, stop: () => { wanted = false; } };
}

test('in the car a copy waits, lined up and unheard: the change begins within a second', async () => {
  const p = page();
  await waiting(p);
  assert.equal(p.cover.lined, true);
  assert.equal(p.cover.busy, false);
  const spare = p.audio();
  assert.ok(spare.volume_ < 0.001 && !spare.paused && Math.abs(spare.currentTime - p.video.currentTime) < 0.03);
  assert.equal(p.video.volume_, 1, 'the player is heard');
  let changed = 0; const from = p.clock.t;
  assert.equal(p.cover.start(() => p.video, () => { changed = p.clock.t - from; }, () => {}), '');
  await p.advance(1500);
  assert.ok(changed > 0 && changed <= 900, `${changed} ms`);
  assert.equal(p.elements.filter(m => m.tagName === 'AUDIO' && !m.paused).length, 1, 'the same copy is heard, no second one');
});

test('the copy that waits takes the sound that comes later, and goes when the player pauses, jumps or is seen', async () => {
  for (const end of ['pause', 'seeking', 'emptied', 'unwanted']) {
    const p = page(), w = await waiting(p);
    const spare = p.audio(), copy = p.created.at(-1).buffers[0], before = copy.data.length;
    w.fed.buffer.appendBuffer(new Uint8Array(joined(MP4.segment(4))));
    await p.advance(1500);
    assert.ok(p.audio() === spare && copy.data.length > before, 'more to play');
    if (end === 'unwanted') { w.stop(); await p.advance(1100); } else p.emit(end, p.video);
    assert.equal(p.cover.lined, false);
    assert.equal(spare.paused, true, end);
  }
});

test('in the car a sharp picture stands in front from the start, and goes with the first pictures of the new stream', async () => {
  const p = page();
  await waiting(p);
  const image = { tagName: 'IMG', naturalWidth: 480, naturalHeight: 360 };
  const seen = await change(p, { fed: true, looks: { image }, gone: 700, late: 1 });
  assert.equal(p.box.children.length, 2, 'at once');
  assert.deepEqual([p.box.children[1].width, p.box.children[1].height], [480, 270], 'without the bars');
  let gone = 0, back = 0; const t = p.clock.t;
  await p.advance(9000, () => { seen.step(); if (!gone && p.box.children.length === 1) gone = p.clock.t - t; if (!back && seen.how) back = p.clock.t - t; });
  assert.equal(seen.how, 'done', p.logs.join('; '));
  assert.ok(gone > 0 && gone < back, `the picture ${gone}, the sound ${back}`);
  evenly(seen);
});

test('the new stream loads where the sound will be, not where the player left off', async () => {
  const p = page(), seen = await change(p, { gone: 1e9 });
  let ahead = null, sentAt = 0;
  await p.advance(4000, () => {
    seen.step();
    if (ahead === null && p.video.readyState === 1 && p.video.currentTime > p.audio().currentTime + 0.1) { ahead = p.video.currentTime - p.audio().currentTime; sentAt = p.clock.t; }
    if (sentAt && p.clock.t === sentAt + 500) p.video.readyState = 4; // it has loaded
  });
  await p.advance(3000, seen.step);
  assert.ok(ahead > 0.3 && ahead < 0.5, String(ahead));
  assert.equal(seen.how, 'done', p.logs.join('; '));
  assert.match(p.logs.join('; '), /0 jumps/);
});

test('in the car, if the new stream takes long, the small picture moves on instead of the one that stands still', async () => {
  const p = page();
  const { fed } = await waiting(p);
  p.film(fed.source, 60);
  const seen = await change(p, { fed: true, looks: { image: { tagName: 'IMG', naturalWidth: 1280, naturalHeight: 720 } }, gone: 9000 });
  await p.advance(5500, seen.step);
  assert.equal(p.drawn.filter(d => d[1] === 'copy').length, 0);
  await p.advance(2500, seen.step);
  assert.ok(p.drawn.filter(d => d[1] === 'copy').length > 10);
});

test('a device too slow for a second small video keeps the last picture and drops that video', async () => {
  const p = page(), seen = await change(p, { looks: true, film: 60, gone: 7000 });
  const slow = () => { const copy = p.elements.find(e => e.tagName === 'VIDEO' && e !== p.video); if (copy) copy.readyState = 1; };
  await p.advance(1700, () => { seen.step(); slow(); });
  assert.ok(p.elements.some(e => e.tagName === 'VIDEO' && e !== p.video && e.src));
  await p.advance(3500, () => { seen.step(); slow(); });
  assert.equal(p.box.children.length, 2, 'the last picture is there');
  assert.equal(p.elements.filter(e => e.tagName === 'VIDEO' && e !== p.video).every(e => e.paused), true);
  await p.advance(9000, seen.step);
  assert.equal(seen.how, 'done');
  assert.equal(p.box.children.length, 1);
});


// Smart Song return: decoded HD, not merely a ready low-resolution stream, must gate reveal.
test('song return never reveals the 144p picture even after audio is handed back', async () => {
  const p = page();
  const { fed } = await waiting(p);
  p.film(fed.source, 60);
  const sharp = { tagName: 'IMG', naturalWidth: 1280, naturalHeight: 720 };
  const seen = await change(p, { fed: true, looks: { image: sharp, minHeight: 720 }, gone: 700 });
  await p.advance(9000, seen.step);
  assert.equal(seen.how, 'done', 'the audio handover must not wait for HD');
  const still = p.box.children[1];
  assert.ok(still && still.style.set.opacity !== '0', 'the sharp placeholder remains until HD is actually decoded');
  assert.equal(still.height, 720, 'never draw the 144p copy');
  p.video.videoWidth = 1280;
  p.video.videoHeight = 720;
  let frames = 0; p.video.getVideoPlaybackQuality = () => ({totalVideoFrames: frames});
  await p.advance(1500, () => { frames++; seen.step(); });
  assert.equal(p.box.children.length, 1, 'now reveal HD');
  evenly(seen);
});

test('slow song return keeps sharp image instead of low resolution film after timeout', async () => {
  const p = page();
  const { fed } = await waiting(p);
  p.film(fed.source, 60);
  const seen = await change(p, { fed: true, looks: { image: { tagName: 'IMG', naturalWidth: 1280, naturalHeight: 720 }, minHeight: 720 }, gone: 9000 });
  await p.advance(8000, seen.step);
  assert.equal(p.drawn.filter(d => d[1] === 'copy').length, 0, 'do not switch back to 144p while HD is loading');
  const still = p.box.children[1];
  assert.ok(still && still.height === 720);
});

test('sharp guard survives an interrupted reveal and disappears on track change', async () => {
  const p = page();
  let same = true, ready = false;
  const look = { key: 'one:720', image: { tagName: 'IMG', naturalWidth: 1280, naturalHeight: 720 },
    minHeight: 720, ready: () => ready };
  p.cover.showSharpLook(() => p.video, look, () => same);
  assert.equal(p.box.children.length, 2, 'guard immediately, without audio cache');
  ready = true;
  await p.advance(300);
  assert.notEqual(p.box.children[1].style.set.opacity, '0', 'a reported HD tier alone is insufficient');
  p.video.videoHeight = 720; p.video.videoWidth = 1280;
  let frames = 0; p.video.getVideoPlaybackQuality = () => ({totalVideoFrames: frames});
  await p.advance(350, () => { frames++; });
  assert.equal(p.box.children[1].style.set.opacity, '0');
  p.video.videoHeight = 144; p.video.videoWidth = 256;
  await p.advance(100);
  assert.equal(p.box.children[1].style.set.opacity, '1', 'a drop during the fade restores the sharp frame');
  same = false;
  await p.advance(100);
  assert.deepEqual([p.box.children.length, p.classes.size], [1, 0]);
});


test('sharp guard reveals actual HD frames immediately, not a stale low-resolution callback', async () => {
  const p = page(); p.video.paused = false;
  let serial = 0;
  const callbacks = new Map();
  p.video.requestVideoFrameCallback = fn => { callbacks.set(++serial, fn); return serial; };
  p.video.cancelVideoFrameCallback = id => callbacks.delete(id);
  const frame = (width, height) => {
    const [id, fn] = callbacks.entries().next().value;
    callbacks.delete(id); fn(p.clock.t, { width, height });
  };
  const look = { key: 'hd', minHeight: 720, ready: () => true, since: p.clock.t };
  p.cover.showSharpLook(() => p.video, look, () => true);
  const still = p.box.children[1];
  p.video.videoHeight = 720; p.video.videoWidth = 1280;
  frame(256, 144); frame(1280, 720);
  assert.notEqual(still.style.set.opacity, '0', 'a single high frame after low is insufficient');
  frame(1280, 720);
  assert.equal(still.style.set.opacity, '0', 'do not wait for the next polling tick');
  assert.equal(still.style.set.transition, 'opacity 100ms linear');
  await p.advance(120);
  assert.equal(p.box.children.length, 1);
  assert.equal(callbacks.size, 0, 'release the callback together with the overlay');
});

test('sharp guard rejects a late frame callback when its guard has been cancelled', async () => {
  const p = page();
  let queued;
  p.video.requestVideoFrameCallback = fn => { queued = fn; return 1; };
  p.video.cancelVideoFrameCallback = () => {};
  p.cover.showSharpLook(() => p.video, { key: 'first', minHeight: 720 }, () => true);
  const old = queued;
  p.cover.endSharpLook();
  p.cover.showSharpLook(() => p.video, { key: 'second', minHeight: 720 }, () => true);
  p.video.videoWidth = 1280; p.video.videoHeight = 720;
  old(p.clock.t, { width: 1280, height: 720 });
  assert.equal(p.box.children.length, 2);
  assert.notEqual(p.box.children[1].style.set.opacity, '0');
});

test('sharp guard falls back to progressing decoded frames if compositing callbacks are culled', async () => {
  const p = page(); p.video.paused = false;
  let count = 0;
  p.video.requestVideoFrameCallback = () => 1; // the opaque still can prevent compositing callbacks
  p.video.cancelVideoFrameCallback = () => {};
  p.video.getVideoPlaybackQuality = () => ({ totalVideoFrames: count });
  p.cover.showSharpLook(() => p.video, { key: 'hd', minHeight: 720 }, () => true);
  p.video.videoWidth = 1280; p.video.videoHeight = 720;
  await p.advance(600);
  assert.notEqual(p.box.children[1].style.set.opacity, '0', 'metadata without decoded progress cannot reveal');
  await p.advance(500, () => { count++; });
  assert.equal(p.box.children.length, 1);
});

test('background diagnostics report actual player and spare gain without changing either', async () => {
  const p = page(), seen = await change(p, {gone: 3000});
  await p.advance(2200, seen.step);
  assert.equal(p.video.volume, 1, 'public volume remains the user setting');
  const state = p.cover.audioState(p.video);
  assert.equal(state.phase, 'covering');
  assert.ok(state.playerVolume < 0.001 && state.copyVolume > 0.99);
  p.cover.stop('pause');
  assert.deepEqual(JSON.parse(JSON.stringify(p.cover.audioState(p.video))), {phase: 'none', playerVolume: 1, copyVolume: 0});
});


test('sharp return overlay fills the real player container even while the video still has old PiP dimensions', async () => {
  const p = page();
  p.box.matches = selector => selector.includes('.html5-video-container');
  p.video.offsetWidth = 240; p.video.offsetHeight = 135;
  const stillImage = {tagName:'IMG', naturalWidth:1280, naturalHeight:720};
  p.cover.showSharpLook(() => p.video, {key:'return', minHeight:720, image:stillImage, ready:() => false}, () => true);
  const still = p.box.children[1];
  assert.equal(still.style.set.width,'100%');
  assert.equal(still.style.set.height,'100%');
  assert.equal(still.style.set.left,'0');
  assert.equal(still.style.set['object-fit'],'contain');
  p.video.offsetWidth = 448; p.video.offsetHeight = 252;
  await p.advance(150);
  assert.equal(still.style.set.width,'100%', 'no stale fixed-pixel dimensions on the return');
  p.cover.endSharpLook();
  const q = page();
  q.box.matches = () => false;
  q.cover.showSharpLook(() => q.video, {key:'other',minHeight:720,image:stillImage,ready:()=>false}, () => true);
  assert.equal(q.box.children[1].style.set.width,'400px', 'unknown wrappers still follow their own video');
});

test('a stale high label/dimensions at return never skip the guard before real fresh source frames', async () => {
  const p = page(); p.video.paused = false;
  p.video.videoWidth = 1280; p.video.videoHeight = 720; p.video.currentSrc = 'old';
  let serial = 0, ready = 0; const callbacks = new Map();
  p.video.requestVideoFrameCallback = fn => { callbacks.set(++serial, fn); return serial; };
  p.video.cancelVideoFrameCallback = id => callbacks.delete(id);
  p.cover.showSharpLook(() => p.video, {key:'return', minHeight:720, ready:()=>true, onReady:()=>ready++}, () => true);
  assert.equal(p.box.children.length,2,'stale high metadata must not expose a tiny replacement');
  const old = callbacks.values().next().value;
  p.video.currentSrc = 'new'; p.video.videoWidth = 256; p.video.videoHeight = 144;
  old(p.clock.t,{width:1280,height:720});
  await p.advance(150);
  assert.equal(ready,0);
  assert.notEqual(p.box.children[1].style.set.opacity,'0');
  // A portrait intermediate tier is not a true 720p frame.
  p.video.videoWidth=480;p.video.videoHeight=854;
  function frame(w,h){const [id,fn]=callbacks.entries().next().value;callbacks.delete(id);fn(p.clock.t,{width:w,height:h});}
  frame(480,854);frame(480,854);
  assert.notEqual(p.box.children[1].style.set.opacity,'0');
  p.video.videoWidth=720;p.video.videoHeight=1280;
  frame(720,1280);frame(720,1280);
  assert.equal(p.box.children[1].style.set.opacity,'0');
  await p.advance(120);
  assert.equal(ready,1);
  assert.equal(p.box.children.length,1);
});


test('paused return with stale HD dimensions stays covered until a fresh decoded frame', async () => {
  const p=page(); p.video.paused=true;
  p.video.videoWidth=1280; p.video.videoHeight=720;
  let fresh, serial=0; p.video.requestVideoFrameCallback=fn=>{fresh=fn;return ++serial;};
  p.video.cancelVideoFrameCallback=()=>{};
  p.cover.showSharpLook(()=>p.video,{key:'paused', minHeight:720, ready:()=>true},()=>true);
  await p.advance(1000);
  assert.equal(p.box.children.length,2);
  fresh(p.clock.t,{width:1280,height:720});
  await p.advance(120);
  assert.equal(p.box.children.length,1);
});


test('sharp return: a second reload invalidates the pending audio fade and retains the copy', async () => {
  const p = page(), seen = await change(p, { looks: { minHeight: 720 }, gone: 700 });
  let interrupted = false, resumeAt = 0;
  await p.advance(12000, () => {
    seen.step();
    if (!interrupted && p.cover.audioState(p.video).phase === 'back') {
      interrupted = true;
      p.video.currentSrc = p.video.src = 'blob:again';
      p.video.readyState = 1;
      p.emit('loadstart', p.video);
      assert.equal(p.cover.audioState(p.video).phase, 'covering');
      assert.ok(p.video.volume_ < 0.001 && p.audio().volume_ > 0.99);
      resumeAt = p.clock.t + 600;
    }
    if (resumeAt && p.clock.t >= resumeAt) {
      resumeAt = 0; p.video.currentTime = p.audio().currentTime; p.video.readyState = 4;
    }
  });
  assert.ok(interrupted);
  assert.equal(seen.how, 'done', p.logs.join('; '));
  assert.equal(p.audio().paused, true);
  assert.equal(p.video.volume_, 1);
});

test('sharp return uses bounded combined gain rather than a loud double-audio overlap', async () => {
  const p = page(), seen = await change(p, { looks: { minHeight: 720 } });
  await p.advance(9000, seen.step);
  assert.equal(seen.how, 'done', p.logs.join('; '));
  const max = Math.max(...seen.levels.map(([, video, audio]) => video + audio));
  assert.ok(max < 1.15, 'combined element gain: ' + max);
  evenly(seen);
});


test('audio-only cache drops old picture copies and skips future video buffers without losing audio', () => {
  const p = page(), fed = p.feed(TIMED.mp4, [80000, 80000]);
  const film = p.film(fed.source, 60);
  const before = p.cover.stats(p.video);
  assert.ok(before.all > before.held, 'picture is initially cached');
  p.cover.useAudioOnlyCache();
  const after = p.cover.stats(p.video);
  assert.equal(after.held, before.held);
  assert.ok(after.all < before.all);
  film.appendBuffer(FILM.segment(37500));
  p.film(fed.source, 60);
  assert.equal(p.cover.stats(p.video).all, after.all);
});

test('screen-off can release standby immediately without interrupting primary audio', async () => {
  const p = page();
  await waiting(p);
  const copy = p.audio();
  assert.equal(p.cover.lined, true);
  p.cover.stopStandby();
  assert.equal(p.cover.lined, false);
  assert.equal(copy.paused, true);
  assert.equal(p.video.paused, false);
  assert.equal(p.video.volume_, 1);
  await p.advance(2000);
  assert.equal(p.audio(), copy, 'no new spare after cancellation');
});
