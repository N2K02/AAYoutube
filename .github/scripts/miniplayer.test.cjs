'use strict';

const test = require('node:test');
const assert = require('node:assert/strict');
const fs = require('node:fs');
const vm = require('node:vm');

const source = fs.readFileSync('app/src/main/assets/aay.js', 'utf8');

function playerPage(options = {}) {
  const callbacks = new Map();
  const windowCallbacks = new Map();
  const timers = [];
  const classNames = new Set();
  const stateReports = [];
  const accountReports = [];
  const lyricReports = [];
  let newStreams = 0;
  const places = [];
  const intervals = [];
  const requests = [];
  const qualityCalls = [];
  const qualityStorage = new Map();
  const perfReports = [];
  const observers = [];
  const frames = [];
  let centerQueries = 0;
  const localStorage = {
    getItem(key) { return qualityStorage.get(key) || null; },
    setItem(key, value) { qualityStorage.set(key, String(value)); },
    removeItem(key) { qualityStorage.delete(key); },
  };
  const selectedQualities = [], selectedSpeeds = [];
  let nextVideoCalls = 0, previousVideoCalls = 0;
  const mockPlayer = {
    setPlaybackQualityRange(from, to) { qualityCalls.push([from, to]); },
    nextVideo() { nextVideoCalls++; },
    previousVideo() { previousVideoCalls++; },
  };
  if (options.currentQuality) {
    let current = options.currentQuality;
    mockPlayer.getPlaybackQuality = () => current;
    mockPlayer.setCurrentQuality = (q) => { current = q; };
  }
  let miniRequests = 0, resizeEvents = 0;
  const styleElements = [];
  const seekBar = {
    contains(target) { return target === this; },
    getBoundingClientRect() { return { left: 10, top: 30, right: 210, bottom: 48, width: 200 }; },
  };
  const navigator = { mediaSession: null };
  if (options.audioDecodingInfo) navigator.mediaCapabilities = {decodingInfo: options.audioDecodingInfo};

  class Media {
    constructor() {
      this.tagName = 'VIDEO';
      this.paused = false;
      this.ended = false;
      this.readyState = 4;
      this.duration = 300;
      this.currentTime = 20;
      this.playbackRate = 1;
      this.videoWidth = 1920;
      this.videoHeight = 1080;
      this.parentElement = null;
      this.events = new Map();
    }
    pause() { this.paused = true; }
    play() { this.paused = false; return Promise.resolve(); }
    getBoundingClientRect() { return { left: 0, top: 0, width: 320, height: 180 }; }
    addEventListener(type, fn) {
      if (!this.events.has(type)) this.events.set(type, []);
      this.events.get(type).push(fn);
    }
    trigger(type) { for (const fn of this.events.get(type) || []) fn({ target: this }); }
  }
  class Doc {
    hasFocus() { return true; }
    addEventListener(type, fn) {
      if (!callbacks.has(type)) callbacks.set(type, []);
      callbacks.get(type).push(fn);
    }
    querySelector(selector) {
      if (selector.includes('ProgressBarDragContainer')) return seekBar;
      if (selector === 'video.html5-main-video' || selector === 'video')
        return options.noVideo ? null : activeVideo;
      return dom ? dom.querySelectorAll(selector)[0] || null : null;
    }
    querySelectorAll(selector) { if (selector.includes(".player-control-play-pause-icon")) centerQueries++; return dom ? dom.querySelectorAll(selector) : []; }
    getElementById(id) {
      if (dom && dom.byId(id)) return dom.byId(id);
      if ((options.quality || options.skipPlayer) && id === 'movie_player') {
        return mockPlayer;
      }
      return null;
    }
    createElement(tag) {
      const element = { tagName: tag.toUpperCase(), style: {}, parentNode: null };
      if (tag === 'style') styleElements.push(element);
      return element;
    }
  }
  const pageState = { hidden: false };
  Object.defineProperty(Doc.prototype, 'hidden', { configurable: true, get() { return pageState.hidden; } });

  const video = new Media();
  let activeVideo = video;
  const dom = options.dom ? options.dom(video) : null;
  const document = new Doc();
  document.title = 'Test video - YouTube';
  document.readyState = 'loading';
  document.fullscreenElement = null;
  document.documentElement = {
    classList: {
      toggle(name, on) { if (on) classNames.add(name); else classNames.delete(name); },
      add(name) { classNames.add(name); },
      remove(name) { classNames.delete(name); },
      contains(name) { return classNames.has(name); },
    },
  };
  document.head = {
    appendChild(element) { element.parentNode = this; },
  };
  const window = {
    __AAY_CFG: Object.assign({ backgroundPlay: true, blockAds: false, sponsorBlock: false, returnDislike: false }, options.cfg || {}),
    __AAY_BROWSE: !!options.browse,
    __AAY_CAR: !!options.car,
    __AAY_AUDIO_ONLY: !!options.carSound,
    __AAY_SONG_MODE: !!options.songMode,
    __aayCover: options.cover || undefined,
    ytcfg: options.signedIn === undefined ? null : {
      get(name) { return name === 'LOGGED_IN' ? options.signedIn : undefined; },
    },
    AAYNative: {
      account(status) { accountReports.push(status); },
      lyricsTime(...args) { lyricReports.push(args); },
      mini() { miniRequests++; },
      newStream() { newStreams++; },
      place(...at) { places.push(at.slice(0, 6)); },
      quality(choice) { selectedQualities.push(choice); },
      speed(choice) { selectedSpeeds.push(choice); },
      perf(payload) { perfReports.push(JSON.parse(payload)); },
      state(json) { stateReports.push(JSON.parse(json)); },
      otherMediaHold() { return !!(options.otherMedia && options.otherMedia.active); },
    },
    addEventListener(type, fn) {
      if (!windowCallbacks.has(type)) windowCallbacks.set(type, []);
      windowCallbacks.get(type).push(fn);
    },
    dispatchEvent(event) { if (event && event.type === 'resize') resizeEvents++; },
  };
  if (options.searchFrames) window.requestAnimationFrame = fn => { frames.push(fn); return frames.length; };
  if (options.canPlayAudio) { Media.prototype.canPlayType = options.canPlayAudio; window.HTMLMediaElement = Media; }
  window.top = window;
  window.self = window;
  const location = {
    hostname: 'm.youtube.com', pathname: '/watch',
    search: '?v=86p7SP34qSc' + (options.paused ? '&aay=paused' : (options.autoplay ? '&aay=1' : '')),
    href: 'https://m.youtube.com/watch?v=86p7SP34qSc' + (options.paused ? '&aay=paused' : (options.autoplay ? '&aay=1' : '')),
  };
  const clock = { t: 1_000_000 };
  class FakeMediaSource { static isTypeSupported(t) { return options.mediaSupport ? options.mediaSupport(t) : true; } }
  if (!options.noMediaSource) window.MediaSource = FakeMediaSource;
  const FakeDate = class extends Date { static now() { return clock.t; } };
  const context = {
    Date: FakeDate,
    window, document, location,
    navigator, localStorage,
    history: { pushState() {}, replaceState() {} },
    Document: Doc, HTMLMediaElement: Media, MediaSession: class {}, Image: options.Image,
    MutationObserver: class {
      constructor(fn) { this.active = false; this.fn = fn; observers.push(this); }
      observe(target) { this.active = true; this.target = target; }
      disconnect() { this.active = false; }
    },
    URL, console, Promise, Error, DOMException, TextEncoder,
    crypto: { subtle: { digest() { return Promise.resolve(new Uint8Array(32).buffer); } } },
    fetch(url) {
      requests.push(url);
      return Promise.resolve({ ok: true, json: () => Promise.resolve(/skipSegments/.test(url) && options.segments || []) });
    },
    innerWidth: options.size ? options.size[0] : 320, innerHeight: options.size ? options.size[1] : 180,
    getComputedStyle(el) { return Object.assign({ visibility: 'visible', direction: 'ltr' }, options.computedStyle ? options.computedStyle(el) : {}); },
    Event: class { constructor(type) { this.type = type; } },
    setTimeout(fn) { timers.push(fn); return timers.length; },
    setInterval(fn) { intervals.push(fn); return intervals.length; },
    clearInterval(id) { intervals[id - 1] = null; },
    clearTimeout(id) { timers[id - 1] = null; },
  };
  vm.runInNewContext(source, context, { filename: 'aay.js', timeout: 1000 });

  return {
    domNodes: dom ? dom.nodes : null,
    MediaSource: FakeMediaSource,
    observers,
    mutate(records) { for (const o of observers) if (o.active && o.target === document.documentElement) o.fn(records); },
    runFrame() { for (const fn of frames.splice(0)) fn(); },
    window, navigator, video, seekBar, document, location, classNames, styleElements, stateReports, accountReports, lyricReports, requests, qualityCalls, selectedQualities, selectedSpeeds, qualityStorage, perfReports,
    runIntervals() { for (const fn of intervals) if (fn) fn(); },
    get centerQueries() { return centerQueries; },
    get activeIntervals() { return intervals.filter(Boolean).length; },
    advance(ms) { clock.t += ms; },
    setRealHidden(on) { pageState.hidden = !!on; },
    emitWindow(type, event) {
      let stopped = false;
      if (event) event.stopImmediatePropagation = () => { stopped = true; };
      for (const fn of windowCallbacks.get(type) || []) { fn(event); if (stopped) return false; }
      return true;
    },
    get miniRequests() { return miniRequests; },
    get newStreams() { return newStreams; },
    places,
    resizeTo(width, height) { context.innerWidth = width; context.innerHeight = height; },
    get resizeEvents() { return resizeEvents; },
    replaceVideo() { activeVideo = new Media(); return activeVideo; },
    player: mockPlayer,
    get nextVideoCalls() { return nextVideoCalls; },
    get previousVideoCalls() { return previousVideoCalls; },
    emit(type, event) {
      for (const fn of callbacks.get(type) || []) fn({ type, ...event });
    },
    flush() {
      let budget = 100;
      while (timers.length && budget-- > 0) { const fn = timers.shift(); if (fn) fn(); }
      assert.ok(budget > 0, 'page script scheduled an endless timer chain');
    },
  };
}

// Minimal element tree for the car layout guard (simple #id / .class / tag selectors).
function fakeDom(build) {
  return (video) => {
    const all = [];
    const el = (tag, attrs = {}, children = []) => {
      const classes = new Set(attrs.cls || []);
      const node = {
        tagName: tag.toUpperCase(), id: attrs.id || '', parentElement: null,
        style: { setProperty() {}, removeProperty() {} },
        classList: {
          contains: (n) => classes.has(n),
          toggle: (n, on) => { if (on) classes.add(n); else classes.delete(n); },
          add: (n) => classes.add(n),
          remove: (n) => classes.delete(n),
        },
        contains(other) {
          for (let x = other; x; x = x.parentElement) if (x === node) return true;
          return false;
        },
      };
      for (const c of children) c.parentElement = node;
      all.push(node);
      return node;
    };
    const nodes = build(el, video);
    const matches = (n, sel) => sel.startsWith('#') ? n.id === sel.slice(1)
      : sel.startsWith('.') ? n.classList.contains(sel.slice(1))
      : n.tagName === sel.toUpperCase();
    return {
      nodes,
      byId: (id) => all.find((n) => n.id === id) || null,
      querySelectorAll: (selector) => {
        const parts = selector.split(',').map((x) => x.trim());
        return all.filter((n) => parts.some((sel) => matches(n, sel)));
      },
    };
  };
}

// m.youtube.com watch page: fixed player first, its flow spacer later in the DOM.
function watchPageDom() {
  return fakeDom((el, video) => {
    const videoBox = el('div', { cls: ['html5-video-container'] });
    video.parentElement = videoBox;
    const moviePlayer = el('div', { id: 'movie_player', cls: ['html5-video-player'] }, [videoBox]);
    const player = el('div', { id: 'player' }, [moviePlayer]);
    const controls = el('div', { id: 'player-control-container' });
    const container = el('div', { id: 'player-container-id', cls: ['player-container'] }, [player, controls]);
    const placeholder = el('div', { cls: ['player-size', 'player-placeholder'] });
    const metadata = el('ytm-watch-metadata');
    const watch = el('ytm-watch', {}, [placeholder, metadata]);
    el('ytm-app', {}, [container, watch]);
    return { videoBox, moviePlayer, player, controls, container, placeholder, watch };
  });
}

test('document-start script initializes the player and its native bridge', () => {
  const p = playerPage();
  assert.equal(typeof p.window.__aay.mini, 'function');
  assert.equal(typeof p.window.__aay.cmd, 'function');
});

test('a quick downward gesture on the video requests a mini player', () => {
  const p = playerPage();
  p.emit('touchstart', {
    touches: [{ clientX: 100, clientY: 100 }],
    target: { closest: () => ({}) },
  });
  p.emit('touchend', { changedTouches: [{ clientX: 110, clientY: 220 }] });
  assert.equal(p.miniRequests, 1);
});

test('horizontal swipe and gestures outside the video do not minimize', () => {
  const p = playerPage();
  const start = (target) => p.emit('touchstart', {
    touches: [{ clientX: 100, clientY: 100 }], target,
  });
  start({ closest: () => ({}) });
  p.emit('touchend', { changedTouches: [{ clientX: 240, clientY: 200 }] });
  start({ closest: () => null });
  p.emit('touchend', { changedTouches: [{ clientX: 100, clientY: 220 }] });
  assert.equal(p.miniRequests, 0);
});

test('mini layout exposes the video surface and preserves play until explicitly paused', () => {
  const p = playerPage();
  p.window.__aay.mini(true);
  assert.ok(p.classNames.has('aay-video-only'));
  assert.ok(p.classNames.has('aay-mini'));
  assert.equal(p.classNames.has('aay-pip'), false);
  assert.ok(p.styleElements.some(e => e.textContent &&
    e.textContent.includes('html.aay-video-only video.html5-main-video')));
  p.video.pause();
  assert.equal(p.video.paused, false, 'YouTube resize pauses must be ignored in mini mode');
  p.window.__aay.cmd('pause');
  assert.equal(p.video.paused, true, 'explicit pause must still work');
  p.window.__aay.mini(false);
  assert.equal(p.classNames.has('aay-video-only'), false);
  assert.equal(p.classNames.has('aay-mini'), false);
});

test('car mini player recovers an unexpected pause but honours explicit pause', () => {
  const p = playerPage({ car: true });
  p.flush(); // Bind the initially-playing video before simulating the interruption.
  p.window.__aay.mini(true);
  // Simulate a Chromium pause that bypasses HTMLMediaElement.pause(), such
  // as an audio focus handoff when the browse WebView becomes visible.
  p.video.paused = true;
  p.video.trigger('pause');
  p.advance(3000); // focus-handoff settle window
  p.runIntervals();
  assert.equal(p.video.paused, false, 'mini player must resume an unsolicited pause');
  p.window.__aay.cmd('pause');
  p.runIntervals();
  assert.equal(p.video.paused, true, 'mini player must honour the user pause');
});

test('car video to audio handoff recovers before the normal watchdog interval', () => {
  const p = playerPage({ car: true });
  p.flush();
  p.window.__aay.modeTransit();
  p.window.__aay.car(false);
  p.window.__aay.setBg(true);
  p.video.paused = true;
  p.video.trigger('pause');
  p.advance(800);
  p.flush();
  assert.equal(p.video.paused, false, 'handoff must recover without waiting five seconds');
});

test('surface-detach pause during a mode handoff resumes within about 300 ms', () => {
  const p = playerPage({ car: true });
  p.flush();
  p.window.__aay.modeTransit();
  p.video.paused = true;
  p.video.trigger('pause');
  p.advance(300);
  p.flush();
  assert.equal(p.video.paused, false);
});

test('retained audio mode preserves quality, position and explicit pause', () => {
  const p = playerPage({ car: true, quality: true });
  p.flush();
  const n = p.qualityCalls.length;
  p.video.currentTime = 42;
  p.window.__aay.modeTransit();
  p.window.__aay.audioMode(true);
  p.window.__aay.car(false);
  p.window.__aay.setBg(true);
  p.advance(2000);
  p.runIntervals();
  assert.equal(p.qualityCalls.length, n, 'audio mode does not request a different stream');
  assert.equal(p.video.currentTime, 42, 'handoff does not seek');
  assert.equal(p.video.paused, false);
  p.window.__aay.cmd('pause');
  p.runIntervals();
  assert.equal(p.video.paused, true, 'explicit pause remains authoritative');
});

test('car handoff recovery never overrides explicit Pause', () => {
  const p = playerPage({ car: true });
  p.flush();
  p.window.__aay.modeTransit();
  p.video.paused = true;
  p.video.trigger('pause');
  p.window.__aay.cmd('pause');
  p.advance(800);
  p.flush();
  assert.equal(p.video.paused, true);
});

test('car handoff recovery respects other active audio', () => {
  const other = { active: false };
  const p = playerPage({ car: true, otherMedia: other });
  p.flush();
  p.window.__aay.modeTransit();
  p.video.paused = true;
  p.video.trigger('pause');
  other.active = true;
  p.advance(800);
  p.flush();
  assert.equal(p.video.paused, true);
});

test('pause caused by another app playing media is not resumed until it stops', () => {
  const other = { active: false };
  const p = playerPage({ otherMedia: other });
  p.flush();
  p.video.paused = true;          // Chromium paused on audio-focus loss
  p.video.trigger('pause');
  p.runIntervals();
  assert.equal(p.video.paused, true, 'no instant resume during the focus handoff');
  other.active = true;            // the other app's audio is now playing
  p.advance(3000);
  p.runIntervals();
  assert.equal(p.video.paused, true, 'must not steal audio focus from another app');
  p.advance(60000);
  p.runIntervals();
  assert.equal(p.video.paused, true, 'held while other media plays');
  other.active = false;           // native sees quiet audio and ends the hold
  p.window.__aay.mediaHold(false);
  p.runIntervals();
  assert.equal(p.video.paused, false, 'resumes where it was once other media stopped');
});

test('other app audio focus immediately pauses an actively playing video without user Pause', () => {
  const p = playerPage({ quality: true });
  p.flush();
  assert.equal(p.video.paused, false);
  p.window.__aay.mediaHold(true);
  assert.equal(p.video.paused, true, 'yield sound immediately, do not wait for Chromium');
  p.window.__aay.cmd('play');
  assert.equal(p.video.paused, true, 'native Play is deferred while another app owns sound');
  p.video.play(); // YouTube's delayed play() after focus was taken
  p.video.trigger('play');
  assert.equal(p.video.paused, true, 'late page Play cannot steal audio focus');
  p.runIntervals();
  assert.equal(p.video.paused, true, 'watchdogs respect the hold');
  p.window.__aay.mediaHold(false);
  p.advance(3500);
  p.runIntervals();
  assert.equal(p.video.paused, false, 'resume only when focus hold is released');
});

test('user Pause during external focus hold stays paused after the other app stops', () => {
  const p = playerPage();
  p.flush();
  p.window.__aay.mediaHold(true);
  p.window.__aay.cmd('pause');
  p.window.__aay.mediaHold(false);
  p.advance(60000);
  p.runIntervals();
  assert.equal(p.video.paused, true, 'user Pause overrides earlier auto-resume intent');
});

test('YouTube stale Play icon repair never restarts held audio', () => {
  const p = playerPage({ quality: true });
  p.flush();
  const player = p.document.getElementById('movie_player');
  let repairs = 0;
  player.getPlayerState = () => 2;
  player.playVideo = () => { repairs++; };
  p.window.__aay.mediaHold(true);
  p.video.paused = false; // stale Chromium playback state before a pause event
  p.runIntervals();
  assert.equal(repairs, 0, 'UI state reconciliation must respect focus loss');
});

test('expired media hold gives up instead of resuming much later', () => {
  const p = playerPage({ otherMedia: { active: true } });
  p.flush();
  p.video.paused = true;
  p.video.trigger('pause');
  p.advance(3000);
  p.runIntervals();
  p.window.__aay.mediaHold(false, true);
  p.runIntervals();
  assert.equal(p.video.paused, true);
});

test('a small window lowers only a picture it could not show, and the full player waits for a pause', () => {
  const p = playerPage({ quality: true, currentQuality: 'hd1440' });
  const a = p.window.__aay;
  a.config({ preferredQuality: 'hd1440' });
  p.flush();
  assert.deepEqual(p.qualityCalls.at(-1), ['hd1440', 'hd1440']);
  a.pip(true);
  assert.deepEqual(p.qualityCalls.at(-1), ['hd720', 'hd720'], 'above 1080p a small window stayed black');
  p.player.setCurrentQuality('hd720');
  const asked = p.qualityCalls.length;
  a.pip(false); a.mini(true); a.mini(false);
  assert.equal(p.qualityCalls.length, asked, 'the sound goes on');
  a.cmd('pause');
  p.emitWindow('pause', { target: p.video });
  p.flush();
  assert.deepEqual(p.qualityCalls.at(-1), ['hd1440', 'hd1440']);
});

test('fast switches never load a video again while it is heard, however long each lasts', () => {
  const p = playerPage({ quality: true, currentQuality: 'large', cfg: { preferredQuality: 'hd720' } });
  const a = p.window.__aay;
  p.flush();
  const asked = p.qualityCalls.length;
  const moves = [() => a.mini(true), () => a.pip(true), () => a.pip(false), () => a.mini(false),
    () => { a.setBg(true); a.audioMode(false, true); }, () => { a.setBg(false); a.audioMode(false, false); },
    () => a.perfLevel(2), () => a.perfLevel(0), () => a.thermal(3), () => a.thermal(0),
    () => a.config({ metered: true, preferredQuality: 'medium' }), () => a.config({ metered: false, preferredQuality: 'hd720' })];
  for (const stay of [300, 5000, 70000]) {
    for (const move of moves) {
      // A resize can stop the video for a moment. That is no reason either.
      p.video.paused = true;
      move();
      p.video.paused = false;
      p.advance(stay); p.runIntervals(); p.flush();
    }
  }
  // Heat of the severe kind is the one exception: once for getting there, never for cooling down.
  assert.deepEqual(p.qualityCalls.slice(asked).filter(([, q]) => q !== 'hd720'), []);
  assert.ok(p.qualityCalls.length - asked <= 1, 'asked ' + (p.qualityCalls.length - asked) + ' times');
});

test('the next video gets the quality for where it starts, and a quality picked in settings counts at once', () => {
  const p = playerPage({ quality: true, currentQuality: 'hd720', cfg: { preferredQuality: 'hd1080' } });
  const a = p.window.__aay;
  p.flush();
  a.mini(true);
  const asked = p.qualityCalls.length;
  a.applyQuality();
  assert.equal(p.qualityCalls.length, asked);
  nextVideo(p);
  assert.deepEqual(p.qualityCalls.at(-1), ['hd720', 'hd720']);
  a.mini(false);
  a.config({ preferredQuality: 'medium' });
  assert.deepEqual(p.qualityCalls.at(-1), ['medium', 'medium']);
});

test('a wrong play/pause state is reported again without waiting', () => {
  const p = playerPage();
  p.flush();
  p.runIntervals();
  const n = p.stateReports.length;
  assert.equal(p.stateReports.at(-1).playing, true);
  p.video.paused = true;      // a pause the page never announced
  p.runIntervals();
  assert.ok(p.stateReports.length > n, 'reconciled on the watchdog tick');
  assert.equal(p.stateReports.at(-1).playing, false);
});

test('system PiP changes only its own mode, preserves video-only view until exit', () => {
  const p = playerPage();
  p.window.__aay.mini(true);
  p.window.__aay.pip(true);
  assert.equal(p.classNames.has('aay-mini'), false);
  assert.equal(p.classNames.has('aay-pip'), true);
  assert.equal(p.classNames.has('aay-video-only'), true);
  p.window.__aay.pip(false);
  assert.equal(p.classNames.has('aay-mini'), true);
  assert.equal(p.classNames.has('aay-pip'), false);
  assert.equal(p.classNames.has('aay-video-only'), true);
  p.window.__aay.mini(false);
  assert.equal(p.classNames.has('aay-video-only'), false);
});

test('unmute overlay is hidden but video itself is not suppressed', () => {
  const p = playerPage();
  const css = p.styleElements.map(e => e.textContent).join('');
  assert.ok(css.includes('ytm-unmute-button'));
  assert.ok(css.includes('video.html5-main-video'));
  assert.ok(!css.includes('body *{visibility:hidden'));
});

test('fullscreen car video taps reach YouTube control surface while mini stays touch-through', () => {
  const p = playerPage({ car: true });
  const css = p.styleElements.map(e => e.textContent).join('');
  assert.ok(css.includes('html.aay-car #player-control-container{'));
  assert.ok(css.includes('background:transparent!important;pointer-events:auto!important'),
    'fullscreen YouTube controls must receive the tap that reveals quality/seeker');
  assert.ok(css.includes('html.aay-car .aay-car-clear:not(#aay-x):not(#aay-y)'));
  assert.ok(css.includes('background:transparent!important;pointer-events:none!important'),
    'unused player wrappers must stay touch-through');
  assert.ok(!css.includes('html.aay-mini #player-control-container{pointer-events:auto'));
  for (const selector of [
    '#player-control-container button',
    '#player-control-container [role="button"]',
    '#player-control-container .ytp-settings-button',
    '#player-control-container .ytp-popup',
    '#player-control-container .ytp-menuitem',
    '#player-control-container [role="menuitem"]',
    '#player-control-container ytm-icon-button',
    '#player-control-container ytm-menu-item-renderer',
    '.aay-car-clear .ytp-popup',
    '.aay-car-clear ytm-menu-popup-renderer',
  ]) {
    assert.ok(css.includes('html.aay-car ' + selector), 'missing interactive menu target ' + selector);
  }
  // Never give the entire black frame a pointer-events:auto override.
  assert.ok(!css.includes('html.aay-car .aay-car-clear{pointer-events:auto'));
  assert.ok(css.includes('html.aay-car.aay-car-controls .ytp-chrome-top'));
  assert.ok(css.includes('html.aay-car.aay-car-controls .ytp-chrome-bottom'));
  assert.ok(css.includes('html.aay-car.aay-car-controls .ytp-progress-bar-container'));
  p.window.__aay.car(true);
  p.window.__aay.showCarControls();
  assert.ok(p.classNames.has('aay-car-controls'), 'native car tap makes native controls visible');
  p.window.__aay.showCarControls();
  assert.ok(p.classNames.has('aay-car-controls'), 'repeated tap extends visibility');
  p.window.__aay.mini(true);
  p.window.__aay.showCarControls();
  assert.ok(!p.classNames.has('aay-car'), 'mini player must not use fullscreen hit targets');
  p.window.__aay.car(false);
  assert.ok(!p.classNames.has('aay-car-controls'), 'leaving car removes reveal mode');
});

test('direct Chromium car taps reveal YouTube controls without seeking or reacting to drags', () => {
  const p = playerPage({ car: true });
  p.window.__aay.car(true);
  const point = (x, y) => ({ pointerId: 2, isPrimary: true, clientX: x, clientY: y });
  p.emitWindow('pointerdown', point(60, 75));
  p.emitWindow('pointerup', point(60, 75));
  assert.equal(p.classNames.has('aay-car-controls'), true,
    'a tap sent directly to Chromium reveals top quality and bottom seek controls');
  assert.equal(p.video.currentTime, 20, 'an ordinary tap must not seek');
  p.window.__aay.mini(true);
  assert.equal(p.classNames.has('aay-car-controls'), false,
    'minimizing clears fullscreen control visibility');
  p.emitWindow('pointerdown', point(60, 75));
  p.emitWindow('pointerup', point(60, 75));
  assert.equal(p.classNames.has('aay-car-controls'), false, 'mini taps do not trigger fullscreen UI');
  p.window.__aay.mini(false);
  p.emitWindow('pointerdown', point(40, 40));
  p.emitWindow('pointerup', point(120, 120));
  assert.equal(p.classNames.has('aay-car-controls'), false, 'swipe gesture is not a tap');
  p.emitWindow('pointerdown', point(60, 75));
  p.emitWindow('pointerup', point(60, 75));
  assert.equal(p.classNames.has('aay-car-controls'), true);
});

test('720p is requested on startup and does not get reset on small-layout toggles', () => {
  const p = playerPage({ quality: true });
  p.flush();
  assert.deepEqual(p.qualityCalls.at(-1), ['hd720', 'hd720']);
  assert.equal(JSON.parse(p.qualityStorage.get('yt-player-quality')).data, 'hd720');
  const n = p.qualityCalls.length;
  p.window.__aay.mini(true);
  p.window.__aay.pip(true);
  p.window.__aay.pip(false);
  p.window.__aay.mini(false);
  assert.equal(p.qualityCalls.length, n, 'mode switches must not force a redundant reload');
});

test('menu pick already applied by YouTube is not re-forced (smooth switch)', () => {
  const p = playerPage({ quality: true, currentQuality: 'hd720' });
  p.flush();
  const option = (label) => ({
    tagName: 'BUTTON', textContent: label,
    closest(selector) {
      return selector === 'a[href]' || selector === '[class*="renderer"],[class*="lockup"]' ? null : this;
    },
  });
  const n = p.qualityCalls.length;
  p.emit('click', { target: option('1080p') });
  p.player.setCurrentQuality('hd1080'); // YouTube's own handler switched seamlessly
  p.flush();
  assert.deepEqual(p.selectedQualities, ['hd1080']);
  assert.equal(p.qualityCalls.length, n, 'no second source switch after a menu pick');
  p.window.__aay.setBg(false);
  assert.equal(p.qualityCalls.length, n, 'already-applied pick stays without reload');
});

test('mobile YouTube quality labels and nested menu choices persist', () => {
  const p = playerPage({ quality: true, currentQuality: 'hd720' });
  p.flush();
  const option = (label, aria, childLabel) => {
    const item = {
      tagName: 'YTM-MENU-ITEM', textContent: label,
      getAttribute(name) { return name === 'aria-label' ? aria || '' : ''; },
    };
    const child = {
      tagName: 'SPAN', textContent: childLabel === undefined ? label : childLabel,
      closest(selector) {
        if (selector.includes('ytm-menu-item')) return item;
        return null;
      },
    };
    return child;
  };
  p.emit('click', { target: option('1080p60 HDR') });
  assert.deepEqual(p.selectedQualities, ['hd1080']);
  assert.equal(JSON.parse(p.qualityStorage.get('yt-player-quality')).data, 'hd1080');
  p.emit('click', { target: option('1080p Premium') });
  assert.deepEqual(p.selectedQualities, ['hd1080', 'hd1080']);
  p.emit('click', { target: option('Quality', '720p') });
  assert.deepEqual(p.selectedQualities.at(-1), 'hd720', 'aria label fallback saves resolution');
  assert.equal(JSON.parse(p.qualityStorage.get('yt-player-quality')).data, 'hd720');
  p.emit('click', { target: option('Quality 144p') });
  assert.equal(p.selectedQualities.length, 3, 'parent quality row must not be saved');
  p.emit('click', { target: option('Auto (720p)') });
  assert.equal(p.selectedQualities.at(-1), 'auto');
  assert.equal(p.qualityStorage.has('yt-player-quality'), false);
});

test('explicit quality-menu selection is saved; adaptive changes are not', () => {
  const p = playerPage({ quality: true });
  p.flush();
  function option(label) {
    return {
      tagName: 'BUTTON', textContent: label,
      closest(selector) {
        return selector === 'a[href]' || selector === '[class*="renderer"],[class*="lockup"]'
          ? null : this;
      },
    };
  }
  p.emit('click', { target: option('1080p') });
  assert.deepEqual(p.selectedQualities, ['hd1080']);
  assert.equal(JSON.parse(p.qualityStorage.get('yt-player-quality')).data, 'hd1080');
  p.flush();
  assert.deepEqual(p.qualityCalls.at(-1), ['hd1080', 'hd1080']);
  p.window.__aay.mini(true);
  p.window.__aay.mini(false);
  assert.deepEqual(p.qualityCalls.at(-1), ['hd1080', 'hd1080']);
  p.emit('click', { target: option('Quality 144p') }); // parent menu, not a user pick
  assert.deepEqual(p.selectedQualities, ['hd1080']);
  p.emit('click', { target: option('Auto (720p)') });
  p.flush();
  assert.deepEqual(p.selectedQualities, ['hd1080', 'auto']);
  assert.equal(p.qualityStorage.has('yt-player-quality'), false);
  assert.deepEqual(p.qualityCalls.at(-1), ['tiny', 'hd1080']);
});

let videos = 0;
function nextVideo(p) {
  p.location.search = '?v=nextVideo' + String(++videos).padStart(2, '0');
  p.video.currentTime = 0;
  p.emitWindow('loadstart', { target: p.video });
  p.window.__aay.applyQuality();
  p.emitWindow('playing', { target: p.video });
  p.advance(100);
}
function hideForSaver(p, ms = 61000, screenOff = false) {
  p.window.__aay.config({ metered: true });
  p.setRealHidden(true);
  p.window.__aay.setBg(true, screenOff);
  p.advance(ms);
}
const SAVED = ['medium', 'medium'], FULL = ['hd720', 'hd720'];

test('without Smart Song Mode, mobile data: a video that starts unseen comes smaller, and keeps its stream on return', () => {
  const p = playerPage({ quality: true, cfg: { smartSongMode: false } });
  p.flush();
  hideForSaver(p, 5000);
  nextVideo(p);
  assert.deepEqual(p.qualityCalls.at(-1), FULL, 'a quick look at another app changes nothing');
  p.advance(56000);
  p.window.__aay.applyQuality();
  assert.deepEqual(p.qualityCalls.at(-1), FULL, 'never a playing one');
  nextVideo(p);
  assert.deepEqual(p.qualityCalls.at(-1), SAVED);
  p.setRealHidden(false);
  p.window.__aay.setBg(false);
  p.flush();
  assert.deepEqual(p.qualityCalls.at(-1), SAVED, 'no gap on the way back');
  nextVideo(p);
  assert.deepEqual(p.qualityCalls.at(-1), FULL);
});

test('without Smart Song Mode, mobile data: after 20 s with the screen off or a hot phone, never on Wi-Fi, live, in a small window or the car', () => {
  const after = (set, ms, screenOff) => {
    const p = playerPage({ quality: true, cfg: { smartSongMode: false } });
    p.flush();
    hideForSaver(p, ms, screenOff);
    set(p);
    nextVideo(p);
    return p.qualityCalls.at(-1);
  };
  const nothing = () => {};
  assert.deepEqual(after(nothing, 19000, true), FULL);
  assert.deepEqual(after(nothing, 21000, true), SAVED);
  assert.deepEqual(after(nothing, 59000), FULL);
  assert.deepEqual(after(p => p.window.__aay.setBg(true, true), 59000), FULL, 'later refreshes keep the first wait');
  assert.deepEqual(after(p => p.window.__aay.perfLevel(1), 31000), SAVED);
  assert.deepEqual(after(p => p.window.__aay.config({ metered: false }), 61000), FULL);
  assert.deepEqual(after(p => { p.video.duration = Infinity; }, 61000), FULL);
  assert.deepEqual(after(p => p.window.__aay.pip(true), 61000), FULL);
  assert.deepEqual(after(p => p.window.__aay.car(true), 61000), FULL);
});

test('a refit on the car preserves the mini player', () => {
  const p = playerPage({ quality: true });
  p.window.__aay.car(true);
  p.window.__aay.mini(true);
  p.window.__aay.refitCar();
  assert.equal(p.classNames.has('aay-mini'), true);
});

test('video state reaches the media process after initialization', () => {
  const p = playerPage();
  // Script can attach after YouTube's original playing event; the first report
  // must not depend on another media event occurring.
  p.flush();
  assert.ok(p.stateReports.length > 0);
  const snap = p.stateReports.at(-1);
  assert.equal(snap.id, '86p7SP34qSc');
  assert.equal(snap.playing, true);
  assert.equal(snap.pos, 20);
});

test('browse page cannot trigger the native mini-player gesture', () => {
  const p = playerPage({ browse: true });
  p.emit('touchstart', {
    touches: [{ clientX: 100, clientY: 100 }],
    target: { closest: () => ({}) },
  });
  p.emit('touchend', { changedTouches: [{ clientX: 100, clientY: 240 }] });
  assert.equal(p.miniRequests, 0);
});

test('WebView mediaSession shim reports metadata and playlist transport actions', () => {
  const p = playerPage();
  assert.equal(typeof p.navigator.mediaSession.setActionHandler, 'function');
  assert.equal(typeof p.window.MediaMetadata, 'function');
  p.navigator.mediaSession.metadata = new p.window.MediaMetadata({
    title: 'Track', artist: 'Artist',
    artwork: [{ src: 'https://i.ytimg.com/vi/86p7SP34qSc/hqdefault.jpg' }],
  });
  let nextCalls = 0;
  p.navigator.mediaSession.setActionHandler('nexttrack', () => { nextCalls++; });
  p.flush();
  assert.equal(p.stateReports.at(-1).title, 'Track');
  assert.equal(p.stateReports.at(-1).artist, 'Artist');
  assert.equal(p.stateReports.at(-1).next, true);
  p.window.__aay.cmd('next');
  assert.equal(nextCalls, 1);
});

test('a silent YouTube Next handler receives one bounded player fallback', () => {
  const p = playerPage({ skipPlayer: true });
  let handlers = 0;
  p.navigator.mediaSession.setActionHandler('nexttrack', () => { handlers++; });
  p.window.__aay.cmd('next');
  assert.equal(handlers, 1);
  assert.equal(p.nextVideoCalls, 0);
  p.flush();
  assert.equal(p.nextVideoCalls, 1);
});

test('skip fallback cancels when YouTube navigates or the user pauses', () => {
  const p = playerPage({ skipPlayer: true });
  p.navigator.mediaSession.setActionHandler('nexttrack', () => {
    p.location.search = '?v=newVideo9999';
    p.location.href = 'https://m.youtube.com/watch?v=newVideo9999';
  });
  p.window.__aay.cmd('next');
  p.flush();
  assert.equal(p.nextVideoCalls, 0);
  const q = playerPage({ skipPlayer: true });
  q.navigator.mediaSession.setActionHandler('nexttrack', () => {});
  q.window.__aay.cmd('next');
  q.window.__aay.cmd('pause');
  q.flush();
  assert.equal(q.nextVideoCalls, 0);
});

test('rapid commands only allow the latest JavaScript fallback', () => {
  const p = playerPage({ skipPlayer: true });
  p.navigator.mediaSession.setActionHandler('nexttrack', () => {});
  p.window.__aay.cmd('next');
  p.window.__aay.cmd('next');
  p.flush();
  assert.equal(p.nextVideoCalls, 1);
});

test('Previous restarts current video after five seconds without changing tracks', () => {
  const p = playerPage({ skipPlayer: true });
  let handlers = 0;
  p.navigator.mediaSession.setActionHandler('previoustrack', () => { handlers++; });
  p.video.currentTime = 12;
  p.window.__aay.cmd('prev');
  p.flush();
  assert.equal(p.video.currentTime, 0);
  assert.equal(handlers, 0);
  assert.equal(p.previousVideoCalls, 0);
});

test('Previous on the first video starts it again when nothing comes before it', () => {
  const p = playerPage({ skipPlayer: true });
  p.video.currentTime = 3;
  p.window.__aay.cmd('prev');
  assert.equal(p.previousVideoCalls, 1, 'YouTube is asked first');
  p.flush();
  assert.equal(p.video.currentTime, 0);
  const q = playerPage({ skipPlayer: true });
  q.video.currentTime = 3;
  q.window.__aay.cmd('next');
  q.flush();
  assert.equal(q.video.currentTime, 3, 'Next at the end never starts the video again');
});

test('car surface tap seeks within visible progress bar but ignores ordinary taps', () => {
  const p = playerPage({ car: true });
  const start = (x, y, target = p.seekBar) =>
    p.emitWindow('pointerdown', {
      isPrimary: true, pointerId: 1, clientX: x, clientY: y, target,
    });
  const end = (x, y) =>
    p.emitWindow('pointerup', { pointerId: 1, clientX: x, clientY: y });
  start(110, 40);
  end(110, 40);
  assert.equal(p.video.currentTime, 150);
  start(120, 100);
  end(120, 100);
  assert.equal(p.video.currentTime, 150);
  start(110, 40);
  p.emitWindow('pointermove', { pointerId: 1, clientX: 150, clientY: 40 });
  end(150, 40);
  assert.equal(p.video.currentTime, 150);
});

test('phone taps never use the car-only seek override', () => {
  const p = playerPage();
  p.emitWindow('pointerdown', {
    isPrimary: true, pointerId: 1, clientX: 110, clientY: 40, target: p.seekBar,
  });
  p.emitWindow('pointerup', { pointerId: 1, clientX: 110, clientY: 40 });
  assert.equal(p.video.currentTime, 20);
});

test('logged-out YouTube page reports signed_out but never signed_in', () => {
  const p = playerPage({ signedIn: false });
  p.flush();
  p.runIntervals();
  assert.deepEqual(p.accountReports, ['signed_out']);
});

test('sign-in status follows YouTube configuration changes without cookie guesses', () => {
  const p = playerPage();
  p.flush();
  p.runIntervals();
  assert.deepEqual(p.accountReports, [], 'unknown auth state must not be treated as login');
  p.window.ytcfg = { get(name) { return name === 'LOGGED_IN' ? true : undefined; } };
  p.runIntervals();
  assert.deepEqual(p.accountReports, ['signed_in']);
  p.runIntervals();
  assert.deepEqual(p.accountReports, ['signed_in'], 'unchanged login must not spam native UI');
  p.window.ytcfg = { get(name) { return name === 'LOGGED_IN' ? false : undefined; } };
  p.runIntervals();
  assert.deepEqual(p.accountReports, ['signed_in', 'signed_out']);
});

test('browse WebView does not report login over main player auth state', () => {
  const p = playerPage({ browse: true, signedIn: true });
  p.flush();
  p.runIntervals();
  assert.deepEqual(p.accountReports, []);
});

test('hide promos switch also controls YouTube open-app banners', () => {
  const p = playerPage();
  p.window.__aay.config({ hidePromos: true });
  assert.ok(p.styleElements.some(e => e.textContent && e.textContent.includes('ytm-open-app-button')));
  p.window.__aay.config({ hidePromos: false });
  assert.ok(p.styleElements.every(e => !e.textContent || !e.textContent.includes('ytm-open-app-button')));
});

test('SponsorBlock re-queries when extra categories change on the same video', async () => {
  const p = playerPage();
  const step = async () => { await Promise.resolve(); await Promise.resolve(); await Promise.resolve(); };
  p.window.__aay.config({ sponsorBlock: true });
  await step();
  assert.equal(p.requests.length, 1);
  assert.ok(p.requests[0].includes('sponsor'));
  p.window.__aay.config({ sbExtra: true });
  await step();
  assert.equal(p.requests.length, 2);
  assert.ok(p.requests[1].includes('intro'));
  p.window.__aay.config({ sponsorBlock: false });
  p.window.__aay.config({ sponsorBlock: true });
  await step();
  assert.equal(p.requests.length, 3);
});

test('a part to skip at the start of a song is left out as soon as it is known, not seconds later', async () => {
  const step = async () => { for (let i = 0; i < 8; i++) await Promise.resolve(); };
  const segments = [{ videoID: 'newSong0001', segments: [{ segment: [0, 18] }] }];
  for (const known of [false, true]) {
    const p = playerPage({ cfg: { sponsorBlock: true }, segments });
    await step();
    p.location.search = '?v=newSong0001'; p.location.href = 'https://m.youtube.com/watch?v=newSong0001';
    p.video.currentTime = 0;
    p.emitWindow('loadstart', { target: p.video });
    if (known) { await step(); assert.equal(p.requests.filter(u => /skipSegments/.test(u)).length, 1, 'asked for as it begins to load'); p.video.currentTime = 0; p.emitWindow('loadedmetadata', { target: p.video }); } else { p.video.currentTime = 0.2; await step(); }
    assert.equal(p.video.currentTime, 18);
  }
});

test('lyrics sync reports the actual video position during playback and seeking', () => {
  const p = playerPage();
  p.window.__aay.lyricsSync(true);
  assert.equal(p.lyricReports.length, 1);
  assert.equal(p.lyricReports[0][0], '86p7SP34qSc');
  assert.equal(p.lyricReports[0][1], 20);
  assert.equal(p.lyricReports[0][2], true);
  p.video.currentTime = 84.5;
  p.video.playbackRate = 1.5;
  p.runIntervals();
  assert.equal(p.lyricReports.at(-1)[1], 84.5, 'a seek must immediately replace the previous position');
  assert.equal(p.lyricReports.at(-1)[4], 1.5);
  p.video.readyState = 2;
  p.runIntervals();
  assert.equal(p.lyricReports.at(-1)[3], true, 'buffering reaches the lyrics clock');
  p.window.__aay.cmd('pause'); // intentional user Pause, not a spontaneous WebView drop
  p.runIntervals();
  assert.equal(p.lyricReports.at(-1)[2], false, 'manual pause reaches the lyrics clock');
});

test('lyrics sync stops reporting when hidden and never runs in the browse page', () => {
  const p = playerPage();
  p.window.__aay.lyricsSync(true);
  p.runIntervals();
  const beforeStop = p.lyricReports.length;
  p.window.__aay.lyricsSync(false);
  p.video.currentTime = 123;
  p.runIntervals();
  assert.equal(p.lyricReports.length, beforeStop);
  const browse = playerPage({ browse: true });
  browse.window.__aay.lyricsSync(true);
  browse.runIntervals();
  assert.equal(browse.lyricReports.length, 0);
});

test('car layout never lets a wrapper without the video cover it', () => {
  const p = playerPage({ car: true, dom: watchPageDom() });
  p.window.__aay.car(true);
  const n = p.domNodes;
  assert.ok(p.classNames.has('aay-car'));
  assert.ok(n.placeholder.classList.contains('aay-car-off'),
    'the spacer after the player must not become a black full-screen box over the video');
  assert.equal(n.container.classList.contains('aay-car-off'), false);
  assert.equal(n.container.classList.contains('aay-car-clear'), false);
  for (const ancestor of [n.videoBox, n.moviePlayer, n.player, n.container])
    assert.ok(ancestor.classList.contains('aay-car-chain'), 'video ancestors stay visible');
  const css = p.styleElements.map((e) => e.textContent).join('');
  assert.ok(css.includes('html.aay-car .aay-car-off:not(#aay-x):not(#aay-y){'));
  assert.ok(/aay-car-off:not\(#aay-x\):not\(#aay-y\)\{[^}]*visibility:hidden!important/.test(css));
  assert.ok(css.indexOf('html.aay-car .aay-car-off') > css.indexOf('html.aay-car .player-placeholder'),
    'guard rules must come after the car wrapper rules');
});

test('car guard clears only the background of a wrapper that holds just the controls', () => {
  const p = playerPage({
    car: true,
    dom: fakeDom((el, video) => {
      const videoBox = el('div', { cls: ['html5-video-container'] });
      video.parentElement = videoBox;
      const container = el('div', { id: 'player-container-id', cls: ['player-container'] }, [videoBox]);
      const controls = el('div', { id: 'player-control-container' });
      const controlsHost = el('ytm-player-container', {}, [controls]);
      el('ytm-app', {}, [container, controlsHost]);
      return { container, controlsHost };
    }),
  });
  p.window.__aay.car(true);
  assert.ok(p.domNodes.controlsHost.classList.contains('aay-car-clear'));
  assert.equal(p.domNodes.controlsHost.classList.contains('aay-car-off'), false);
});

test('leaving the car layout removes every guard mark', () => {
  const p = playerPage({ car: true, dom: watchPageDom() });
  p.window.__aay.car(true);
  p.window.__aay.car(false);
  const n = p.domNodes;
  assert.equal(p.classNames.has('aay-car'), false);
  for (const node of Object.values(n)) {
    assert.equal(node.classList.contains('aay-car-off'), false);
    assert.equal(node.classList.contains('aay-car-clear'), false);
    assert.equal(node.classList.contains('aay-car-chain'), false);
  }
});

test('fullscreen keeps sibling mobile gear and its opened settings sheet without turning its backdrop into a tap target', () => {
  const p = playerPage({ car: true, dom: fakeDom((el, video) => {
    const vbox = el('div', { id: 'player-container-id' });
    video.parentElement = vbox;
    const gear = el('div', { cls: ['player-settings-icon'] });
    gear.closest = (sel) => sel.includes('player-settings-icon') ? gear : null;
    const gearHost = el('div', { cls: ['player-placeholder'] }, [gear]);
    const spacer = el('div', { cls: ['player-placeholder'] });
    const sheet = el('ytm-bottom-sheet-renderer');
    const sheetHost = el('div', { cls: ['player-placeholder'] }, [sheet]);
    return { vbox, spacer, gearHost, gear, sheetHost, sheet };
  }) });
  const n = p.domNodes;
  p.window.__aay.car(true);
  assert.ok(n.gearHost.classList.contains('aay-car-clear'));
  assert.ok(n.gearHost.classList.contains('aay-car-settings-layer'));
  assert.ok(n.sheetHost.classList.contains('aay-car-off'), 'inactive shell must not cover the video');
  p.emit('click', { target: n.gear, isTrusted: true });
  p.window.__aay.car(true); // guard reruns for the inserted sheet on a DOM mutation
  assert.ok(n.sheetHost.classList.contains('aay-car-clear'));
  assert.ok(n.sheet.classList.contains('aay-car-menu'));
  assert.ok(n.spacer.classList.contains('aay-car-off'));
  const css = p.styleElements.map(e => e.textContent).join('');
  assert.match(css, /html\.aay-car \.aay-car-menu\{pointer-events:none!important\}/);
  assert.ok(css.includes('html.aay-car .aay-car-menu [role="menuitemradio"]'));
  p.window.__aay.car(false);
  assert.ok(!n.gearHost.classList.contains('aay-car-settings-layer'));
  assert.ok(!n.sheet.classList.contains('aay-car-menu'));
});

function speedFixture(label, { desktop = false, mobile = true, gear = false, disabled = false } = {}) {
  const item = { textContent: label, getAttribute() { return null; }, closest(sel) {
    if (sel.includes('[disabled]')) return disabled ? this : null;
    if (gear) return sel.includes('player-settings-icon') ? this : null;
    return (sel.includes('ytm-sheet-item') || desktop && sel.includes('ytp-playback-speed-menu') ||
      mobile && sel.includes('bottom-sheet-renderer')) ? this : null;
  } };
  return item;
}

test('recently loaded video remembers deliberate 1x selection, not resets or arbitrary taps', () => {
  const p = playerPage({ cfg: { rememberSpeed: true, speed: 2 } });
  p.flush();
  p.emit('loadedmetadata', { target: p.video });
  p.advance(1000);
  p.video.playbackRate = 1;
  p.emit('ratechange', { target: p.video });
  p.emit('click', { target: speedFixture('Normal'), isTrusted: false });
  assert.deepEqual(p.selectedSpeeds, []);
  p.emit('click', { target: speedFixture('Settings', { gear: true }), isTrusted: true });
  p.emit('click', { target: speedFixture('Playback speed'), isTrusted: true });
  p.emit('click', { target: speedFixture('Normal'), isTrusted: true });
  assert.deepEqual(p.selectedSpeeds, [1]);
  p.video.playbackRate = 1;
  p.emit('ratechange', { target: p.video });
  assert.deepEqual(p.selectedSpeeds, [1], 'persist once, from the known speed choice only');
});

test('ignores a mobile speed choice after video change and accepts a recognized desktop speed option', () => {
  const p = playerPage({ cfg: { rememberSpeed: true, speed: 2 } });
  p.flush();
  p.emit('click', { target: speedFixture('Settings', { gear: true }), isTrusted: true });
  p.emit('click', { target: speedFixture('Playback speed'), isTrusted: true });
  p.replaceVideo();
  p.emit('click', { target: speedFixture('Normal'), isTrusted: true });
  p.emit('click', { target: speedFixture('0.75×', { desktop: true, disabled: true }), isTrusted: true });
  assert.deepEqual(p.selectedSpeeds, []);
  p.emit('click', { target: speedFixture('0,75×', { desktop: true }), isTrusted: true });
  assert.deepEqual(p.selectedSpeeds, [0.75]);
});

test('phone layout never marks car guard classes', () => {
  const p = playerPage({ dom: watchPageDom() });
  p.flush();
  assert.equal(p.domNodes.placeholder.classList.contains('aay-car-off'), false);
});

test('resolution source reset keeps current video at its old position', () => {
  const p = playerPage();
  p.flush();
  p.video.currentTime = 137;
  p.video.trigger('timeupdate');
  p.video.trigger('emptied'); // YouTube swaps its media source on quality change
  p.video.currentTime = 0;
  p.video.readyState = 1;
  p.video.trigger('loadedmetadata');
  assert.equal(p.video.currentTime, 0, 'YouTube gets a moment to restore it first (no double seek)');
  p.flush();
  assert.ok(p.video.currentTime >= 136, 'switching quality must not restart at 0');
  assert.equal(p.location.pathname, '/watch', 'no page navigation is necessary');
});

test('quality switch: YouTube own position restore is not seeked again', () => {
  const p = playerPage();
  p.flush();
  p.video.currentTime = 137;
  p.video.trigger('timeupdate');
  p.video.trigger('emptied');
  p.video.currentTime = 0;
  p.video.readyState = 1;
  p.video.trigger('loadedmetadata');
  p.video.currentTime = 137.4; // YouTube restored and kept playing
  p.flush();
  assert.equal(p.video.currentTime, 137.4, 'no second seek on top of YouTube');
});

test('saved quality missing on a video: nearest lower tier, preference kept', () => {
  const p = playerPage({ quality: true });
  p.player.getAvailableQualityLevels = () => ['hd1080', 'hd720', 'large', 'medium', 'auto'];
  p.window.__aay.config && p.window.__aay.config({ preferredQuality: 'hd2160' });
  p.flush();
  assert.deepEqual(p.qualityCalls.at(-1), ['hd1080', 'hd1080'], 'best available at or below the choice');
  p.player.getAvailableQualityLevels = () => ['medium', 'small'];
  p.location.search = '?v=anotherOne1'; p.location.href = 'https://m.youtube.com/watch?v=anotherOne1'; // another video
  p.window.__aay.cmd('pause'); // what waits is applied while nobody listens
  p.window.__aay.setBg(true); p.window.__aay.setBg(false); // force re-apply
  assert.deepEqual(p.qualityCalls.at(-1), ['medium', 'medium']);
});

test('an intentional seek to zero is never undone by the quality guard', () => {
  const p = playerPage();
  p.flush();
  p.video.currentTime = 125;
  p.video.trigger('timeupdate');
  p.video.currentTime = 0;
  p.video.trigger('seeked');
  p.video.trigger('loadedmetadata');
  assert.equal(p.video.currentTime, 0, 'ordinary seek must remain authoritative');
});

test('background watchdog resumes an unexpected pause, but not an explicit media pause', () => {
  const p = playerPage();
  p.flush();
  p.window.__aay.setBg(true);
  p.video.paused = true; // WebView/YouTube native pause, not user action
  p.runIntervals();
  assert.equal(p.video.paused, false, 'background video should resume when intent is playing');
  p.window.__aay.cmd('pause');
  assert.equal(p.video.paused, true);
  p.runIntervals();
  assert.equal(p.video.paused, true, 'a media pause must not be overridden');
});

test('visible phone recovers an unrequested player pause without a user gesture', () => {
  const p = playerPage();
  p.runIntervals(); // remember actual playing intent
  p.video.pause();  // YouTube or Chromium initiated; no user event or media command
  p.runIntervals();
  assert.equal(p.video.paused, false, 'unrequested page pause should recover in foreground too');
});

test('trusted YouTube Pause is authoritative even with background protection enabled', () => {
  const p = playerPage();
  const nativePauses = [];
  p.window.AAYNative.userPause = () => nativePauses.push(true);
  p.window.__aay.setBg(true);
  p.runIntervals(); // remember that playback was requested
  p.emit('pointerdown', { isTrusted: true, target: { closest: selector => selector.includes('.ytp-play-button') ? {} : null } });
  p.video.pause();
  assert.equal(p.video.paused, true, 'trusted page Pause must bypass the pause interceptor');
  assert.equal(nativePauses.length, 1, 'the native media owner must know this pause was intentional');
  p.flush();
  assert.equal(p.stateReports.at(-1).userPaused, true, 'manual Pause must survive IPC reconnection');
  p.runIntervals();
  assert.equal(p.video.paused, true, 'the recovery watchdog must not undo manual Pause');
});

test('the pause of a video that is over is not the user\'s, also shortly after a touch on the controls', () => {
  const p = playerPage();
  const nativePauses = [];
  p.window.AAYNative.userPause = () => nativePauses.push(true);
  p.runIntervals();
  p.video.duration = 189;
  p.video.currentTime = 188.9;
  p.emit('pointerdown', { isTrusted: true, target: { closest: selector => selector.includes('.ytp-play-button') ? {} : null } });
  p.video.ended = true;
  p.video.pause();
  p.flush();
  assert.equal(nativePauses.length, 0, 'the next video has to come');
  assert.notEqual((p.stateReports.at(-1) || {}).userPaused, true);
});

test('car playback recovers a dropped stream without reviving a user pause', () => {
  const p = playerPage({ car: true });
  p.runIntervals(); // the car's playing video sets watchdog intent
  p.video.pause();
  assert.equal(p.video.paused, true, 'simulate an unexpected car-side playback loss');
  p.runIntervals();
  assert.equal(p.video.paused, false, 'the car player should be retried automatically');
  p.window.__aay.cmd('pause');
  p.runIntervals();
  assert.equal(p.video.paused, true, 'explicit Android Auto Pause always cancels recovery');
});

test('native Play prefers YouTube MediaSession and falls back to HTML video if its handler throws', () => {
  const p = playerPage();
  let received = 0;
  p.navigator.mediaSession.setActionHandler('play', () => {
    received++;
    p.video.paused = false;
  });
  p.video.paused = true;
  p.window.__aay.cmd('play');
  assert.equal(received, 1, 'YouTube registered Play should run first');
  assert.equal(p.video.paused, false);

  p.navigator.mediaSession.setActionHandler('play', () => {
    received++;
    throw new Error('YouTube player not ready');
  });
  p.video.paused = true;
  p.window.__aay.cmd('play');
  assert.equal(received, 2);
  assert.equal(p.video.paused, false, 'HTML video is the fallback after handler failure');
});

test('same-video document reload can recover the position through the native bridge', () => {
  const p = playerPage();
  p.flush();
  p.video.currentTime = 0;
  p.video.readyState = 1;
  p.window.__aay.restoreAt('86p7SP34qSc', 145.5);
  assert.equal(p.video.currentTime, 0, 'give the player time to restore itself');
  p.advance(1100); p.flush();
  assert.ok(p.video.currentTime >= 145, 'fallback restores when the player has not recovered');
  p.video.currentTime = 0;
  p.window.__aay.restoreAt('different-video-id', 220);
  assert.equal(p.video.currentTime, 0, 'never restore a different video ID');
});

test('leaving watch clears stale media identity instead of infinitely recovering a ghost stream', () => {
  const p = playerPage();
  p.flush();
  p.runIntervals();
  assert.equal(p.stateReports.at(-1).id, '86p7SP34qSc');
  p.location.pathname = '/';
  p.emitWindow('yt-navigate-finish', {});
  p.flush();
  assert.equal(p.stateReports.at(-1).id, '');
  assert.equal(p.stateReports.at(-1).playing, false);
  p.video.paused = true;
  p.runIntervals();
  assert.equal(p.video.paused, true, 'watchdog must not restart a stale video on YouTube Home');
  const count = p.stateReports.length;
  p.runIntervals();
  assert.equal(p.stateReports.length, count, 'clear state sent exactly once');
});

test('reopened paused video never automatically resumes after timers', () => {
  const p = playerPage({ paused: true });
  p.video.paused = true;
  p.flush();
  p.video.play();
  p.video.trigger('play');
  assert.equal(p.video.paused, true, 'YouTube autoplay suppressed until user Play');
  p.runIntervals();
  assert.equal(p.video.paused, true, 'recovery watchdog must respect saved Pause');
  p.flush();
  assert.equal(p.stateReports.at(-1).userPaused, true);
  p.window.__aay.cmd('play');
  assert.equal(p.video.paused, false);
});

test('native Pause survives delayed playback with background protection armed', () => {
  const p = playerPage();
  p.flush(); // bind video listeners before simulating YouTube's delayed Play
  p.window.__aay.cmd('pause');
  p.window.__aay.setBg(true);
  p.video.play();
  p.video.trigger('play');
  assert.equal(p.video.paused, true, 'later YouTube play must not undo Pause');
  p.runIntervals();
  assert.equal(p.video.paused, true, 'background watchdog must not undo Pause');
  p.window.__aay.cmd('play');
  assert.equal(p.video.paused, false, 'native Play releases Pause');
});

test('only a trusted player Play gesture releases Pause, not an unrelated click', () => {
  const p = playerPage({ paused: true });
  p.video.paused = true;
  p.flush(); // bind native player events
  p.emit('click', { isTrusted: true, target: { tagName: 'DIV', closest: () => null } });
  p.video.play();
  p.video.trigger('play');
  assert.equal(p.video.paused, true, 'unrelated click is not Play');
  const playButton = { tagName: 'BUTTON', closest(selector) {
    return selector.includes('.ytp-play-button') ? { tagName: 'BUTTON' } : null;
  } };
  p.emit('click', { isTrusted: true, target: playButton });
  p.video.play();
  p.video.trigger('play');
  assert.equal(p.video.paused, false, 'trusted player gesture can Play');
});

test('anonymous center div tap resumes an explicitly paused video', () => {
  const p = playerPage({ paused: true });
  p.video.paused = true;
  p.flush();
  // YouTube renders the center Play overlay as an anonymous div without selectors.
  p.emit('click', {
    isTrusted: true, clientX: 160, clientY: 90,
    target: { tagName: 'DIV', closest: () => null },
  });
  p.video.play();
  p.video.trigger('play');
  assert.equal(p.video.paused, false, 'real video-area Play tap must not be force-paused');
  p.runIntervals();
  assert.equal(p.video.paused, false, 'watchdog also respects resumed play');
});

test('dialog and scrim taps over the video do not release explicit pause', () => {
  for (const event of ['pointerdown', 'click']) {
    const p = playerPage({ paused: true, car: true });
    p.video.paused = true;
    p.flush();
    p.emit(event, {
      isTrusted: true, clientX: 160, clientY: 90,
      target: { tagName: 'DIV', closest: selector => selector.includes('ytw-scrim') ? {} : null },
    });
    p.video.play();
    p.video.trigger('play');
    assert.equal(p.video.paused, true, 'overlay must not permit autoplay');
  }
});

test('pointerdown and click on one Play control do not arm an opposite pause', () => {
  const p = playerPage({ paused: true });
  p.video.paused = true;
  p.flush();
  p.window.__aay.setBg(true);
  const target = { closest: selector => selector.includes('.ytp-play-button') ? {} : null };
  p.emit('pointerdown', { type: 'pointerdown', isTrusted: true, target });
  p.video.play();
  p.video.trigger('play');
  p.emit('click', { type: 'click', isTrusted: true, target });
  p.video.pause();
  assert.equal(p.video.paused, false, 'the duplicate click must not authorize Pause');
});

test('pointerdown alone does not release an explicit pause', () => {
  const p = playerPage({ paused: true, car: true });
  p.video.paused = true;
  p.flush();
  p.emit('pointerdown', {
    isTrusted: true, clientX: 160, clientY: 90,
    target: { tagName: 'DIV', closest: () => null },
  });
  p.video.play();
  p.video.trigger('play');
  assert.equal(p.video.paused, true, 'a drag start must not permit autoplay');
});

test('outside video tap does not override an explicit pause', () => {
  const p = playerPage({ paused: true });
  p.video.paused = true;
  p.flush();
  p.emit('pointerdown', {
    isTrusted: true, clientX: 400, clientY: 350,
    target: { tagName: 'DIV', closest: () => null },
  });
  p.video.play();
  p.video.trigger('play');
  assert.equal(p.video.paused, true, 'unrelated tap must not permit autoplay');
});

test('manual Pause before autoplay video appears cancels the deferred request', () => {
  const opts = { noVideo: true, autoplay: true };
  const p = playerPage(opts);
  p.window.__aay.cmd('pause'); // user wins even before the video element loads
  opts.noVideo = false;
  p.video.paused = true;
  p.flush();
  p.video.trigger('loadedmetadata');
  p.runIntervals();
  assert.equal(p.video.paused, true, 'pending page autoplay must never defeat explicit Pause');
});

test('native Play before video exists starts it after the player becomes available', () => {
  const opts = { noVideo: true };
  const p = playerPage(opts);
  p.window.__aay.cmd('play'); // no HTML video to control yet
  opts.noVideo = false;
  p.video.paused = true;
  p.flush();
  p.video.trigger('loadedmetadata');
  assert.equal(p.video.paused, false, 'deferred Play reaches the late video element');
});

test('mini and PiP recovery never changes accelerated video opacity', () => {
  assert.equal(source.includes("v.style.setProperty('opacity'"), false,
    'opacity changes break hardware video overlay composition');
  assert.match(source, /function repaintVideo\(v\) \{/);
  assert.match(source, /if \(now - refitAt < 6000\) return/);
  const p = playerPage({ quality: true });
  p.window.__aay.mini(true);
  p.flush();
  assert.equal(p.video.paused, false);
  p.window.__aay.pip(true);
  p.flush();
  assert.equal(p.classNames.has('aay-video-only'), true);
});

test('mini player watchdog restarts a frozen picture while sound plays', () => {
  const p = playerPage();
  let frames = 100, seeks = 0, t = 10;
  p.video.paused = false;
  p.video.getVideoPlaybackQuality = () => ({ totalVideoFrames: frames, droppedVideoFrames: 0 });
  Object.defineProperty(p.video, 'currentTime', {
    get: () => t, set: () => { seeks++; }, configurable: true,
  });
  p.window.__aay.mini(true);
  p.runIntervals(); // baseline sample
  t += 2;           // audio clock advances, frame counter does not
  p.runIntervals();
  assert.equal(seeks, 1, 'stalled mini picture is restarted');
  p.window.__aay.mini(false);
  t += 2;
  p.runIntervals();
  assert.equal(seeks, 1, 'watchdog stops when leaving the mini player');
});

test('mini player re-fits a video YouTube moved outside the small window', () => {
  const p = playerPage();
  p.window.__aay.mini(true);
  p.flush();
  p.classNames.delete('aay-video-only');
  p.video.getBoundingClientRect = () => ({ left: 0, top: 132, width: 290, height: 163 });
  p.runIntervals();
  assert.equal(p.classNames.has('aay-video-only'), true, 'small-window layout is reapplied');
});

test('Next rebinds the small video surface without resetting playback or the WebView', () => {
  for (const mode of ['mini', 'pip']) {
    const p = playerPage({ quality: true });
    let activeVideoId = '86p7SP34qSc';
    p.player.getVideoData = () => ({ video_id: activeVideoId });
    p.window.__aay[mode](true);
    p.flush();
    const before = p.resizeEvents;
    p.video.paused = false;
    // YouTube's media-session Next can replace the current stream before the
    // browser URL changes; trust the player identity, not the stale route.
    activeVideoId = 'newTrack987';
    p.runIntervals();
    assert.ok(p.resizeEvents > before, mode + ' track switch re-fits the decoder viewport');
    assert.equal(p.classNames.has('aay-video-only'), true);
    assert.equal(p.video.paused, false, 'do not pause or recreate audio to recover the picture');
    const next = p.resizeEvents;
    p.runIntervals();
    assert.equal(p.resizeEvents, next, 'do not repeatedly resize when track and video are unchanged');
  }
});

test('Next rebinds a replacement video element in mini-player and PiP', () => {
  for (const mode of ['mini', 'pip']) {
    const p = playerPage();
    p.window.__aay[mode](true);
    p.flush();
    p.runIntervals();
    const before = p.resizeEvents;
    const nextVideo = p.replaceVideo();
    p.runIntervals();
    assert.ok(p.resizeEvents > before, mode + ' must refresh a replacement decoder element');
    assert.equal(nextVideo.paused, false, 'new track continues playing without an artificial pause');
    assert.equal(p.classNames.has('aay-video-only'), true);
  }
});

test('retired video events cannot change the active replacement playback state', () => {
  const p = playerPage();
  p.flush();
  const old = p.video;
  const next = p.replaceVideo();
  p.emit('loadstart', { target: next });
  p.flush();
  next.paused = false;
  next.trigger('play');
  p.flush();
  old.paused = true;
  old.ended = true;
  for (const event of ['pause', 'ended', 'loadedmetadata', 'timeupdate', 'emptied']) {
    old.trigger(event);
  }
  p.flush();
  assert.equal(next.paused, false, 'retired events must not pause the replacement');
  assert.equal(p.stateReports.at(-1).playing, true, 'media session must keep the active playback state');
});

test('PiP Next repairs the picture even if Chromium marks the page hidden', () => {
  const p = playerPage({ quality: true });
  let id = '86p7SP34qSc';
  p.player.getVideoData = () => ({ video_id: id });
  p.window.__aay.pip(true);
  p.flush();
  p.runIntervals();
  p.setRealHidden(true);
  id = 'newTrack987';
  const before = p.resizeEvents;
  p.runIntervals();
  assert.ok(p.resizeEvents > before, 'visible PiP cannot lose its surface watchdog');
  assert.equal(p.video.paused, false);
});

test('phone landscape fills the screen with the video without car behaviour', () => {
  const p = playerPage({ dom: watchPageDom() });
  p.window.__aay.land(true);
  assert.ok(p.classNames.has('aay-car'), 'video and controls fill the screen');
  assert.equal(p.window.__aay.isCar, false, 'car gestures, quality and background rules stay off');
  p.window.__aay.mini(true);
  assert.equal(p.classNames.has('aay-car'), false, 'the mini player never uses the fill layout');
  p.window.__aay.mini(false);
  assert.ok(p.classNames.has('aay-car'));
  p.window.__aay.land(false);
  assert.equal(p.classNames.has('aay-car'), false, 'rotating back restores the page');
  p.window.__aay.land(true);
  p.location.pathname = '/';
  p.window.__aay.land(true);
  assert.equal(p.classNames.has('aay-car'), false, 'only watch pages fill the screen');
});

function swipeDown(p, target) {
  const t = target || { closest: () => null };
  p.emit('touchstart', { touches: [{ clientX: 100, clientY: 50 }], target: t });
  p.emit('touchend', { changedTouches: [{ clientX: 105, clientY: 200 }], target: t });
}

test('landscape fill: swipe down anywhere asks native for the watch page step', () => {
  const p = playerPage({ dom: watchPageDom() });
  p.window.__aay.land(true);
  const before = p.miniRequests;
  swipeDown(p); // controls overlay target, not inside the video wrappers
  assert.equal(p.miniRequests, before + 1);
});

test('YouTube fullscreen: swipe down exits fullscreen instead of opening the mini player', () => {
  const p = playerPage();
  let exits = 0;
  p.document.fullscreenElement = {};
  p.document.exitFullscreen = () => { exits++; };
  const before = p.miniRequests;
  swipeDown(p);
  assert.equal(exits, 1);
  assert.equal(p.miniRequests, before, 'the watch page is shown first, like the YouTube app');
});

test('YouTube shown as paused while the video plays is told to play (centre button)', () => {
  const p = playerPage();
  let state = 2, plays = 0;
  const player = p.document.getElementById('movie_player') || {};
  player.getPlayerState = () => state;
  player.playVideo = () => { plays++; state = 1; };
  p.document.getElementById = (id) => (id === 'movie_player' ? player : null);
  p.video.paused = false;
  p.video.ended = false;
  p.video.readyState = 4;
  p.window.__aay.mini(true);
  p.runIntervals();
  assert.equal(plays, 1, 'player state resynced');
  state = 2;
  p.runIntervals();
  assert.equal(plays, 1, 'throttled');
  p.video.paused = true;
  p.window.__aay.mini(false);
});


test('blocked pause storms cannot reset player reconciliation cooldown', () => {
  const p = playerPage({ quality: true });
  p.flush();
  const player = p.document.getElementById('movie_player');
  let repairs = 0;
  player.getPlayerState = () => 2;
  player.playVideo = () => { repairs++; p.video.pause(); };
  p.window.__aay.mini(true);
  p.runIntervals();
  assert.equal(repairs, 1);
  for (let i = 0; i < 40; i++) {
    p.video.pause();
    p.advance(250);
    p.flush();
    p.runIntervals();
  }
  assert.equal(repairs, 1, 'blocked pauses cannot cause a Play repair storm');
  assert.equal(p.video.paused, false, 'audio continues playing');
  p.advance(2000);
  p.runIntervals();
  assert.equal(repairs, 2, 'repair remains available after cooldown');
});

test('phone center Play resumes after a previous explicit native Pause', () => {
  const p = playerPage();
  p.flush();
  p.runIntervals();
  p.window.__aay.cmd('pause');
  assert.equal(p.video.paused, true, 'a real native pause remains in effect');
  // The phone YouTube center overlay can be a generic div within #movie_player.
  // It must count as an explicit resume gesture when the video is paused.
  p.emit('pointerdown', {
    isTrusted: true,
    target: { closest: selector => selector.includes('#movie_player') ? {} : null },
  });
  p.video.play();
  p.video.trigger('play');
  assert.equal(p.video.paused, false, 'a trusted Play must not immediately be re-paused');
  p.runIntervals();
  assert.equal(p.video.paused, false, 'recovery watchdog must honor the resumed playback');
});

test('automatic codec selection never forces H.264, VP9 or AV1', () => {
  const VP9 = 'video/webm; codecs="vp09.00.40.08"';
  const AV1 = 'video/mp4; codecs="av01.0.08M.08"';
  const AVC = 'video/mp4; codecs="avc1.4d401f"';
  for (const old of ['h264', 'vp9', 'av1']) {
    const p = playerPage({ cfg: { videoCodec: old } });
    assert.equal(p.MediaSource.isTypeSupported(VP9), true);
    assert.equal(p.MediaSource.isTypeSupported(AV1), true);
    assert.equal(p.MediaSource.isTypeSupported(AVC), true);
    assert.equal(p.qualityStorage.get('yt-player-av1-pref'), undefined);
  }
});


test('8K stays available through the codec whose hardware decodes it', () => {
  const sized = (codec, w, h) => codec + '; width=' + w + '; height=' + h + '; framerate=30';
  const VP9 = 'video/webm; codecs="vp09.00.51.08"', AV1 = 'video/mp4; codecs="av01.0.16M.08"';
  const AVC = 'video/mp4; codecs="avc1.640033"';
  // Like this phone: VP9 hardware to 4K, AV1 hardware to 8K, H.264 to 4K.
  const p = playerPage({ cfg: { decodeCaps: { vp9: 2160, av1: 4320, h264: 2160 } } });
  const ms = p.MediaSource;
  assert.equal(ms.isTypeSupported(sized(VP9, 7680, 4320)), false, '8K VP9 froze: hidden');
  assert.equal(ms.isTypeSupported(sized(AV1, 7680, 4320)), true, '8K offered through AV1');
  assert.equal(ms.isTypeSupported(sized(VP9, 3840, 2160)), true);
  assert.equal(ms.isTypeSupported(sized(AVC, 1920, 1080)), true);
  assert.equal(ms.isTypeSupported(sized(VP9, 2160, 3840)), true, 'vertical 4K counts by its short side');
  assert.equal(ms.isTypeSupported(VP9), true, 'type without size is never blocked');
  assert.equal(ms.isTypeSupported('audio/webm; codecs="opus"'), true);

  // No AV1 hardware: software AV1 is hidden where H.264/VP9 hardware can decode.
  const sw = playerPage({ cfg: { decodeCaps: { vp9: 2160, av1: 0, h264: 1080 } } });
  assert.equal(sw.MediaSource.isTypeSupported(sized(AV1, 1920, 1080)), false);
  assert.equal(sw.MediaSource.isTypeSupported(sized(AV1, 2560, 1440)), false);
  assert.equal(sw.MediaSource.isTypeSupported(sized(VP9, 7680, 4320)), false, 'no 8K at all here');
  assert.equal(sw.MediaSource.isTypeSupported(sized(AVC, 1920, 1080)), true);
});

test('software VP9 and AV1 are blocked when a hardware fallback exists at the same size', () => {
  const vp9 = 'video/webm; codecs="vp09.00.40.08"';
  const av1 = 'video/mp4; codecs="av01.0.08M.08"';
  const avc = 'video/mp4; codecs="avc1.4d401f"';
  const sized = (codec, w, h, fps = 30) => codec + '; width=' + w + '; height=' + h + '; framerate=' + fps;
  const older = playerPage({ cfg: { decodeCaps: { vp9: 0, av1: 0, h264: 1080,
    vp9_60: 0, av1_60: 0, h264_60: 720 } } });
  assert.equal(older.MediaSource.isTypeSupported(sized(vp9, 1920, 1080)), false);
  assert.equal(older.MediaSource.isTypeSupported(sized(av1, 1920, 1080)), false);
  assert.equal(older.MediaSource.isTypeSupported(sized(avc, 1920, 1080)), true);
  assert.equal(older.MediaSource.isTypeSupported(sized(vp9, 1280, 720, 60)), false);
  assert.equal(older.MediaSource.isTypeSupported(sized(avc, 1280, 720, 60)), true);
  assert.equal(older.MediaSource.isTypeSupported(vp9), false, 'MIME-only VP9 must not offer software when H.264 hardware exists');
  assert.equal(older.MediaSource.isTypeSupported(av1), false, 'MIME-only AV1 must also avoid software');
  const softwareOnly = playerPage({ cfg: { decodeCaps: { vp9: 0, av1: 0, h264: 0 } } });
  assert.equal(softwareOnly.MediaSource.isTypeSupported(vp9), true, 'MIME-only software fallback remains when no hardware available');
  assert.equal(softwareOnly.MediaSource.isTypeSupported(sized(vp9, 1280, 720)), true,
    'software fallback allowed when no hardware codec covers the size');
  assert.equal(softwareOnly.MediaSource.isTypeSupported(sized(vp9, 1920, 1080)), true);
  assert.equal(softwareOnly.MediaSource.isTypeSupported(sized(vp9, 2560, 1440)), false);
});

test('Auto retains adaptive quality under thermal and mini or PiP ceilings', () => {
  const p = playerPage({ quality: true, cfg: { preferredQuality: 'auto' } });
  p.flush();
  p.window.__aay.cmd('pause'); // what waits is applied while nobody listens
  assert.deepEqual(p.qualityCalls.at(-1), ['tiny', 'hd1080']);
  p.window.__aay.thermal(3);
  assert.deepEqual(p.qualityCalls.at(-1), ['tiny', 'hd1080']);
  p.window.__aay.mini(true);
  assert.deepEqual(p.qualityCalls.at(-1), ['tiny', 'hd720']);
  p.window.__aay.mini(false);
  assert.deepEqual(p.qualityCalls.at(-1), ['tiny', 'hd1080']);
  p.window.__aay.thermal(0);
  assert.deepEqual(p.qualityCalls.at(-1), ['tiny', 'hd1080']);
  p.window.__aay.pip(true);
  assert.deepEqual(p.qualityCalls.at(-1), ['tiny', 'hd720']);
  p.window.__aay.pip(false);
  assert.deepEqual(p.qualityCalls.at(-1), ['tiny', 'hd1080']);
});

test('Auto ends in the car at what its screen can show', () => {
  const inCar = (width, height, cfg) => {
    const p = playerPage({ quality: true, noVideo: true, car: true, cfg: { preferredQuality: 'auto', ...cfg } });
    p.window.innerWidth = width; p.window.innerHeight = height;
    p.window.__aay.applyQuality();
    return p.qualityCalls.at(-1);
  };
  assert.deepEqual(inCar(1280, 613), ['tiny', 'hd720']);
  assert.deepEqual(inCar(800, 480), ['tiny', 'hd720'], '720p at least');
  assert.deepEqual(inCar(1920, 1080), ['tiny', 'hd1080']);
  assert.deepEqual(inCar(2560, 1440), ['tiny', 'hd1440']);
  assert.deepEqual(inCar(2560, 1440, { thermal: 3 }), ['tiny', 'hd1080'], 'a hot phone goes lower');
  assert.deepEqual(inCar(1280, 613, { preferredQuality: 'hd1080' }), ['hd1080', 'hd1080'], 'a chosen quality stays');
  const phone = playerPage({ quality: true, noVideo: true, cfg: { preferredQuality: 'auto' } });
  phone.window.__aay.applyQuality();
  assert.deepEqual(phone.qualityCalls.at(-1), ['tiny', 'hd1080']);
});

test('without Smart Song Mode, each song in the car\'s music mode is limited once as it loads, and never loaded again for it', () => {
  const p = playerPage({ quality: true, carSound: true, cfg: { preferredQuality: 'auto', smartSongMode: false } });
  p.window.innerWidth = 1280; p.window.innerHeight = 613;
  p.video.trigger('loadedmetadata');
  p.flush();
  assert.deepEqual(p.qualityCalls, [['tiny', 'hd720']]);
  p.window.__aay.cmd('pause');
  p.window.__aay.applyQuality();
  p.runIntervals();
  assert.equal(p.qualityCalls.length, 1);
  p.window.__aay.cmd('play');
  p.location.search = '?v=nextCarSong'; p.location.href = 'https://m.youtube.com/watch?v=nextCarSong'; p.video.currentTime = 0;
  p.emitWindow('loadstart', { target: p.video });
  p.video.trigger('loadedmetadata');
  p.emitWindow('playing', { target: p.video });
  p.advance(1000); p.flush();
  p.runIntervals();
  assert.deepEqual(p.qualityCalls.slice(1), [['tiny', 'hd720']], 'the next song too');
  p.window.__aay.car(true); p.window.__aay.audioMode(false, false); p.flush();
  assert.equal(p.qualityCalls.length, 2, 'the way back to the picture keeps the stream');
});

test('captured media loadstart binds a new video immediately without DOM ticks', () => {
  const p = playerPage({ noVideo: true });
  const next = new p.video.constructor();
  next.tagName = 'VIDEO';
  assert.equal(next.events.has('play'), false);
  p.emit('loadstart', { target: next });
  assert.equal(next.events.has('play'), true);
  assert.equal(next.events.has('ended'), true);
  const before = next.events.get('play').length;
  p.emit('emptied', { target: next });
  assert.equal(next.events.get('play').length, before, 'same video never double binds');
  p.emit('play', { target: next });
  next.trigger('play');
  assert.ok(p.stateReports.length > 0 || next.events.has('pause'), 'new video is ready to report state');
});

test('settings button anchors quality choice when YouTube uses unknown sheet markup', () => {
  const p = playerPage({ quality: true, currentQuality: 'hd720' });
  p.flush();
  const button = { tagName: 'BUTTON', textContent: '',
    closest(sel) { return sel.includes('player-settings-icon') ? this : null; } };
  const unmarked = label => ({ tagName: 'DIV', textContent: label, parentElement: null,
    closest: () => null, getAttribute: () => null });
  p.emit('click', { isTrusted: true, target: unmarked('2160p') });
  assert.equal(p.selectedQualities.length, 0, 'arbitrary resolution text cannot save quality');
  p.emit('click', { isTrusted: true, target: button });
  assert.equal(p.selectedQualities.length, 0, 'settings button is not itself a quality selection');
  p.emit('click', { isTrusted: true, target: unmarked('2160p') });
  assert.equal(p.selectedQualities.at(-1), 'hd2160');
  assert.equal(JSON.parse(p.qualityStorage.get('yt-player-quality')).data, 'hd2160');
  p.emit('click', { isTrusted: true, target: unmarked('1080p') });
  assert.equal(p.selectedQualities.at(-1), 'hd2160', 'settings tap window ends after selection');
});

function overloadPage(quality, cfg) {
  const p = playerPage({ quality: true, currentQuality: quality, cfg: cfg || {} });
  p.window.__aay.config && p.window.__aay.config({ preferredQuality: quality });
  p.flush();
  return p;
}
function badWindow(p, kind) {
  if (kind === 'stall') { p.video.buffered = { length: 1, end: () => p.video.currentTime + 60 }; }
  p.advance(9000);
  p.runIntervals();
}

test('overload: a sustained decoder stall steps down one tier; one bad window does not', () => {
  const p = overloadPage('hd2160');
  p.video.buffered = { length: 1, end: () => 80 };
  p.runIntervals();                       // first sample
  badWindow(p, 'stall');
  assert.notDeepEqual(p.qualityCalls.at(-1), ['hd1440', 'hd1440'], 'isolated spike ignored');
  badWindow(p, 'stall');
  assert.deepEqual(p.qualityCalls.at(-1), ['hd1440', 'hd1440'], 'sustained: 4K -> 1440p');
  assert.equal(p.qualityStorage.get('aay-max-smooth-h'), '1440', 'remembered without native caps');
});

test('overload: buffering from the network (nothing buffered) never lowers quality', () => {
  const p = overloadPage('hd2160');
  p.video.buffered = { length: 1, end: () => p.video.currentTime + 0.5 };
  p.runIntervals();
  for (let i = 0; i < 4; i++) { p.advance(9000); p.runIntervals(); }
  assert.deepEqual(p.qualityCalls.at(-1), ['hd2160', 'hd2160']);
});

test('overload: sustained frame dropping steps down gradually with a cooldown, floor 720p', () => {
  const p = overloadPage('hd2160');
  let f = 0, d = 0;
  p.video.getVideoPlaybackQuality = () => ({ totalVideoFrames: f, droppedVideoFrames: d });
  const drop = () => { f += 300; d += 240; p.video.currentTime += 9; p.advance(9000); p.runIntervals(); };
  p.runIntervals();
  drop(); drop();
  assert.deepEqual(p.qualityCalls.at(-1), ['hd1440', 'hd1440']);
  p.player.setCurrentQuality('hd1440');
  drop(); drop();
  assert.deepEqual(p.qualityCalls.at(-1), ['hd1440', 'hd1440'], 'cooldown: no second step within 60 s');
  for (let i = 0; i < 6; i++) drop();
  assert.deepEqual(p.qualityCalls.at(-1), ['hd1080', 'hd1080'], 'then the next tier');
  p.player.setCurrentQuality('hd720');
  for (let i = 0; i < 20; i++) drop();
  assert.notDeepEqual(p.qualityCalls.at(-1), ['medium', 'medium'], 'never below 720p');
});

test('overload: stable playback raises the limit again; preference untouched', () => {
  const p = overloadPage('hd2160', { decodeCaps: { vp9: 4320, av1: 4320, h264: 2160 } });
  let f = 0, d = 0;
  p.video.getVideoPlaybackQuality = () => ({ totalVideoFrames: f, droppedVideoFrames: d });
  p.runIntervals();
  for (let i = 0; i < 2; i++) { f += 300; d += 240; p.video.currentTime += 9; p.advance(9000); p.runIntervals(); }
  assert.deepEqual(p.qualityCalls.at(-1), ['hd1440', 'hd1440']);
  assert.equal(p.qualityStorage.has('aay-max-smooth-h'), false, 'native caps: session only');
  p.player.setCurrentQuality('hd1440');
  for (let i = 0; i < 25; i++) { f += 300; p.video.currentTime += 9; p.advance(9000); p.runIntervals(); }
  assert.deepEqual(p.qualityCalls.at(-1), ['hd1440', 'hd1440'], 'not in the middle of the sound');
  p.window.__aay.cmd('pause'); // what waits is applied while nobody listens
  p.window.__aay.applyQuality();
  assert.deepEqual(p.qualityCalls.at(-1), ['hd2160', 'hd2160'], 'back to the saved 4K after 3 min clean');
});

test('thermal: severe heat caps at 1080p and cooling restores the saved quality', () => {
  const p = overloadPage('hd2160');
  assert.deepEqual(p.qualityCalls.at(-1), ['hd2160', 'hd2160']);
  p.window.__aay.thermal(3);
  assert.deepEqual(p.qualityCalls.at(-1), ['hd1080', 'hd1080']);
  p.window.__aay.thermal(1);
  p.window.__aay.cmd('pause'); // what waits is applied while nobody listens
  p.window.__aay.applyQuality();
  assert.deepEqual(p.qualityCalls.at(-1), ['hd2160', 'hd2160']);
  const hot = overloadPage('hd2160', { thermal: 4 });
  assert.deepEqual(hot.qualityCalls.at(-1), ['hd1080', 'hd1080'], 'already hot at page start');
});

test('decoder gate: 60 fps and HDR use their own hardware limits', () => {
  const ty = (c, w, h, fps) => c + '; width=' + w + '; height=' + h + '; framerate=' + fps;
  const VP9 = 'video/webm; codecs="vp09.00.51.08"', VP9HDR = 'video/webm; codecs="vp09.02.51.10.01.09.16.09.00"';
  const AV1 = 'video/mp4; codecs="av01.0.16M.08"', AV1HDR = 'video/mp4; codecs="av01.0.16M.10.0.110.09.16.09.0"';
  const p = playerPage({ cfg: { decodeCaps: { vp9: 2160, vp9_60: 1440, vp9_hdr: 0, av1: 4320, av1_60: 2160, av1_hdr: 1, h264: 1080, h264_60: 1080 } } });
  const ms = p.MediaSource;
  assert.equal(ms.isTypeSupported(ty(VP9, 3840, 2160, 30)), true);
  assert.equal(ms.isTypeSupported(ty(VP9, 3840, 2160, 60)), false, '4K60 VP9 above its 60 fps limit');
  assert.equal(ms.isTypeSupported(ty(AV1, 7680, 4320, 30)), true, '8K30 AV1 kept');
  assert.equal(ms.isTypeSupported(ty(AV1, 7680, 4320, 60)), false, '8K60 AV1 above its 60 fps limit');
  assert.equal(ms.isTypeSupported(ty(AV1, 3840, 2160, 60)), true);
  assert.equal(ms.isTypeSupported(ty(VP9HDR, 1920, 1080, 30)), false, 'no 10-bit VP9 decoder: HDR VP9 hidden');
  assert.equal(ms.isTypeSupported(ty(AV1HDR, 3840, 2160, 30)), true, 'HDR through AV1 instead');
});

test('hidden page sends progress less often but play/pause changes at once', () => {
  const p = playerPage();
  p.flush();
  p.window.__aay.setBg(true);
  p.video.trigger('timeupdate'); // first heartbeat
  p.flush();
  const n = p.stateReports.length;
  for (let i = 0; i < 4; i++) { p.advance(1500); p.video.currentTime += 1.5; p.video.trigger('timeupdate'); p.flush(); }
  assert.equal(p.stateReports.length, n, 'no 1.4 s heartbeat while hidden');
  p.advance(10000); p.video.trigger('timeupdate'); p.flush();
  assert.equal(p.stateReports.length, n + 1, '10 s heartbeat');
  p.video.paused = true; p.video.trigger('timeupdate');
  assert.equal(p.stateReports.at(-1).playing, false, 'state change is immediate');
});

function sheetOption(label) {
  const sheet = { tagName: 'DIV', textContent: 'Quality for current video ' + label, parentElement: null,
    matches: (sel) => sel.includes('#bottom-sheet'), getAttribute: () => null };
  const row = { tagName: 'DIV', textContent: label, parentElement: sheet, matches: () => false, getAttribute: () => null };
  const text = { tagName: 'DIV', textContent: label, parentElement: row, matches: () => false, getAttribute: () => null,
    closest(sel) { if (sel.includes('#bottom-sheet')) return sheet; return null; } };
  return text;
}

test('quality pick in the new mobile bottom sheet (plain divs) is saved', () => {
  const p = playerPage({ quality: true });
  p.flush();
  p.emit('click', { target: sheetOption('2160p (4K)') });
  p.flush();
  assert.deepEqual(p.selectedQualities.at(-1), 'hd2160');
});

test('unidentified quality change after a tap never overwrites the saved maximum', () => {
  const p = playerPage({ quality: true, currentQuality: 'hd720' });
  p.flush();
  p.advance(4000);                        // well after our own last range change
  const before = p.qualityCalls.length;
  // An unrecognised quality-sheet row still identifies a deliberate menu tap.
  p.emit('click', { isTrusted: true, target: sheetOption('Higher picture quality') });
  assert.equal(p.window.__aay.qualityTapVideo, '86p7SP34qSc');
  p.player.setCurrentQuality('hd2160');   // YouTube switched after the user's sheet tap
  p.emit('emptied', { target: p.video });   // capture listeners on document
  p.emit('loadstart', { target: p.video });
  assert.equal(p.qualityCalls.length, before, 'do not interrupt an in-progress quality switch');
  p.flush();
  assert.equal(p.selectedQualities.length, 0, 'lower or higher observed tier is not explicit user intent');
  assert.equal(p.window.__aay.__cfg().preferredQuality || 'hd720', 'hd720',
    'only an exact menu selection is allowed to change the saved maximum');
});

test('unrelated taps never save adaptive quality changes', () => {
  const p = playerPage({ quality: true, currentQuality: 'hd720' });
  p.flush();
  p.advance(4000);
  const n = p.selectedQualities.length;
  p.emit('click', { isTrusted: true, target: { tagName: 'DIV', textContent: 'random video tap',
    getAttribute: () => null, closest: () => null } });
  p.player.setCurrentQuality('hd2160');
  p.emit('emptied', { target: p.video });
  p.flush();
  assert.equal(p.selectedQualities.length, n, 'adaptive quality change is not a saved manual choice');
  assert.deepEqual(p.qualityCalls.at(-1), ['hd720', 'hd720'], 'saved resolution is restored');
});

test('same-video reload WITHOUT a recent tap still restores the saved quality', () => {
  const p = playerPage({ quality: true, currentQuality: 'hd2160' });
  p.flush();
  p.advance(10000);
  p.emit('emptied', { target: p.video });
  assert.deepEqual(p.qualityCalls.at(-1), ['hd720', 'hd720'], 'YouTube picked 4K on its own: saved 720p restored');
});

test('YouTube writing its own saved pick is adopted; our own writes are not', () => {
  const p = playerPage({ quality: true });
  p.flush();
  const n = p.selectedQualities.length;
  p.window.__aay.config && p.window.__aay.config({ preferredQuality: 'hd720' });
  assert.equal(p.selectedQualities.length, n, 'own config write ignored');
  if (typeof p.window.Storage === 'function' && p.window.localStorage instanceof p.window.Storage) {
    p.window.localStorage.setItem('yt-player-quality', JSON.stringify({ data: JSON.stringify({ quality: 1440, previousQuality: 720 }) }));
    p.flush();
    assert.equal(p.selectedQualities.at(-1), 'hd1440');
  }
});

test('menu labels with suffixes parse', () => {
  const p = playerPage({ quality: true });
  p.flush();
  const opt = (label) => ({ tagName: 'BUTTON', textContent: label, getAttribute: () => null,
    closest(sel) { return sel.includes('[role="option"]') ? this : null; } });
  p.emit('click', { target: opt('2160p60 HDR Premium') });
  assert.equal(p.selectedQualities.at(-1), 'hd2160');
  p.emit('click', { target: opt('Higher picture quality') });
  assert.equal(p.selectedQualities.at(-1), 'hd2160', 'preset rows are not tiers');
});

test('navigation diagnostics redact queries, video identifiers and fragments', () => {
  const start = source.indexOf('  function logRoute(url) {');
  const end = source.indexOf('\n  }', start) + 4;
  assert.ok(start >= 0 && end > start, 'route-only log formatter exists');
  const sandbox = { URL, location: { href: 'https://m.youtube.com/watch?v=secret' } };
  vm.runInNewContext(source.slice(start, end), sandbox);
  assert.equal(sandbox.logRoute('https://m.youtube.com/watch?v=private-id&token=secret#frag'),
    'https://m.youtube.com/watch');
  assert.equal(sandbox.logRoute('/shorts/private-id?si=secret'), 'https://m.youtube.com/shorts');
  assert.equal(sandbox.logRoute('/results?search_query=private+search'), 'https://m.youtube.com/results');
  assert.equal(sandbox.logRoute(null), '[none]');
  assert.match(source, /opening route: ' \+ logRoute\(href\)/);
  assert.match(source, /page change ' \+ logRoute\(url\)/);
  assert.match(source, /link ' \+ logRoute\(a\.getAttribute\('href'\)\)/);
});


test('auto quality obeys thermal cap and returns to adaptive when cooled', () => {
  const p = playerPage({ quality: true, currentQuality: 'hd2160' });
  p.window.__aay.config({ preferredQuality: 'auto' });
  p.flush();
  p.window.__aay.thermal(3);
  assert.deepEqual(p.qualityCalls.at(-1), ['tiny', 'hd1080'], 'Auto may adapt below thermal cap');
  p.window.__aay.cmd('pause'); // what waits is applied while nobody listens
  p.window.__aay.thermal(0);
  assert.deepEqual(p.qualityCalls.at(-1), ['tiny', 'hd1080'], 'cooling restores the full adaptive quality range');
});

test('performance diagnostics aggregate playback counters without personal data', () => {
  const p = playerPage({ quality: true, currentQuality: 'hd720' });
  p.flush();
  p.window.__aay.mini(true);
  p.window.__aay.mini(true); // duplicate must not resize the video surface again
  p.emit('loadstart', { target: p.video });
  p.advance(30000);
  p.runIntervals();
  assert.equal(p.perfReports.length, 1);
  const perf = p.perfReports[0];
  assert.equal(perf.sec, 30);
  assert.equal(perf.layout, 1, 'duplicate mini mode does not trigger surface re-layout');
  assert.equal(perf.sourceLoads, 1);
  assert.equal(perf.width, 1920);
  assert.equal(perf.height, 1080);
  assert.equal(perf.tier, 'hd720');
  assert.equal('videoId' in perf, false);
  assert.equal('url' in perf, false);
  assert.equal('rendererCpuPct' in perf, false, 'JavaScript cannot claim renderer CPU measurements');
});

test('paused video produces no periodic performance bridge reports', () => {
  const p = playerPage({ quality: true });
  p.video.paused = true;
  p.advance(30000);
  p.runIntervals();
  assert.equal(p.perfReports.length, 0);
});


test('saved 1080p is a maximum, a 720p-only video plays 720p and next 1080p video restores it', () => {
  const p = playerPage({ quality: true, cfg: { preferredQuality: 'hd1080' } });
  p.player.getAvailableQualityLevels = () => ['hd720', 'large', 'medium', 'small'];
  p.window.__aay.applyQuality();
  p.flush();
  assert.deepEqual(p.qualityCalls.at(-1), ['hd720', 'hd720']);
  assert.equal(p.window.__aay.__cfg().preferredQuality, 'hd1080');
  assert.equal(p.selectedQualities.length, 0, 'lower offered resolution is never adopted as default');
  p.player.getAvailableQualityLevels = () => ['hd1080', 'hd720', 'medium'];
  nextVideo(p);
  assert.deepEqual(p.qualityCalls.at(-1), ['hd1080', 'hd1080']);
  assert.equal(p.window.__aay.__cfg().preferredQuality, 'hd1080');
});

test('2160p preference remains the maximum after a lower-only video and PiP cap', () => {
  const p = playerPage({ quality: true, cfg: { preferredQuality: 'hd2160' } });
  p.player.getAvailableQualityLevels = () => ['hd720', 'large', 'medium'];
  p.window.__aay.applyQuality();
  p.window.__aay.cmd('pause'); // what waits is applied while nobody listens
  assert.deepEqual(p.qualityCalls.at(-1), ['hd720', 'hd720']);
  p.window.__aay.pip(true);
  assert.equal(p.window.__aay.__cfg().preferredQuality, 'hd2160');
  p.window.__aay.pip(false);
  p.player.getAvailableQualityLevels = () => ['hd2160', 'hd1080', 'hd720'];
  nextVideo(p);
  assert.deepEqual(p.qualityCalls.at(-1), ['hd2160', 'hd2160']);
  assert.equal(p.selectedQualities.length, 0);
});

test('a stale YouTube Play button pauses genuinely playing video and respects user intent', () => {
  const p = playerPage({ quality: true });
  p.flush();
  p.player.getPlayerState = () => 2; // YouTube thinks paused; media still playing
  const paused = [];
  p.window.AAYNative.userPause = () => paused.push('pause');
  const target = { tagName: 'BUTTON', closest(sel) {
    return sel.includes('.ytp-play-button') ? this : null;
  } };
  const calls = [];
  const e = { target, isTrusted: true,
    preventDefault() { calls.push('prevent'); },
    stopImmediatePropagation() { calls.push('stop'); } };
  p.emit('click', e);
  assert.equal(p.video.paused, true);
  assert.deepEqual(calls, ['prevent', 'stop']);
  assert.equal(paused.length, 1);
  p.runIntervals();
  assert.equal(p.video.paused, true, 'watchdog never undoes explicit Pause');
});

test('ordinary player pause gesture is not swallowed when player state is consistent', () => {
  const p = playerPage({ quality: true });
  p.flush();
  p.player.getPlayerState = () => 1; // playing
  const target = { tagName: 'BUTTON', closest(sel) {
    return sel.includes('.ytp-play-button') ? this : null;
  } };
  let swallowed = false;
  p.emit('click', { target, isTrusted: true,
    preventDefault() { swallowed = true; },
    stopImmediatePropagation() { swallowed = true; } });
  assert.equal(swallowed, false);
});

test('expanding a playing mini player resumes a pause caused by surface resize', () => {
  const p = playerPage();
  p.flush();
  p.window.__aay.mini(true);
  p.flush();
  assert.equal(p.video.paused, false);
  p.window.__aay.mini(false); // intent recorded while still playing
  p.video.paused = true;      // a Chromium resize interrupted playback
  p.flush();
  assert.equal(p.video.paused, false, 'video must continue after mini expands');
  assert.equal(p.window.__aay.isMini, false);
});

test('expanding a user-paused mini player must not autoplay', () => {
  const p = playerPage();
  p.flush();
  p.window.__aay.mini(true);
  p.window.__aay.cmd('pause');
  assert.equal(p.video.paused, true);
  p.window.__aay.mini(false);
  p.flush();
  assert.equal(p.video.paused, true, 'explicit Pause is authoritative');
});

test('user Pause after mini expansion cancels deferred recovery', () => {
  const p = playerPage();
  p.flush();
  p.window.__aay.mini(true);
  p.window.__aay.mini(false);
  p.window.__aay.cmd('pause');
  p.flush();
  assert.equal(p.video.paused, true);
});

test('mini expansion respects other-media audio focus hold', () => {
  const p = playerPage();
  p.flush();
  p.window.__aay.mini(true);
  p.window.__aay.mini(false);
  p.window.__aay.mediaHold(true);
  p.video.paused = true;
  p.flush();
  assert.equal(p.video.paused, true, 'do not steal focus from another app');
});

test('re-entering mini cancels outdated full-player recovery callbacks', () => {
  const p = playerPage();
  p.flush();
  p.window.__aay.mini(true);
  p.window.__aay.mini(false);
  p.window.__aay.mini(true);
  p.video.paused = true;
  p.flush();
  assert.equal(p.video.paused, true, 'an old expand callback must not restart mini playback');
});

test('tapping a playlist video auto-plays the newly navigated watch item', () => {
  const p = playerPage();
  p.flush();
  p.window.__aay.cmd('pause'); // previous video had been paused deliberately
  assert.equal(p.video.paused, true);
  const link = { href: 'https://m.youtube.com/watch?v=newPlaylistVideo&list=PLtest',
    getAttribute() { return '/watch?v=newPlaylistVideo&list=PLtest'; } };
  p.emit('click', { isTrusted: true, target: {
    tagName: 'A',
    closest(selector) {
      if (selector === 'a[href]') return link;
      if (selector.includes('ytm-playlist-panel-video-renderer')) return {};
      return null;
    },
  } });
  // A click alone must not restart the previously paused video.
  assert.equal(p.video.paused, true);
  p.location.search = '?v=newPlaylistVideo&list=PLtest';
  p.location.href = 'https://m.youtube.com/watch?v=newPlaylistVideo&list=PLtest';
  p.emitWindow('yt-navigate-finish', {});
  p.video.trigger('loadedmetadata');
  assert.equal(p.video.paused, false, 'selected playlist video must play without another tap');
});

test('playlist selection does not override Pause pressed while next track loads', () => {
  const p = playerPage();
  p.flush();
  const link = { href: 'https://m.youtube.com/watch?v=nextPlaylistItem',
    getAttribute() { return '/watch?v=nextPlaylistItem'; } };
  p.emit('click', { isTrusted: true, target: {
    tagName: 'A', closest(selector) {
      return selector === 'a[href]' ? link : null;
    },
  } });
  p.window.__aay.cmd('pause');
  p.location.search = '?v=nextPlaylistItem';
  p.emitWindow('yt-navigate-finish', {});
  p.video.trigger('loadedmetadata');
  p.flush();
  assert.equal(p.video.paused, true, 'explicit Pause cancels pending playlist autoplay');
});

test('an unrelated tap or same-video navigation never starts a paused video', () => {
  const p = playerPage();
  p.flush();
  p.window.__aay.cmd('pause');
  p.emit('click', { isTrusted: true, target: { tagName: 'DIV', closest: () => null } });
  p.emitWindow('yt-navigate-finish', {});
  p.video.trigger('loadedmetadata');
  assert.equal(p.video.paused, true);
  const link = { href: p.location.href, getAttribute() { return '/watch?v=86p7SP34qSc'; } };
  p.emit('click', { isTrusted: true, target: { tagName: 'A',
    closest(selector) { return selector === 'a[href]' ? link : null; },
  } });
  p.emitWindow('yt-navigate-finish', {});
  assert.equal(p.video.paused, true, 'reselecting same route is not a new video');
});

test('document restore does not force a second seek when YouTube restores the timestamp', () => {
  const p = playerPage(); p.flush();
  p.video.currentTime = 0; p.video.readyState = 1;
  p.window.__aay.restoreAt('86p7SP34qSc', 145.5);
  p.video.currentTime = 146;
  p.advance(1100); p.flush();
  assert.equal(p.video.currentTime, 146);
});

test('adaptive performance level sets primary quality ceilings and keeps Auto adaptive', () => {
  const p = playerPage({ quality: true, cfg: { preferredQuality: 'auto' } });
  p.flush();
  p.window.__aay.cmd('pause'); // what waits is applied while nobody listens
  assert.deepEqual(p.qualityCalls.at(-1), ['tiny', 'hd1080']);
  const calls = p.qualityCalls.length;
  p.window.__aay.perfLevel(1);
  assert.equal(p.qualityCalls.length, calls, 'elevated changes no quality');
  p.window.__aay.perfLevel(2);
  assert.deepEqual(p.qualityCalls.at(-1), ['tiny', 'hd1080']);
  p.window.__aay.perfLevel(3);
  assert.deepEqual(p.qualityCalls.at(-1), ['tiny', 'hd720']);
  const severe = p.qualityCalls.length;
  p.window.__aay.perfLevel(3);
  assert.equal(p.qualityCalls.length, severe, 'repeated level never switches quality again');
  p.window.__aay.perfLevel(2);
  assert.deepEqual(p.qualityCalls.at(-1), ['tiny', 'hd1080']);
  p.window.__aay.perfLevel(0);
  assert.deepEqual(p.qualityCalls.at(-1), ['tiny', 'hd1080']);
});

test('adaptive ceiling never raises a lower saved quality', () => {
  const p = playerPage({ quality: true, cfg: { preferredQuality: 'large' } });
  p.flush();
  const before = p.qualityCalls.at(-1);
  p.window.__aay.perfLevel(3);
  assert.deepEqual(p.qualityCalls.at(-1), before);
});

test('page mutation observer is suspended while hidden and restored when visible', () => {
  const p = playerPage();
  p.flush();
  const page = p.observers.find((o) => o.target === p.document.documentElement);
  assert.ok(page, 'document observer exists');
  assert.equal(page.active, true);
  p.window.__aay.setBg(true);
  assert.equal(page.active, false, 'hidden page builds no mutation records');
  assert.equal(p.window.__aay.pageObserved(), false);
  p.window.__aay.setBg(false);
  assert.equal(page.active, true);
  assert.equal(p.window.__aay.pageObserved(), true);
});

test('unchanged state is not sent across the bridge again within 15 s', () => {
  const p = playerPage();
  p.flush();
  p.video.paused = true;
  p.video.trigger('pause');
  p.flush();
  const sent = p.stateReports.length;
  p.video.trigger('pause');
  p.flush();
  assert.equal(p.stateReports.length, sent, 'duplicate state suppressed');
  p.advance(16000);
  p.video.trigger('pause');
  p.flush();
  assert.equal(p.stateReports.length, sent + 1, 'heartbeat after the repeat window');
  p.video.paused = false;
  p.video.trigger('play');
  p.flush();
  assert.equal(p.stateReports.at(-1).playing, true, 'a change is sent at once');
});

test('diagnostics report decoded, presented frames and stall estimates', () => {
  const p = playerPage();
  p.flush();
  p.advance(31000);
  p.runIntervals();
  const r = p.perfReports.at(-1);
  assert.ok(r, 'a playing page reports a diagnostics window');
  for (const key of ['decoded', 'presentedEst', 'displayed', 'bufferEvents', 'bufferMs', 'clockStallMs', 'dupReports', 'observed', 'level'])
    assert.ok(key in r, key);
  assert.ok(r.presentedEst <= r.decoded);
});

test('a stalled lyrics clock is sampled once, not every 250 ms', () => {
  const p = playerPage();
  p.window.__aay.lyricsSync(true);
  p.video.readyState = 2;
  p.runIntervals();
  const n = p.lyricReports.length;
  p.runIntervals();
  p.runIntervals();
  assert.equal(p.lyricReports.length, n, 'unchanged buffering sample is not resent');
  p.video.readyState = 4;
  p.runIntervals();
  assert.equal(p.lyricReports.length, n + 1, 'moving clock reports again');
});

test('diagnostics separate a silent clock stall from buffering and read displayed frames once per window', () => {
  const p = playerPage();
  let rvfc = 0, presented = 1000;
  p.video.requestVideoFrameCallback = (cb) => { rvfc++; cb(0, { presentedFrames: presented }); };
  p.flush();
  p.advance(31000);
  p.runIntervals(); // first window: baseline clock, one frame callback
  // Clock frozen while claiming enough data (readyState 4, no 'waiting').
  presented = 1600;
  p.advance(31000);
  p.runIntervals();
  const stalled = p.perfReports.at(-1);
  assert.ok(stalled.clockStallMs >= 30000, 'silent clock stall counted');
  assert.equal(stalled.bufferMs, 0, 'not counted as buffering');
  assert.equal(stalled.displayed, -1, 'no second compositor reading yet');
  // Moving clock: no stall; displayed = frames between the last two compositor readings.
  p.video.currentTime += 31;
  p.advance(31000);
  p.runIntervals();
  assert.equal(p.perfReports.at(-1).clockStallMs, 0);
  assert.equal(p.perfReports.at(-1).displayed, 600, 'compositor-presented frames between readings');
  // The next video begins at 0 again: a smaller time is no stall.
  p.video.currentTime = 3;
  p.advance(31000);
  p.runIntervals();
  assert.equal(p.perfReports.at(-1).clockStallMs, 0);
  // Buffering: readyState < 3 is buffering, never a clock stall.
  p.video.readyState = 2;
  p.video.trigger('waiting');
  p.advance(31000);
  p.runIntervals();
  const buffering = p.perfReports.at(-1);
  assert.equal(buffering.clockStallMs, 0);
  assert.ok(buffering.bufferMs >= 30000);
  assert.ok(rvfc <= 5, 'one frame callback per window, never per frame');
});

test('at most one outstanding frame callback; a new video element cancels and invalidates it', () => {
  const p = playerPage();
  const requested = [], cancelled = [];
  let next = 1;
  const neverFires = (video) => {
    video.requestVideoFrameCallback = () => { const h = next++; requested.push(h); return h; };
    video.cancelVideoFrameCallback = (h) => cancelled.push(h);
  };
  neverFires(p.video); // e.g. hidden video: the compositor never presents a frame
  p.flush();
  for (let i = 0; i < 4; i++) { p.advance(31000); p.runIntervals(); }
  assert.equal(requested.length, 1, 'no pile-up across windows');
  // Element replaced: the old request is cancelled, old readings are not reused.
  const fresh = p.replaceVideo();
  fresh.currentTime = 5;
  let presented = 50;
  fresh.requestVideoFrameCallback = (cb) => { const h = next++; requested.push(h); cb(0, { presentedFrames: presented }); return h; };
  p.advance(31000); p.runIntervals();
  assert.deepEqual(cancelled, [1]);
  assert.equal(p.perfReports.at(-1).displayed, -1, 'obsolete samples invalidated');
  presented = 80;
  p.advance(31000); p.runIntervals();
  presented = 140;
  p.advance(31000); p.runIntervals();
  assert.equal(p.perfReports.at(-1).displayed, 30, 'new element readings only');
});




test('the user\'s Play ends an other-media hold at once (one press), automatic Play still waits', () => {
  const p = playerPage({ quality: true });
  p.flush();
  p.window.__aay.mediaHold(true);
  assert.equal(p.video.paused, true);
  p.window.__aay.cmd('play'); // app recovery
  assert.equal(p.video.paused, true, 'automatic Play respects the hold');
  p.window.__aay.cmd('play', 'user'); // notification / car / headset / app button
  assert.equal(p.video.paused, false, 'one user press resumes');
  // YouTube's late play event no longer re-pauses: the hold is over.
  p.video.trigger('play');
  assert.equal(p.video.paused, false);
  p.runIntervals();
  assert.equal(p.video.paused, false, 'watchdogs do not pause again');
});

test('a play the user just tapped in the page is not paused again by a hold', () => {
  const p = playerPage();
  p.flush();
  p.window.__aay.mediaHold(true);
  p.window.__aay.cmd('play', 'user');
  p.window.__aay.mediaHold(true); // a later hold (e.g. still-reported output)
  p.window.__aay.cmd('play', 'user');
  p.video.paused = false;
  p.video.trigger('play');
  assert.equal(p.video.paused, false);
});

test('offline: no resume attempts are spent; the connection\'s return resumes at the last position', () => {
  const p = playerPage();
  p.flush();
  p.video.currentTime = 95;
  p.video.trigger('timeupdate');
  p.flush();
  p.window.__aay.network(false);
  // YouTube's error resets the element and pauses it.
  p.video.currentTime = 0;
  p.video.paused = true;
  p.video.trigger('pause');
  let plays = 0;
  const origPlay = p.video.play.bind(p.video);
  p.video.play = () => { plays++; return origPlay(); };
  p.advance(30000);
  p.runIntervals();
  assert.equal(plays, 0, 'no futile retries while offline');
  assert.equal(p.video.paused, true);
  const r = p.window.__aay.recoverNetwork(-1);
  assert.match(r, /^resumed@95/);
  assert.equal(p.video.currentTime, 95, 'same video, same place');
  assert.equal(p.video.paused, false);
  assert.equal(p.window.__aay.recoverNetwork(-1), 'recent', 'one recovery per reconnect');
});

test('network recovery keeps an explicit user pause and reloads a player that gave up', () => {
  const p = playerPage();
  p.flush();
  p.window.__aay.cmd('pause');
  assert.equal(p.window.__aay.recoverNetwork(50), 'user-paused');
  assert.equal(p.video.paused, true);

  const q = playerPage({ quality: true });
  q.flush();
  const player = q.document.getElementById('movie_player');
  const loads = [];
  player.loadVideoById = (o) => loads.push(o);
  q.video.error = { code: 2 }; // MEDIA_ERR_NETWORK
  q.video.paused = true;
  const r = q.window.__aay.recoverNetwork(123.4);
  assert.equal(r, 'reloaded@123');
  assert.equal(loads.length, 1);
  assert.equal(loads[0].videoId, '86p7SP34qSc');
  assert.equal(loads[0].startSeconds, 123);
});

test('after a lost connection the video goes on where it was, not where a hidden page last reported it', () => {
  const start = (lastReport, played) => {
    const p = playerPage({ quality: true });
    p.flush();
    const loads = [];
    p.document.getElementById('movie_player').loadVideoById = (o) => loads.push(o);
    p.video.currentTime = played;
    p.video.trigger('timeupdate');
    p.video.error = { code: 2 };
    p.video.paused = true;
    p.window.__aay.recoverNetwork(lastReport);
    return loads[0].startSeconds;
  };
  assert.equal(start(100, 109.5), 109);
  assert.equal(start(100, 100), 100);
  assert.equal(start(100, 20), 100, 'a page that starts anew knows less than the app');
});

test('starved playback is nudged to fetch again after reconnect', () => {
  const p = playerPage();
  p.flush();
  p.video.readyState = 2;
  assert.equal(p.window.__aay.recoverNetwork(-1), 'nudged');
});

test('leaving the mini player repairs YouTube\'s stale centre Play icon promptly', () => {
  const p = playerPage({ quality: true });
  p.flush();
  const player = p.document.getElementById('movie_player');
  let repairs = 0;
  player.getPlayerState = () => 2; // YouTube thinks paused
  player.playVideo = () => { repairs++; };
  player.getPlayerState(); // video element is playing
  p.window.__aay.mini(true);
  p.flush();
  const before = repairs;
  p.window.__aay.mini(false);
  p.flush();
  assert.ok(repairs > before, 'icon reconciled on return to full player');
});


test('mini expansion repairs a late stale state despite a recent watchdog repair', () => {
  const p = playerPage({ quality: true });
  p.flush();
  const player = p.player;
  let state = 2, repairs = 0;
  player.getPlayerState = () => state;
  player.playVideo = () => { repairs++; state = 1; };
  p.window.__aay.mini(true);
  p.flush();
  p.runIntervals();
  assert.equal(state, 1);
  const before = repairs;
  // Full-size geometry changes can invalidate the player after the first repair.
  player.setSize = () => { state = 2; };
  player.getBoundingClientRect = () => ({ width: 320, height: 180 });
  p.window.__aay.mini(false);
  p.flush();
  assert.equal(state, 1, 'the late resize must not leave a Play icon');
  assert.ok(repairs > before && repairs <= before + 3, 'bounded transition repairs');
  assert.equal(p.video.paused, false);
  assert.equal(p.video.currentTime, 20);
});

test('mini icon reconciliation respects Pause and superseded transitions', () => {
  for (const [reason, cancel] of [
    ['user pause', p => p.window.__aay.cmd('pause')],
    ['audio focus', p => p.window.__aay.mediaHold(true)],
    ['new mini transition', p => p.window.__aay.mini(true)],
    ['new video route', p => {
      // The fixture uses a plain object rather than a real Location, so both
      // properties must change together; urlId() parses href, not search.
      p.location.search = '?v=anotherVideo';
      p.location.href = 'https://m.youtube.com/watch?v=anotherVideo';
    }],
  ]) {
    const p = playerPage({ quality: true });
    p.flush();
    const player = p.player;
    let state = 2, repairs = 0;
    player.getPlayerState = () => state;
    player.playVideo = () => { repairs++; state = 1; };
    p.window.__aay.mini(true);
    p.flush();
    p.runIntervals();
    p.window.__aay.mini(false);
    cancel(p);
    state = 2;
    const before = repairs;
    p.flush();
    assert.equal(repairs, before, 'no delayed repair after ' + reason);
  }
});


test('decoder overload does not inherit bad windows after a video or counter reset', () => {
  for (const reset of ['route', 'element', 'counters', 'seek']) {
    const p = overloadPage('hd2160');
    let v = p.video, f = 1000, d = 100;
    const install = () => { v.getVideoPlaybackQuality = () => ({ totalVideoFrames: f, droppedVideoFrames: d }); };
    install(); p.runIntervals();
    f += 300; d += 240; v.currentTime += 9; p.advance(9000); p.runIntervals();
    if (reset === 'route') { p.location.search = '?v=newVideo'; p.location.href = 'https://m.youtube.com/watch?v=newVideo'; }
    if (reset === 'element') { v = p.replaceVideo(); install(); }
    if (reset === 'counters') { f = 0; d = 0; }
    if (reset === 'seek') { v.trigger('seeked'); }
    p.advance(9000); p.runIntervals(); // fresh baseline
    f += 300; d += 240; v.currentTime += 9; p.advance(9000); p.runIntervals();
    assert.notDeepEqual(p.qualityCalls.at(-1), ['hd1440', 'hd1440'], reset + ': old bad sample discarded');
    f += 300; d += 240; v.currentTime += 9; p.advance(9000); p.runIntervals();
    assert.deepEqual(p.qualityCalls.at(-1), ['hd1440', 'hd1440'], reset + ': sustained new overload still handled');
  }
});

test('mobile centre icon tracks actual media even when YouTube reports playing', () => {
  const p = playerPage({ quality: true }); p.flush();
  p.player.getPlayerState = () => 1;
  p.window.__aay.mini(true); p.window.__aay.mini(false); p.flush();
  assert.ok(p.classNames.has('aay-center-transport'));
  assert.ok(p.classNames.has('aay-center-playing'));
  const target = { closest: selector => selector.includes('player-control-play-pause-icon') ? target : null,
    matches: selector => selector.includes('player-control-play-pause-icon') };
  let stopped = false;
  p.emit('click', { target, isTrusted: true, preventDefault() {}, stopImmediatePropagation() { stopped = true; } });
  assert.ok(stopped); assert.ok(p.video.paused); assert.ok(!p.classNames.has('aay-center-playing'));
  p.emit('click', { target, isTrusted: true, preventDefault() {}, stopImmediatePropagation() {} });
  assert.equal(p.video.paused, false); assert.ok(p.classNames.has('aay-center-playing'));
});




test('non-transport menu click is never intercepted as mobile center', () => {
  const p = playerPage({ quality: true }); p.flush();
  const menu = { tagName: 'BUTTON', textContent: '720p', matches: () => false,
    getAttribute: () => null, closest: sel => sel.includes('[role="option"]') ? menu : null };
  let stopped = false;
  p.emit('click', { target: menu, isTrusted: true, preventDefault() {}, stopImmediatePropagation() { stopped = true; } });
  assert.equal(stopped, false); assert.equal(p.video.paused, false);
});






test('foreground web-only return tolerates transient page pause, but a real Pause stays paused', () => {
  const p = playerPage();
  p.flush();
  const a = p.window.__aay;
  a.setBg(true); a.audioMode(false, true);
  a.setBg(false); a.audioMode(false, false);
  p.video.pause();
  assert.equal(p.video.paused, false, 'non-user pause during foreground reattach is ignored');
  a.cmd('pause');
  p.advance(200);
  p.flush();
  assert.equal(p.video.paused, true, 'real controls still win');
});

test('foreground web-only return does not take audio back from another player', () => {
  const p = playerPage({ otherMedia: { active: true } });
  p.flush();
  const a = p.window.__aay;
  a.setBg(true); a.audioMode(false, true);
  // A Chromium focus pause never passed through the overriden HTML pause method.
  p.video.paused = true;
  a.setBg(false); a.audioMode(false, false);
  p.advance(200);
  p.flush();
  assert.equal(p.video.paused, true);
});

test('contradictory frame estimates and hidden samples never drive drop throttling', () => {
  const p = playerPage({quality:true});
  let frames = 0, dropped = 0, displayed = 0;
  p.video.getVideoPlaybackQuality = () => ({totalVideoFrames:frames,droppedVideoFrames:dropped});
  p.video.requestVideoFrameCallback = cb => { cb(0,{presentedFrames:displayed}); return 1; };
  p.flush();
  function windowSample(d, shown) {
    frames += 1800; dropped += d; displayed += shown; p.video.currentTime += 30;
    p.advance(30000); p.runIntervals();
    return p.perfReports.at(-1);
  }
  windowSample(0,1800); // baseline
  windowSample(800,1800); // raw 44%, compositor contradicts
  const conflict = windowSample(800,1800);
  assert.equal(conflict.droppedPct,44);
  assert.equal(conflict.dropPolicyPct,-1);
  windowSample(900,900);
  assert.equal(windowSample(900,900).dropPolicyPct,50);
  p.window.__aay.setBg(true); p.window.__aay.audioMode(false,true);
  assert.equal(windowSample(900,900).dropPolicyPct,-1);
  const fresh = p.replaceVideo();
  fresh.getVideoPlaybackQuality = () => ({totalVideoFrames:99999,droppedVideoFrames:9999});
  p.advance(30000); p.runIntervals();
  assert.equal(p.perfReports.at(-1).dropPolicyPct,-1);
});

test('PiP: frames decoded but never composited rebuild the video layer once (black PiP)', () => {
  const p = playerPage();
  let frames = 100, t = 10, requests = 0;
  p.video.paused = false;
  p.video.getVideoPlaybackQuality = () => ({ totalVideoFrames: frames, droppedVideoFrames: 0 });
  Object.defineProperty(p.video, 'currentTime', { get: () => t, set: () => {}, configurable: true });
  p.video.requestVideoFrameCallback = () => { requests++; return requests; }; // the compositor never presents
  p.video.cancelVideoFrameCallback = () => {};
  p.window.__aay.pip(true);
  for (let k = 0; k < 4; k++) { frames += 50; t += 2; p.runIntervals(); }
  // One request, two missed checks -> rebuild, then a fresh single request: never a pile-up.
  assert.equal(requests, 2, 'one outstanding frame callback at a time');
  assert.equal(p.window.__aay.perf().paintRecoveries, 1, 'video layer rebuilt once (6 s cooldown)');
  p.flush();
});

test('PiP: composited frames never trigger a rebuild', () => {
  const p = playerPage();
  let frames = 100, t = 10, requests = 0;
  p.video.paused = false;
  p.video.getVideoPlaybackQuality = () => ({ totalVideoFrames: frames, droppedVideoFrames: 0 });
  Object.defineProperty(p.video, 'currentTime', { get: () => t, set: () => {}, configurable: true });
  p.video.requestVideoFrameCallback = (cb) => { requests++; cb(0, { presentedFrames: requests }); return requests; };
  p.window.__aay.pip(true);
  const before = p.window.__aay.perf().paintRecoveries;
  for (let k = 0; k < 6; k++) { frames += 50; t += 2; p.runIntervals(); }
  assert.equal(p.window.__aay.perf().paintRecoveries, before);
  assert.ok(requests >= 5, 'checked every interval');
});

test('mini player: the watch-page placeholder never covers the video (black mini player)', () => {
  const p = playerPage({ dom: watchPageDom() });
  p.flush();
  p.window.__aay.mini(true);
  const n = p.domNodes;
  assert.equal(n.placeholder.classList.contains('aay-small-off'), true, 'placeholder made invisible');
  assert.equal(n.container.classList.contains('aay-small-off'), false, 'player container keeps the video');
  assert.equal(n.moviePlayer.classList.contains('aay-small-off'), false);
  const css = p.styleElements.map((s) => s.textContent || '').join('');
  assert.match(css, /html\.aay-video-only \.aay-small-off,html\.aay-video-only \.aay-small-cover\{visibility:hidden!important/);
  p.window.__aay.mini(false);
  p.flush();
  assert.equal(n.placeholder.classList.contains('aay-small-off'), false, 'full player restores the page');
});

test('PiP: a page element covering the video centre is hidden, the player itself never', () => {
  const p = playerPage({ dom: watchPageDom() });
  p.flush();
  const n = p.domNodes;
  let hit = n.watch;
  p.document.elementFromPoint = () => hit;
  p.window.__aay.pip(true);
  p.runIntervals();
  assert.equal(n.watch.classList.contains('aay-small-cover'), true);
  assert.equal(p.window.__aay.perf().smallCovers >= 1, true);
  hit = n.videoBox; // YouTube's own overlays inside the player stay untouched
  n.watch.classList.remove('aay-small-cover');
  p.video.closest = () => n.moviePlayer;
  p.runIntervals();
  assert.equal(n.videoBox.classList.contains('aay-small-cover'), false);
  assert.equal(n.watch.classList.contains('aay-small-cover'), false);
  p.window.__aay.pip(false);
  p.flush();
});

test('the app is told where the video is, once for every place, and never the place in a small window', () => {
  const p = playerPage({ size: [448, 947] });
  let at = { left: 0, top: 48, width: 448, height: 252 };
  p.video.getBoundingClientRect = () => at;
  p.flush();
  assert.deepEqual(p.places, [[0, 48, 448, 252, 448, 947]]);
  p.emitWindow('scroll', {}); p.flush();
  assert.equal(p.places.length, 1, 'nothing new, nothing said');
  at = { left: 0, top: 0, width: 448, height: 252 }; // scrolled: YouTube's header is gone
  p.emitWindow('scroll', {}); p.flush();
  assert.deepEqual(p.places.at(-1), [0, 0, 448, 252, 448, 947]);

  // Android makes the window small before the app hears of it, and tells the app of the way back too early.
  p.resizeTo(240, 135);
  at = { left: 0, top: 0, width: 240, height: 135 };
  p.emitWindow('resize', {}); p.flush();
  p.window.__aay.pip(true); p.flush();
  p.window.__aay.pip(false); p.emitWindow('resize', {}); p.flush();
  assert.equal(p.places.length, 2, 'the floating window itself is no place to start from');
  p.resizeTo(448, 947);
  at = { left: 0, top: 48, width: 448, height: 252 };
  p.emitWindow('resize', {}); p.flush();
  assert.deepEqual(p.places.at(-1), [0, 48, 448, 252, 448, 947]);
});

test('no place is told from the mini player, the car or a page without a video', () => {
  const quiet = (options, act) => {
    const p = playerPage({ size: [448, 947], ...options });
    if (act) act(p);
    p.flush();
    return p.places.length;
  };
  assert.equal(quiet({}, p => p.window.__aay.mini(true)), 0);
  assert.equal(quiet({ car: true }), 0);
  assert.equal(quiet({ browse: true }), 0);
  assert.equal(quiet({}, p => { p.location.pathname = '/results'; }), 0);
});

test('a small window shows only the video from its first layout, without a word from the app', () => {
  const css = playerPage().styleElements.map((s) => s.textContent || '').join('');
  const at = css.indexOf('@media (max-width:420px) and (max-height:260px){');
  assert.ok(at >= 0);
  const small = css.slice(at);
  assert.match(small, /html:not\(\.aay-car\) \.player-container:has\(video\.html5-main-video\)/);
  assert.match(small, /\.player-placeholder:not\(:has\(video\.html5-main-video\)\)\{visibility:hidden!important/);
  assert.match(small, /html:not\(\.aay-car\) video\.html5-main-video\{position:absolute!important;inset:0!important/);
  const browse = playerPage({ browse: true }).styleElements.map((s) => s.textContent || '').join('');
  assert.doesNotMatch(browse, /@media \(max-width:420px\)/);
});

test('YouTube\'s buttons, their shade and the loading sign are not seen in a small window', () => {
  const css = playerPage().styleElements.map((s) => s.textContent || '').join('');
  for (const root of ['html.aay-video-only', 'html:not(.aay-car)', 'html.aay-leaving'])
    assert.ok(css.includes(root + ' :where(#player-control-container,ytm-custom-control,.player-controls-background,#movie_player .ytp-spinner)'), root);
});

test('the buttons go when Android begins the move, and come back if it was given up', () => {
  const p = playerPage({ size: [448, 947] });
  p.flush();
  p.window.__aay.leaving();
  assert.equal(p.classNames.has('aay-leaving'), true);
  p.flush(); // no floating window came
  assert.equal(p.classNames.has('aay-leaving'), false);
  p.window.__aay.leaving();
  p.window.__aay.pip(true);
  assert.equal(p.classNames.has('aay-leaving'), false);
});

test('several layers over the small picture all go, also beside its middle', () => {
  const p = playerPage({ dom: watchPageDom() });
  p.flush();
  const n = p.domNodes;
  const inMiddle = [n.watch, n.placeholder], seen = (e) => !e.classList.contains('aay-small-cover');
  p.document.elementFromPoint = (x, y) => (x === 160 && y === 90 ? inMiddle : [n.controls]).find(seen) || p.video;
  p.window.__aay.pip(true);
  for (const e of [n.watch, n.placeholder, n.controls]) assert.equal(seen(e), false);
});

test('foreground quality source reload (mini player) also defers other-media judgement', () => {
  const other = { active: true };
  const p = playerPage({quality: true, currentQuality: 'hd720', cfg:{backgroundPlay:true, preferredQuality:'hd720'}, otherMedia:other});
  p.flush();
  p.runIntervals(); p.flush();
  const before = p.qualityCalls.length;
  p.window.__aay.config({preferredQuality:'medium'}); p.runIntervals(); p.flush();
  assert.ok(p.qualityCalls.length > before, 'quality changed while visible');
  p.video.paused = true; p.video.readyState = 1; p.video.trigger('emptied');
  p.advance(1000); p.window.__aay.checkBackgroundPlayback(); p.flush();
  assert.ok(p.stateReports.at(-1).qualityReloadMs > 0, 'source reload reported to native');
});

test('browse page never loads a media stream (feed previews opened a hardware decoder)', () => {
  const p = playerPage({ browse: true });
  p.flush();
  p.video.src = 'blob:https://m.youtube.com/preview';
  assert.equal(p.video.src, '', 'stream not attached');
  p.video.srcObject = {};
  assert.equal(p.video.srcObject, null);
  assert.doesNotThrow(() => p.video.load());
  assert.equal(p.window.__aay.browseBlockedLoads(), 2);
});

test('player page still loads its stream', () => {
  const p = playerPage();
  p.flush();
  p.video.src = 'blob:https://m.youtube.com/main';
  assert.equal(p.video.src, 'blob:https://m.youtube.com/main');
  assert.equal(p.window.__aay.browseBlockedLoads, undefined);
});

test('steady lyrics are sampled every 2 s, and any jump within 250 ms', () => {
  const p = playerPage();
  p.window.__aay.lyricsSync(true);
  const run = (ms, step = 250) => {
    for (let t = 0; t < ms; t += step) {
      p.advance(step);
      if (!p.video.paused) p.video.currentTime += step / 1000 * p.video.playbackRate;
      p.runIntervals();
    }
  };
  let n = p.lyricReports.length;
  run(10000);
  assert.equal(p.lyricReports.length - n, 5, 'the app moves the position on by itself');
  n = p.lyricReports.length;
  p.video.currentTime += 30;
  run(250);
  assert.equal(p.lyricReports.length, n + 1, 'a seek goes out with the next check');
  p.video.playbackRate = 1.5;
  run(250);
  assert.equal(p.lyricReports.length, n + 2, 'so does another speed');
  p.window.__aay.lyricsSync(false);
  p.window.__aay.lyricsSync(true);
  assert.equal(p.lyricReports.length, n + 3, 'reopened lyrics start with a sample');
});

test('a page nobody sees paints nothing, and is back before it is shown', () => {
  const p = playerPage();
  p.flush();
  const css = p.styleElements.map((e) => e.textContent).join('');
  assert.ok(css.includes('html.aay-unseen body,html.aay-unseen video{visibility:hidden!important}'));
  assert.equal(p.classNames.has('aay-unseen'), false);
  p.window.__aay.setBg(true);
  assert.equal(p.classNames.has('aay-unseen'), true);
  p.window.__aay.setBg(false);
  assert.equal(p.classNames.has('aay-unseen'), false);
  // Picture in picture and the car show the player although the app itself is hidden.
  p.window.__aay.setBg(true);
  p.window.__aay.pip(true);
  assert.equal(p.classNames.has('aay-unseen'), false);
  p.window.__aay.pip(false);
  assert.equal(p.classNames.has('aay-unseen'), true);
  p.window.__aay.car(true);
  assert.equal(p.classNames.has('aay-unseen'), false);
});

test('a touch always brings the page back', () => {
  const p = playerPage();
  p.flush();
  p.window.__aay.setBg(true);
  p.emitWindow('pointerdown', { isPrimary: true });
  assert.equal(p.classNames.has('aay-unseen'), false);
});

test('the picture is dropped only for a playing, unseen video after a real tap', () => {
  const p = playerPage({ cfg: { smartSongMode: false } });
  const a = p.window.__aay;
  p.flush();
  p.video.paused = false;
  p.video.readyState = 4;
  p.navigator.userActivation = { isActive: false };
  assert.equal(a.unseenReady(), 'seen');
  a.setBg(true);
  p.video.paused = true;
  assert.equal(a.unseenReady(), 'paused');
  p.video.paused = false;
  p.video.readyState = 1;
  assert.equal(a.unseenReady(), 'loading');
  p.video.readyState = 4;
  assert.equal(a.unseenReady(), 'ok');
  // The app's own tap reaches no listener of the page and does not bring the page back.
  assert.equal(p.emitWindow('pointerdown', { isPrimary: true }), false);
  assert.equal(p.classNames.has('aay-unseen'), true);
  assert.equal(a.unseenGo(), 'tap not counted');
  p.navigator.userActivation.isActive = true;
  assert.equal(a.unseenGo(), 'ok');
  a.setBg(false);
  assert.equal(a.unseenReady(), 'seen');
});

test('the browser\'s own pause while hiding the picture is answered once, a user pause never', () => {
  const p = playerPage({ cfg: { smartSongMode: false } });
  const a = p.window.__aay;
  p.flush();
  p.navigator.userActivation = { isActive: true };
  p.video.paused = false;
  p.video.readyState = 4;
  p.video.currentSrc = 'blob:one';
  a.setBg(true);
  let plays = 0;
  p.video.play = () => { plays++; p.video.paused = false; return Promise.resolve(); };
  const pausedByBrowser = () => { p.video.paused = true; p.emitWindow('pause', { target: p.video }); };
  assert.equal(a.unseenReady(), 'ok');
  assert.equal(a.unseenGo(), 'ok');
  assert.equal(a.unseenWorks(), 'stuck', 'the position must have moved');
  pausedByBrowser();
  assert.equal(plays, 1);
  pausedByBrowser();
  assert.equal(plays, 1, 'no fight with the browser');
  assert.equal(a.unseenWorks(), 'paused');
  p.video.paused = false;
  p.video.currentTime += 2;
  assert.equal(a.unseenWorks(), 'ok');
  p.video.currentSrc = 'blob:two';
  assert.equal(a.unseenWorks(), 'new stream', 'a reload is no failure');
});

function hiding(p) {
  const a = p.window.__aay;
  a.config({ smartSongMode: false }); // legacy decoder-stop behavior, without Smart Song's continuity guarantee
  p.flush();
  a.audioMode(false, true); // sound in the background, as after the screen went off
  a.setBg(true);
  p.navigator.userActivation = { isActive: true };
  p.video.paused = false;
  p.video.readyState = 4;
  p.flush();
  a.unseenReady();
  assert.equal(a.unseenGo(), 'ok');
}

test('YouTube hears nothing of the pause and the play that hide the picture', () => {
  const p = playerPage({ quality: true });
  p.video.play = () => { p.video.paused = false; return Promise.resolve(); };
  hiding(p);
  p.video.paused = true; // the browser
  assert.equal(p.emitWindow('pause', { target: p.video }), false, 'kept from the page');
  assert.equal(p.video.paused, false, 'and answered at once');
  for (const type of ['play', 'waiting', 'playing']) assert.equal(p.emitWindow(type, { target: p.video }), false, type);
  assert.equal(p.emitWindow('pause', { target: {} }), true, 'another video is not touched');
  p.advance(2100);
  assert.equal(p.emitWindow('playing', { target: p.video }), true, 'only around that moment');
});

// A hidden video that has played on for a while; tick() is one of its position reports.
function steady(options) {
  const p = playerPage(options);
  p.video.buffered = { length: 1, start: () => 0, end: () => p.video.currentTime + p.ahead };
  p.ahead = 40;
  p.tick = () => { p.advance(250); p.video.currentTime += 0.25; return p.emitWindow('timeupdate', { target: p.video }); };
  p.heard = (seconds) => { let n = 0; for (let i = 0; i < seconds * 4; i++) if (p.tick()) n++; return n; };
  hiding(p);
  p.setRealHidden(true);
  p.advance(2100);
  return p;
}

test('a hidden video that plays steadily tells YouTube its position once a second', () => {
  const p = steady();
  assert.equal(p.heard(15), 60, 'every step at first');
  const n = p.heard(20);
  assert.ok(n >= 19 && n <= 22, String(n));
  assert.equal(p.window.__aay.resting(), true);
  assert.equal(p.emitWindow('timeupdate', { target: {} }), true, 'another video is not touched');
  p.window.__aay.setBg(false);
  assert.equal(p.heard(30), 120, 'every step for a page that is seen');
});

test('anything that may need a quick answer gives YouTube every position again', () => {
  for (const [name, change] of Object.entries({
    pause: (p) => p.emitWindow('pause', { target: p.video }),
    seek: (p) => p.emitWindow('seeking', { target: p.video }),
    'new stream': (p) => p.emitWindow('loadstart', { target: p.video }),
    command: (p) => p.window.__aay.cmd('next'),
    'seen again': (p) => p.setRealHidden(false),
    'near the end': (p) => { p.video.currentTime = p.video.duration - 15; },
    'little loaded': (p) => { p.ahead = 4; },
    paused: (p) => { p.video.paused = true; },
  })) {
    const p = steady();
    p.heard(17);
    assert.equal(p.window.__aay.resting(), true, name);
    change(p);
    assert.equal(p.heard(5), 20, name);
  }
});

test('a page whose sound stopped twice is left alone', () => {
  const p = steady();
  for (let i = 0; i < 2; i++) {
    p.heard(17);
    assert.equal(p.window.__aay.resting(), true);
    p.emitWindow('waiting', { target: p.video });
  }
  assert.equal(p.heard(40), 160);
});

test('a page that is seen, or first measured by a test build, hears every position', () => {
  const p = playerPage();
  p.flush();
  p.video.buffered = { length: 1, start: () => 0, end: () => 200 };
  for (let i = 0; i < 100; i++) { p.advance(250); assert.equal(p.emitWindow('timeupdate', { target: p.video }), true); }
  const q = steady();
  q.window.__aayMeter = { plain: true };
  assert.equal(q.heard(30), 120);
  q.window.__aayMeter.plain = false;
  q.heard(15);
  assert.ok(q.heard(20) < 23);
});

test('a stream YouTube loads again for a playing video plays on by itself', () => {
  const start = () => {
    const p = playerPage({ quality: true });
    p.flush();
    p.video.currentTime = 30;
    p.video.trigger('timeupdate');
    p.emitWindow('timeupdate', { target: p.video });
    p.plays = 0;
    p.video.play = () => { p.plays++; p.video.paused = false; return Promise.resolve(); };
    p.reload = () => {
      p.video.paused = true; p.video.readyState = 0; p.video.currentTime = 0;
      p.emitWindow('loadstart', { target: p.video });
      p.video.trigger('loadstart');
      p.video.readyState = 4;
      p.emitWindow('canplay', { target: p.video });
      p.flush();
    };
    return p;
  };
  let p = start();
  p.reload();
  assert.ok(p.plays >= 1);
  assert.ok(p.video.currentTime >= 29, 'where it was, not from the start');
  p = start();
  p.window.__aay.cmd('pause');
  p.plays = 0;
  p.reload();
  assert.equal(p.plays, 0, 'a video the user paused stays paused');
  p = start();
  p.window.__aay.mediaHold(true);
  p.reload();
  assert.equal(p.plays, 0, 'not over another app');
  p = start();
  p.advance(60000);
  p.reload();
  assert.equal(p.plays, 0, 'not long after it last played');
});

test('coming back does not ask YouTube for the same quality again', () => {
  const p = playerPage({ quality: true, cfg: { preferredQuality: 'hd720' } });
  const a = p.window.__aay;
  p.flush();
  const asked = p.qualityCalls.length;
  assert.ok(asked > 0);
  for (let i = 0; i < 3; i++) {
    a.setBg(true); a.audioMode(false, true); p.flush();
    a.setBg(false); a.audioMode(false, false); p.flush();
  }
  assert.equal(p.qualityCalls.length, asked);
});

test('a page the browser believes hidden is shown to it before the watchdog plays', () => {
  const p = playerPage();
  const a = p.window.__aay;
  p.flush();
  a.setBg(true);
  a.checkBackgroundPlayback();
  p.setRealHidden(true);
  p.video.paused = true;
  p.advance(20000);
  let shownFirst = null;
  p.video.play = () => { shownFirst = p.newStreams > 0; p.video.paused = false; return Promise.resolve(); };
  a.checkBackgroundPlayback();
  assert.equal(p.newStreams, 1);
  p.flush();
  assert.equal(shownFirst, true);
});

test('with Keep watching off, YouTube may ask', () => {
  const p = playerPage({ quality: true, cfg: { autoContinue: false } });
  p.flush();
  p.window._lact = 5;
  p.advance(61000);
  p.window.__aay.checkBackgroundPlayback();
  assert.equal(p.window._lact, 5);
});

test('the question whether somebody is still watching is prevented, and answered if it comes', () => {
  const p = playerPage({ quality: true });
  const a = p.window.__aay;
  p.flush();
  p.window._lact = 5;
  p.advance(61000);
  a.checkBackgroundPlayback();
  assert.equal(p.window._lact, 1_061_000, 'YouTube sees that somebody listens');
  // The dialog as on a phone: no known element, only its words and its button.
  let clicks = 0;
  const dialog = { textContent: 'Video paused. Continue watching?Yes', parentElement: null };
  const yes = { textContent: ' Yes ', parentElement: { textContent: 'Yes', parentElement: dialog }, click() { clicks++; } };
  const other = { textContent: 'OK', parentElement: { textContent: 'x'.repeat(500) + 'continue watching', parentElement: null }, click() { clicks += 100; } };
  const all = p.document.querySelectorAll.bind(p.document);
  p.document.querySelectorAll = (s) => s.startsWith('button') ? [other, yes] : all(s);
  a.setBg(true); a.setBg(false);
  p.flush();
  assert.ok(clicks >= 1 && clicks < 100, String(clicks));
  clicks = 0;
  p.video.paused = true;
  p.advance(20000);
  a.checkBackgroundPlayback();
  assert.equal(clicks, 1, 'also in the background, where it stopped the sound');
  assert.equal(p.video.paused, false);
  clicks = 0;
  a.cmd('pause');
  a.setBg(true); a.setBg(false);
  p.flush();
  assert.equal(clicks, 0, 'a user who paused is not answered for');
});

test('a video that started unseen keeps its stream on return and gets its quality at the next pause', () => {
  const p = playerPage({ quality: true, cfg: { preferredQuality: 'hd720' } });
  const a = p.window.__aay;
  p.flush();
  let id = 'unseen00001', plays = 'large';
  p.player.getVideoData = () => ({ video_id: id, title: 'x', author: 'y' });
  p.player.getPlaybackQuality = () => plays;
  p.player.getAvailableQualityLevels = () => ['hd720', 'large', 'tiny'];
  p.emitWindow('loadstart', { target: p.video });
  p.emitWindow('playing', { target: p.video });
  p.advance(5000);
  const asked = p.qualityCalls.length;
  a.setBg(true); a.audioMode(false, true); p.flush();
  a.setBg(false); a.audioMode(false, false); p.flush();
  assert.equal(p.qualityCalls.length, asked, 'no new stream on the way back');
  p.video.paused = true;
  p.emitWindow('pause', { target: p.video });
  p.flush();
  assert.equal(p.qualityCalls.length, asked, 'a pause nobody asked for changes nothing');
  a.cmd('pause');
  p.emitWindow('pause', { target: p.video });
  p.flush();
  assert.deepEqual(p.qualityCalls.slice(asked), [['hd720', 'hd720']]);
  p.emitWindow('pause', { target: p.video });
  p.flush();
  assert.equal(p.qualityCalls.length, asked + 1, 'once per video');
});

test('a player that still thinks it is paused after play() gets the events it waits for', () => {
  const p = playerPage({ quality: true });
  p.flush();
  let state = 2;
  const events = [];
  p.player.getPlayerState = () => state;
  p.player.playVideo = () => {};
  p.video.dispatchEvent = (e) => { events.push(e.type); if (e.type === 'playing') state = 1; };
  p.window.__aay.setBg(true); p.window.__aay.setBg(false);
  p.flush();
  assert.deepEqual(events.slice(0, 2), ['play', 'playing']);
  assert.equal(events.length, 2, 'once is enough');
});

test('a video that really stays paused is no secret', () => {
  const p = playerPage({ quality: true });
  p.video.play = () => Promise.reject(new Error('NotAllowedError'));
  hiding(p);
  p.video.paused = true;
  assert.equal(p.emitWindow('pause', { target: p.video }), true);
  const user = playerPage({ quality: true });
  hiding(user);
  user.window.__aay.cmd('pause');
  assert.equal(user.video.paused, true);
  assert.equal(user.emitWindow('pause', { target: user.video }), true, 'nor is a pause of your own');
  assert.equal(user.video.paused, true);
});

test('YouTube believing in a pause in the background is put right, without a loop', () => {
  const p = playerPage({ quality: true });
  const a = p.window.__aay;
  p.flush();
  a.audioMode(false, true);
  a.setBg(true);
  p.video.paused = false;
  p.video.readyState = 4;
  p.flush();
  let state = 2, asked = 0;
  p.player.getPlayerState = () => state;
  p.player.playVideo = () => { asked++; p.video.pause(); }; // some builds pause first
  const storm = () => { for (let i = 0; i < 10; i++) p.video.pause(); p.advance(500); p.flush(); };
  storm(); storm(); storm();
  assert.equal(p.video.paused, false, 'the sound goes on');
  assert.equal(asked, 1, 'once, not for every ignored pause');
  p.advance(13000);
  storm();
  assert.equal(asked, 2, 'and again when it did not help');
  state = 1;
  p.advance(13000);
  storm();
  assert.equal(asked, 2);
});

test('a stream that just started is hidden only when the browser can stop its decoder', () => {
  const p = playerPage({ cfg: { smartSongMode: false } });
  const a = p.window.__aay;
  p.flush();
  a.setBg(true);
  p.video.paused = false;
  p.video.readyState = 4;
  assert.equal(a.unseenReady(), 'ok', 'a stream that played before');
  p.emitWindow('loadstart', { target: p.video });
  p.advance(3000); // loading
  p.emitWindow('playing', { target: p.video });
  assert.equal(a.unseenReady(), 'just started');
  p.advance(7000);
  p.emitWindow('playing', { target: p.video }); // after a short wait for data
  assert.equal(a.unseenReady(), 'just started');
  p.advance(1100);
  assert.equal(a.unseenReady(), 'ok');
});

test('after a call the browser plays on by itself, and nothing here stops it again', () => {
  const p = playerPage({ quality: true });
  const a = p.window.__aay;
  p.video.paused = false;
  p.video.readyState = 4;
  p.flush();
  p.video.paused = true; // Android took the sound
  p.video.trigger('pause');
  a.mediaHold(true);
  p.advance(6000);
  p.video.paused = false; // and gave it back: no script called play()
  p.video.trigger('play');
  assert.equal(p.video.paused, false);
  p.flush();
  assert.equal(p.stateReports.at(-1).playing, true, 'the app learns it at once');
  let state = 2, asked = 0; // YouTube still believes in the pause
  p.player.getPlayerState = () => state;
  p.player.playVideo = () => { asked++; state = 1; };
  p.video.pause();
  assert.equal(p.video.paused, false, 'its pause at the next tick is dropped');
  p.advance(500); p.flush();
  assert.ok(asked >= 1);
  a.cmd('pause');
  assert.equal(p.video.paused, true, 'your own Pause still counts');
});

test('a play() of the page does not take the sound from another app', () => {
  const p = playerPage({ quality: true });
  const a = p.window.__aay;
  p.video.paused = false;
  p.flush();
  p.video.paused = true;
  p.video.trigger('pause');
  a.mediaHold(true);
  p.advance(6000);
  p.video.play();
  p.video.trigger('play');
  assert.equal(p.video.paused, true);
});

// The middle button after coming back while the video plays.
for (const [from, leave, back] of [
  ['another app or the screen off', a => a.setBg(true), a => a.setBg(false)],
  ['picture in picture', a => a.pip(true), a => a.pip(false)],
  ['the mini player', a => a.mini(true), a => a.mini(false)],
  ['the mini player behind another app', a => { a.mini(true); a.setBg(true); }, a => { a.setBg(false); a.mini(false); }],
]) test('no loading sign stays over a playing video after ' + from, () => {
  const p = playerPage({ quality: true });
  const a = p.window.__aay;
  p.video.paused = false;
  p.video.readyState = 4;
  p.flush();
  leave(a);
  p.advance(20000);
  let state = 3, told = 0, asked = 0; // 3: YouTube's player still says it is loading
  p.player.getPlayerState = () => state;
  p.player.playVideo = () => { asked++; };
  p.video.dispatchEvent = e => { assert.equal(e.type, 'playing'); told++; state = 1; };
  let at = 40;
  Object.defineProperty(p.video, 'currentTime', { get: () => at += 0.01, set: x => { at = x; }, configurable: true });
  back(a);
  for (let i = 0; i < 5; i++) { p.advance(500); p.flush(); }
  assert.equal(state, 1);
  assert.equal(told, 1);
  assert.equal(asked, 0, 'telling it was enough');
  assert.equal(p.classNames.has('aay-center-steady'), true, 'and YouTube\'s own sign is hidden');
});

test('a video that really loads keeps its loading sign', () => {
  const p = playerPage({ quality: true });
  const a = p.window.__aay;
  p.video.paused = false;
  p.video.readyState = 4;
  p.flush();
  a.setBg(true);
  let told = 0;
  p.player.getPlayerState = () => 3;
  p.video.dispatchEvent = () => { told++; };
  a.setBg(false);
  for (let i = 0; i < 5; i++) { p.advance(500); p.flush(); } // the position does not move
  assert.equal(told, 0);
  p.video.readyState = 2;
  p.video.trigger('waiting');
  assert.equal(p.classNames.has('aay-center-steady'), false);
});

test('time in the background is not time spent looking at the mini player', () => {
  const p = playerPage({ quality: true });
  const a = p.window.__aay;
  p.flush();
  a.mini(true);
  p.advance(5000);
  a.setBg(true);
  p.advance(120000);
  const before = p.qualityCalls.length;
  a.setBg(false);
  p.advance(5000);
  assert.equal(p.qualityCalls.length, before, 'no other stream right on the return');
});

test('a stream that starts on the hidden page is reported, one on a seen page is not', () => {
  const p = playerPage();
  const a = p.window.__aay;
  p.flush();
  const start = () => p.emitWindow('loadstart', { target: p.video });
  start();
  assert.equal(p.newStreams, 0);
  a.setBg(true);
  start();
  assert.equal(p.newStreams, 0, 'the browser itself still takes the page for visible');
  p.setRealHidden(true);
  start();
  assert.equal(p.newStreams, 1);
  a.setBg(false);
  start();
  assert.equal(p.newStreams, 1);
});

test('a playing stream keeps its quality in the background', () => {
  const p = playerPage({ quality: true });
  const a = p.window.__aay;
  a.config({ metered: false });
  p.flush();
  const before = p.qualityCalls.length;
  a.setBg(true, true);
  p.advance(61000);
  p.flush();
  a.applyQuality();
  a.config({ metered: true, preferredQuality: 'medium' }); // Wi-Fi lost: mobile data has its own quality
  p.advance(61000);
  p.flush();
  a.applyQuality();
  assert.equal(p.qualityCalls.length, before, 'another quality is a gap in the sound');
  a.setBg(false, false);
  assert.equal(p.qualityCalls.length, before, 'also on the way back');
  a.cmd('pause');
  a.applyQuality();
  assert.deepEqual(p.qualityCalls.at(-1), ['medium', 'medium']);
});

test('coming back to an unchanged quality does not touch the stream', () => {
  const p = playerPage({ quality: true });
  const a = p.window.__aay;
  p.flush();
  a.applyQuality();
  const before = p.qualityCalls.length;
  for (let i = 0; i < 5; i++) { a.setBg(true, false); p.advance(2000); a.setBg(false, false); p.advance(2000); }
  p.flush();
  assert.equal(p.qualityCalls.length, before);
});

test('the page meter names what works on a hidden page and stays out of the way otherwise', () => {
  const lines = [], queue = [];
  let clock = 0, hidden = false;
  class Media { constructor() { this.on = []; }
    addEventListener(type, fn) { this.on.push([type, fn]); }
    removeEventListener(type, fn) { this.on = this.on.filter(x => x[0] !== type || x[1] !== fn); } }
  class Doc {}
  Object.defineProperty(Doc.prototype, 'hidden', { get: () => hidden });
  class Source { addSourceBuffer() { return new Buffer(); } }
  class Buffer { appendBuffer() { clock += 1; } }
  class Channel { constructor() { this.port1 = { close() {} }; this.port2 = { postMessage: () => { clock += 100; this.port1.onmessage(); } }; } }
  const window = { setTimeout: (fn, ms, ...rest) => { queue.push({ at: clock + (ms || 0), fn, rest }); return queue.length; } };
  window.top = window.self = window;
  const context = { window, document: new Doc(), Document: Doc, HTMLMediaElement: Media, MediaSource: Source, SourceBuffer: Buffer,
    MessageChannel: Channel, performance: { now: () => clock }, location: { hostname: 'm.youtube.com' }, WeakMap, Math, Object, Array, String, Error, JSON,
    console: { log: x => lines.push(x) } };
  const run = until => { for (;;) {
    const next = queue.filter(x => x.at <= until).sort((a, b) => a.at - b.at)[0];
    if (!next) break;
    queue.splice(queue.indexOf(next), 1); clock = Math.max(clock, next.at); next.fn(...next.rest);
  } clock = until; };
  vm.runInNewContext(fs.readFileSync('app/src/main/assets/page-meter.js', 'utf8'), context);
  let args = null, ticks = 0;
  window.setTimeout((...a) => { args = a; }, 5, 'x', 2);
  (function again() { window.setTimeout(() => { ticks++; clock += 20; again(); }, 500); })();
  run(120000);
  assert.deepEqual(args, ['x', 2]);
  assert.deepEqual(lines, [], 'silent while the page is seen');
  hidden = true;
  const video = new Media(), heard = () => { clock += 3; };
  video.addEventListener('timeupdate', heard);
  run(clock + 80000);
  assert.equal(lines.shift(), "[aay] page work without the app's saving");
  assert.match(lines[0], /page work: \d+ ms\/s in \d+ kinds, thread busy \d+% in \d+ pieces/);
  assert.ok(lines.some(x => /setTimeout 500 x(18|19|20) (36|38|40)0 ms/.test(x)), lines.join('|'));
  assert.equal(window.__aayMeter.plain, false, 'now the app may save');
  run(clock + 60000);
  assert.ok(lines.includes("[aay] page work with the app's saving"), lines.join('|'));
  const count = lines.length;
  run(clock + 100000);
  assert.equal(lines.length, count, 'not again within five minutes');
  assert.ok(ticks > 300, 'the page goes on');
  video.removeEventListener('timeupdate', heard);
  assert.equal(video.on.length, 0, 'a listener can be taken off again');
});

test('a video the browser goes on decoding is not hidden a second time', () => {
  const p = playerPage({ quality: true, cfg: { smartSongMode: false } });
  const a = p.window.__aay;
  p.flush();
  a.setBg(true); a.audioMode(false, true);
  p.emit('__none__', {});
  const first = a.unseenReady();
  assert.notEqual(first, 'decoded anyway');
  a.unseenUseless();
  if (first === 'ok') assert.equal(a.unseenReady(), 'decoded anyway');
  nextVideo(p);
  assert.notEqual(a.unseenReady(), 'decoded anyway');
});

test('a page that takes over from another screen asks for no sound before loud(), and YouTube does not notice', () => {
  const start = source.indexOf('  var loudNow = null;'), end = source.indexOf('  var A = window.__aay = {', start);
  assert.ok(start > 0 && end > start);
  const run = (until, browse) => {
    class Media { constructor() { this.real = false; } play() { this.playedMuted = this.real; } }
    Object.defineProperty(Media.prototype, 'muted', {
      configurable: true, enumerable: true, get() { return this.real; }, set(on) { this.real = !!on; } });
    const own = Object.getOwnPropertyDescriptor(Media.prototype, 'muted').set, timers = [];
    const box = { BROWSE: browse, HTMLMediaElement: Media, Date, console: { log() {} }, document: { addEventListener() {} },
      setTimeout: (f, ms) => timers.push([f, ms]), window: { __AAY_QUIET_UNTIL: until } };
    vm.runInNewContext(source.slice(start, end) + ';this.loud = () => loudNow && loudNow();', box);
    return { Media, own, timers, loud: box.loud };
  };
  const quiet = run(Date.now() + 10000);
  const heard = new quiet.Media(), muted = new quiet.Media();
  heard.play();
  assert.equal(heard.playedMuted, true, 'never had sound when it starts');
  assert.equal(heard.muted, false, 'YouTube reads its own value');
  heard.muted = false;
  assert.equal(heard.real, true, 'also when YouTube turns the sound on');
  muted.play();
  muted.muted = true;
  assert.equal(quiet.timers.length, 1);
  assert.ok(quiet.timers[0][1] <= 10000, 'never silent for longer than the handover');
  quiet.loud();
  assert.equal(heard.real, false);
  assert.equal(muted.real, true, 'a video that YouTube muted stays muted');
  assert.equal(Object.getOwnPropertyDescriptor(quiet.Media.prototype, 'muted').set, quiet.own, 'nothing is left behind');
  for (const usual of [run(undefined), run(Date.now() - 1), run(Date.now() + 10000, true)]) {
    const v = new usual.Media();
    v.play();
    assert.equal(v.playedMuted, false);
  }
});

test('the new player changes over where the old one is, whether it came early or late', () => {
  const start = source.indexOf('  A.loud = function () {'), end = source.indexOf('  // Bounded, aggregated counters only', start);
  assert.ok(start > 0 && end > start);
  const run = (ahead, { seekMs = 200, rate = 1, stopped = false, undo = false } = {}) => {
    let now = 100000, timers = [], listener;
    class V {
      constructor(at) { this.at = at; this.since = now; this.speed = rate; this.readyState = 4; this.jumps = 0; }
      get currentTime() { return this.at + (now - this.since) / 1000 * (now < this.busy || this.paused ? 0 : this.speed); }
      set currentTime(t) { this.jumps++; this.at = t; this.since = now; this.busy = now + seekMs; timers.push([now + seekMs, () => { this.since = now; }]); }
      get seeking() { return now < this.busy; }
      get duration() { return 300; }
      get buffered() { const end = this.at + 40, short = this.short; return { length: 1, start: () => 0, end: () => short ? this.currentTime + short() : end }; }
      get playbackRate() { return this.speed; }
      set playbackRate(r) { this.at = this.currentTime; this.since = now; this.speed = r; }
    }
    const page = (v) => {
      const box = { A: {}, loudNow: null, PAUSED: false, bgWatch: { explicitPause: false }, console: { log() {} }, Date: { now: () => now }, getVideo: () => v, ytPlayer: () => ({}), qualityVideoId: () => 'v', pictureOwed: () => v.owed || '',
        window: { addEventListener: (type, f) => { listener = f; } }, clearTimeout: (t) => { timers = timers.filter((x) => x !== t); },
        setTimeout: (f, ms) => { const t = [now + ms, f]; timers.push(t); return t; } };
      vm.runInNewContext(source.slice(start, end), box);
      return Object.assign(box.A, { box });
    };
    const old = new V(60), fresh = new V(60 + ahead), a = page(old), b = page(fresh);
    old.paused = stopped;
    const pass = (ms) => { const until = now + ms; for (; now < until; now++) for (const t of timers.filter((x) => x[0] <= now)) { timers.splice(timers.indexOf(t), 1); t[1](); } };
    let took = 0;
    for (let wait; (wait = b.meet(a.where())) > 0; took += wait) { assert.ok(took < 9000, 'comes to an end'); if (undo && took < 500) { pass(5); fresh.playbackRate = rate; } pass(wait); }
    return { apart: Math.abs(fresh.currentTime - old.currentTime), fresh, old, took, meet: b.meet, box: b.box, a, pass, listener };
  };
  for (const ahead of [2.5, 4, 0.03, -0.1, -0.5, -6]) {
    const r = run(ahead);
    assert.ok(r.apart < 0.21, ahead + ' s ahead ends ' + r.apart + ' s apart');
    assert.equal(r.fresh.playbackRate, 1, 'it moves again');
    assert.ok(r.fresh.jumps <= (ahead < -0.2 ? 2 : 0), 'only one that is late jumps');
  }
  // Seen on a drive: the new one had just loaded 720p and stood still again right before the old one was let go.
  const thin = run(0);
  thin.fresh.short = () => 0.5;
  assert.ok(thin.meet(thin.a.where()) > 0, 'half a second of the video is not enough to go on alone');
  thin.fresh.short = null;
  thin.fresh.readyState = 1;
  assert.ok(thin.meet(thin.a.where()) > 0);
  thin.fresh.readyState = 4;
  assert.ok(thin.meet(thin.a.where()) > 0, 'it has just stood still');
  thin.pass(500);
  assert.equal(thin.meet(thin.a.where()), 0);
  const small = run(0);
  small.fresh.owed = 'hd720';
  assert.ok(small.meet(small.a.where()) > 0, 'its better picture is still to come, and stops it once more');
  let waited = 0;
  for (let wait; (wait = small.meet(small.a.where())) > 0; waited += wait) { assert.ok(waited < 9000, 'not without end'); small.pass(wait); }
  // The old one ran dry (seen on an emulator): it is silent and not paused. Nobody waits for it, or for a better picture.
  const dry = run(0);
  dry.fresh.currentTime = dry.a.where()[0] + 2.5;
  dry.fresh.owed = 'hd720';
  dry.old.readyState = 2;
  assert.ok(dry.meet(dry.a.where()) > 0, 'a moment without a picture is no standstill');
  dry.pass(450);
  const jumpsBefore = dry.fresh.jumps;
  assert.equal(dry.meet(dry.a.where()), 0);
  assert.equal(dry.fresh.jumps, jumpsBefore, 'it need not load another place');
  assert.equal(dry.fresh.playbackRate, 1, 'it moves again');
  const undone = run(4, { undo: true });
  assert.ok(undone.apart < 0.3, 'also when somebody sets the speed meanwhile: ' + undone.apart);
  const fast = run(4, { rate: 2 });
  assert.ok(fast.apart < 0.21);
  assert.equal(fast.fresh.playbackRate, 2, 'the chosen speed comes back');
  const slow = run(-6, { seekMs: 2000 });
  assert.ok(slow.apart < 0.21 && slow.fresh.jumps === 2, 'the second jump knows how long one takes');
  // The change of its window can stop the old one: the new one starts there, and nobody waits for a video that stands.
  const stopped = run(4, { stopped: true });
  assert.ok(stopped.took < 1500 && stopped.fresh.jumps === 1, 'took ' + stopped.took);
  const paused = run(0);
  paused.fresh.paused = true;
  assert.ok(paused.meet(paused.a.where()) > 0, 'a new one that is paused for a moment is waited for');
  paused.box.PAUSED = true;
  assert.equal(paused.meet(paused.a.where()), 0, 'but not when the user paused it');
  paused.box.PAUSED = false;
  paused.fresh.paused = false;
  // The app never came back: the video does not stand still for good, and YouTube heard of nothing.
  const r = run(0);
  r.fresh.currentTime = r.a.where()[0] + 2;
  r.pass(300);
  assert.ok(r.meet(r.a.where()) > 0);
  assert.equal(r.fresh.playbackRate, 0);
  let hidden = false;
  r.listener({ target: r.fresh, stopImmediatePropagation: () => { hidden = true; } });
  assert.equal(hidden, true);
  r.pass(4000);
  assert.equal(r.fresh.playbackRate, 1);
});

test('after an end the app goes on only when YouTube should have and did not', () => {
  const start = source.indexOf("  var AUTOPLAY_SWITCH = "), end = source.indexOf('  A.cmd = function (c, arg) {', start);
  assert.ok(start > 0 && end > start);
  const page = ({ search = '?v=one', pressed = null, ids = null, index = -1, stored = null } = {}) => {
    const store = new Map(stored ? [['aay-autoplay', stored]] : []), listeners = {};
    const video = { ended: true, loop: false };
    const box = { BROWSE: false, PAUSED: false, console: { log() {} }, video, id: 'one', url: 'one', skips: 0, watchdogs: 0, time: 1000,
      location: { search, pathname: '/watch' }, bgWatch: { explicitPause: false, held: false }, played: { id: 'one' }, A: {},
      localStorage: { getItem: (k) => store.get(k) || null, setItem: (k, v) => store.set(k, v) },
      document: { addEventListener: (type, f) => { listeners[type] = f; },
        querySelectorAll: () => box.pressed === null ? [] : [{ getAttribute: (n) => n === 'aria-pressed' ? box.pressed : null }] },
      pressed, later: (f) => f(), isAd: () => !!box.ad };
    Object.assign(box, { Date: { now: () => box.time }, getVideo: () => video, qualityVideoId: () => box.id, urlId: () => box.url,
      ytPlayer: () => ids ? { getPlaylist: () => ids, getPlaylistIndex: () => index } : {},
      next: () => { box.skips++; }, backgroundWatchdog: () => { box.watchdogs++; } });
    vm.runInNewContext(source.slice(start, end) + ';this.finish = () => endOf(video); this.following = following;', box);
    box.tap = () => listeners.pointerdown();
    return box;
  };
  assert.equal(page({ pressed: 'true' }).finish(), 'next');
  assert.equal(page({ pressed: 'false' }).finish(), '', 'Autoplay is off');
  assert.equal(page({ pressed: 'false', stored: 'on' }).finish(), '', 'what is seen now counts');
  assert.equal(page({ stored: 'on' }).finish(), 'next', 'the switch is not drawn: the last look counts');
  assert.equal(page({ stored: 'off' }).finish(), '');
  assert.equal(page().finish(), 'wait', 'never seen: left to YouTube');
  const list = '?v=one&list=PLx', ids = ['one', 'two'];
  assert.equal(page({ search: list, ids, index: 0, pressed: 'false' }).finish(), 'next', 'a playlist goes on without Autoplay');
  assert.equal(page({ search: list, ids, index: 1, pressed: 'true' }).finish(), 'wait', 'its end is left to YouTube');
  assert.equal(page({ search: list, pressed: 'true' }).finish(), 'wait');
  assert.equal(page({ search: '?v=one&list=RDone', pressed: 'false' }).finish(), 'next', 'a Mix');
  const twice = page({ pressed: 'true' });
  assert.equal(twice.finish(), 'next');
  twice.pressed = 'false';
  assert.equal(twice.finish(), 'next', 'one answer for one end');
  twice.video.ended = false;
  assert.equal(twice.finish(), '');
  twice.video.ended = true;
  assert.equal(twice.finish(), '', 'the next end is looked at anew');
  const report = source.slice(source.indexOf('  function report() {'), source.indexOf('  /* ---------- 6. SponsorBlock'));
  assert.match(report, /follow: endOf\(v\),/, 'also for a report before the ended event');
  for (const stop of [(b) => { b.PAUSED = true; }, (b) => { b.bgWatch.explicitPause = true; }, (b) => { b.bgWatch.held = true; },
    (b) => { b.ad = true; }, (b) => { b.video.loop = true; }, (b) => { b.location.pathname = '/'; }]) {
    const b = page({ pressed: 'true' });
    stop(b);
    assert.equal(b.finish(), '');
  }
  const after = (change = () => {}, options = { pressed: 'true' }) => {
    const b = page(options);
    b.finish();
    b.time += 8000;
    change(b);
    b.A.goOn();
    return [b.skips, b.watchdogs];
  };
  assert.deepEqual(after(), [1, 0], 'YouTube did nothing');
  assert.deepEqual(after((b) => { b.id = 'two'; b.video.ended = false; }), [0, 1], 'it is there and only has to play');
  assert.deepEqual(after((b) => { b.url = 'two'; }), [0, 1], 'YouTube is on its way: no second skip');
  assert.deepEqual(after((b) => { b.PAUSED = true; }), [0, 0]);
  assert.deepEqual(after((b) => { b.bgWatch.held = true; }), [0, 0], 'another app plays');
  assert.deepEqual(after((b) => { b.tap(); }), [0, 0], 'Cancel on the page');
  assert.deepEqual(after((b) => { b.video.ended = false; }), [0, 0], 'the user plays it again');
  assert.deepEqual(after((b) => { b.time += 60000; }), [0, 0]);
  assert.deepEqual(after(() => {}, {}), [0, 0], 'Autoplay unknown');
  const b = page({ pressed: 'true' });
  b.finish();
  assert.equal(b.following('one'), false);
  assert.equal(b.following('two'), true, 'a next video that is loaded silent is wanted');
  b.PAUSED = true;
  assert.equal(b.following('two'), false);
});

test('Next fades the old song out before it goes, and the next one is as loud as before', () => {
  const p = playerPage({});
  p.video.volume = 0.8;
  p.flush();
  p.video.muted = false;
  p.window.__aay.hush();
  p.flush();
  assert.ok(p.video.volume > 0 && p.video.volume < 0.001, 'unheard, but not muted: the buffer goes on being filled');
  assert.equal(p.video.muted, false);
  assert.equal(p.video.paused, false);
  assert.equal(p.emitWindow('volumechange', { target: p.video }), false, 'YouTube does not take it for a volume that was chosen');
  p.emitWindow('emptied', { target: p.video });
  assert.equal(p.video.volume, 0.8);
  p.window.__aay.hush();
  p.advance(5000);
  p.flush();
  assert.equal(p.video.volume, 0.8, 'the page did not load: this one is heard again');
  p.window.__aay.cmd('pause');
  p.window.__aay.hush();
  assert.equal(p.video.volume, 0.8, 'nothing to fade in a paused video');
});

/* ---------- Smart Song Mode ---------- */
// cover.js for these tests: says whether it can start, and lets the test end the change.
function fakeCover(why = '') {
  const cover = { busy: false, why, starts: 0, stops: [], at: null, rate: 129,
    soundRate() { return this.rate; },
    ready() { return this.busy ? 'busy' : this.why; },
    start(player, change, done, same, wait) {
      if (this.busy || this.why) return this.why || 'busy';
      this.busy = true; this.starts++; this.done = done; this.same = same; this.wait = wait;
      if (this.slow) this.go = change; else change();
      return '';
    },
    end(how = 'done', heard = 0) { this.busy = false; this.at = null; this.done(how, heard); },
    stop(reason, stay) { this.stops.push([reason, !!stay]); this.end('stopped'); },
    stats() { return { held: 1000, units: 1, rate: this.rate, all: 2000 }; },
    heardAt() { return this.at; } };
  return cover;
}
const TINY = ['tiny', 'tiny'];
// The app says when: a few seconds after the page is unseen, and at once when it is seen again.
function leave(p, screenOff = false, ms = 4000) {
  p.window.__aay.setBg(true, screenOff);
  p.window.__aay.audioMode(false, true);
  p.advance(ms);
  p.window.__aay.songMode(true);
}
function comeBack(p) {
  p.window.__aay.setBg(false);
  p.window.__aay.audioMode(false, false);
  p.window.__aay.songMode(false);
}
function songPage(options = {}) {
  const cover = options.cover === undefined ? fakeCover() : options.cover;
  const p = playerPage({ quality: true, currentQuality: 'hd720', ...options, cover });
  p.flush();
  p.emitWindow('loadstart', { target: p.video });
  p.emitWindow('playing', { target: p.video });
  p.advance(5000);
  return { p, cover };
}

test('Smart Song Mode: the playing video gets the smallest picture under cover, and its own when somebody looks', () => {
  const { p, cover } = songPage();
  leave(p);
  assert.equal(cover.starts, 1);
  assert.deepEqual(p.qualityCalls.at(-1), TINY);
  p.window.__aay.applyQuality();
  assert.equal(cover.starts, 1, 'once');
  p.player.setCurrentQuality('tiny'); cover.end(); p.flush();
  comeBack(p);
  assert.equal(cover.starts, 2);
  assert.deepEqual(p.qualityCalls.at(-1), FULL);
  p.player.setCurrentQuality('hd720'); cover.end(); p.flush();
  p.window.__aay.applyQuality();
  assert.equal(p.qualityCalls.length, 3);
});

test('Smart Song Mode: with the screen off it begins before the page is hidden from the browser', () => {
  const { p, cover } = songPage();
  p.setRealHidden(false);
  p.window.__aay.setBg(true, true); p.window.__aay.audioMode(false, true); p.advance(2000);
  assert.equal(p.window.__aay.unseenReady(), 'song mode comes first');
  p.window.__aay.songMode(true);
  assert.equal(cover.starts, 1);
  assert.equal(p.window.__aay.unseenReady(), 'song mode comes first', 'nor in the middle of it');
  p.player.setCurrentQuality('tiny'); cover.end(); p.flush();
  p.advance(9000);
  assert.equal(p.window.__aay.unseenReady(), 'covering', 'the sound is carried over that too');
  assert.equal(cover.starts, 2);
  assert.equal(p.window.__aay.unseenReady(), 'covering');
  cover.at = 30;
  assert.equal(p.window.__aay.unseenReady(), 'ok');
  p.navigator.userActivation = { isActive: true };
  assert.equal(p.window.__aay.unseenGo(), 'ok');
  p.advance(500);
  assert.equal(cover.wait(), true);
  p.advance(200);
  assert.equal(cover.wait(), false, 'the browser is done with its pause');
  cover.end(); p.flush();
  assert.match(p.window.__aay.unseenReady(), /^a gap would be heard/, 'one covered try for each stream');
  assert.equal(cover.starts, 2);
});

test('Smart Song Mode: a page without a safe audio cover keeps its picture decoder', () => {
  for (const cover of [null, fakeCover('no copy')]) {
    const { p } = songPage({ cover });
    leave(p, true);
    p.advance(9000);
    assert.match(p.window.__aay.unseenReady(), /^a gap would be heard/);
  }
});

test('Smart Song Mode: without a copy of the sound the playing video keeps its picture, and the next one starts small', () => {
  const { p } = songPage({ cover: fakeCover('no copy') });
  leave(p);
  assert.equal(p.qualityCalls.length, 1);
  assert.equal(JSON.parse(p.qualityStorage.get('yt-player-quality')).data, 'tiny');
  nextVideo(p);
  assert.deepEqual(p.qualityCalls.at(-1), TINY);
  comeBack(p);
  assert.equal(JSON.parse(p.qualityStorage.get('yt-player-quality')).data, 'hd720');
  assert.deepEqual(p.qualityCalls.at(-1), TINY, 'and no cut on the way back');
});

test('Smart Song Mode: off, in a small window, on the car screen, live, during an ad or near the end nothing changes', () => {
  const calls = (options, set = () => {}) => {
    const { p, cover } = songPage(options);
    set(p);
    leave(p);
    return cover.starts;
  };
  assert.equal(calls({}), 1);
  assert.equal(calls({ cfg: { smartSongMode: false } }), 0);
  assert.equal(calls({ cfg: { backgroundPlay: false } }), 0);
  assert.equal(calls({}, p => p.window.__aay.pip(true)), 0);
  assert.equal(calls({}, p => p.window.__aay.car(true)), 0);
  assert.equal(calls({}, p => { p.video.duration = Infinity; }), 0);
  assert.equal(calls({}, p => { p.video.currentTime = 250; }), 0, 'less than a minute left');
});

test('Smart Song Mode: the car\'s music mode has it too, and the way to the picture is covered', () => {
  const { p, cover } = songPage({ cfg: { preferredQuality: 'auto' } });
  p.window.innerWidth = 1280; p.window.innerHeight = 613;
  p.window.__aay.car(true);
  p.window.__aay.audioMode(true, false); p.window.__aay.car(false);
  p.window.__aay.songMode(true);
  assert.equal(cover.starts, 1);
  assert.deepEqual(p.qualityCalls.at(-1), TINY);
  p.player.setCurrentQuality('tiny'); cover.end(); p.flush();
  cover.slow = true; // the copy needs a second, and the car's screen is there by then
  p.window.__aay.audioMode(false, false); p.window.__aay.songMode(false); p.window.__aay.car(true); cover.go(); p.flush();
  assert.equal(cover.starts, 2);
  assert.deepEqual(p.qualityCalls.at(-1), FULL, 'by name: Auto alone would stay small');
  p.player.setCurrentQuality('hd720'); cover.end(); p.flush();
  assert.deepEqual(p.qualityCalls.at(-1), ['tiny', 'hd720'], 'then Auto up to what the car\'s screen shows');
});

test('Smart Song Mode: a page that starts unseen starts small', () => {
  for (const options of [{}, { carSound: true }]) {
    const p = playerPage({ quality: true, currentQuality: 'tiny', cover: fakeCover(), songMode: true, ...options });
    assert.equal(JSON.parse(p.qualityStorage.get('yt-player-quality')).data, 'tiny');
    assert.equal(p.window.__aay.songModeActive, true);
  }
  const seen = playerPage({ quality: true, songMode: true, car: true });
  assert.equal(JSON.parse(seen.qualityStorage.get('yt-player-quality')).data, 'hd720');
  const off = playerPage({ quality: true, songMode: true, cfg: { smartSongMode: false } });
  assert.equal(JSON.parse(off.qualityStorage.get('yt-player-quality')).data, 'hd720');
});

test('Smart Song Mode: a video that YouTube started small already is left alone', () => {
  const { p, cover } = songPage({ currentQuality: 'tiny' });
  leave(p);
  assert.equal(cover.starts, 0);
  assert.equal(p.qualityCalls.length, 1);
  comeBack(p);
  assert.equal(cover.starts, 1);
});

test('Smart Song Mode: after two changes that could not be hidden the sound is not risked again', () => {
  const { p, cover } = songPage();
  leave(p);
  p.player.setCurrentQuality('tiny'); cover.end('covering'); p.flush();
  comeBack(p);
  assert.equal(cover.starts, 2);
  cover.end('covering'); p.flush();
  leave(p);
  assert.equal(cover.starts, 2);
});

/** YouTube as it is: a range that allows what plays changes nothing. */
function likeYouTube(p, start = 'hd720') {
  const order = ['tiny', 'small', 'medium', 'large', 'hd720', 'hd1080'], set = p.player.setPlaybackQualityRange;
  let now = start;
  p.player.getPlaybackQuality = () => now;
  p.player.setPlaybackQualityRange = (from, to) => {
    set.call(p.player, from, to);
    const at = order.indexOf(now), low = order.indexOf(from), high = to === 'highres' ? 5 : order.indexOf(to);
    now = order[Math.max(low, Math.min(high, at))];
  };
  return () => now;
}
const pass = (p, seconds) => { for (let i = 0; i < seconds; i += 2) { p.advance(2000); p.runIntervals(); p.flush(); } };
const BACK = {
  'straight': p => comeBack(p),
  'over the small window': p => { p.window.__aay.pip(true); p.window.__aay.songMode(false); pass(p, 10); p.window.__aay.pip(false); comeBack(p); },
  'to the small window': p => { p.window.__aay.pip(true); p.window.__aay.songMode(false); },
  'to the mini player': p => { comeBack(p); p.window.__aay.mini && p.window.__aay.mini(true); },
  'to the car\'s screen': p => { p.window.innerWidth = 1280; p.window.innerHeight = 613; p.window.__aay.car(true); p.window.__aay.songMode(false); },
};
for (const [way, back] of Object.entries(BACK)) for (const preferredQuality of ['auto', 'hd720']) for (const screenOff of [false, true]) {
  test(`Smart Song Mode: the picture comes back ${way}, with ${preferredQuality}${screenOff ? ' and the screen off before' : ''}`, () => {
    for (const next of [false, true]) {
      const { p, cover } = songPage({ cfg: { preferredQuality } }), now = likeYouTube(p);
      const start = cover.start;
      cover.start = function (...a) { const why = start.apply(this, a); if (!why) setTimeoutLike(() => this.end()); return why; };
      const ends = []; function setTimeoutLike(fn) { ends.push(fn); }
      const settle = () => { while (ends.length) { ends.shift()(); p.flush(); } };
      leave(p, screenOff); settle();
      if (next) { nextVideo(p); settle(); }
      assert.equal(now(), 'tiny');
      back(p); settle(); pass(p, 6); settle(); pass(p, 4); settle();
      assert.equal(now(), 'hd720', `${next ? 'the next video' : 'the same video'}: ${JSON.stringify(p.qualityCalls)}`);
      if (preferredQuality === 'auto') assert.equal(p.qualityCalls.at(-1)[0], 'tiny', 'and Auto is Auto again');
      const calls = p.qualityCalls.length;
      pass(p, 60);
      assert.equal(p.qualityCalls.length, calls, 'nothing is asked for again');
    }
  });
}

test('Smart Song Mode: what the user picked is never overwritten, and a small picture of YouTube\'s own Auto stays', () => {
  const own = songPage({ cfg: { preferredQuality: 'tiny' } }), small = likeYouTube(own.p, 'tiny');
  leave(own.p); comeBack(own.p); pass(own.p, 20);
  assert.equal(small(), 'tiny');
  const auto = songPage({ cfg: { preferredQuality: 'auto' } }), now = likeYouTube(auto.p, 'tiny');
  pass(auto.p, 20);
  assert.equal(now(), 'tiny', 'a slow network: song mode had no part in it');
});

test('Smart Song Mode: back while the change to the small picture is still going on', () => {
  const { p, cover } = songPage({ cfg: { preferredQuality: 'auto' } });
  cover.slow = true;
  leave(p); cover.go(); // asked for, and not there yet
  comeBack(p); cover.end(); p.flush(); pass(p, 4);
  cover.go(); p.flush();
  assert.deepEqual(p.qualityCalls.at(-1), FULL);
});

test('Smart Song Mode: a video that has no more than a small picture is not asked for more without end', () => {
  const { p, cover } = songPage(); // the player answers nothing
  leave(p); p.player.setCurrentQuality('tiny'); cover.end(); p.flush();
  comeBack(p); cover.end(); p.flush();
  for (let i = 0; i < 40; i++) { pass(p, 10); if (cover.busy) cover.end(); p.flush(); }
  assert.ok(cover.starts <= 6, String(cover.starts));
});

test('Smart Song Mode: the picture comes back as soon as enough is loaded, without a pause or the next video', () => {
  const { p, cover } = songPage();
  leave(p);
  p.player.setCurrentQuality('tiny'); cover.end(); p.flush();
  cover.why = 'little loaded';
  comeBack(p);
  for (let i = 0; i < 30; i++) { p.advance(2000); p.runIntervals(); p.flush(); } // nothing else happens on the page
  assert.deepEqual(p.qualityCalls.at(-1), TINY, 'the sound is not cut for it');
  cover.why = '';
  p.advance(2000); p.runIntervals(); p.flush();
  assert.deepEqual(p.qualityCalls.at(-1), FULL);
});

test('Smart Song Mode: a copy that was not ready on the way back is tried again for as long as somebody looks', () => {
  const { p, cover } = songPage();
  leave(p);
  p.player.setCurrentQuality('tiny'); cover.end(); p.flush();
  cover.slow = true; // nothing is changed before the copy is heard
  comeBack(p);
  for (let i = 0; i < 3; i++) { cover.end('loading'); for (let j = 0; j < 4; j++) { p.advance(2000); p.runIntervals(); p.flush(); } }
  assert.equal(cover.starts, 5);
  cover.go(); p.flush();
  assert.deepEqual(p.qualityCalls.at(-1), FULL);
});

test('Smart Song Mode: a video that started small gets its picture back also after two failed changes', () => {
  const { p, cover } = songPage();
  leave(p); cover.end('covering'); p.flush();
  comeBack(p); cover.end('covering'); p.flush();
  leave(p); nextVideo(p); p.player.setCurrentQuality('tiny'); p.flush();
  assert.deepEqual(p.qualityCalls.at(-1), TINY);
  comeBack(p); p.flush();
  assert.deepEqual(p.qualityCalls.at(-1), FULL);
});

test('Smart Song Mode: the log of a change says nothing about the video', () => {
  const { p, cover } = songPage(), lines = [], log = console.log;
  console.log = x => lines.push(String(x));
  try { leave(p); cover.end(); p.flush(); } finally { console.log = log; }
  const line = lines.find(l => l.includes('song transition: '));
  assert.deepEqual(Object.keys(JSON.parse(line.split('song transition: ')[1])).filter(k => !['from', 'to', 'outcome', 'cancelledBeforeChange', 'durationMs', 'audioKbpsBefore',
    'fails', 'floor', 'decodedFrames', 'droppedFrames', 'resolution', 'audioKbps', 'audioHeldBytes', 'audioAllBytes'].includes(k)), []);
});

test('Smart Song Mode: a copy that was not ready is tried again only later', () => {
  const { p, cover } = songPage();
  cover.start = function (player, change, done) { this.busy = true; this.starts++; this.done = done; return ''; };
  leave(p);
  cover.end('loading'); p.flush();
  p.window.__aay.applyQuality();
  assert.equal(cover.starts, 1);
  p.advance(31000);
  p.window.__aay.applyQuality();
  assert.equal(cover.starts, 2);
});

test('Smart Song Mode: if the small picture brings a poorer sound, the next size is taken, for good', () => {
  const { p, cover } = songPage();
  leave(p);
  assert.equal(cover.starts, 1);
  p.player.setCurrentQuality('tiny'); cover.rate = 61;
  cover.end(); p.flush();
  assert.equal(cover.starts, 2);
  assert.deepEqual(p.qualityCalls.at(-1), ['small', 'small']);
  assert.equal(p.qualityStorage.get('aay-song-tier'), '1');
  for (const [before, now] of [[129, 126], [61, 60], [0, 61], [129, 0]]) {
    const q = songPage();
    q.cover.rate = before;
    leave(q.p);
    q.p.player.setCurrentQuality('tiny'); q.cover.rate = now;
    q.cover.end(); q.p.flush();
    assert.equal(q.cover.starts, 1, `${before} to ${now} is no loss`);
  }
});

test('Smart Song Mode: while the copy is heard, the app is told that it plays and where', () => {
  const { p, cover } = songPage();
  leave(p);
  cover.at = 77.5;
  p.video.paused = true; p.video.readyState = 1;
  p.window.__aay.cmd('play'); p.flush();
  const s = p.stateReports.at(-1);
  assert.deepEqual([s.playing, s.buffering, s.userPaused, s.pos], [true, false, false, 77.5]);
});

test('Smart Song Mode: a pause, a jump, another video or another app\'s sound ends the cover at once', () => {
  for (const [act, reason, stay] of [
    [p => p.window.__aay.cmd('pause'), 'pause', false],
    [p => p.window.__aay.cmd('seek', 5), 'seek', false],
    [p => p.window.__aay.cmd('next'), 'next', false],
    [p => p.window.__aay.mediaHold(true), 'another app has the sound', false],
    [p => { p.emitWindow('pointerup', { isTrusted: true, target: { closest: selector => selector.includes('.ytp-progress-bar') } }); p.emitWindow('seeking', { target: p.video }); }, 'the user jumps', true],
  ]) {
    const { p, cover } = songPage();
    leave(p);
    act(p);
    assert.deepEqual(cover.stops[0], [reason, stay]);
    assert.equal(cover.busy, false, reason);
  }
  const { p, cover } = songPage();
  leave(p);
  p.emitWindow('seeking', { target: p.video });
  assert.equal(cover.stops.length, 0, 'the player\'s own jump to its old place');
  p.location.search = '?v=anotherOne1'; p.location.href = 'https://m.youtube.com/watch?v=anotherOne1';
  assert.equal(cover.same(), false);
});

/* A stream that runs dry: YouTube's player "plays", nothing arrives, and it does not ask again. [comes] says for
 * which request (a quality or a load, counted from 1) the network answers; 0: for none. */
function dryPage(options = {}, comes = 0, wanted = 'tiny') {
  const { p, cover } = songPage({ cfg: { preferredQuality: 'auto' }, cover: fakeCover('little loaded'), ...options });
  const loads = [], logs = [], answered = p.player.setPlaybackQualityRange;
  let now = 'hd2160', asked = 0, dry = false;
  p.video.currentTime = 35.9;
  p.video.buffered = { length: 1, end: () => p.video.ahead || 35.95 };
  const answer = () => {
    if (!dry || ++asked !== comes) return;
    dry = false; p.video.readyState = 4;
    p.emitWindow('playing', { target: p.video });
  };
  p.player.getPlaybackQuality = () => now;
  // Another size is another stream, asked for at once. Two in one go are one: the first never arrives.
  let other = '';
  p.player.setPlaybackQualityRange = (from, to) => {
    answered.call(p.player, from, to);
    if (dry && from === to && to !== wanted) { other = to; return; }
    if (from === to) now = to;
    if (other) { loads.push([other, from, to]); other = ''; }
    answer();
  };
  p.player.loadVideoById = (o) => { loads.push([o.videoId, o.startSeconds]); answer(); };
  return { p, cover, loads, logs,
    runDry() { dry = true; p.video.readyState = 2; p.emitWindow('waiting', { target: p.video }); },
    wait(seconds, each) { for (let i = 0; i < seconds; i++) { p.advance(1000); if (each) each(i); p.runIntervals(); p.flush(); } },
    get state() { return p.stateReports.at(-1); } };
}
const HERE = ['86p7SP34qSc', 35.9], ANEW = ['small', 'tiny', 'tiny'];

test('Auto on the phone never asks for more than the screen shows, for no video and no small window', () => {
  for (const [w, h, dpr, most] of [[448, 998, 3, 'hd1080'], [336, 748, 3, 'hd1080'], [360, 780, 2, 'hd720'], [800, 1280, 2, 'hd1080']]) {
    const p = playerPage({ quality: true, currentQuality: 'hd720', cfg: { preferredQuality: 'auto' } });
    p.window.screen = { width: w, height: h }; p.window.devicePixelRatio = dpr;
    nextVideo(p);
    assert.deepEqual(p.qualityCalls.at(-1), ['tiny', most], `${w}x${h}x${dpr}`);
    p.advance(5000);
    const calls = p.qualityCalls.length;
    p.player.setCurrentQuality(most);
    p.window.__aay.pip(true); p.window.__aay.applyQuality(); p.window.__aay.pip(false); p.window.__aay.applyQuality();
    assert.equal(p.qualityCalls.length, calls, 'and the small window changes nothing while it is heard');
  }
  const own = playerPage({ quality: true, currentQuality: 'hd2160', cfg: { preferredQuality: 'hd2160' } });
  nextVideo(own);
  assert.deepEqual(own.qualityCalls.at(-1), ['hd2160', 'hd2160'], 'what the user picked stays');
});

test('a stream that ran dry in song mode: the small picture at once, straight or over the small window', () => {
  for (const pip of [false, true]) {
    const d = dryPage({}, 1), { p } = d;
    if (pip) { p.window.__aay.pip(true); p.advance(2000); p.window.__aay.pip(false); }
    leave(p);
    assert.notDeepEqual(p.qualityCalls.at(-1), TINY, 'heard, and too little loaded to carry the sound over');
    d.runDry(); d.wait(3);
    assert.deepEqual(p.qualityCalls.at(-1), TINY);
    assert.equal(d.loads.length, 0);
    assert.deepEqual([d.state.playing, d.state.buffering, d.state.stuck], [true, false, false]);
    d.wait(60);
    assert.equal(d.loads.length, 0, 'it plays');
  }
});

test('a stream that ran dry is loaded again at the same place until sound comes', () => {
  const d = dryPage({}, 3), { p } = d;
  leave(p); d.runDry();
  d.wait(5);
  assert.deepEqual([d.state.playing, d.state.buffering, d.state.stuck], [true, true, true], 'the app shows that it loads');
  d.wait(6);
  assert.deepEqual(d.loads, [ANEW], 'within ten seconds of silence');
  d.wait(20);
  assert.deepEqual(d.loads, [ANEW, ANEW]);
  assert.equal(d.state.stuck, false);
  d.wait(120);
  assert.equal(d.loads.length, 2);
});

test('a cut network: a few tries, each later, then the app shows that it stands still, and Play begins anew', () => {
  const d = dryPage(), { p } = d, at = [];
  leave(p); d.runDry();
  d.wait(1800, i => { if (d.loads.length > at.length) at.push(i); });
  assert.deepEqual(d.loads, [ANEW, ANEW, ANEW, ANEW, HERE, HERE, HERE, HERE], 'the video itself, which may bring an advertisement, comes last');
  assert.ok(at[3] < 130, 'four of them while the phone is still awake: ' + at);
  assert.ok(at.every((t, i) => i < 2 || t - at[i - 1] >= at[i - 1] - at[i - 2]), 'never faster: ' + at);
  assert.deepEqual([d.state.playing, d.state.buffering, d.state.userPaused], [false, false, false]);
  p.window.__aay.cmd('play', 'user'); p.flush();
  assert.equal(d.loads.length, 9, 'at once');
  assert.deepEqual(d.loads.at(-1), ANEW);
  assert.deepEqual([d.state.playing, d.state.stuck], [true, true]);
});

test('a slow network: what still arrives is not thrown away', () => {
  const d = dryPage(), { p } = d;
  leave(p); d.runDry();
  d.wait(28, i => { if (i % 4 === 0) p.video.ahead = 36 + i / 4; });
  assert.equal(d.loads.length, 0);
  d.wait(12);
  assert.equal(d.loads.length, 1, 'not without end');
});

test('nothing is loaded again after Pause, for another app, offline, during a covered change or for the next video', () => {
  for (const [why, act] of [
    ['Pause', p => { p.window.__aay.cmd('pause'); }],
    ['another app', p => { p.window.__aay.mediaHold(true); }],
    ['offline', p => { p.window.__aay.network(false); }],
    ['the copy is heard', (p, cover) => { cover.busy = true; }],
    ['the end', p => { p.video.ended = true; }],
  ]) {
    const d = dryPage(), { p } = d;
    leave(p); d.runDry(); act(p, d.cover);
    d.wait(120);
    assert.equal(d.loads.length, 0, why);
    if (why === 'offline') { p.window.__aay.network(true); d.wait(12); assert.deepEqual(d.loads, [ANEW], 'the connection is back'); }
    if (why === 'another app') { p.window.__aay.mediaHold(false); p.video.paused = false; d.wait(9); assert.deepEqual(d.loads, [ANEW], 'the other app is done'); }
  }
  const d = dryPage(), { p } = d;
  leave(p); d.runDry(); d.wait(20);
  assert.equal(d.loads.length, 1);
  nextVideo(p); p.video.readyState = 4; d.wait(60);
  assert.equal(d.loads.length, 1);
});

test('on the screen a stream that waits gets twelve seconds, and the quality that was picked stays', () => {
  const d = dryPage({ cfg: { preferredQuality: 'hd720' } }, 0, 'hd720');
  d.runDry(); d.wait(11);
  assert.equal(d.loads.length, 0);
  d.wait(4);
  assert.deepEqual(d.loads, [['tiny', 'hd720', 'hd720']]);
  const auto = dryPage({}, 0, '');
  auto.runDry(); auto.wait(15);
  assert.deepEqual(auto.loads, [['large', 'tiny', 'hd1080']], 'Auto goes on at a middle size');
});

test('a player that has given up gets the video again', () => {
  const d = dryPage(), { p } = d;
  leave(p); d.runDry(); p.video.error = { code: 2 };
  d.wait(12);
  assert.deepEqual(d.loads, [HERE]);
});

test('nothing arrives right after a covered change: it is loaded again while the copy is heard', () => {
  const d = dryPage({ cover: fakeCover() }), { p, cover } = d;
  leave(p);
  assert.equal(cover.busy, true);
  cover.at = 40; d.runDry(); p.video.readyState = 0; p.video.currentTime = 0; p.video.src = 'blob:new';
  p.emitWindow('loadstart', { target: p.video });
  d.wait(10, () => { cover.at += 1; });
  assert.equal(d.loads.length, 1);
  assert.deepEqual(d.loads, [ANEW]);
  assert.deepEqual([d.state.playing, d.state.stuck], [true, false], 'nothing has stopped');
  cover.end('covering', 70); p.flush();
  p.video.error = { code: 2 }; d.wait(30);
  assert.equal(Math.round(d.loads.at(-1)[1]), 70, 'nothing is heard twice');
});

test('behind another app the page is hidden from the browser only while a copy of the sound is heard', () => {
  const away = (options) => { const page = songPage(options); page.p.setRealHidden(false); leave(page.p); return page; };
  const { p, cover } = away(), ready = () => p.window.__aay.unseenReady(true);
  assert.equal(ready(), 'song mode comes first');
  p.player.setCurrentQuality('tiny'); cover.end(); p.flush(); p.advance(9000);
  assert.equal(ready(), 'covering');
  cover.at = 30;
  assert.equal(ready(), 'ok');
  cover.end(); p.flush();
  assert.match(ready(), /^a gap would be heard/, 'one try for each stream');
  assert.match(p.window.__aay.unseenReady(), /^a gap would be heard/, 'screen off also preserves continuity');
  for (const why of ['no copy', 'little loaded']) {
    const no = away({ cover: fakeCover(why) }); no.p.advance(30000);
    assert.match(no.p.window.__aay.unseenReady(true), /^a gap would be heard/, why);
    assert.equal(no.cover.starts, 0);
  }
  const none = away({ cover: null }); none.p.advance(30000);
  assert.match(none.p.window.__aay.unseenReady(true), /^a gap would be heard/);
});

test('one move back to the video asks for one quality, whatever the new stream has to offer', () => {
  const all = ['hd720', 'large', 'medium', 'small', 'tiny', 'auto'], few = ['medium', 'small', 'tiny', 'auto']; // seen on a phone
  for (const preferredQuality of ['large', 'hd720', 'auto']) for (const level of [0, 1]) for (const known of [true, false]) for (const back of ['straight', 'to the car\'s screen']) {
    const { p, cover } = songPage({ cfg: { preferredQuality, metered: true } }), now = likeYouTube(p, 'large');
    p.window.__aay.perfLevel(level); // 1 is usual while the phone shows its own picture next to the car's
    let levels = known ? all : few;
    p.player.getAvailableQualityLevels = () => levels;
    if (known) p.window.__aay.applyQuality();
    leave(p); cover.end(); p.flush();
    assert.equal(now(), 'tiny');
    levels = few;
    p.qualityCalls.length = 0;
    BACK[back](p);
    levels = all;
    p.emitWindow('emptied', { target: p.video }); p.emitWindow('loadstart', { target: p.video });
    p.window.__aay.applyQuality(); p.emitWindow('playing', { target: p.video });
    cover.end(); p.flush(); pass(p, 10);
    const reloads = p.qualityCalls.filter(([from]) => from !== 'tiny');
    assert.equal(reloads.length, 1, `${preferredQuality}, ${level}, ${known}, ${back}: ${JSON.stringify(p.qualityCalls)}`);
    assert.equal(reloads[0][0], !known ? 'medium' : preferredQuality === 'auto' ? 'large' : preferredQuality);
  }
});

/** Music mode in the car: no window shows the page, the sound goes on. */
function carMusic(preferredQuality, images) {
  const cover = fakeCover(), cares = [], starts = [], start = cover.start;
  cover.standby = (player, wanted) => cares.push(wanted);
  cover.start = function (...a) { const why = start.apply(this, a); if (!why) starts.push(a[6]); return why; };
  const { p } = songPage({ cover, cfg: { preferredQuality }, Image: class {
    set src(url) { images.push(url); this.naturalWidth = /hq720/.test(url) ? 1280 : 480; this.naturalHeight = 720; this.onload(); } } });
  const now = likeYouTube(p);
  p.window.innerWidth = 1280; p.window.innerHeight = 613;
  p.window.__aay.car(true); pass(p, 4);
  p.window.__aay.audioMode(true, false); p.window.__aay.car(false); p.window.__aay.setBg(true); pass(p, 4);
  p.window.__aay.songMode(true); cover.end(); p.flush(); pass(p, 20);
  assert.equal(now(), 'tiny');
  p.qualityCalls.length = 0; starts.length = 0;
  return { p, cover, cares, starts, now };
}

test('music mode in the car: a copy of the sound waits, and the picture is asked for as the Video icon is pressed', () => {
  for (const preferredQuality of ['auto', 'hd720', 'hd1080']) {
    const images = [], { p, cover, cares, starts, now } = carMusic(preferredQuality, images);
    assert.ok(cares.length > 0 && cares.at(-1)(), 'a copy waits');
    assert.equal(images.length, 1, 'one still picture for one video');
    p.window.__aay.expectLook();
    assert.deepEqual(p.qualityCalls, [preferredQuality === 'hd1080' ? ['hd1080', 'hd1080'] : ['hd720', 'hd720']], 'before the window is there');
    assert.ok(starts[0].image && starts[0].since > 0);
    assert.equal(cares.at(-1)(), false, 'none is needed any more');
    p.advance(900);
    p.window.__aay.audioMode(false, false); p.window.__aay.car(true); p.window.__aay.setBg(false); p.window.__aay.songMode(false);
    cover.end(); p.flush(); pass(p, 12);
    assert.equal(starts.length, 1, 'one change');
    assert.equal(now(), preferredQuality === 'hd1080' ? 'hd1080' : 'hd720');
  }
});

test('the car window that was called for never opens: small again', () => {
  const { p, cover, now } = carMusic('hd720', []);
  p.window.__aay.expectLook(); cover.end(); p.flush();
  assert.equal(now(), 'hd720');
  pass(p, 40); cover.busy && cover.end(); p.flush();
  assert.equal(now(), 'tiny');
});

test('a video in the list of its formats counts, however few sizes the player names while it loads', () => {
  const { p } = songPage({ cfg: { preferredQuality: 'hd720' } });
  p.player.getAvailableQualityLevels = () => ['medium', 'small', 'tiny'];
  p.player.getPlayerResponse = () => ({ videoDetails: { videoId: p.player.getVideoData ? p.player.getVideoData().video_id : '86p7SP34qSc' },
    streamingData: { adaptiveFormats: [{ quality: 'hd1080' }, { quality: 'large' }, { quality: 'tiny' }, { quality: 'tiny', mimeType: 'audio/mp4' }] } });
  p.qualityCalls.length = 0;
  p.window.__aay.cmd('pause'); p.window.__aay.setBg(true); p.window.__aay.setBg(false);
  p.window.__aay.config && p.window.__aay.config({ preferredQuality: 'large' });
  assert.deepEqual(p.qualityCalls.at(-1), ['large', 'large']);
});

test('back in the app the page is drawn before the change begins', () => {
  const { p, cover } = songPage(), frames = [];
  p.window.requestAnimationFrame = fn => frames.push(fn);
  leave(p); p.player.setCurrentQuality('tiny'); cover.end(); p.flush();
  p.advance(20000);
  comeBack(p);
  p.window.__aay.applyQuality();
  assert.equal(cover.starts, 1);
  frames.shift()(); frames.shift()();
  p.flush();
  assert.equal(cover.starts, 2);
  assert.deepEqual(p.qualityCalls.at(-1), FULL);
  assert.equal(frames.length, 0);
});

test('a page that opened paused plays at the first tap, also when YouTube does nothing with it', () => {
  const p = playerPage({ paused: true });
  p.flush();
  p.emitWindow('loadstart', { target: p.video });
  p.video.paused = true;
  let plays = 0; p.video.play = () => { plays++; p.video.paused = false; return Promise.resolve(); };
  const tap = target => p.emit('click', { target, isTrusted: true, clientX: 100, clientY: 50, preventDefault() {}, stopImmediatePropagation() {} });
  const area = { tagName: 'DIV', closest: s => /html5-video-player/.test(s) ? {} : null, matches: () => false };
  tap(area); p.advance(3000); p.flush();
  assert.equal(plays, 1);
  // Paused again on purpose: it stays so, and a tap on the picture only shows YouTube's buttons.
  p.emitWindow('playing', { target: p.video });
  p.window.__aay.cmd('pause'); p.video.paused = true;
  p.advance(5000); p.flush();
  assert.equal(plays, 1);
  tap(area); p.advance(3000); p.flush();
  assert.equal(plays, 1);
});

test('Play from the car reaches the video when YouTube\'s own handler does nothing, and a Pause after it counts', () => {
  for (const pause of [false, true]) {
    const p = playerPage({ paused: true });
    p.flush();
    let plays = 0; p.video.paused = true; p.video.play = () => { plays++; p.video.paused = false; return Promise.resolve(); };
    p.window.__aay.H.play = () => {};
    p.window.__aay.cmd('play', 'user');
    if (pause) p.window.__aay.cmd('pause');
    p.advance(3000); p.flush();
    assert.equal(plays, pause ? 0 : 1);
  }
});

test('the page says whether its video is to be seen, for the still picture in the car', () => {
  const p = playerPage({ paused: false });
  p.flush();
  const seen = p.window.__aay.shows();
  assert.equal(seen.length, 7);
  assert.ok(seen.every(n => typeof n === 'number' && Number.isFinite(n)), JSON.stringify(seen));
  assert.equal(seen[1], 0);
  p.video.paused = true;
  assert.equal(p.window.__aay.shows()[1], 1);
});


test('Smart Song Mode: if the audio cover ends between readiness and the hide tap, never hide', () => {
  const { p, cover } = songPage();
  leave(p, true); p.player.setCurrentQuality('tiny'); cover.end(); p.flush(); p.advance(9000);
  assert.equal(p.window.__aay.unseenReady(), 'covering');
  cover.at = 30; assert.equal(p.window.__aay.unseenReady(), 'ok');
  cover.end(); p.flush();
  p.navigator.userActivation = { isActive: true };
  assert.equal(p.window.__aay.unseenGo(), 'sound not covered');
});

test('Smart Song Mode: return shows a quality guard before the audio copy is ready', () => {
  const cover = fakeCover();
  const looks = [];
  cover.showSharpLook = (player, look, same) => { looks.push({player, look, same}); };
  cover.endSharpLook = () => {};
  const { p } = songPage({ cover });
  leave(p); p.player.setCurrentQuality('tiny'); p.video.videoHeight = 144; p.video.videoWidth = 256; cover.end(); p.flush();
  cover.why = 'little loaded';
  comeBack(p);
  assert.ok(looks.length > 0, 'display protection must not wait for buffered audio');
  assert.equal(looks.at(-1).look.minHeight, 720);
  assert.equal(looks.at(-1).look.ready(), false);
  assert.deepEqual(p.qualityCalls.at(-1), TINY, 'keep playing sound without forcing an uncovered reload');
  leave(p);
  assert.equal(looks.at(-1).same(), false, 'hide again cancels the visual guard');
});

test('PiP surface pause recovers in the fast window without changing position', () => {
  for (const entry of ['leaving', 'pip']) {
    const p = playerPage({ quality: true });
    p.flush();
    p.video.currentTime = 41;
    if (entry === 'leaving') p.window.__aay.leaving();
    else p.window.__aay.pip(true);
    p.video.paused = true; p.video.trigger('pause');
    p.advance(300); p.flush();
    assert.equal(p.video.paused, false, entry);
    assert.equal(p.video.currentTime, 41);
  }
});

test('PiP fast recovery never overrides explicit pause or competing audio', () => {
  for (const stop of ['pause', 'focus']) {
    const other = { active: false };
    const p = playerPage({ otherMedia: other });
    p.flush(); p.window.__aay.leaving(); p.window.__aay.pip(true);
    p.video.paused = true; p.video.trigger('pause');
    if (stop === 'pause') p.window.__aay.cmd('pause'); else other.active = true;
    p.advance(900); p.flush();
    assert.equal(p.video.paused, true, stop);
  }
});

test('Smart Song restoration continues beyond an intermediate 360p tier and checks actual decoded dimensions', () => {
  const cover = fakeCover(), looks = [];
  cover.showSharpLook = (player, look) => looks.push(look);
  cover.endSharpLook = () => {};
  const { p } = songPage({ cover, cfg: { preferredQuality: 'hd720' } });
  leave(p); p.player.setCurrentQuality('tiny'); p.video.videoHeight = 144; p.video.videoWidth = 256;
  cover.end(); p.flush(); comeBack(p);
  p.player.setCurrentQuality('medium'); p.video.videoHeight = 360; p.video.videoWidth = 640;
  cover.end(); p.flush(); p.window.__aay.applyQuality();
  assert.ok(looks.length > 0);
  assert.equal(looks.at(-1).ready(), false);
  p.player.setCurrentQuality('hd720');
  p.window.__aay.applyQuality();
  assert.equal(looks.at(-1).minHeight, 720);
  p.video.videoHeight = 720; p.video.videoWidth = 1280;
  assert.equal(looks.at(-1).ready(), true);
});


test('Smart Song: return aborts an uncommitted downgrade and ignores its late callback', () => {
  const cover = fakeCover();
  cover.slow = true; cover.loading = true;
  const { p } = songPage({ cover });
  leave(p);
  assert.equal(cover.starts, 1);
  const late = cover.go;
  const calls = p.qualityCalls.length;
  comeBack(p);
  assert.equal(cover.busy, false);
  assert.equal(cover.stops.length, 1);
  late();
  assert.equal(p.qualityCalls.length, calls, 'no reload from the obsolete callback');
  // Even if the page has since become hidden again, the old callback cannot commit.
  leave(p);
  assert.equal(cover.starts, 2);
  late();
  assert.equal(p.qualityCalls.length, calls);
  cover.go();
  assert.deepEqual(p.qualityCalls.at(-1), TINY);
});

test('Smart Song: the sharp guard records the real visible edge after a long absence and rapid repeats', () => {
  const cover = fakeCover(), looks = [];
  cover.showSharpLook = (player, look) => looks.push(look);
  cover.endSharpLook = () => {};
  const { p } = songPage({ cover });
  leave(p); p.player.setCurrentQuality('tiny');
  p.video.videoHeight = 144; p.video.videoWidth = 256;
  cover.end(); p.flush();
  p.advance(60_000);
  cover.why = 'little loaded';
  comeBack(p);
  const first = looks.at(-1);
  assert.ok(first && first.since > 0);
  p.advance(31_000); // retries during one absence must keep the original return time
  p.window.__aay.applyQuality();
  assert.equal(looks.at(-1).since, first.since);
  leave(p, false, 1000);
  assert.equal(first.same(), false);
  p.advance(1000);
  comeBack(p);
  assert.equal(looks.at(-1).since, first.since + 33_000);
  assert.notEqual(looks.at(-1).key, first.key);
  assert.equal(first.same(), false, 'an old return cannot reveal the newest one');
});


test('Smart Song: unrelated PiP or settings taps cannot cancel the audio cover on an internal quality seek', () => {
  const { p, cover } = songPage();
  leave(p);
  const unrelated = { closest: () => null };
  p.emitWindow('pointerup', {isTrusted: true, target: unrelated, clientX: 15, clientY: 15});
  p.emitWindow('loadstart', {target: p.video});
  p.emitWindow('seeking', {target: p.video});
  assert.equal(cover.busy, true, 'the audio cover continues through the reload');
  assert.equal(cover.stops.length, 0);
  p.emitWindow('pointerdown', {isTrusted: true, target: { closest: s => s.includes('.ytp-progress-bar') }});
  p.emitWindow('seeking', {target: p.video});
  assert.deepEqual(cover.stops.at(-1), ['the user jumps', true], 'real scrubbing still wins');
});

test('Smart Song: a trusted double tap of the same side of the video cancels the cover only on a seek', () => {
  const {p,cover} = songPage();
  leave(p);
  const target = {closest: s => s.startsWith('video,') ? target : null};
  const tap = () => p.emitWindow('pointerup', {isTrusted: true, target, clientX: 20, clientY: 70});
  tap(); p.emitWindow('seeking', {target: p.video});
  assert.equal(cover.busy, true, 'one ordinary video tap is not a seek');
  p.advance(200); tap(); p.emitWindow('seeking', {target: p.video});
  assert.deepEqual(cover.stops.at(-1), ['the user jumps', true]);
});

test('Smart Song: phone standby audio is bounded, screen-off does not prewarm, and real return can use the spare', () => {
  const cover = fakeCover(), cares = [];
  cover.standby = (_player, wanted) => cares.push(wanted);
  const {p} = songPage({cover});
  leave(p); p.player.setCurrentQuality('tiny'); cover.end(); p.flush();
  p.window.__aay.applyQuality();
  assert.ok(cares.length && cares.at(-1)(), 'background phone can briefly prepare its own silent audio copy');
  const wanted = cares.at(-1);
  p.advance(16000);
  assert.equal(wanted(), false, 'does not keep a second decoder warm for a long session');
  p.window.__aay.setBg(true, true);
  assert.equal(wanted(), false, 'screen off never keeps a spare');
  p.window.__aay.setBg(true, false);
  p.window.__aay.applyQuality();
  assert.equal(cares.at(-1)(), true, 'waking the screen prewarms again');
  cover.why = 'little loaded';
  comeBack(p);
  assert.equal(cares.at(-1)(), true, 'spare remains available while the visible restoration is still pending');
  p.window.__aay.cmd('pause');
  assert.equal(cares.at(-1)(), false, 'explicit pause ends standby');
});


test('search suggestions and history links use the readable page colour, white in dark theme, without affecting all links', () => {
  for (const browse of [false,true]) {
    const css = playerPage({browse}).styleElements.map(x => x.textContent || '').join('');
    assert.match(css, /:is\(ytm-searchbox,ytm-search-box,/);
    assert.ok(css.includes('ytm-search-suggestion-renderer'));
    assert.ok(css.includes('.searchbox-dropdown'));
    assert.ok(css.includes(' :is(a,button,span,div,yt-formatted-string,ytm-formatted-string,input){color:var(--yt-spec-text-primary,var(--yt-primary-text-color,CanvasText))!important;}'));
    assert.match(css, /html\[dark\]:not\(\[dark="false"\]\) :is\(ytm-searchbox[^{}]*:is\(a,button[^{}]*\{color:#fff!important;\}/);
    assert.doesNotMatch(css, /(?:^|})a(?:\s*|:link|:visited)\{color:#fff!important;/);
  }
});


test('search history is repaired at the first paint or asynchronous insertion, scoped and restored when closed', () => {
  const style = () => { const values = new Map(); return {
    setProperty: (k,v,p='') => values.set(k,[v,p]), getPropertyValue: k => values.get(k)?.[0] || '',
    getPropertyPriority:k=>values.get(k)?.[1]||'', removeProperty:k=>values.delete(k)
  }; };
  const box = (width,height) => ({width,height,left:0,top:0});
  const field = {getBoundingClientRect:()=>box(300,40)};
  const query = {textContent:'Synthetic search',style:style(),getBoundingClientRect:()=>box(220,38)};
  const remove = {textContent:'Remove',style:style(),getBoundingClientRect:()=>box(60,38)};
  const unrelated = {textContent:'A link outside history',style:style(),getBoundingClientRect:()=>box(300,50)};
  const row = {style:style(),children:[query,remove],getBoundingClientRect:()=>box(320,40),querySelectorAll:()=>[query,remove]};
  query.parentElement=remove.parentElement=row; query.style.setProperty('color','#278fff');
  let theme = 'rgb(32,32,32)', open=false, rowsVisible=false, actionScans=0;
  const p=playerPage({searchFrames:true,computedStyle:el=>el===row?{backgroundColor:theme}:{}});
  const old=p.document.querySelectorAll.bind(p.document);
  p.document.querySelectorAll=selector=>{
    if(selector.includes('input[type="search"]')) return open?[field]:[];
    if(selector.startsWith('a,button,[role="button"]')) {actionScans++;return rowsVisible?[remove,unrelated]:[];}
    return old(selector);
  };
  p.emit('click',{target:{tagName:'BUTTON'}});
  open=true;
  p.runFrame(); // field appears before the first paint; rows not yet present
  assert.equal(query.style.getPropertyValue('color'),'#278fff');
  p.advance(1200); rowsVisible=true;
  p.mutate([{target:row,addedNodes:[row]}]); // async history arrives; no watchdog/timer
  assert.equal(query.style.getPropertyValue('color'),'#ffffff','history is repaired in its mutation callback, before a later timer');
  assert.equal(remove.style.getPropertyValue('color'),'#ffffff');
  assert.equal(unrelated.style.getPropertyValue('color'),'');
  p.advance(3501);
  const scans=actionScans;
  p.mutate([{target:unrelated,addedNodes:[unrelated]}]);
  assert.equal(actionScans,scans,'unrelated page mutations do not scan history once the opening probe has expired');
  theme='rgb(250,250,250)';p.mutate([{target:row,addedNodes:[]}]);
  assert.equal(query.style.getPropertyValue('color'),'#161616','white is not forced on a light row');
  open=false;p.emit('click',{target:{tagName:'BUTTON'}});p.runFrame();
  assert.equal(query.style.getPropertyValue('color'),'#278fff');
  assert.equal(remove.style.getPropertyValue('color'),'');
  theme='rgb(32,32,32)';
  p.emit('click',{target:{tagName:'BUTTON'}});
  open=true; rowsVisible=true;
  p.runFrame();
  assert.equal(query.style.getPropertyValue('color'),'#ffffff','synchronously mounted history is already white at its first frame');
  p.window.__aay.setBg(true,true);
  const hiddenScans=actionScans;
  p.mutate([{target:row,addedNodes:[row]}]);
  assert.equal(actionScans,hiddenScans,'hidden page must not run visual repair');
});

test('YouTube transient menu closes through its own scrim before PiP, not a confirmation form', () => {
  let dismissed=0, visible=true, form=false;
  const close={click(){dismissed++;visible=false;},getBoundingClientRect:()=>({width:300,height:300})};
  const sheet={getBoundingClientRect:()=>({width:320,height:visible?200:0}),querySelector:s=>s.startsWith('input')?(form?{}:null):{},
    querySelectorAll:s=>s.includes('bottom-sheet-scrim')?[close]:[]};
  const p=playerPage({quality:true});
  const old=p.document.querySelectorAll.bind(p.document);
  p.document.querySelectorAll=s=>s.startsWith('ytm-menu-popup-renderer')?[sheet]:old(s);
  assert.equal(p.window.__aay.dismissTransientMenu(),true);
  assert.equal(dismissed,1);
  visible=true;form=true;
  assert.equal(p.window.__aay.dismissTransientMenu(),false,'confirmation/form does not auto-close');
  form=false;
  p.window.__aay.pip(true);
  assert.equal(dismissed,2,'old visible menu closes before entering PiP');
});

test('mini layout coalesces repeated equal synthetic viewport resizes', () => {
  const p=playerPage({quality:true});p.flush();
  let calls=0;p.player.setInternalSize=()=>{calls++;};
  p.window.__aay.mini(true);
  p.flush();
  assert.equal(calls,1,'identical dimensions do not trigger repeated YouTube layout');
  p.resizeTo(448,252);
  p.window.__aay.mini(false);p.flush();
  assert.equal(calls,2,'full-size transition still updates actual geometry');
});

test('a possible audio tail defers a PiP interruption without hard hold, until genuine quiet', () => {
  const p=playerPage({quality:true});
  let state=1, holds=0;
  p.window.AAYNative.otherMediaRecoveryState=()=>state;
  p.window.AAYNative.otherMediaHold=()=>{holds++;return true;};
  p.flush();p.window.__aay.pip(true);
  p.video.currentTime=42;p.video.paused=true;p.video.trigger('pause');
  p.advance(3000);p.flush();
  assert.equal(p.video.paused,true,'no focus request on possible tail');
  assert.equal(holds,0,'not declared another app');
  state=0;
  p.advance(7000);p.window.__aay.checkBackgroundPlayback();p.flush();
  assert.equal(p.video.paused,false,'eligible quiet resumes normal recovery');
  assert.ok(p.video.currentTime>=42);
});

test('explicit Pause wins over a deferred recovery even when audio later becomes quiet', () => {
  const p=playerPage({quality:true});
  let state=1;
  p.window.AAYNative.otherMediaRecoveryState=()=>state;
  p.flush();p.window.__aay.pip(true);
  p.video.paused=true;p.video.trigger('pause');
  p.advance(400);p.window.__aay.cmd('pause');state=0;
  p.window.__aay.cmd('play','recovery');
  p.advance(8000);p.flush();
  assert.equal(p.video.paused,true);
});

test('Smart Song stale HD label keeps the same return guard until confirmed fresh frames', () => {
  const cover=fakeCover(),looks=[];
  cover.showSharpLook=(player,look)=>looks.push(look);
  cover.endSharpLook=()=>{};
  const {p}=songPage({cover,cfg:{preferredQuality:'hd720'}});
  leave(p);p.player.setCurrentQuality('tiny');p.video.videoHeight=144;p.video.videoWidth=256;
  cover.end();p.flush();comeBack(p);
  const first=looks.at(-1);
  assert.ok(first);
  p.player.setCurrentQuality('hd720');p.video.videoHeight=720;p.video.videoWidth=1280;
  p.window.__aay.applyQuality();
  assert.equal(looks.at(-1).key,first.key,'do not clear the owed transition from label/dimensions alone');
  looks.at(-1).onReady();
  const count=looks.length;
  p.window.__aay.applyQuality();
  assert.equal(looks.length,count,'fresh frame confirmation completes the return without recreating the mask');
});

// Bounded phone-only compatibility negotiation, never a new media path.
const AAC_AUDIO = 'audio/mp4; codecs="mp4a.40.2"';
const OPUS_AUDIO = 'audio/webm; codecs="opus"';
test('audio Auto and unrecognized preferences are the exact original capability answers', () => {
  for (const pref of ['auto', '', 'invalid', undefined]) {
    const queried = [];
    const p = playerPage({cfg:{audioCompatibility:pref}, mediaSupport:t=>{queried.push(t); return t===AAC_AUDIO;}});
    assert.equal(p.MediaSource.isTypeSupported(AAC_AUDIO),true);
    assert.equal(p.MediaSource.isTypeSupported(OPUS_AUDIO),false);
    assert.deepEqual(queried,[AAC_AUDIO,OPUS_AUDIO]); // no extra support probes
  }
});
test('optional hint restricts only a known alternate when original preferred support is real', () => {
  for (const [choice, preferred, alternate] of [['aac-lc',AAC_AUDIO,OPUS_AUDIO],['opus',OPUS_AUDIO,AAC_AUDIO]]) {
    const p=playerPage({cfg:{audioCompatibility:choice}});
    assert.equal(p.MediaSource.isTypeSupported(preferred),true);
    assert.equal(p.MediaSource.isTypeSupported(alternate),false);
    const unsupported=playerPage({cfg:{audioCompatibility:choice},mediaSupport:t=>t!==preferred});
    assert.equal(unsupported.MediaSource.isTypeSupported(preferred),false);
    assert.equal(unsupported.MediaSource.isTypeSupported(alternate),true);
    const unavailable=playerPage({cfg:{audioCompatibility:choice},mediaSupport:t=>{if(t===preferred)throw Error('not available');return true;}});
    assert.equal(unavailable.MediaSource.isTypeSupported(alternate),true);
  }
});
test('unknown, combined, malformed, HE-AAC and video MIME retain exact original behavior', () => {
  const caps={vp9:0,av1:0,h264:1080};
  const p=playerPage({cfg:{audioCompatibility:'aac-lc',decodeCaps:caps}});
  const auto=playerPage({cfg:{audioCompatibility:'auto',decodeCaps:caps}});
  for(const mime of ['audio/webm','audio/webm; codecs="opus, vp09.00.51.08"', 'audio/webm; codecs="opus"; channels=2',
    'audio/ogg; codecs="opus"','audio/mp4; codecs="mp4a.40.5"','audio/mpeg','audio/webm; codecs="opus',
    'video/mp4; codecs="avc1.4d401f, mp4a.40.2"']) assert.equal(p.MediaSource.isTypeSupported(mime),auto.MediaSource.isTypeSupported(mime),mime);
  assert.equal(p.MediaSource.isTypeSupported('video/webm; codecs="vp09.00.51.08"; height=1080'),false);
});
test('car, browse, and car transfer preserve codec behavior; switching preference requires new page', () => {
  for(const mode of [{car:true},{browse:true},{carSound:true}]){
    const p=playerPage({...mode,cfg:{audioCompatibility:'aac-lc'}});
    assert.equal(p.MediaSource.isTypeSupported(OPUS_AUDIO),true);
  }
  const p=playerPage({cfg:{audioCompatibility:'aac-lc'}});
  assert.equal(p.MediaSource.isTypeSupported(OPUS_AUDIO),false);
  p.window.__aay.isCar=true;
  assert.equal(p.MediaSource.isTypeSupported(OPUS_AUDIO),true);
  p.window.__aay.isCar=false;
  p.window.__AAY_CFG.audioCompatibility='auto';
  assert.equal(p.MediaSource.isTypeSupported(OPUS_AUDIO),true);
  p.window.__AAY_CFG.audioCompatibility='opus';
  assert.equal(p.MediaSource.isTypeSupported(AAC_AUDIO),true);
});
test('native HTMLMediaElement supports the preference, while absent APIs and real errors fail open', () => {
  const p=playerPage({cfg:{audioCompatibility:'aac-lc'},canPlayAudio:t=>t===AAC_AUDIO?'probably':'maybe'});
  assert.equal(p.video.canPlayType(AAC_AUDIO),'probably');
  assert.equal(p.video.canPlayType(OPUS_AUDIO),'');
  p.emit('error',{target:{tagName:'IMG',error:{code:4}}});
  assert.equal(p.video.canPlayType(OPUS_AUDIO),'');
  p.video.error={code:4};
  p.emit('error',{target:p.video});
  assert.equal(p.video.canPlayType(OPUS_AUDIO),'maybe');
  assert.equal(p.MediaSource.isTypeSupported(OPUS_AUDIO),true);
  const unsupported=playerPage({cfg:{audioCompatibility:'aac-lc'},noMediaSource:true,canPlayAudio:t=>t===AAC_AUDIO?'':'probably'});
  assert.equal(unsupported.video.canPlayType(OPUS_AUDIO),'probably');
  const maybe=playerPage({cfg:{audioCompatibility:'aac-lc'},canPlayAudio:t=>t===AAC_AUDIO?'maybe':'probably'});
  assert.equal(maybe.video.canPlayType(OPUS_AUDIO),'probably');
});
test('MediaCapabilities returns original audio result unless preferred native config is supported', async () => {
  const seen=[];
  const native = cfg=>{seen.push(cfg);return Promise.resolve({supported:true,smooth:true,powerEfficient:false});};
  const p=playerPage({cfg:{audioCompatibility:'opus',decodeCaps:{}},audioDecodingInfo:native});
  const cfg={type:'media-source',audio:{contentType:AAC_AUDIO,channels:'2',bitrate:128000,samplerate:48000}};
  const result=await p.navigator.mediaCapabilities.decodingInfo(cfg);
  assert.equal(result.supported,false);
  assert.equal(seen.length,2);
  assert.equal(seen[1].audio.contentType,OPUS_AUDIO);
  assert.equal(seen[1].audio.channels,'2');
  assert.equal(cfg.audio.contentType,AAC_AUDIO);
  const combined={...cfg,video:{contentType:'video/mp4; codecs="avc1.4d401f"',width:640,height:360,framerate:30}};
  const mixed=await p.navigator.mediaCapabilities.decodingInfo(combined);
  assert.equal(mixed.supported,true);
  const unavailable=playerPage({cfg:{audioCompatibility:'opus',decodeCaps:{}},audioDecodingInfo:x=>Promise.resolve({supported:x.audio.contentType!==OPUS_AUDIO,smooth:true})});
  assert.equal((await unavailable.navigator.mediaCapabilities.decodingInfo(cfg)).supported,true);
});


test('optional pressure never changes already selected video quality', () => {
  const p=playerPage({quality:true,cfg:{preferredQuality:'hd1080'}});
  p.flush();
  const calls=p.qualityCalls.length;
  p.window.__aay.perfLevel(0,30000,true);
  p.advance(31000);p.runIntervals();p.flush();
  p.window.__aay.perfLevel(0,30000,false);
  assert.equal(p.qualityCalls.length,calls);
});

test('hidden audio suspends visual DOM and compositor probes, visible PiP restores them', () => {
  const p=playerPage(), a=p.window.__aay, requests=[], cancelled=[];
  let next=0;
  p.video.requestVideoFrameCallback=fn=>{requests.push({fn,id:++next});return next;};
  p.video.cancelVideoFrameCallback=id=>cancelled.push(id);
  p.flush();p.advance(31000);p.runIntervals();
  assert.equal(requests.length,1);
  a.setBg(true);p.flush();
  assert.deepEqual(cancelled,[1]);assert.equal(a.pageObserved(),false);
  const before=p.centerQueries, count=p.activeIntervals;
  for(let i=0;i<3;i++){
    p.video.currentTime+=31;p.advance(31000);p.video.trigger('playing');p.runIntervals();p.flush();
  }
  assert.equal(p.centerQueries,before,'zero hidden centre-control DOM traversal');
  assert.equal(requests.length,1,'no fresh hidden compositor callbacks');
  assert.equal(p.activeIntervals,count,'hidden intervals remain bounded');
  assert.equal(p.perfReports.at(-1).displayed,-1);
  a.pip(true);p.flush();p.advance(31000);p.runIntervals();
  assert.equal(a.pageObserved(),true);assert.ok(requests.length>=2);
  requests[0].fn(0,{presentedFrames:200000});
  assert.ok(a.perf().rvfcHandle>0,'obsolete request must not clear new callback');
  a.pip(false);a.setBg(true);p.flush();
  assert.equal(a.pageObserved(),false);
  a.setBg(false);p.flush();assert.equal(a.pageObserved(),true);
});

test('initial audio-only document never spends its first window observing hidden DOM', () => {
  const p=playerPage({carSound:true});
  assert.equal(p.window.__aay.pageObserved(),false);
  p.advance(15000);p.runIntervals();p.flush();
  assert.equal(p.window.__aay.pageObserved(),false);
  assert.equal(p.centerQueries,0);
});


test('playback hold never intercepts pauses on auxiliary or replaced elements', () => {
  const p = playerPage({ quality: true });
  p.flush();
  p.window.__aay.mini(true);
  const auxiliary = new p.video.constructor();
  auxiliary.tagName = 'AUDIO';
  auxiliary.pause();
  assert.equal(auxiliary.paused, true);
  const previous = p.video;
  const next = p.replaceVideo();
  previous.pause();
  assert.equal(previous.paused, true);
  next.pause();
  assert.equal(next.paused, false, 'primary video still protected');
});


test('Smart Song: audio reference survives a low-bitrate tier and protects against repeated quality loss', () => {
  const {p, cover} = songPage();
  leave(p);
  p.player.setCurrentQuality('tiny'); cover.rate = 61;
  cover.end(); p.flush();
  assert.deepEqual(p.qualityCalls.at(-1), ['small','small']);
  p.player.setCurrentQuality('small'); cover.rate = 62;
  cover.end(); p.flush();
  assert.deepEqual(p.qualityCalls.at(-1), ['medium','medium']);
});

test('Smart Song: production cache is audio only and screen off releases standby immediately', () => {
  const cover = fakeCover();
  let audioOnly = 0, stops = 0;
  cover.useAudioOnlyCache = () => audioOnly++;
  cover.stopStandby = () => stops++;
  const {p} = songPage({cover});
  assert.equal(audioOnly, 1);
  leave(p); p.player.setCurrentQuality('tiny'); cover.end(); p.flush();
  const before = stops;
  p.window.__aay.setBg(true, true);
  assert.ok(stops > before);
});
