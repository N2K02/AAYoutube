/*
 * Another picture quality is another stream: YouTube's player loads it from scratch, and the sound stops for
 * up to two seconds. This hides that gap. The sound that the player has loaded already lies ahead of what is
 * heard; a copy of it is kept in the page's memory while it is fed to the player. For a change of quality a second
 * audio element plays that copy at the same place, the player loads its new stream unheard, meets the
 * copy there, and gets the sound back. Nothing is loaded for this and nothing is stored.
 *
 * Runs before aay.js, so that its listeners come first, and before YouTube's own scripts.
 */
(function () {
  'use strict';
  if (window.top !== window.self || window.__aayCover || window.__AAY_BROWSE) return;
  if (!/(^|\.)youtube\.com$/.test(location.hostname)) return;

  /* ---------- the copy of the sound ---------- */
  // At 130 kbit/s this is five minutes; YouTube loads one or two ahead.
  var FILM_BYTES = 1e6, FILM_KBPS = 400; // the picture of a stream, kept only while it is as small as in song mode
  var MAX_BYTES = 5e6;    // for all copies of this page together, with the pieces that are still arriving
  var MP4_INIT = { ftyp: 1, moov: 1 };
  var EBML = 0x1A45DFA3, SEGMENT = 0x18538067, CLUSTER = 0x1F43B675;

  function join(chunks) {
    if (chunks.length === 1) return chunks[0];
    var size = 0, at = 0;
    chunks.forEach(function (c) { size += c.length; });
    var all = new Uint8Array(size);
    chunks.forEach(function (c) { all.set(c, at); at += c.length; });
    return all;
  }

  /* The player is fed in pieces of any size. Playable alone are only whole ones: the header (MP4: ftyp and moov,
   * WebM: everything before the first cluster) and after it the media segments (moof and mdat, or a cluster). */
  function Splitter(webm, onUnit) {
    this.webm = webm;
    this.onUnit = onUnit;
    this.reset();
  }
  Splitter.prototype.reset = function () {
    this.chunks = [];     // of the unit that is being filled
    this.header = null;   // is that unit a header?
    this.head = [];       // the first bytes of the next box
    this.left = 0;        // of the box that is being read
    this.closes = false;  // does this box end its unit?
    this.broken = false;
  };
  Splitter.prototype.flush = function () {
    if (this.chunks.length) this.onUnit(this.header, join(this.chunks));
    this.chunks = [];
    this.header = null;
  };
  /** The next box from its first bytes: {size, header, starts, closes}, null if more are needed, false if unknown. */
  Splitter.prototype.box = function (b) {
    if (!this.webm) {
      if (b.length < 8) return null;
      var size = b[0] * 16777216 + (b[1] << 16) + (b[2] << 8) + b[3];
      var type = String.fromCharCode(b[4], b[5], b[6], b[7]);
      if (size === 1) {
        if (b.length < 16) return null;
        size = (b[8] * 16777216 + (b[9] << 16) + (b[10] << 8) + b[11]) * 4294967296 + b[12] * 16777216 + (b[13] << 16) + (b[14] << 8) + b[15];
      }
      if (size < 8 || !/^[a-z0-9 ]{4}$/i.test(type)) return false;
      return { size: size, header: MP4_INIT[type] ? true : type === 'moof' || type === 'mdat' ? false : null, starts: type === 'ftyp', closes: type === 'moov' || type === 'mdat' };
    }
    if (!b.length) return null;
    var idLength = Math.clz32(b[0]) - 23;
    if (idLength > 4) return false;
    if (b.length <= idLength) return null;
    var sizeLength = Math.clz32(b[idLength]) - 23;
    if (sizeLength > 8) return false;
    if (b.length < idLength + sizeLength) return null;
    var id = 0, value = b[idLength] & (0xFF >> sizeLength), unknown = value === (0xFF >> sizeLength);
    for (var i = 0; i < idLength; i++) id = id * 256 + b[i];
    for (i = 1; i < sizeLength; i++) { value = value * 256 + b[idLength + i]; unknown = unknown && b[idLength + i] === 255; }
    // The segment holds all the rest, and a cluster of unknown size ends where the next one starts.
    var inside = id === SEGMENT || id === CLUSTER && unknown;
    if (unknown && !inside) return false;
    return { size: idLength + sizeLength + (inside ? 0 : value), header: id === CLUSTER ? false : id === EBML ? true : null,
      starts: id === EBML || id === CLUSTER, closes: id === CLUSTER && !unknown };
  };
  Splitter.prototype.push = function (data) {
    var at = 0;
    while (at < data.length && !this.broken) {
      if (!this.left) {
        var box = this.box(this.head);
        while (box === null && at < data.length) { this.head.push(data[at++]); box = this.box(this.head); }
        if (box === null) return;
        if (box === false) { this.broken = true; this.chunks = []; this.head = []; return; }
        var isHeader = box.header === null ? this.header === true : box.header;
        if (box.starts || this.header !== null && this.header !== isHeader) this.flush();
        this.header = isHeader;
        this.chunks.push(new Uint8Array(this.head));
        this.left = box.size - this.head.length;
        this.closes = box.closes;
        this.head = [];
        if (this.left < 0) { this.broken = true; this.chunks = []; return; }
      }
      var part = data.subarray(at, at + this.left);
      if (part.length) this.chunks.push(part.slice()); // the player may use its own piece again
      at += part.length;
      this.left -= part.length;
      if (!this.left && this.closes) { this.closes = false; this.flush(); }
    }
  };
  /** Bytes of the piece that is still arriving. */
  Splitter.prototype.pending = function () {
    for (var i = 0, total = this.head.length; i < this.chunks.length; i++) total += this.chunks[i].length;
    return total;
  };
  Splitter.prototype.give = function () { this.broken = true; this.chunks = []; this.head = []; };

  /* How long a piece sounds, from its own data, so that a jump or a piece that was dropped changes nothing. */
  function u32(d, at) { return d[at] * 16777216 + (d[at + 1] << 16 | d[at + 2] << 8 | d[at + 3]); }
  /** The content of the MP4 box at [path] as [from, to], or null. */
  function mp4Box(d, path, from, to) {
    for (var at = from || 0, end = to || d.length; at + 8 <= end;) {
      var size = u32(d, at), body = at + 8;
      if (size === 1) { size = u32(d, at + 8) * 4294967296 + u32(d, at + 12); body += 8; }
      if (size < 8) return null;
      if (String.fromCharCode(d[at + 4], d[at + 5], d[at + 6], d[at + 7]) === path[0])
        return path.length === 1 ? [body, Math.min(end, at + size)] : mp4Box(d, path.slice(1), body, Math.min(end, at + size));
      at += size;
    }
    return null;
  }
  function mp4Header(d) {
    var time = mp4Box(d, ['moov', 'trak', 'mdia', 'mdhd']), usual = mp4Box(d, ['moov', 'mvex', 'trex']);
    return { scale: time ? u32(d, time[0] + (d[time[0]] ? 20 : 12)) : 0, each: usual ? u32(d, usual[0] + 12) : 0 };
  }
  function mp4Seconds(d, header) {
    var track = mp4Box(d, ['moof', 'traf']);
    var one = track && mp4Box(d, ['tfhd'], track[0], track[1]), run = track && mp4Box(d, ['trun'], track[0], track[1]);
    if (!one || !run || !header.scale) return 0;
    var flags = u32(d, one[0]) & 0xFFFFFF, each = flags & 8 ? u32(d, one[0] + 8 + (flags & 1 ? 8 : 0) + (flags & 2 ? 4 : 0)) : header.each;
    flags = u32(d, run[0]) & 0xFFFFFF;
    var count = u32(d, run[0] + 4), total = count * each;
    if (flags & 0x100) {
      var step = 4 * (1 + (flags >> 9 & 1) + (flags >> 10 & 1) + (flags >> 11 & 1)), at = run[0] + 8 + (flags & 1 ? 4 : 0) + (flags & 4 ? 4 : 0);
      for (total = 0; count-- && at + 4 <= run[1]; at += step) total += u32(d, at);
    }
    return total / header.scale;
  }
  /** Calls [each] with the id, the start and the end of every WebM element from [at] on, inside the open ones too. */
  function webmWalk(d, at, each) {
    while (at < d.length) {
      var idLength = Math.clz32(d[at]) - 23, sizeAt = at + idLength, sizeLength = Math.clz32(d[sizeAt]) - 23, id = 0;
      if (idLength > 4 || sizeLength > 8 || sizeAt + sizeLength > d.length) return;
      for (var i = 0; i < idLength; i++) id = id * 256 + d[at + i];
      var size = d[sizeAt] & (0xFF >> sizeLength);
      for (i = 1; i < sizeLength; i++) size = size * 256 + d[sizeAt + i];
      at = sizeAt + sizeLength;
      if (id === SEGMENT || id === CLUSTER || id === 0x1549A966 || id === 0xA0) continue; // look inside
      each(id, at, Math.min(d.length, at + size));
      at += size;
    }
  }
  function webmHeader(d) {
    var scale = 1000;
    webmWalk(d, 0, function (id, from, to) {
      if (id !== 0x2AD7B1) return;
      for (var value = 0; from < to; from++) value = value * 256 + d[from];
      if (value) scale = 1e9 / value;
    });
    return { scale: scale };
  }
  function webmSeconds(d, header) {
    var first = null, last = 0, count = 0;
    webmWalk(d, 0, function (id, from) {
      if (id !== 0xA3 && id !== 0xA1) return;
      from += Math.clz32(d[from]) - 23; // the track's number
      last = (d[from] << 8 | d[from + 1]) << 16 >> 16;
      if (first === null) first = last;
      count++;
    });
    return count < 2 ? 0 : (last - first) * count / (count - 1) / header.scale;
  }

  /** All whole pieces of one sound track, the oldest dropped first. */
  function Tape(type) {
    this.units = [];
    this.bytes = 0;
    this.offset = 0;
    this.film = /^video/i.test(type);
    this.retype(type);
    all.push(this);
  }
  var all = []; // every tape that is not free yet
  Tape.prototype.retype = function (type) {
    var tape = this, webm = /webm/.test(type);
    this.type = type;
    this.init = null;
    this.splitter = new Splitter(webm, function (header, data) {
      if (header) { tape.init = { type: tape.type, data: data, times: (webm ? webmHeader : mp4Header)(data) }; return; }
      if (!tape.init) return;
      tape.units.push({ init: tape.init, offset: tape.offset, data: data, seconds: (webm ? webmSeconds : mp4Seconds)(data, tape.init.times) });
      tape.bytes += data.length;
    });
  };
  Tape.prototype.push = function (data, offset) {
    if (this.free) return;
    if (offset !== this.offset) this.offset = offset;
    this.splitter.push(data);
    makeRoom(this);
  };
  /** The stream is gone. The player may keep its buffer for longer, but not this. */
  Tape.prototype.release = function () {
    this.free = true;
    this.units = [];
    this.bytes = 0;
    this.init = null;
    this.splitter.give();
    if (all.indexOf(this) >= 0) all.splice(all.indexOf(this), 1);
  };
  function held() { return all.reduce(function (sum, tape) { return sum + tape.bytes + tape.splitter.pending(); }, 0); }
  /** Another stream's pieces go first, then the oldest of this one, and at last a piece that never ends. */
  function makeRoom(tape) {
    if (tape.film) {
      // A small picture only: a larger one is worth no memory. It gives way to every sound.
      if (tape.rate() > FILM_KBPS || !tape.units.length && tape.splitter.pending() > FILM_BYTES / 4) return tape.release();
      while (tape.units.length && (tape.bytes + tape.splitter.pending() > FILM_BYTES || held() > MAX_BYTES)) tape.bytes -= tape.units.shift().data.length;
      return;
    }
    while (held() > MAX_BYTES) {
      var from = all.filter(function (t) { return t !== tape && t.units.length; })[0] || tape;
      if (!from.units.length) { tape.splitter.give(); return; }
      from.bytes -= from.units.shift().data.length;
    }
  }
  /** The newest pieces that one sound track can play, in the order they came. */
  Tape.prototype.playable = function () {
    var last = this.units[this.units.length - 1];
    if (!last || this.splitter.broken) return [];
    for (var i = this.units.length; i > 0 && this.units[i - 1].init.type === last.init.type;) i--;
    return this.units.slice(i);
  };
  /** kbit/s of the pieces that are here: their own bytes by their own seconds. 0: too little to tell. */
  Tape.prototype.rate = function () {
    var bytes = 0, seconds = 0;
    this.playable().forEach(function (unit) { if (unit.seconds > 0) { bytes += unit.data.length; seconds += unit.seconds; } });
    return seconds < 5 ? 0 : Math.round(bytes * 8 / seconds / 1000);
  };

  var tapes = new WeakMap(), urls = new WeakMap(), bySrc = new Map(), films = new Map();
  // Modern sharp-look transitions never need a second video stream in memory.
  var audioOnlyCache = false;
  function useAudioOnlyCache() {
    audioOnlyCache = true;
    films.clear();
    all.slice().forEach(function (tape) { if (tape.film) tape.release(); });
  }
  var MS = window.MediaSource, SB = window.SourceBuffer;
  function guarded(fn) { try { fn(); } catch (e) {} }
  if (MS && SB) try {
    var addSourceBuffer = MS.prototype.addSourceBuffer, append = SB.prototype.appendBuffer;
    var createUrl = URL.createObjectURL;
    URL.createObjectURL = function (o) {
      var url = createUrl.apply(URL, arguments);
      if (o instanceof MS) urls.set(o, url);
      return url;
    };
    var forget = function (source) {
      [bySrc, films].forEach(function (map) { map.forEach(function (tape, src) { if (tape.source === source) map.delete(src); }); });
      all.slice().forEach(function (tape) { if (tape.source === source) tape.release(); });
    };
    MS.prototype.addSourceBuffer = function (type) {
      var buffer = addSourceBuffer.apply(this, arguments), source = this;
      guarded(function () {
        if (!/^(audio|video)\//i.test(type) || audioOnlyCache && /^video\//i.test(type)) return;
        var tape = new Tape(String(type));
        tape.source = source;
        tape.buffer = buffer;
        tapes.set(buffer, tape);
        (tape.film ? films : bySrc).set(urls.get(source), tape);
        source.addEventListener('sourceclose', function () { forget(source); });
      });
      return buffer;
    };
    SB.prototype.appendBuffer = function (data) {
      var result = append.apply(this, arguments), tape = tapes.get(this), offset = this.timestampOffset;
      if (tape && !tape.free) guarded(function () {
        tape.push(data instanceof ArrayBuffer ? new Uint8Array(data) : new Uint8Array(data.buffer, data.byteOffset, data.byteLength), offset);
      });
      return result;
    };
    ['abort', 'changeType'].forEach(function (name) {
      var orig = SB.prototype[name];
      if (typeof orig !== 'function') return;
      SB.prototype[name] = function (type) {
        var result = orig.apply(this, arguments), tape = tapes.get(this);
        if (tape) guarded(function () { if (name === 'abort') tape.splitter.reset(); else tape.retype(String(type)); });
        return result;
      };
    });
  } catch (e) {}

  /* ---------- the second element ---------- */
  // Only these are ever called on the player's element here: aay.js and YouTube change the public ones.
  var play = HTMLMediaElement.prototype.play, pause = HTMLMediaElement.prototype.pause;
  var prop = function (name) { return Object.getOwnPropertyDescriptor(HTMLMediaElement.prototype, name); };
  var volume = prop('volume'), rate = prop('playbackRate');

  /* While the copy is heard the player's volume is next to nothing, and its speed may differ for a moment to meet the copy.
   * YouTube and aay.js read what they set themselves, and get that afterwards. The player is not muted: Android's
   * sound belongs to the page as long as one of the two has it, so it is never given away and asked for again. */
  var calm = null; // giving back what was there is no news for YouTube either
  function Shield(v, quiet) {
    var s = this;
    this.v = v;
    this.volume = volume.get.call(v);
    this.rate = rate.get.call(v);
    Object.defineProperty(v, 'volume', { configurable: true, get: function () { return s.volume; }, set: function (x) { s.volume = x; } });
    Object.defineProperty(v, 'playbackRate', { configurable: true, get: function () { return s.rate; },
      set: function (x) { s.rate = x; if (!s.moving) rate.set.call(v, x); } });
    if (quiet) volume.set.call(v, QUIET);
  }
  Shield.prototype.speed = function (x) { this.moving = true; rate.set.call(this.v, x); };
  Shield.prototype.steady = function () { this.moving = false; if (rate.get.call(this.v) !== this.rate) rate.set.call(this.v, this.rate); };
  Shield.prototype.end = function () {
    calm = { v: this.v, until: performance.now() + 150 };
    delete this.v.volume;
    delete this.v.playbackRate;
    volume.set.call(this.v, this.volume);
    if (rate.get.call(this.v) !== this.rate) rate.set.call(this.v, this.rate);
  };

  /* What was loud a moment ago is still in Android's buffer, and is heard once more when its element goes. So an
   * element that fell silent plays on unheard for EMPTY_MS before it goes or loads something else. */
  // Nobody hears QUIET. At 0 Chromium takes an element for muted, stops filling its sound and may give Android's away.
  var QUIET = 0.0002;
  var NEAR_S = 0.012, FADE_MS = 500, SHARE = 0.7, RETURN_FADE_MS = 400, RETURN_SHARE = 0.82, EMPTY_MS = 300, NUDGE_S = 0.4, STEADY_MS = 300, SHOWN_MS = 1200;
  /* Brings an element nobody hears to where the other one is: a jump if it is far, then a little faster or slower.
   * Both clocks are read in the same moment. Answers true once it is there and stays there. */
  var losses = {};      // what a change of speed itself costs an element, learned from the last time
  var first = 0.4;      // seconds until a new stream plays, as long as the last one took
  var leads = {};       // and how long it took to load where it jumped to: then one jump will do
  function Meeting(from, to, speed) {
    this.from = from;       // the unheard one
    this.to = to;           // the heard one
    this.speed = speed;     // sets the unheard one's speed
    this.jumps = 0;
    this.lead = leads[from.tagName] || 0.15;
    this.until = 0;
    this.seen = [];       // how far apart they were lately
    this.expects = null;  // what the last change of speed should bring
    this.began = 0;
    this.trace = [];    // for the log: how far apart, each time it was looked at
    this.nudged = false;
    this.loss = losses[from.tagName] || 0;
    this.backAt = 0;    // when its own speed is due again
  }
  Meeting.prototype.step = function (now, normal) {
    var off = this.from.currentTime - this.to.currentTime;
    if (this.from.seeking || this.from.readyState < 3 || this.from.paused) { this.seen = []; return false; }
    if (this.backAt && now >= this.backAt) { this.backAt = 0; this.speed(normal); }
    if (now < this.until) return false;
    if (!this.began) this.began = now;
    off = this.settled(now, off, normal);
    if (off === null) return false;
    this.off = off;
    if (this.trace.length < 12) this.trace.push(Math.round(off * 1000));
    // A slow device may never read its clocks that finely; 40 ms apart is still one sound, not two.
    var near = now - this.began < 3000 ? NEAR_S : now - this.began < 5000 ? 0.025 : 0.04;
    if (Math.abs(off) <= near * normal) {
      this.speed(normal);
      if (this.nudged) losses[this.from.tagName] = this.loss;
      if (this.jumps) leads[this.from.tagName] = Math.min(2, this.lead);
      return true;
    }
    this.seen = [];
    if (off > 2 || off < -0.3) {
      if (this.jumps >= 4) return false;
      // Loading takes time there: as long as the last jump took.
      if (this.jumps++) this.lead = Math.max(0.05, Math.min(5, this.lead - off));
      this.nudged = false;
      this.speed(normal);
      this.from.currentTime = this.to.currentTime + this.lead * normal;
      this.until = now + 100;
      this.expects = null;
      return false;
    }
    // Standing still is a speed of 0; YouTube notices nothing of it, unlike of a pause. A short change of speed
    // is lost in what is on its way out, so a small one lasts longer and is softer.
    if (this.nudged) this.loss += off / normal * 0.6;
    this.nudged = true;
    var far = off / normal + this.loss, factor = far > 0.2 ? 0 : 1 - Math.max(-0.5, Math.min(0.5, far / NUDGE_S));
    var takes = Math.abs(far / (1 - factor)) * 1000;
    this.speed(normal * factor);
    // The sound that is on its way out already keeps its speed: read the clocks only once that has settled.
    this.backAt = now + Math.min(2000, takes);
    this.until = this.backAt;
    this.before = off;
    this.expects = off + this.loss * normal;
    return false;
  };

  /* A change of speed, or a jump, is heard only once the sound that is on its way out is through: some 50 ms on a
   * computer, 300 ms and more on a phone or in a car. The clocks show it no earlier. So they count only when they
   * have stayed together for a while, and when the last change has shown. Null: not yet. */
  Meeting.prototype.settled = function (now, off, normal) {
    var seen = this.seen, first = 0, i;
    seen.push([now, off]);
    while (seen.length - first > 2 && now - seen[first + 1][0] >= STEADY_MS) first++;
    if (first) seen.splice(0, first);
    if (now - seen[0][0] < STEADY_MS) return null;
    var values = seen.map(function (x) { return x[1]; }).sort(function (x, y) { return x - y; });
    // Clocks that jitter by more than that never settle: from then on their middle has to do.
    if (values[values.length - 1] - values[0] > 0.012 * normal && now - this.until < SHOWN_MS * 2) return null;
    i = values[values.length >> 1];
    if (this.expects !== null && now - this.until < SHOWN_MS && Math.abs(i - this.before) < Math.abs(this.expects) / 2) return null;
    this.expects = null;
    return i;
  };

  /* Lets an element play the pieces of a tape, also those that come later. [then] is called once all of the first are
   * taken, [failed] if one can't be read. */
  function Reel(element, units, then, failed) {
    var r = this, source = new MS();
    this.units = units.slice();
    this.had = new WeakSet(units);
    this.idle = false;
    this.next = function () {
      try {
        if (source.readyState !== 'open') return;
        if (!r.units.length) { r.idle = true; var done = then; then = null; if (done) done(r.buffer); return; }
        r.idle = false;
        var unit = r.units[0];
        if (r.init !== unit.init) { r.init = unit.init; append.call(r.buffer, unit.init.data); return; }
        r.units.shift(); // the browser has it now
        if (r.buffer.timestampOffset !== unit.offset) r.buffer.timestampOffset = unit.offset;
        append.call(r.buffer, unit.data);
      } catch (e) { failed(e.name); }
    };
    source.addEventListener('sourceopen', function () {
      try {
        r.buffer = addSourceBuffer.call(source, r.units[0].init.type);
        r.buffer.addEventListener('updateend', r.next);
        r.buffer.addEventListener('error', function () { failed('it could not be read'); });
        r.next();
      } catch (e) { failed(e.name); }
    }, { once: true });
    this.url = createUrl.call(URL, source);
    element.src = this.url;
  }
  Reel.prototype.add = function (units) {
    var r = this;
    units.forEach(function (unit) { if (!r.had.has(unit)) { r.had.add(unit); r.units.push(unit); } });
    if (this.idle && this.units.length) this.next();
  };
  Reel.prototype.end = function (element) {
    guarded(function () { pause.call(element); element.removeAttribute('src'); element.load(); });
    var url = this.url;
    guarded(function () { URL.revokeObjectURL(url); });
  };

  /* ---------- the picture meanwhile ----------
   * While the player loads another stream its picture is black, shows a loading sign, and jumps to where the sound is.
   * So its last picture stays in front of it, and moves on from a copy of the small stream, if there is one. Or a
   * sharp picture that stands still is there from the start ([image]), and only gives way to the small one if it takes
   * long. Once the player's new picture is where the sound is, this one fades away. Drawn on a canvas: another video in
   * the page would be taken for the player's by YouTube and by aay.js. */
  var SOFT_MS = 400, SHARP_FADE_MS = 100, STILL_MS = 10000, LATE_S = 0.35, THERE_S = 0.15, IMAGE_MS = 6000, SLOW_MS = 1500, LEAST_FPS = 8;
  function Picture(player, film, image, clock, same, reloaded, minHeight) {
    var units = film ? film.playable() : [];
    this.player = player;
    this.image = image;
    this.clock = clock;
    this.same = same;
    this.reloaded = reloaded; // the player has the new stream
    this.minHeight = minHeight || 0; // Smart Song return: never show the intentionally small stream
    this.canvas = document.createElement('canvas');
    if (units.length) this.units = units;
  }
  /** A second video to decode would delay the page's own while a window opens: only when it is needed soon. */
  Picture.prototype.prepare = function () {
    var p = this, units = this.units;
    if (!units || this.image || this.minHeight) return;
    this.units = null;
    var copy = document.createElement('video');
    copy.muted = true;
    copy.playsInline = true;
    this.copy = copy;
    this.reel = new Reel(copy, units, function () { p.follow(); }, function () {});
  }
  Picture.prototype.draw = function (from) {
    if (!from || from.readyState < 2 || !from.videoWidth) return false;
    return this.paint(from, from.videoWidth, from.videoHeight, 0);
  };
  Picture.prototype.paint = function (from, width, height, bar) {
    var k = this.canvas;
    if (k.width !== width || k.height !== height) { k.width = width; k.height = height; }
    k.getContext('2d', { alpha: false }).drawImage(from, 0, bar, width, height, 0, 0, width, height);
    return true;
  };
  /** The copy goes where the sound is. Nobody sees a difference of a few pictures. */
  Picture.prototype.follow = function () {
    var copy = this.copy, at = this.clock();
    if (!copy || copy.seeking || !(at > 0)) return;
    var off = copy.currentTime - at;
    if (Math.abs(off) > LATE_S) { copy.currentTime = at + 0.1; rate.set.call(copy, 1); }
    else rate.set.call(copy, Math.abs(off) < 0.05 ? 1 : off > 0 ? 0.9 : 1.1);
    if (copy.paused) { var go = play.call(copy); if (go && go.catch) go.catch(function () {}); }
  };
  /** Over the player's element, under YouTube's buttons, also after the page has moved it. */
  Picture.prototype.place = function () {
    var v = this.player(), k = this.canvas;
    if (!v || !v.parentNode) return;
    var is = window.getComputedStyle(v), fixed = is.position === 'fixed';
    // A nested/static wrapper may still be the old PiP size. Use the
    // nearest positioned *known* player viewport, not the old video box
    // or an arbitrary watch-page ancestor.
    var parent = v.parentNode, anchor = parent, viewport = '#movie_player,.html5-video-player,.html5-video-container';
    var fills = false;
    if (this.minHeight) {
      for (var node = parent, depth = 0; node && depth < 6; node = node.parentNode, depth++) {
        if (node.matches && node.matches(viewport) && window.getComputedStyle(node).position !== 'static') {
          anchor = node; fills = true; break;
        }
      }
    }
    if (anchor === parent) {
      if (k.parentNode !== parent || k.previousSibling !== v) parent.insertBefore(k, v.nextSibling);
    } else if (k.parentNode !== anchor) anchor.insertBefore(k, null);
    var rect = fixed && !fills && v.getBoundingClientRect ? v.getBoundingClientRect() : null;
    var z = is.zIndex;
    if (this.minHeight) {
      var layer = parseInt(z, 10);
      z = isFinite(layer) ? String(Math.min(2147483646, layer + 1)) : '1';
    }
    var style = { position: fills ? 'absolute' : fixed ? 'fixed' : 'absolute',
      left: fills ? '0' : (rect ? rect.left : v.offsetLeft) + 'px',
      top: fills ? '0' : (rect ? rect.top : v.offsetTop) + 'px',
      width: fills ? '100%' : (rect ? rect.width : v.offsetWidth) + 'px',
      height: fills ? '100%' : (rect ? rect.height : v.offsetHeight) + 'px',
      right: 'auto', bottom: 'auto', margin: '0', 'max-width': 'none', 'max-height': 'none',
      'object-fit': fills ? 'contain' : is.objectFit, 'object-position': fills ? '50% 50%' : is.objectPosition,
      transform: fills ? 'none' : is.transform, 'transform-origin': is.transformOrigin,
      'z-index': z, background: '#000', display: 'block', 'pointer-events': 'none' };
    this.styled = this.styled || {};
    for (var name in style) if (this.styled[name] !== style[name]) k.style.setProperty(name, this.styled[name] = style[name], 'important');
  };
  // Independent of audio handover: a stream can be audible before it has a decoded good picture.
  Picture.prototype.highReady = function (frame) {
    var v = this.player(), h = this.minHeight;
    var wide = Math.ceil(h * 16 / 9);
    function enough(w, height) {
      return Math.min(w, height) >= h || Math.max(w, height) >= wide;
    }
    return !!(v && (!this.qualityReady || this.qualityReady()) && !v.seeking && v.readyState >= (v.paused ? 2 : 3) &&
      enough(v.videoWidth, v.videoHeight) && (!frame || !frame.width || !frame.height || enough(frame.width, frame.height)));
  };
  Picture.prototype.paintSharp = function (i) {
    if (!i || this.paintedImage === i) return;
    var width = i.naturalWidth || i.width, originalHeight = i.naturalHeight || i.height;
    if (!(width > 256 && originalHeight > 144)) return;
    var stillTarget = Math.min(480, this.minHeight || 0);
    if (stillTarget && Math.min(width, originalHeight) < stillTarget &&
        Math.max(width, originalHeight) < Math.ceil(stillTarget * 16 / 9)) return;
    var height = i.tagName === 'CANVAS' ? originalHeight : Math.min(originalHeight, Math.round(width * 9 / 16));
    if (this.paint(i, width, height, (originalHeight - height) >> 1)) this.paintedImage = i;
  };
  Picture.prototype.cancelFrame = function () {
    if (this.frameVideo && this.frameHandle != null && this.frameVideo.cancelVideoFrameCallback)
      guarded(function () { this.frameVideo.cancelVideoFrameCallback(this.frameHandle); }.bind(this));
    this.frameVideo = null; this.frameHandle = null;
  };
  Picture.prototype.showSharp = function () {
    var p = this, near = 0, lastFrameAt = 0, frameCount = -1, video = null, source = null;
    if (this.shown) return;
    this.canvas.width = 960; this.canvas.height = 540;
    this.canvas.className = 'aay-still';
    // Do not display the intentionally tiny stream while a fresh requested
    // picture is decoding. If no sharp still exists, give a deliberate,
    // static loading state rather than a stale or stretched low-res frame.
    guarded(function () {
      var ctx = p.canvas.getContext('2d', { alpha: false });
      ctx.fillStyle = '#10131a'; ctx.fillRect(0, 0, 960, 540);
      ctx.fillStyle = '#e5eaf0'; ctx.font = '24px sans-serif';
      ctx.textAlign = 'center'; ctx.textBaseline = 'middle';
      ctx.fillText('Loading picture…', 480, 270);
    });
    guarded(function () { p.paintSharp(p.image); });
    guarded(function () { p.place(); });
    calmly(true);
    this.shown = Date.now();
    function sample(good) {
      if (good) {
        if (++near >= 2) p.leave();
      } else {
        near = 0;
        // Never fade toward a small frame if the network drops during the reveal.
        if (p.fades) p.resetFade();
      }
    }
    function watch(v) {
      if (!p.shown || !v || typeof v.requestVideoFrameCallback !== 'function' || p.frameHandle != null) return;
      p.frameVideo = v;
      var watchedSource = v.currentSrc;
      p.frameHandle = v.requestVideoFrameCallback(function (_, frame) {
        // A callback queued for the old video cannot reveal its replacement.
        if (!p.shown || p.frameVideo !== v) return;
        p.frameHandle = null;
        if (!p.same()) return p.end();
        if (v !== p.player() || watchedSource !== v.currentSrc) return;
        lastFrameAt = Date.now();
        if (v.paused && p.highReady(frame)) { near = 1; }
        sample(p.highReady(frame));
        watch(v);
      });
    }
    function check() {
      if (!p.same()) return p.end();
      var v = p.player(), now = Date.now();
      if (v !== video || (v && v.currentSrc) !== source) {
        p.cancelFrame(); video = v; source = v && v.currentSrc; near = 0; lastFrameAt = now; frameCount = -1;
        if (p.fades) p.resetFade();
      }
      guarded(function () { p.paintSharp(p.image); p.place(); });
      if (!p.highReady()) sample(false);
      else if (typeof v.requestVideoFrameCallback !== 'function' || now - lastFrameAt >= 200) {
        // Some WebViews cull callbacks behind an opaque canvas. A progressing decoder
        // is sufficient as a fallback; unchanged or reset counters are not a frame.
        var count = -1;
        guarded(function () { if (v.getVideoPlaybackQuality) count = v.getVideoPlaybackQuality().totalVideoFrames; });
        if (frameCount >= 0 && count > frameCount) sample(true);
        else if (count < frameCount) sample(false);
        // With neither fresh callbacks nor decoder counts, retain the still rather than reveal an unverified frame.
        frameCount = count;
      }
      guarded(function () { watch(v); });
    }
    this.timer = setInterval(check, 100);
    check();
  };
  Picture.prototype.show = function () {
    if (this.minHeight) return this.showSharp();
    var p = this, i = this.image, near = 0, looks = 0, drawn = 0;
    if (this.shown) return;
    if (i) {
      // YouTube's smaller pictures are 4:3 with bars above and below.
      var height = Math.min(i.naturalHeight, Math.round(i.naturalWidth * 9 / 16));
      this.paint(i, i.naturalWidth, height, (i.naturalHeight - height) >> 1);
    } else if (!this.draw(this.player())) return this.end();
    this.canvas.className = 'aay-still';
    this.place();
    calmly(true);
    this.shown = Date.now();
    // Once for each picture of the copy, not for each of the screen's.
    var frame = function () {
      var copy = p.copy, at = p.clock();
      if (!p.shown || !copy) return;
      guarded(function () { if (!copy.seeking && at > 0 && Math.abs(copy.currentTime - at) < LATE_S && p.draw(copy)) p.moves++; });
      if (copy.requestVideoFrameCallback) copy.requestVideoFrameCallback(frame); else setTimeout(frame, 40);
    };
    this.moves = 0;
    this.copyAt = this.shown;
    frame();
    this.timer = setInterval(function () {
      if (!p.same()) return p.end(); // another video: not under this one's picture
      if (p.image && !p.leaving && Date.now() - p.shown > IMAGE_MS) { p.image = null; p.prepare(); p.copyAt = Date.now() + 1000; frame(); }
      looks++;
      // Where the player is on the page has to be worked out by the browser: not ten times a second.
      guarded(function () { if (looks % 4 === 0) p.place(); if (!p.leaving) p.follow(); });
      if (p.leaving) return p.fade();
      // A device that can't show a second video in time has better things to do: the last picture stays.
      if (p.copy && Date.now() - p.copyAt > SLOW_MS) {
        if (p.moves - drawn < LEAST_FPS * SLOW_MS / 1000) { log('too slow for a moving picture, the last one stays'); p.reel.end(p.copy); p.copy = null; }
        p.copyAt = Date.now(); drawn = p.moves;
      }
      // The sound may still take seconds to change over. The picture need not wait for that.
      var v = p.player();
      near = p.reloaded() && v && v.readyState >= 3 && !v.seeking && Math.abs(v.currentTime - p.clock()) < THERE_S ? near + 1 : 0;
      if (near > 1) p.leave();
    }, 100);
  };
  /** The player has the word again. Its picture may still be a moment away. */
  Picture.prototype.leave = function () {
    if (this.leaving || this.minHeight && !this.highReady()) return;
    this.leaving = Date.now();
    if (this.minHeight) { this.revealVideo = this.player(); this.revealSource = this.revealVideo && this.revealVideo.currentSrc; }
    if (!this.shown || !this.same()) return this.end();
    this.fade();
  };
  Picture.prototype.resetFade = function () {
    clearTimeout(this.fadeTimer);
    this.fades = false; this.leaving = 0;
    this.canvas.style.setProperty('transition', 'none', 'important');
    this.canvas.style.setProperty('opacity', '1', 'important');
  };
  Picture.prototype.fade = function () {
    var p = this, v = this.player();
    if (this.fades || this.minHeight && !this.highReady() || v && (v.readyState < 2 || v.seeking) && Date.now() - this.leaving < STILL_MS) return;
    this.fades = true;
    log('the new picture shows ' + ((Date.now() - (this.since || this.shown)) / 1000).toFixed(1) + ' s after it was called for');
    var fadeMs = this.minHeight ? SHARP_FADE_MS : SOFT_MS;
    this.canvas.style.setProperty('transition', 'opacity ' + fadeMs + 'ms linear', 'important');
    this.canvas.style.setProperty('opacity', '0', 'important');
    this.fadeTimer = setTimeout(function () {
      if (p.minHeight && (!p.highReady() || !p.same() || p.player() !== p.revealVideo ||
          p.player().currentSrc !== p.revealSource)) {
        if (!p.same()) p.end(); else p.resetFade();
      } else p.end(!!p.minHeight);
    }, fadeMs + 16);
  };
  Picture.prototype.end = function (revealed) {
    var ready = revealed && this.shown && this.same() ? this.onReady : null;
    this.onReady = null;
    if (this.shown) log('the picture in front stayed for ' + ((Date.now() - this.shown) / 1000).toFixed(1) + ' s' + (this.moves ? ' and moved' : ''));
    this.shown = 0;
    this.cancelFrame();
    clearInterval(this.timer);
    clearTimeout(this.fadeTimer);
    if (sharpLook === this) sharpLook = null;
    var k = this.canvas, copy = this.copy;
    this.copy = this.image = this.units = null;
    if (k.parentNode) k.parentNode.removeChild(k);
    calmly(false);
    k.width = k.height = 0;
    if (copy) this.reel.end(copy);
    if (ready) guarded(ready);
  };

  var READY_MS = 9000, NEED_S = 18, LONGEST_MS = 25000;
  var c = null; // the change that is going on
  var sharpLook = null;
  function endSharpLook() { if (sharpLook) sharpLook.end(); }
  function showSharpLook(player, seen, same) {
    if (!seen || !seen.minHeight || !player() || !same()) return;
    if (sharpLook && sharpLook.key === seen.key && sharpLook.minHeight === seen.minHeight) {
      if (seen.image) sharpLook.image = seen.image;
      sharpLook.same = same; sharpLook.qualityReady = seen.ready; sharpLook.onReady = seen.onReady;
      guarded(function () { sharpLook.place(); });
      return;
    }
    endSharpLook();
    var picture = new Picture(player, null, seen.image, function () { return player().currentTime; }, same, function () { return true; }, seen.minHeight);
    picture.key = seen.key;
    picture.qualityReady = seen.ready;
    picture.since = seen.since;
    picture.onReady = seen.onReady;
    // High dimensions/quality labels can still describe the OLD stream.
    // A new visible return always waits for fresh decoded picture evidence.
    sharpLook = picture;
    guarded(function () { picture.show(); });
  }

  function ahead(v, buffered) {
    for (var i = 0; i < buffered.length; i++)
      if (buffered.start(i) <= v.currentTime + 0.1 && buffered.end(i) > v.currentTime) return buffered.end(i) - v.currentTime;
    return 0;
  }
  /** The copy needs the sound alone, of which there is often more than of a large picture. */
  function soundAhead(v, tape) {
    var most = ahead(v, v.buffered);
    guarded(function () { most = Math.max(most, ahead(v, tape.buffer.buffered)); }); // throws once the stream is gone
    return most;
  }
  function traced(m) { return m && m.trace.length ? ' (' + m.trace.join('/') + ')' : ''; }
  function log(text) { console.log('[aay] sound cover: ' + text); }
  function tapeOf(v) { return v && (bySrc.get(v.currentSrc) || bySrc.get(v.src)); }

  /** The sound's kbit/s as it was loaded: it tells a good sound from a small one. 0: unknown. */
  function soundRate(v) { var tape = tapeOf(v); return tape ? tape.rate() : 0; }

  /** No loading sign while the player loads behind the picture, and while it finds its place after that. */
  function calmly(on) {
    var list = document.documentElement.classList;
    if (on) list.add('aay-changing'); else if ((!c || !c.picture) && !sharpLook) list.remove('aay-changing');
  }

  /* ---------- ready ahead of time ----------
   * To load the copy and line it up takes one to three seconds, and only then the player may load its new stream. In
   * the car's music mode the picture can be called for at any moment. So a copy already runs there, unheard. */
  var care = null, spare = null, SPARE_S = 10, SPARE_NEAR_S = 0.045, SPARE_MS = 20000; // a Meeting may end with 40 ms on a slow device
  function endSpare(taken) {
    var s = spare;
    spare = null;
    if (s && !taken) s.reel.end(s.audio);
  }
  function stopStandby() {
    if (care) clearTimeout(care.timer);
    care = null;
    endSpare();
  }
  function tend() {
    var again = 1000;
    try { again = tended() || again; } catch (e) { endSpare(); }
    if (care) care.timer = setTimeout(tend, again); else endSpare();
  }
  function tended() {
    if (!care.wanted()) { care = null; return; }
    if (c) return;
    var v = care.player(), now = performance.now();
    if (!v || v.paused || v.ended || v.seeking || v.readyState < 3) return endSpare();
    if (spare && (spare.v !== v || spare.src !== v.currentSrc || spare.failed)) endSpare();
    var tape = tapeOf(v), s = spare, normal = rate.get.call(v);
    if (!s) {
      if (now < care.after || !tape || window.__aayCover.ready(v, SPARE_S)) return;
      s = spare = { v: v, src: v.currentSrc, audio: document.createElement('audio'), since: now };
      s.audio.preservesPitch = true;
      volume.set.call(s.audio, QUIET);
      s.reel = new Reel(s.audio, tape.playable(), function () {
        if (spare !== s) return;
        s.audio.currentTime = v.currentTime + 0.15;
        rate.set.call(s.audio, rate.get.call(v));
        var p = play.call(s.audio);
        if (p && p.catch) p.catch(function () { s.failed = true; });
      }, function () { s.failed = true; });
      return 100;
    }
    s.reel.add(tape ? tape.playable() : []);
    if (s.met && !s.audio.paused && Math.abs(s.audio.currentTime - v.currentTime) <= SPARE_NEAR_S * normal && s.speed === normal) return;
    if (s.met) { s.met = false; s.since = now; s.meeting = null; }
    if (now - s.since > SPARE_MS) { log('no copy waits, it could not be lined up' + traced(s.meeting)); care.after = now + 20000; return endSpare(); }
    if (s.speed !== normal) { s.speed = normal; rate.set.call(s.audio, normal); }
    if (!s.meeting) s.meeting = new Meeting(s.audio, v, function (x) { rate.set.call(s.audio, x); });
    if (s.meeting.step(now, normal)) {
      if (!s.told) log('a copy waits, ' + Math.round(s.meeting.off * 1000) + ' ms apart, after ' + ((now - s.since) / 1000).toFixed(1) + ' s');
      s.told = s.met = true;
      s.meeting = null;
      return;
    }
    return 50;
  }
  // It never plays on when the player does not.
  ['pause', 'seeking', 'emptied', 'ended'].forEach(function (type) {
    window.addEventListener(type, function (e) { if (spare && e.target === spare.v) endSpare(); }, true);
  });

  function drop(why, how) {
    var was = c;
    if (!was) return;
    c = null;
    clearInterval(was.timer);
    // Quiet the outgoing copy before restoring the player's real gain.
    if (was.phase !== 'loading' && !was.audio.paused) volume.set.call(was.audio, QUIET);
    if (was.shield) was.shield.end();
    if (was.picture) { was.picture.leave(); if (!was.picture.shown) calmly(false); }
    var heard = was.audio.currentTime;
    var end = function () {
      var v = was.player();
      if (was.phase === 'done' && v) log('a moment later ' + was.held + '/' + Math.round((v.currentTime - was.audio.currentTime) * 1000) + ' ms apart');
      was.reel.end(was.audio);
    };
    // It was heard until now: what is left of it in Android's buffer must not come on top of the player.
    if (was.phase !== 'loading' && !was.audio.paused) { volume.set.call(was.audio, QUIET); setTimeout(end, EMPTY_MS); } else end();
    log(why);
    guarded(function () { was.done(how && was.phase !== 'loading' ? how : was.phase, heard); });
  }

  /** The player's element can be replaced by a new one meanwhile, which must not be heard either. */
  function hold(v, quiet) {
    if (!v || c.shield && c.shield.v === v) return;
    if (c.shield) {
      // A replaced element must not resume audibly when its public properties are restored.
      var old = c.shield.v;
      guarded(function () { pause.call(old); });
      c.shield.end();
    }
    c.shield = new Shield(v, quiet);
    c.meeting = null;
  }

  /* Android applies a volume only with the next piece of sound, every 93 ms on an emulator, and at another moment for
   * each of the two. In a short change-over both were heard in full until then, twice as loud, or neither was. So it
   * takes several pieces, and one of them more or less is not noticed. The two are some milliseconds apart: at the
   * same volume their sum is between 1 and 1.4 times one of them. SHARE keeps the middle near the song's own
   * loudness for both. Both volumes are set in one go, however late a step comes. */
  function fade(from, to, level, then) {
    var began = performance.now(), mine = c, serial = ++c.fadeSerial;
    var returning = c.phase === 'back', video = c.player(), source = video && video.currentSrc;
    var sharp = c.sharpReturn, duration = sharp ? RETURN_FADE_MS : FADE_MS, share = sharp ? RETURN_SHARE : SHARE;
    var step = function () {
      if (c !== mine || c.fadeSerial !== serial) return;
      if (returning && (!video || c.player() !== video || video.currentSrc !== source || video.paused || video.seeking || video.readyState < 3)) {
        return retryHandoff();
      }
      var part = Math.min(1, (performance.now() - began) / duration);
      to(level * Math.max(QUIET, Math.pow(part, share)));
      from(level * Math.max(QUIET, Math.pow(1 - part, share)));
      if (part < 1) setTimeout(step, 16); else then();
    };
    step();
  }

  // An HD source can reload again during the fade. Keep the already aligned copy
  // audible, invalidate queued gain callbacks and meet the new stream again.
  function retryHandoff() {
    if (!c || c.phase !== 'back') return;
    ++c.fadeSerial;
    if (c.audio.paused || ahead(c.audio, c.audio.buffered) < 0.3) return drop('return interrupted, copy unavailable');
    if (c.shield) { volume.set.call(c.shield.v, QUIET); c.shield.steady(); }
    volume.set.call(c.audio, c.shield ? c.shield.volume : c.level);
    c.phase = 'covering'; c.meeting = null; c.sent = 0; c.since = performance.now();
    log('return interrupted, keeping sound covered');
  }

  function tick() {
    var now = performance.now(), v = c.player(), a = c.audio;
    // While the player has nothing to play yet, the copy is heard for as long as it lasts.
    if (c.phase === 'covering' && (!v || v.readyState < 3)) c.since = now;
    if (now - c.since > LONGEST_MS) return drop('took too long');
    if (!c.same()) return drop('another video');
    if (c.phase === 'loading') {
      if (now - c.began > READY_MS) return drop('the copy was not ready, nothing changed' + traced(c.meeting));
      if (v !== c.first || v.paused || v.seeking || v.ended) return drop('the player moved, nothing changed');
      var off = a.currentTime - v.currentTime;
      if (!c.lined || a.paused || Math.abs(off) > SPARE_NEAR_S * c.speed) {
        c.lined = false;
        if (!c.meeting) c.meeting = new Meeting(a, v, function (x) { rate.set.call(a, x); });
        if (!c.meeting.step(now, rate.get.call(v))) return;
        off = c.meeting.off;
      }
      c.phase = 'fading';
      c.off = off;
      c.trace = traced(c.meeting);
      if (c.picture) guarded(function () { c.picture.prepare(); });
      hold(v);
      c.level = c.shield.volume;
      return fade(function (x) { volume.set.call(v, x); }, function (x) { volume.set.call(a, x); }, c.level, function () {
        c.phase = 'covering';
        c.meeting = null;
        c.changedAt = performance.now();
        c.src = v.currentSrc;
        log('heard, ' + Math.round(c.off * 1000) + ' ms apart, ' + Math.round(ahead(a, a.buffered)) + ' s of sound' + c.trace);
        var mine = c;
        setTimeout(function () {
          if (c !== mine) return;
          c.changedAt = performance.now();
          c.src = v.currentSrc;
          c.held = Math.round((a.currentTime - v.currentTime) * 1000);
          if (c.picture) guarded(function () { c.picture.show(); });
          c.change();
        }, EMPTY_MS);
      });
    }
    if (c.phase !== 'covering') return;
    if (a.paused) return drop('stopped with the player'); // another app took the sound, from both
    var left = ahead(a, a.buffered);
    if (v) hold(v, true);
    if (c.shield.rate !== c.speed && c.shield.rate > 0) { c.speed = c.shield.rate; rate.set.call(a, c.speed); c.meeting = null; }
    if (left < 0.3) {
      if (v && Math.abs(v.currentTime - a.currentTime) > 0.5) v.currentTime = a.currentTime;
      return drop('no more sound, the player goes on alone');
    }
    if (c.wait && !c.reloaded && !c.wait()) c.reloaded = true;
    if (!v || !c.reloaded) {
      // The player kept its stream after all: there is nothing to wait for.
      if (!c.wait && now - c.changedAt > 3500 && v && !v.paused && v.readyState >= 3 && v.currentSrc === c.src) c.reloaded = true;
      return;
    }
    if (v.paused || v.readyState < 1) return;
    // It would load where it left off, seconds behind the sound by then, and once more after a jump. So it is sent to
    // where the sound will be before it has loaded anything.
    if (!c.sent) {
      c.sent = now;
      if (!c.wait && v.readyState < 3) { v.currentTime = a.currentTime + first * c.speed; return; }
    }
    if (c.sent > 0 && v.readyState >= 3 && !v.seeking) { first = Math.max(0.2, Math.min(3, (now - c.sent) / 1000 + 0.1)); c.sent = -1; }
    // A little time to play its first pictures, so that its clock is worth being read.
    if (!c.meeting) c.meeting = new Meeting(v, a, function (x) { if (c.shield.v === v) c.shield.speed(x); });
    if (!c.meeting.step(now, c.speed)) return;
    c.phase = 'back';
    if (c.picture) c.picture.leave();
    c.off = c.meeting.off;
    c.shield.steady();
    fade(function (x) { volume.set.call(a, x); }, function (x) { if (c.shield) volume.set.call(c.shield.v, x); }, c.shield.volume, function () {
      c.phase = 'done';
      drop('the player is heard again after ' + ((performance.now() - c.changedAt) / 1000).toFixed(1) + ' s, ' +
        Math.round(c.off * 1000) + ' ms apart, ' + (c.meeting ? c.meeting.jumps : 0) + ' jumps' + traced(c.meeting));
    });
  }

  // These come before every listener of aay.js and YouTube.
  ['volumechange', 'ratechange'].forEach(function (type) {
    window.addEventListener(type, function (e) {
      if (c && c.shield && c.shield.v === e.target || calm && calm.v === e.target && performance.now() < calm.until) e.stopImmediatePropagation();
    }, true);
  });
  window.addEventListener('loadstart', function (e) {
    if (!c || c.phase === 'loading' || !e.target || e.target !== c.player() || e.target.tagName !== 'VIDEO') return;
    if (c.phase === 'back') retryHandoff();
    if (!c) return;
    c.reloaded = true;
    hold(e.target, true); volume.set.call(e.target, QUIET); c.meeting = null;
  }, true);

  window.__aayCover = {
    /** Can the sound of this video be covered now? '' or why not. [need]: that many seconds loaded are enough. */
    ready: function (v, need) {
      if (c) return 'busy';
      if (!v || v.paused || v.ended || v.seeking || v.readyState < 3) return 'not playing';
      var tape = tapeOf(v);
      if (!tape) return 'no copy';
      if (!tape.playable().length) return 'copy empty';
      if (soundAhead(v, tape) < (need || NEED_S)) return 'little loaded';
      return '';
    },
    /** Plays the copy, then calls [change], which makes the player load another stream. [done] hears how it ended:
     *  'done', 'stopped' by stop(), 'covering' if the change was made but not hidden to its end, or 'loading' if nothing changed,
     *  and how far the copy was heard.
     *  [same] says whether it is still the same video. Where the stream stays and something else interrupts the
     *  player, [wait] is true until that is over. [seen]: somebody looks, so the picture is carried over too:
     *  { since: when they began to, image: a sharp picture to show meanwhile, or null }. */
    showSharpLook: showSharpLook,
    endSharpLook: endSharpLook,
    useAudioOnlyCache: useAudioOnlyCache,
    stopStandby: stopStandby,
    start: function (player, change, done, same, wait, need, seen) {
      if (seen && seen.minHeight) guarded(function () { showSharpLook(player, seen, seen.same || same || function () { return true; }); });
      var v = player(), why = this.ready(v, need);
      if (why) return why;
      var tape = tapeOf(v), had = spare && !spare.failed && spare.v === v && spare.src === v.currentSrc &&
      !spare.audio.paused && !spare.audio.seeking && spare.audio.readyState >= 3 &&
      ahead(spare.audio, spare.audio.buffered) >= (need || NEED_S) / 2 ? spare : null;
      endSpare(had);
      var audio = had ? had.audio : document.createElement('audio');
      c = { player: player, first: v, change: change, done: done || function () {}, same: same || function () { return true; }, wait: wait, audio: audio, phase: 'loading',
        began: performance.now(), since: performance.now(), speed: rate.get.call(v), lined: !!(had && had.met),
        fadeSerial: 0, sharpReturn: !!(seen && seen.minHeight) };
      var mine = c;
      if (seen && !seen.minHeight) guarded(function () {
        mine.picture = new Picture(player, films.get(v.currentSrc), seen.image, function () { return audio.currentTime; }, mine.same, function () { return mine.reloaded; });
        mine.picture.since = seen.since;
        if (seen.image) mine.picture.show();
      });
      if (had) { mine.reel = had.reel; mine.reel.add(tape.playable()); } else {
        audio.preservesPitch = true;
        volume.set.call(audio, QUIET);
        mine.reel = new Reel(audio, tape.playable(), function (buffer) {
          if (c !== mine) return;
          if (ahead(v, buffer.buffered) < (need || NEED_S) / 2) return drop('the copy is too short, nothing changed');
          audio.currentTime = v.currentTime + 0.15;
          rate.set.call(audio, mine.speed);
          var p = play.call(audio);
          if (p && p.catch) p.catch(function (e) { if (c === mine && mine.phase === 'loading') drop('the copy may not play (' + e.name + '), nothing changed'); });
        }, function (why) { if (c === mine) drop('the copy failed: ' + why); });
      }
      mine.timer = setInterval(function () { try { tick(); } catch (e) { drop('failed: ' + e); } }, 25);
      return '';
    },
    /** Keep a copy running, unheard and lined up, for as long as [wanted]: the next change need not wait for one. */
    standby: function (player, wanted) {
      if (!care) { care = { after: 0 }; care.timer = setTimeout(tend, 0); }
      care.player = player;
      care.wanted = wanted;
    },
    /** For the log and the tests: is one lined up? */
    get lined() { return !!(spare && spare.met); },
    /** The user, the app or another app acts: the player alone counts, at once, and from where the sound was
     *  unless it has a new place already ([stay]). */
    stop: function (why, stay) {
      if (!c) return;
      var v = c.player(), at = c.audio.currentTime;
      if (!stay && c.phase === 'covering' && v && c.same() && !v.seeking && Math.abs(v.currentTime - at) > 0.5) v.currentTime = at;
      drop(why, 'stopped');
    },
    /** Where the sound is that is heard, in seconds, while the player loads; null otherwise. */
    heardAt: function () { return c && c.phase === 'covering' && !c.audio.paused ? c.audio.currentTime : null; },
    // Physical output cannot be measured here; expose actual element gain, not the
    // shield's virtual public volume, for bounded background diagnostics.
    audioState: function (v) {
      return { phase: c ? c.phase : 'none', playerVolume: v ? Math.round(volume.get.call(v) * 10000) / 10000 : 0,
        copyVolume: c ? Math.round(volume.get.call(c.audio) * 10000) / 10000 : 0 };
    },
    soundRate: soundRate,
    /** For the log: bytes and pieces of this video's sound, its kbit/s, and the bytes of all copies. Nothing about the video. */
    stats: function (v) {
      var tape = tapeOf(v);
      return { held: tape ? tape.bytes : 0, units: tape ? tape.units.length : 0, rate: soundRate(v), all: held() };
    },
    get busy() { return !!c; },
    // Safe to abandon without fading or changing the player's current stream.
    get loading() { return !!c && c.phase === 'loading'; },
    /** For tests. */
    Splitter: Splitter, Tape: Tape, Meeting: Meeting
  };
})();

