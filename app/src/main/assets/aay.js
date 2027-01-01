/*
 * AAYoutube page script. Injected before YouTube's own scripts run (document start).
 * Settings arrive as window.__AAY_CFG and can be changed live with __aay.config({...}).
 * Everything is best-effort: YouTube changes its page often, so each feature is isolated in
 * try/catch and a failing one never breaks the others.
 */
(function () {
  'use strict';
  if (window.top !== window.self) return;
  if (window.__aay) return;
  if (!/(^|\.)youtube\.com$/.test(location.hostname)) return;

  var resetAudioHint = function () {};

  /* Automatic codec selection: Chromium and YouTube choose among supported
   * formats. Block only combinations beyond device decoder limits, keeping
   * unsupported software-intensive formats away from high resolutions. */
  (function () {
    var C0 = window.__AAY_CFG || {};
    /* Resolution gate, per codec. Android's codec list (native decodeCaps:
     * {vp9, av1, h264} -> max hardware height) decides which codec can play which
     * tier, so 8K stays available through AV1 when only VP9 cannot do it (8K VP9
     * froze ~20 s). A codec without a hardware decoder is limited to 1080p
     * (software). Without native caps (older host), fall back to Chromium's
     * MediaCapabilities probe result cached from the previous page load. */
    var caps = C0.decodeCaps && typeof C0.decodeCaps === 'object' ? C0.decodeCaps : null;
    var SOFTWARE_MAX = 1080; // only when no supported hardware codec covers this size
    var maxSmoothHeight = 0;
    try {
      if (caps) localStorage.removeItem('aay-max-smooth-h'); // stale guess from the probe
      else maxSmoothHeight = parseInt(localStorage.getItem('aay-max-smooth-h') || '0', 10) || 0;
    } catch (e) {}
    function codecFamily(t) {
      if (/av01/.test(t)) return 'av1';
      if (/vp0?9/.test(t)) return 'vp9';
      if (/avc[13]|h264/.test(t)) return 'h264';
      return '';
    }
    // Short side, so a vertical 1080x1920 video counts as 1080p.
    function videoSize(t) {
      var h = /height\s*=\s*(\d+)/.exec(t), w = /width\s*=\s*(\d+)/.exec(t);
      var hv = h ? parseInt(h[1], 10) : 0, wv = w ? parseInt(w[1], 10) : 0;
      return hv && wv ? Math.min(hv, wv) : hv;
    }
    // VP9 profile 2/3 and AV1 10-bit are YouTube's HDR streams.
    function tenBit(t) { return /vp09\.0[23]\./.test(t) || /av01\.\d\.\d+[mh]\.1[02]/.test(t); }
    function typeFps(t) { var m = /framerate\s*=\s*([\d.]+)/.exec(t); return m ? parseFloat(m[1]) : 0; }
    function hardwareLimit(family, fps, isTenBit) {
      if (!caps || !(family in caps)) return 0;
      if (isTenBit && (family + '_hdr') in caps && !parseInt(caps[family + '_hdr'], 10)) return 0;
      var limit = parseInt(caps[family], 10) || 0;
      if (fps > 32 && (family + '_60') in caps)
        limit = Math.min(limit, parseInt(caps[family + '_60'], 10) || 0);
      return limit;
    }
    function hardwareAlternative(family, size, fps) {
      if (!caps || !size) return false;
      return ['vp9', 'av1', 'h264'].some(function (candidate) {
        return candidate !== family && hardwareLimit(candidate, fps, false) >= size;
      });
    }
    function tooLargeFor(family, size, fps, isTenBit) {
      // MIME-only probes have no size. YouTube often negotiates formats this
      // way, so reject a wholly software codec if a hardware codec can handle
      // ordinary playback (720p); otherwise software VP9/AV1 remains selectable.
      if (!size) {
        return !!(caps && family && family in caps &&
          hardwareLimit(family, fps, isTenBit) === 0 &&
          hardwareAlternative(family, 720, fps));
      }
      if (caps && family && family in caps) {
        var hardware = hardwareLimit(family, fps, isTenBit);
        if (size && hardware >= size) return false;
        // Prefer hardware decoding at this size. Only fall back to software
        // when every known codec lacks a suitable hardware decoder.
        if (hardwareAlternative(family, size, fps)) return true;
        return !!size && size > SOFTWARE_MAX;
      }
      return !!size && !!maxSmoothHeight && size > maxSmoothHeight;
    }
    function tooLarge(t) {
      return tooLargeFor(codecFamily(t), videoSize(t), typeFps(t), tenBit(t));
    }
    function blocked(type) {
      var t = String(type || '').toLowerCase();
      if (t.indexOf('video/') < 0 && t.indexOf('codecs') < 0) return false;
      return tooLarge(t);
    }
    // Clear the former fixed AV1 preference once; leave future choices to
    // Chromium and YouTube, with the hardware capability gate remaining.
    try {
      if (localStorage.getItem('aay-auto-codec-migrated') !== '1') {
        localStorage.removeItem('yt-player-av1-pref');
        localStorage.setItem('aay-auto-codec-migrated', '1');
      }
    } catch (e) {}
    if (caps) try {
      console.log('[aay] decode limits (hardware, from Android) ' + JSON.stringify(caps));
    } catch (e) {}
    // Optional phone audio-format compatibility hint. This never claims
    // support, touches a combined/video type, or changes Android Auto.
    var audioChoice = C0.audioCompatibility;
    var audioPreferredType = audioChoice === 'aac-lc' ? 'audio/mp4; codecs="mp4a.40.2"' :
        audioChoice === 'opus' ? 'audio/webm; codecs="opus"' : '';
    var audioDisabled = false, audioRestricted = false;
    resetAudioHint = function () { audioDisabled = true; };
    function audioHintActive() {
      var a = window.__aay;
      return !!audioPreferredType && !audioDisabled && C0.audioCompatibility === audioChoice &&
          !window.__AAY_BROWSE && !window.__AAY_CAR && !window.__AAY_AUDIO_ONLY &&
          !(a && (a.isCar || a.audioOnly));
    }
    function knownAudioFormat(type) {
      // Deliberately narrow: no combined MIME, multiple codecs, ambiguous
      // profile, other container, or parameter that could alter the meaning.
      if (typeof type !== 'string' || type.length > 128) return '';
      var m = /^\s*audio\/(mp4|webm)\s*;\s*codecs\s*=\s*(?:"(mp4a\.40\.2|opus)"|(mp4a\.40\.2|opus))\s*$/i.exec(type);
      if (!m) return '';
      var container = m[1].toLowerCase(), codec = (m[2] || m[3]).toLowerCase();
      if (container === 'mp4' && codec === 'mp4a.40.2') return 'aac-lc';
      if (container === 'webm' && codec === 'opus') return 'opus';
      return '';
    }
    function audioAlternative(type) {
      var known = audioHintActive() && knownAudioFormat(type);
      return !!known && known !== audioChoice;
    }
    function restrictAudio(type, originalSupport) {
      if (!audioAlternative(type)) return false;
      // Probe only the original implementation; exceptions or missing APIs
      // fail open. Never replace a native false/empty result with true.
      try {
        if (!originalSupport(audioPreferredType)) return false;
      } catch (e) { return false; }
      audioRestricted = true;
      return true;
    }
    if (audioPreferredType) {
      // A real media failure after our hint: release this document's hint
      // once. Never initiate playback, seek, fetch, or reload automatically.
      // If the provider offered no compatible track, Auto/reopen is the
      // explicit escape hatch (no offer disclosure via capability APIs).
      document.addEventListener('error', function (event) {
        var target = event && event.target;
        if (!audioDisabled && audioRestricted && target && /^(VIDEO|AUDIO)$/.test(target.tagName || '') && target.error) {
          audioDisabled = true;
          console.log('[aay] audio compatibility hint released for this page after media error');
        }
      }, true);
    }
    function wrapStatic(Ctor) {
      if (!Ctor || typeof Ctor.isTypeSupported !== 'function' || Ctor.isTypeSupported.__aay) return;
      var orig = Ctor.isTypeSupported.bind(Ctor);
      var f = function (type) {
        if (blocked(type)) return false;
        var supported = orig(type);
        return supported && restrictAudio(type, orig) ? false : supported;
      };
      f.__aay = true;
      Ctor.isTypeSupported = f;
    }
    try { wrapStatic(window.MediaSource); } catch (e) {}
    try { wrapStatic(window.ManagedMediaSource); } catch (e) {}
    try {
      var proto = window.HTMLMediaElement && HTMLMediaElement.prototype;
      if (proto && typeof proto.canPlayType === 'function' && !proto.canPlayType.__aay) {
        var origCan = proto.canPlayType;
        var can = function (type) {
          if (blocked(type)) return '';
          var result = origCan.call(this, type), element = this;
          return result && restrictAudio(type, function (t) { return origCan.call(element, t) === 'probably'; }) ? '' : result;
        };
        can.__aay = true;
        proto.canPlayType = can;
      }
    } catch (e) {}
    try {
      var mc = navigator.mediaCapabilities;
      if (mc && typeof mc.decodingInfo === 'function' && !mc.decodingInfo.__aay) {
        var origInfo = mc.decodingInfo.bind(mc);
        var info = function (cfg) {
          var t = cfg && cfg.video && cfg.video.contentType;
          var v0 = cfg && cfg.video, size = v0 ? Math.min(v0.height || 0, v0.width || v0.height || 0) : 0;
          var lt = String(t || '').toLowerCase();
          var big = tooLargeFor(codecFamily(lt), size, v0 && v0.framerate || 0, tenBit(lt));
          if (big || blocked(t)) return Promise.resolve({ supported: false, smooth: false, powerEfficient: false });
          if (cfg && !cfg.video && cfg.audio && audioAlternative(cfg.audio.contentType)) {
            return origInfo(cfg).then(function (result) {
              if (!result || !result.supported || !audioAlternative(cfg.audio.contentType)) return result;
              // Preserve all audio query constraints, use only native answers.
              var preferred = Object.assign({}, cfg, {audio: Object.assign({}, cfg.audio, {contentType: audioPreferredType})});
              return Promise.resolve().then(function () { return origInfo(preferred); }).then(function (choice) {
                if (!choice || !choice.supported || !audioAlternative(cfg.audio.contentType)) return result;
                audioRestricted = true;
                return {supported: false, smooth: false, powerEfficient: false};
              }, function () { return result; });
            });
          }
          return origInfo(cfg);
        };
        info.__aay = true;
        mc.decodingInfo = info;
        // Probe the real decoder once per page (cheap, async). Largest height at
        // which VP9 or AV1 decodes smoothly becomes the limit for the next load.
        var tiers = [[7680, 4320], [5120, 2880], [3840, 2160], [2560, 1440]];
        var codecs = ['video/webm; codecs="vp09.00.51.08"', 'video/mp4; codecs="av01.0.16M.08"'];
        var probe = function (i) {
          if (i >= tiers.length) return Promise.resolve(1080);
          var w = tiers[i][0], h = tiers[i][1];
          return Promise.all(codecs.map(function (ct) {
            return origInfo({ type: 'media-source', video: { contentType: ct, width: w, height: h,
              bitrate: h >= 4320 ? 40000000 : h >= 2160 ? 20000000 : 10000000, framerate: 30 } })
              .then(function (r) { return !!(r && r.supported && r.smooth); }, function () { return false; });
          })).then(function (ok) { return ok.indexOf(true) >= 0 ? h : probe(i + 1); });
        };
        if (!caps) probe(0).then(function (h) {
          var limit = h >= 4320 ? 0 : h; // 0: the device handles every tier
          try { localStorage.setItem('aay-max-smooth-h', String(limit)); } catch (e) {}
          if (limit !== maxSmoothHeight)
            console.log('[aay] smooth decode limit ' + (limit ? limit + 'p' : 'none') +
              ' (applies from next page load)');
          if (!maxSmoothHeight) maxSmoothHeight = limit; // tighten now; never loosen mid-page
        }, function () {});
      }
    } catch (e) {}
  })();

  var CFG = window.__AAY_CFG || {};
  var N = window.AAYNative || null;
  var BRIDGE_TOKEN = window.__AAY_BRIDGE_TOKEN || '';
  var BROWSE = !!window.__AAY_BROWSE;
  // YouTube reads this preference during player creation. Persist it before
  // its scripts run so initial playback need not start at adaptive 144p.
  var ownQualityWrite = false;
  function writeYouTubeQuality(q) {
    if (BROWSE) return;
    ownQualityWrite = true;
    try {
      if (q === 'auto') localStorage.removeItem('yt-player-quality');
      else if (/^(tiny|small|medium|large|hd720|hd1080|hd1440|hd2160|highres)$/.test(q)) {
        var now = Date.now();
        localStorage.setItem('yt-player-quality', JSON.stringify({
          data: q, creation: now, expiration: now + 2419200000
        }));
      }
    } catch (e) {} // Storage can be disabled by a WebView profile.
    ownQualityWrite = false;
  }
  // YouTube stores the user's manual pick itself ({"data":"{\"quality\":2160,...}"}):
  // the most markup-independent signal that a resolution was chosen in its menu.
  function youTubeStoredQuality(value) {
    try {
      var outer = JSON.parse(value), data = outer && outer.data;
      var inner = typeof data === 'string' && data.charAt(0) === '{' ? JSON.parse(data) : data;
      var n = inner && typeof inner === 'object' ? inner.quality : inner;
      return { 144: 'tiny', 240: 'small', 360: 'medium', 480: 'large', 720: 'hd720', 1080: 'hd1080',
        1440: 'hd1440', 2160: 'hd2160', 4320: 'highres' }[parseInt(n, 10)] ||
        (/^(tiny|small|medium|large|hd720|hd1080|hd1440|hd2160|highres)$/.test(n) ? n : null);
    } catch (e) { return null; }
  }
  if (!BROWSE) try {
    var origSetItem = Storage.prototype.setItem;
    Storage.prototype.setItem = function (k, v) {
      var r = origSetItem.apply(this, arguments);
      try {
        if (!ownQualityWrite && k === 'yt-player-quality' && this === window.localStorage &&
            typeof A.adoptUserQuality === 'function' &&
            A.qualityTapAt && Date.now() - A.qualityTapAt < 5000 &&
            A.qualityTapVideo === ((location.search.match(/[?&]v=([^&]+)/) || [])[1] || '')) {
          var q = youTubeStoredQuality(v);
          // YouTube also writes its *current adaptive tier* here. It is not
          // always an intentional change of the user's saved maximum.
          // Persist only the exact quality option identified by the click.
          if (q && q === A.qualityTapChoice && q !== CFG.preferredQuality)
            A.adoptUserQuality(q, 'YouTube saved pick');
        }
      } catch (e) {}
      return r;
    };
  } catch (e) {}
  /* Smart Song Mode (below) also counts for a page that starts with nobody looking: its first video starts small. */
  // Production return-to-picture uses fresh HD frame verification, not a
  // second video decoder or a cached low-resolution film.
  if (!BROWSE && window.__aayCover && window.__aayCover.useAudioOnlyCache) window.__aayCover.useAudioOnlyCache();
  var SONG_TIERS = ['tiny', 'small', 'medium'];
  var songFloor = 0;
  try { songFloor = Math.max(0, Math.min(2, parseInt(localStorage.getItem('aay-song-tier') || '0', 10) || 0)); } catch (e) {}
  function songModeOn() { return !BROWSE && CFG.smartSongMode !== false && CFG.backgroundPlay !== false; }
  var startsSmall = songModeOn() && !!window.__AAY_SONG_MODE && !window.__AAY_CAR;
  if (!BROWSE) writeYouTubeQuality(startsSmall ? SONG_TIERS[songFloor] : CFG.preferredQuality || 'hd720');
  // The secondary browse WebView is never allowed competing audible playback.
  if (BROWSE) {
    try {
      var browsePlay = HTMLMediaElement.prototype.play;
      HTMLMediaElement.prototype.play = function () {
        this.muted = true;
        return browsePlay.apply(this, arguments);
      };
      document.addEventListener('playing', function (event) {
        if (event.target && event.target instanceof HTMLMediaElement)
          event.target.muted = true;
      }, true);
    } catch (e) {}
  }
  /* Moving to another screen: the old player is heard until this page plays. Android gives the sound to one
   * page at a time, so this one starts silent: a video that never had sound does not ask for it. YouTube
   * reads and writes what it wants meanwhile, and gets that with loud(). */
  var loudNow = null;
  var quietMs = Math.min(20000, (Number(window.__AAY_QUIET_UNTIL) || 0) - Date.now());
  if (!BROWSE && quietMs > 0) try {
    var mutedProp = Object.getOwnPropertyDescriptor(HTMLMediaElement.prototype, 'muted');
    var quietPlay = HTMLMediaElement.prototype.play, wished = new WeakMap(), quieted = new Set();
    var hush = function (v) {
      if (!wished.has(v)) wished.set(v, mutedProp.get.call(v));
      quieted.add(v);
      mutedProp.set.call(v, true);
    };
    Object.defineProperty(HTMLMediaElement.prototype, 'muted', {
      configurable: true, enumerable: mutedProp.enumerable,
      get: function () { return loudNow && wished.has(this) ? wished.get(this) : mutedProp.get.call(this); },
      set: function (on) {
        if (!loudNow) return mutedProp.set.call(this, on);
        wished.set(this, !!on);
        hush(this);
      }
    });
    HTMLMediaElement.prototype.play = function () {
      if (loudNow) hush(this);
      return quietPlay.apply(this, arguments);
    };
    document.addEventListener('loadstart', function (e) {
      if (loudNow && e.target instanceof HTMLMediaElement) hush(e.target);
    }, true);
    loudNow = function () {
      loudNow = null;
      Object.defineProperty(HTMLMediaElement.prototype, 'muted', mutedProp);
      quieted.forEach(function (v) { try { v.muted = wished.get(v); } catch (e) {} });
      console.log('[aay] this page has the sound now');
    };
    setTimeout(function () { if (loudNow) loudNow(); }, quietMs);
  } catch (e) { loudNow = null; }
  var A = window.__aay = { H: {}, isBg: false, isCar: !!window.__AAY_CAR, audioOnly: !!window.__AAY_AUDIO_ONLY && !BROWSE, isLand: false };
  A.loud = function () { standStill(null); if (loudNow) loudNow(); };
  /* The change-over between two players: the old one says where it is, the new one meets it there. Both are on
   * this phone, so they read the same clock. Standing still is a speed of 0: unlike a pause it makes YouTube
   * stop nothing, and it need not know. */
  var dryAt = 0, DRY_MS = 400;
  A.where = function () {
    var v = getVideo();
    if (!v) return null;
    var now = Date.now(), dry = !v.paused && !v.ended && !v.seeking && v.readyState < 3;
    dryAt = dry ? dryAt || now : 0;
    return [v.currentTime, now, v.playbackRate || 1, v.paused || v.ended ? 0 : 1, dry && now - dryAt >= DRY_MS ? 1 : 0];
  };
  /** For the still picture over a new page in the car, CarStart.kt: is the video to be seen, and in its own quality? */
  A.shows = function () {
    var v = getVideo(), p = ytPlayer();
    if (!v) return null;
    var q = typeof v.getVideoPlaybackQuality === 'function' ? v.getVideoPlaybackQuality() : null, wanted = availableQuality(p, desiredQuality());
    return [v.readyState, v.paused || v.ended ? 1 : 0, v.seeking ? 1 : 0, isAd() ? 1 : 0, v.videoWidth ? qualityHeight[qualityNow(p)] || 0 : 0,
      qualityHeight[wanted] || 0, q ? q.totalVideoFrames || 0 : Math.round(v.currentTime * 10)];
  };
  var still = null, jumps = 0, jumpAt = 0, MEET_MS = 8000;
  function standStill(v, ms) {
    if (still && (still.v !== v || !v)) {
      clearTimeout(still.timer);
      try { still.v.playbackRate = still.rate; } catch (e) {}
      still = null;
    }
    if (!v) return;
    if (!still) still = { v: v, rate: v.playbackRate || 1 };
    if (v.playbackRate) v.playbackRate = 0;
    clearTimeout(still.timer);
    still.timer = setTimeout(function () { standStill(null); }, ms + 700); // nobody came back for it
  }
  function standsStill(v) { return !!still && still.v === v; }
  window.addEventListener('ratechange', function (e) {
    if (standsStill(e.target)) e.stopImmediatePropagation();
  }, true);
  /** Answers after how many ms to ask again; 0: change over now. */
  /* The old player is only let go for one that can go on by itself. On a drive (Dec 30, 2026) the new one had just
   * loaded its better picture then: it stood still 0.2 s before and the sound came late. Not without end. */
  var meetSince = 0, stalledAt = 0;
  function unsettled(v) {
    var now = Date.now(), left = v.duration - v.currentTime, ready = 0, p = ytPlayer();
    if (!meetSince) meetSince = now;
    if (now - meetSince > MEET_MS) return false;
    try { for (var i = 0; i < v.buffered.length; i++) if (v.buffered.start(i) <= v.currentTime + 0.1 && v.buffered.end(i) > v.currentTime) ready = v.buffered.end(i) - v.currentTime; } catch (e) { return false; }
    if (now - stalledAt < 400 || ready < Math.min(2, left - 0.5)) return true;
    return now - meetSince < MEET_MS / 2 && !!pictureOwed(p, qualityVideoId());
  }
  A.meet = function (old) {
    var v = getVideo();
    if (!v || !old || v.ended || PAUSED || bgWatch.explicitPause) { standStill(null); return 0; }
    if (v.seeking || v.readyState < 3 || v.paused) { stalledAt = Date.now(); return 120; }
    // The old one has run dry: nobody hears it, though it is not paused. The new one goes on from about there; it waited
    // for the old one until that had loaded again, 3.5 s of silence on an emulator.
    if (old[4]) {
      standStill(null);
      if (v.currentTime - old[0] > -0.3 && v.currentTime - old[0] < 5) {
        console.log('[aay] the old player has run dry, the new one goes on ' + Math.round((v.currentTime - old[0]) * 1000) + ' ms further');
        return 0;
      }
    }
    if (old[3] && !old[4] && unsettled(v)) { if (still) standStill(v, 300); return 150; }
    if (!old[3] || old[4]) {
      // The old one is silent already, stopped by the change of its window: go on from there.
      standStill(null);
      if (jumps >= 2 || Math.abs(v.currentTime - old[0]) < 0.3) return 0;
      jumps++;
      jumpAt = Date.now();
      v.currentTime = old[0];
      return 150;
    }
    var rate = old[2], there = old[0] + (Date.now() - old[1]) / 1000 * rate;
    var ahead = (v.currentTime - there) / rate * 1000;
    // Asked again soon: whoever sets the speed meanwhile (YouTube, a setting) must not end the waiting.
    if (ahead > 60) { standStill(v, ahead); return Math.min(250, Math.max(10, Math.round(ahead - 30))); }
    if (ahead < -200 && jumps < 2) {
      standStill(null);
      // Loading there takes time too: 0.6 s at first, then as long as it took the last time.
      var lead = jumps++ ? Math.min(5, (Date.now() - jumpAt) / 1000 + 0.3) : 0.6;
      jumpAt = Date.now();
      v.currentTime = there + lead * rate;
      return 150;
    }
    console.log('[aay] the new player meets the old one: ' + Math.round(ahead) + ' ms apart after ' + jumps + ' jumps');
    standStill(null);
    return 0;
  };
  // Bounded, aggregated counters only: no page content, URLs or video identifiers.
  var perf = { ticks: 0, tickMs: 0, mutations: 0, sourceLoads: 0, smallCovers: 0,
    layoutChanges: 0, refits: 0, paintRecoveries: 0, longTasks: 0, lastAt: Date.now(),
    lastFrames: -1, lastDropped: -1, dupReports: 0, stalls: 0, stallMs: 0, stallAt: 0,
    lastClock: -1, lastClockSrc: null, rvfcTotal: -1, rvfcPrev: -1,
    rvfcSrc: null, rvfcHandle: 0, rvfcPending: false, rvfcAt: 0, rvfcPrevAt: 0, rvfcEpoch: 0,
    frameWindow: null, confirmedDropPct: -1, confirmedDropAt: 0, confirmedDropSrc: null, confirmedDropId: '' };
  /* Adaptive performance level from the app (0 normal, 1 elevated, 2 high, 3 severe):
   * scales nonessential DOM work, sets a primary quality ceiling (high 1080p, severe 720p;
   * Auto stays adaptive under it) and the diagnostics window. Playback events stay immediate. */
  var PERF_CAP_H = [0, 0, 1080, 720], PERF_WORK_SCALE = [1, 2, 2, 3];
  var perfState = { level: Math.max(0, Math.min(3, parseInt(CFG.perfLevel, 10) || 0)),
    diagMs: Math.max(30000, Math.min(120000, parseInt(CFG.diagMs, 10) || 30000)), optional: !!CFG.optionalWorkPressure };
  function workScale() { return Math.max(PERF_WORK_SCALE[perfState.level] || 1, perfState.optional ? 2 : 1); }
  A.perf = function () { return perf; };
  var H = A.H; // media session action handlers YouTube registers (nexttrack, previoustrack, ...)
  // YouTube provides a real login flag in its page configuration. Generic Google
  // cookies and avatar placeholders are not proof that YouTube is signed in.
  var lastAccountReport = '';
  function reportAccount() {
    if (BROWSE || !N || typeof N.account !== 'function') return;
    try {
      var cfg = window.ytcfg;
      if (!cfg) return;
      var signedIn = typeof cfg.get === 'function' ? cfg.get('LOGGED_IN') : undefined;
      if (typeof signedIn !== 'boolean' && cfg.data_)
        signedIn = cfg.data_.LOGGED_IN;
      if (typeof signedIn !== 'boolean') return;
      var status = signedIn ? 'signed_in' : 'signed_out';
      if (status !== lastAccountReport) {
        lastAccountReport = status;
        N.account(status, BRIDGE_TOKEN);
      }
    } catch (e) {}
  }
  A.checkAccount = reportAccount;
  if (!BROWSE) {
    window.addEventListener('yt-navigate-finish', reportAccount);
    window.addEventListener('pageshow', reportAccount);
    // Navigation/events handle normal updates; use a slow fallback while a tab stays open.
    setInterval(function () { if (!pageHidden()) reportAccount(); }, 30000);
  }

  function later(fn, ms) { return setTimeout(function () { try { fn(); } catch (e) {} }, ms || 0); }

  /* ---------- 1. Background play: make the page believe it is always visible ---------- */
  try {
    var spoof = function (prop, fake) {
      var real = Object.getOwnPropertyDescriptor(Document.prototype, prop);
      Object.defineProperty(document, prop, {
        configurable: true,
        get: function () {
          return CFG.backgroundPlay !== false ? fake : (real && real.get ? real.get.call(document) : fake);
        }
      });
    };
    spoof('hidden', false);
    spoof('webkitHidden', false);
    spoof('visibilityState', 'visible');
    spoof('webkitVisibilityState', 'visible');
    var stopVis = function (e) { if (CFG.backgroundPlay !== false) e.stopImmediatePropagation(); };
    document.addEventListener('visibilitychange', stopVis, true);
    document.addEventListener('webkitvisibilitychange', stopVis, true);
    // Picture in picture and the background also take the focus away; YouTube treats that as "left".
    var realHasFocus = Document.prototype.hasFocus;
    document.hasFocus = function () { return CFG.backgroundPlay !== false ? true : realHasFocus.call(document); };
    ['blur', 'pagehide', 'freeze'].forEach(function (t) {
      window.addEventListener(t, function (e) {
        if (CFG.backgroundPlay !== false && (e.target === window || e.target === document)) e.stopImmediatePropagation();
      }, true);
    });
    document.addEventListener('freeze', stopVis, true);
  } catch (e) {}

  /* The app is about to tell the browser that nobody sees the page, so that it stops decoding the
   * video (UnseenVideo.kt). The browser pauses the video then, and only a play that follows a tap
   * goes on. The app's own tap lands on the page's hidden content; nothing on the page may react. */
  var unseenTapUntil = 0, unseenPlayUntil = 0, unseenQuietUntil = 0, unseenSince = 0, unseenFrom = null;
  ['pointerdown', 'pointerup', 'touchstart', 'touchend', 'mousemove', 'mousedown', 'mouseup', 'click'].forEach(function (type) {
    window.addEventListener(type, function (e) {
      if (Date.now() < unseenTapUntil) e.stopImmediatePropagation();
    }, true);
  });
  function soundGoesOn() {
    var v = getVideo();
    if (Date.now() >= unseenPlayUntil || !v || !v.paused || v.ended || bgWatch.explicitPause) return;
    unseenPlayUntil = 0;
    console.log('[aay] sound goes on without the picture');
    var p = v.play();
    if (p && p.catch) p.catch(function () {});
    later(function () { syncPlayerState(true); }, 300); // only if YouTube noticed all the same
  }
  // The browser pauses while it tells the page that it is hidden; the pause event comes later. Every
  // millisecond in between is silence, so look right then. Timers are too slow on a hidden page.
  window.addEventListener('visibilitychange', function () {
    if (Date.now() >= unseenPlayUntil || !realHidden() || typeof MessageChannel !== 'function') return;
    var channel = new MessageChannel(), until = Date.now() + 100;
    channel.port1.onmessage = function () {
      soundGoesOn();
      if (unseenPlayUntil && Date.now() < until) channel.port2.postMessage(0); else channel.port1.close();
    };
    channel.port2.postMessage(0);
    soundGoesOn();
  }, true);
  // Neither YouTube nor the rest of this script hears of the browser's pause and our play. YouTube took
  // the pause for a real one: it then paused the video at every tick, left its next stream silent, and
  // came back with a loading sign over a playing video. A video that stays paused is reported as usual.
  ['pause', 'play', 'playing', 'waiting'].forEach(function (type) {
    window.addEventListener(type, function (e) {
      var v = e.target;
      if (Date.now() >= unseenQuietUntil || v !== getVideo()) return;
      if (type === 'pause') soundGoesOn();
      if (v.paused || v.ended) return;
      e.stopImmediatePropagation();
      if (type === 'playing' && unseenSince) {
        console.log('[aay] sound went on after ' + (Date.now() - unseenSince) + ' ms');
        unseenSince = 0;
      }
    }, true);
  });
  // YouTube loads the stream of a playing video again (another quality, a lost connection, a return to
  // the app), and a player that thinks it is paused leaves the new one silent. What played, plays on.
  var played = { id: '', at: 0 }, carry = { id: '', until: 0 };
  function silentReload(v) {
    if (v !== getVideo() || !v.paused || v.ended || PAUSED || bgWatch.explicitPause || bgWatch.held || !bgWatch.wanted) return false;
    return qualityReloadRemaining(v) > 0 || !!carry.id && Date.now() < carry.until && carry.id === qualityVideoId();
  }
  window.addEventListener('timeupdate', function (e) {
    if (e.target === getVideo() && !e.target.paused && !e.target.ended) { played.id = qualityState.id; played.at = Date.now(); }
  }, true);
  window.addEventListener('loadstart', function (e) {
    if (BROWSE || e.target !== getVideo()) return;
    var on = played.id && played.id === qualityVideoId() && Date.now() - played.at < 3000 && !PAUSED && !bgWatch.explicitPause;
    carry = { id: on ? played.id : '', until: Date.now() + 12000 };
  }, true);
  window.addEventListener('canplay', function (e) {
    var v = e.target;
    if (!silentReload(v)) return;
    later(function () {
      if (!silentReload(v)) return;
      carry.id = '';
      console.log('[aay] new stream plays on');
      var back = qualityState.reset;
      if (back && back.id === qualityVideoId() && v.currentTime < back.seconds - 4) { try { v.currentTime = back.seconds; } catch (err) {} }
      var p = ytPlayer(), started;
      if (p && typeof p.playVideo === 'function') p.playVideo();
      if (v.paused) { started = v.play(); if (started && started.catch) started.catch(function () {}); }
    }, 150);
  }, true);
  // The browser stops the decoder of a stream it hid itself. One that starts on the hidden page is
  // decoded for good, so the app shows the page to the browser again and hides it once this one plays.
  window.addEventListener('loadstart', function (e) {
    if (!A.isBg || e.target !== getVideo() || !realHidden() || !N || typeof N.newStream !== 'function') return;
    try { N.newStream(BRIDGE_TOKEN); } catch (err) {}
  }, true);
  // On a hidden page the browser stops every play() at once. Ask the app to show it the page first.
  function playUnseen(play) {
    if (!A.isBg || !realHidden() || !N || typeof N.newStream !== 'function') return play();
    try { N.newStream(BRIDGE_TOKEN); } catch (e) {}
    later(play, 200);
  }
  // The browser stops the decoder only for a stream whose key pictures it knows to come often enough.
  // It learns that from the first two, which YouTube sends about five seconds apart.
  var STREAM_KNOWN_MS = 8000, stream = { video: null, playingAt: 0 };
  ['emptied', 'loadstart'].forEach(function (type) {
    window.addEventListener(type, function (e) {
      if (e.target === getVideo()) stream = { video: e.target, playingAt: 0 };
    }, true);
  });
  window.addEventListener('playing', function (e) {
    if (e.target === stream.video && !stream.playingAt) stream.playingAt = Date.now();
  }, true);
  function streamJustStarted(v) {
    if (stream.video !== v) return false;
    if (!stream.playingAt) stream.playingAt = Date.now();
    return Date.now() - stream.playingAt < STREAM_KNOWN_MS;
  }
  /* The video tells its position about four times a second, and every time YouTube moves its progress
   * bar, times and chapters, also for a page nobody sees. While a hidden video plays steadily, YouTube
   * hears it once a second, like in a browser tab in the background. Everything that could need a quick
   * answer ends that at once: a pause, a jump, a new video, its end, little left to play, or the app. */
  var REST_AFTER_MS = 15000, REST_STEP_MS = 950;
  var rest = { on: false, since: 0, heardAt: 0, stops: 0 };
  function restEnds(why) {
    if (rest.on) console.log('[aay] position again at every step: ' + why);
    rest.on = false;
    rest.since = 0;
  }
  function loadedAhead(v) {
    try {
      for (var i = 0; i < v.buffered.length; i++)
        if (v.buffered.start(i) <= v.currentTime + 0.5 && v.buffered.end(i) > v.currentTime) return v.buffered.end(i) - v.currentTime;
    } catch (e) {}
    return 0;
  }
  function mayRest(v) {
    return pageHidden() && A.isBg && realHidden() && !v.paused && !v.ended && v.readyState >= 3 && rest.stops < 2 &&
      !(window.__aayMeter && window.__aayMeter.plain) && !(v.duration - v.currentTime < 20) &&
      loadedAhead(v) >= (rest.on ? 5 : 10) && !isAd();
  }
  ['pause', 'play', 'seeking', 'waiting', 'emptied', 'loadstart', 'ratechange', 'ended', 'error'].forEach(function (type) {
    window.addEventListener(type, function (e) {
      if (!e || e.target !== getVideo()) return;
      // The sound must never pay for this: after two stops, this page is left alone.
      if (type === 'waiting' && rest.on) rest.stops++;
      restEnds(type);
    }, true);
  });
  window.addEventListener('timeupdate', function (e) {
    var v = e.target, now = Date.now();
    if (!A.isBg && !rest.on || v !== getVideo()) return;
    if (!mayRest(v)) return restEnds('no steady play');
    if (!rest.since) rest.since = now;
    if (!rest.on && now - rest.since < REST_AFTER_MS) return;
    if (!rest.on) console.log('[aay] position once a second while nobody looks');
    rest.on = true;
    if (now - rest.heardAt >= REST_STEP_MS || now < rest.heardAt) { rest.heardAt = now; return; }
    sbTick(v); // skipping a sponsor stays exact
    e.stopImmediatePropagation();
  }, true);
  A.resting = function () { return rest.on; };

  // Hidden, and still decoded: some videos have too few whole pictures for the browser to leave any out.
  // Hiding those again would cost a gap in the sound for nothing.
  var useless = '';
  A.unseenUseless = function () { useless = qualityVideoId(); };

  // These answer 'ok' or, in a few words for the log, why not.
  // [someoneHears]: the screen is on, for another app. Smart Song also requires cover with the screen off.
  A.unseenReady = function (someoneHears) {
    var mustCover = !!someoneHears || songModeOn();
    var v = getVideo();
    var no = !A.isBg || !unseen ? 'seen' : !hiding.on && songPending(v, mustCover) ? 'song mode comes first' : !v ? 'no video' : v.ended ? 'ended' :
      v.paused ? 'paused' : v.readyState < 3 ? 'loading' : isAd() ? 'ad' : streamJustStarted(v) ? 'just started' :
      useless && useless === qualityVideoId() ? 'decoded anyway' : '';
    if (no) return no;
    if (mustCover && !hiding.on) {
      var cover = window.__aayCover, not = !cover || !songModeOn() || song.fails >= 2 ? 'no copy' : hiding.src === v.currentSrc ? 'tried' : cover.ready(v);
      if (not) return 'a gap would be heard (' + not + ')';
    }
    if (hidingCovered(v)) return 'covering';
    if (mustCover && !coveredAt()) return 'a gap would be heard';
    unseenTapUntil = Date.now() + 1000;
    return 'ok';
  };
  /* The browser pauses the video as it hides it, for about a tenth of a second. The copy of the sound (cover.js)
   * is heard over that: first it starts, then the app hides the page, then the player gets the sound back. */
  var hiding = { on: false, src: '', wentAt: 0 };
  function hidingCovered(v) {
    var cover = window.__aayCover;
    if (hiding.on) return cover.busy && cover.heardAt() === null;
    if (!cover || !songModeOn() || song.fails >= 2 || hiding.src === v.currentSrc) return false;
    hiding.src = v.currentSrc; // one try for each stream
    var id = qualityVideoId(), began = Date.now();
    hiding.wentAt = 0;
    hiding.on = !cover.start(getVideo, function () {}, function () { hiding.on = false; schedReport(0); },
      function () { return qualityVideoId() === id; },
      function () { return Date.now() - began < 9000 && (!hiding.wentAt || Date.now() - hiding.wentAt < 600); });
    return hiding.on;
  }
  A.unseenGo = function () {
    var v = getVideo();
    if (!A.isBg || !v || v.paused) return 'not playing';
    if (!(navigator.userActivation && navigator.userActivation.isActive)) return 'tap not counted';
    if (songModeOn() && !coveredAt()) return 'sound not covered'; // the copy may have ended since unseenReady
    hiding.wentAt = Date.now();
    unseenSince = Date.now();
    unseenPlayUntil = unseenQuietUntil = unseenSince + 2000;
    unseenFrom = { src: v.currentSrc, at: v.currentTime };
    return 'ok';
  };
  A.unseenWorks = function () {
    var v = getVideo();
    if (!v || !unseenFrom || v.currentSrc !== unseenFrom.src || v.readyState < 3) return 'new stream';
    if (bgWatch.explicitPause) return 'ok'; // paused on purpose: nothing went wrong
    return v.paused ? 'paused' : v.currentTime === unseenFrom.at ? 'stuck' : 'ok';
  };
  A.unseenFrames = function () {
    var v = getVideo();
    try { return v.getVideoPlaybackQuality().totalVideoFrames; } catch (e) { return -1; }
  };
  A.unseenFailed = function () {
    unseenPlayUntil = unseenQuietUntil = 0;
    var v = getVideo();
    if (v && v.paused && !v.ended && !bgWatch.explicitPause && !bgWatch.held && bgWatch.wanted) {
      var p = v.play();
      if (p && p.catch) p.catch(function () {});
    }
  };

  /* ---------- 1b. Keep playing when the screen is hidden or in picture in picture ---------- */
  // YouTube's own code (or the browser) may call pause() when the screen changes. While the app is
  // in the background or in a small window, such a pause is ignored; real ones (A.cmd 'pause') go through.
  var scriptPlayAt = 0; // the last play() of any script; the browser's own resume makes none
  var allowPause = false, ignored = 0, userPauseEligibleUntil = 0;
  var pauseStorm = { since: 0, count: 0, logged: false, repairAt: 0 };
  var userResumeEligibleUntil = 0;
  // Layout transitions (YouTube fullscreen, landscape fill, mini/expand) re-parent or
  // resize the WebView; YouTube pauses during them and the ~1 s gap is audible.
  // A short transit window drops those involuntary pauses; a real tap on Pause
  // still wins through userPauseEligibleUntil.
  var transitUntil = 0, modeTransitUntil = 0, modeRecoveryTimer = 0;
  var phoneReturn = null;
  function phoneReturnActive() {
    return !!(phoneReturn && Date.now() < phoneReturn.until &&
      phoneReturn.id === qualityVideoId() && phoneReturn.video === getVideo() && !A.isBg);
  }
  var pipRecovery = null;
  function pipRecoveryActive() {
    return !!(pipRecovery && Date.now() < pipRecovery.until && pipRecovery.video === getVideo() &&
      pipRecovery.id === qualityVideoId() && !PAUSED && !bgWatch.explicitPause && !bgWatch.held);
  }
  function armPipRecovery() {
    var v = getVideo(), id = qualityVideoId();
    if (BROWSE || !songModeOn() || !v || !id || v.ended || isAd() || PAUSED || bgWatch.explicitPause || bgWatch.held ||
        Date.now() <= userPauseEligibleUntil || v.paused && !bgWatch.wanted) return;
    var mine = pipRecovery = { video: v, id: id, until: Date.now() + 2500 };
    A.transit(2500);
    [150, 450, 900].forEach(function (ms) { later(function () {
      if (pipRecovery === mine && pipRecoveryActive() && v.paused) backgroundWatchdog();
    }, ms); });
  }
  function fastLayoutRecovery() { return Date.now() < modeTransitUntil || phoneReturnActive() || pipRecoveryActive(); }
  function startPhoneReturn() {
    var v = getVideo(), id = qualityVideoId();
    if (BROWSE || A.inPip || A.isCar || !A.backgroundAudioMode ||
        !v || !id || v.ended || isAd() || PAUSED || bgWatch.explicitPause || bgWatch.held ||
        (!bgWatch.wanted && v.paused)) return;
    var entry = { video: v, id: id, until: Date.now() + 1600 };
    phoneReturn = entry;
    console.log('[aay] phone foreground return: preserving active web playback');
    [180, 700].forEach(function (delay) {
      later(function () { if (phoneReturn === entry && fastLayoutRecovery()) backgroundWatchdog(); }, delay);
    });
  }
  A.modeTransit = function () {
    modeTransitUntil = Date.now() + 4000;
    A.transit(4000);
    console.log('[aay] car mode handoff started');
  };
  A.audioMode = function (retained, background) {
    var bg = !!background && !BROWSE && CFG.backgroundPlay !== false && !A.inPip && !A.isCar;
    var next = (!!retained && !BROWSE) || bg;
    if (next === A.audioOnly && bg === !!A.backgroundAudioMode) return;
    A.backgroundAudioMode = bg;
    A.audioOnly = next;
    console.log('[aay] lightweight audio mode=' + next + ' background=' + bg);
    if (bg) {
      var entered = getVideo(), enteredAt = entered && entered.currentTime;
      [350, 2200].forEach(function (ms) { later(function () {
        var v = getVideo(), cover = window.__aayCover;
        if (!A.backgroundAudioMode || !v || v !== entered) return;
        var info = cover && cover.audioState ? cover.audioState(v) : null;
        console.log('[aay] background audio health: ready=' + v.readyState + ' paused=' + v.paused +
          ' muted=' + !!v.muted + ' clockMs=' + Math.round((v.currentTime - enteredAt) * 1000) +
          ' playerVolume=' + (info ? info.playerVolume : v.volume) + ' cover=' + (info ? info.phase : 'none') +
          ' coverVolume=' + (info ? info.copyVolume : 0));
      }, ms); });
    }
    // Leaving audio-only: catch up with the DOM once (car/phone layout, ads, dialogs).
    if (!next) lastNonCriticalDomAt = 0;
    if (!retained) applyPreferredQuality();
    refreshPageObserver();
    if (tickTimer) { clearTimeout(tickTimer); tickTimer = 0; }
    schedTick();
  };
  /** From the app (SmartSongController): nobody looks at the video, or somebody does again. */
  A.songMode = function (entering) {
    var on = !!entering;
    if (on === A.songModeActive) return;
    A.songModeActive = on;
    console.log('[aay] smart song mode=' + on);
    if (!on && !pageHidden()) lookedAt(false);
    songStore();
    applyPreferredQuality();
  };
  /** From the app: the video was called for on the car's screen, which takes a moment to open. */
  A.expectLook = function () {
    if (BROWSE || !pageHidden()) return;
    song.lookUntil = Date.now() + 5000;
    lookedAt(true);
    applyPreferredQuality();
  };
  A.transit = function (ms) { transitUntil = Math.max(transitUntil, Date.now() + (ms || 1500)); };
  function inTransit() { return Date.now() < transitUntil; }
  function holding() { return !bgWatch.held && (inTransit() || phoneReturnActive() || A.audioOnly || (CFG.backgroundPlay !== false && (A.hold || A.isBg || A.inPip || A.isMini))); }

  // YouTube's on-screen controls are a real Pause even if background/PiP
  // protection is armed. Only trusted playback gestures grant this short window;
  // unrelated DOM clicks must not disable interruption recovery.
  var PLAY_PAUSE_BUTTON = '.ytp-play-button, #play-pause-button, .play-pause-button,' +
    'ytm-play-pause-button, .ytm-player-controls-play-pause-button,' +
    '.player-play-pause-button, .player-play-pause-icon, .player-control-play-pause-icon,' +
    'button[aria-label*="pause" i], button[aria-label*="play" i],' +
    'button[title*="pause" i], button[title*="play" i],' +
    '[data-testid="control-button-pause"], [data-testid="control-button-playpause"]';
  var MOBILE_CENTER = '.player-control-play-pause-icon,.player-play-pause-icon,.player-play-pause-button,.ytm-player-controls-play-pause-button,ytm-play-pause-button,.ytp-large-play-button,.ytp-play-button';
  var centerNodes = [];
  var centerCount = 0;
  function mobileCenterButton(target) {
    var control = target && typeof target.closest === 'function' ? target.closest(MOBILE_CENTER) : null;
    // Independently validate the matched element; a quality/menu control is never transport.
    return control && typeof control.matches === 'function' && control.matches(MOBILE_CENTER) ? control : null;
  }
  function updateCenterTransport(v) {
    if (pageHidden()) return; // no visual DOM queries or style writes off-screen
    var root = document.documentElement;
    if (!root) return;
    var active = !BROWSE && !A.audioOnly && !isAd() && !!v && !v.ended && /^\/(watch|live\/)/.test(location.pathname);
    root.classList.toggle('aay-center-transport', active);
    root.classList.toggle('aay-center-playing', active && !v.paused);
    // It has data and moves on: no loading sign, whatever YouTube's player still believes.
    root.classList.toggle('aay-center-steady', active && !v.paused && !v.seeking && v.readyState >= 3);
    // Reconcile replacement nodes as YouTube rebuilds the player during a resize.
    var next = [];
    if (active) {
      var candidates = document.querySelectorAll(MOBILE_CENTER);
      for (var i = 0; i < candidates.length; i++) {
        var button = candidates[i];
        if (!button.classList || !button.matches || !button.matches(MOBILE_CENTER)) continue;
        // Avoid nested duplicate glyphs; prefer the outer interactive control.
        if (button.parentElement && mobileCenterButton(button.parentElement)) continue;
        if (button.style && getComputedStyle(button).position === 'static') button.classList.add('aay-center-relative');
        button.classList.add('aay-center-control');
        next.push(button);
      }
    }
    centerNodes.forEach(function (node) {
      if (next.indexOf(node) < 0 && node.classList) {
        node.classList.remove('aay-center-control');
        node.classList.remove('aay-center-relative');
      }
    });
    centerNodes = next; centerCount = next.length;
  }
  function actualPlayPauseButton(target) {
    return target && typeof target.closest === 'function' ? target.closest(PLAY_PAUSE_BUTTON) : null;
  }
  var lastTransportPointer = null;
  function manualPauseGesture(e) {
    if (BROWSE || e.isTrusted === false) return;
    var v = getVideo();
    if (!v) return;
    var t = e.target;
    // Dialogs and scrims can cover the video rectangle; their taps are not transport intent.
    if (t && t.closest && t.closest('dialog, [role="dialog"], ytm-dialog, ytw-scrim, #dialog-container, .dialog-container')) return;
    var playerControl = !!actualPlayPauseButton(t);
    // A tap on Settings, quality, or another player control is not a Pause.
    // When paused, the actual video rectangle still allows anonymous center Play.
    var playerSurface = !!(t && t.closest && t.closest(
      'video, #movie_player, .html5-video-player, .html5-video-container'));
    // On some mobile YouTube versions the center control is an anonymous div,
    // so also accept a trusted touch inside the actual video rectangle.
    var insideVideo = false;
    if (v.paused && typeof e.clientX === 'number' && typeof e.clientY === 'number') {
      var rect = v.getBoundingClientRect();
      insideVideo = rect.width > 0 && rect.height > 0 &&
        e.clientX >= rect.left && e.clientX <= rect.left + rect.width &&
        e.clientY >= rect.top && e.clientY <= rect.top + rect.height;
    }
    // Real controls may act on pointerdown, before click. Coordinate-only
    // hits remain click-only so a swipe starting over the picture is harmless.
    if (e.type === 'pointerdown' && !playerControl && !playerSurface) return;
    var now = Date.now();
    if (e.type === 'click' && lastTransportPointer && lastTransportPointer.video === v &&
        lastTransportPointer.target === t && now - lastTransportPointer.at < 1000) {
      lastTransportPointer = null;
      return;
    }
    if (e.type === 'pointerdown' && (playerControl || (v.paused && playerSurface)))
      lastTransportPointer = { video: v, target: t, at: now };
    if (v.paused && (playerControl || insideVideo || playerSurface)) {
      userResumeEligibleUntil = Date.now() + 1500;
      // The user's own Play beats an "other app is playing" hold (it may be a false positive).
      if (bgWatch.held) { bgWatch.held = false; console.log('[aay] user Play ends media hold'); }
      PAUSED = false;
      bgWatch.explicitPause = false;
      bgWatch.wanted = true;
      userPauseEligibleUntil = 0;
      console.log('[aay] user resume gesture accepted');
      // A page that opened paused plays at the first tap on its picture; later a tap there only shows the buttons.
      var otherButton = !playerControl && !!(t && t.closest && t.closest('button, a[href], [role="button"], input'));
      if (playerControl || !otherButton && !(stream.video === v && stream.playingAt)) playsSoon(v, 'tap');
    } else if (!v.paused && playerControl) {
      userPauseEligibleUntil = Date.now() + 2000;
    }
  }
  document.addEventListener('pointerdown', manualPauseGesture, true);
  document.addEventListener('click', manualPauseGesture, true);
  // Some mobile YouTube builds render an always-Play button after an
  // involuntary page pause while the actual <video> continues playing.
  // Letting YouTube handle this click calls Play again instead of Pause.
  // Intercept only a genuine Play/Pause control when its state is proven stale.
  document.addEventListener('click', function (e) {
    if (BROWSE || e.isTrusted === false || typeof e.preventDefault !== 'function' ||
        typeof e.stopImmediatePropagation !== 'function') return;
    var center = mobileCenterButton(e.target);
    if (!center && !actualPlayPauseButton(e.target)) return;
    var v = getVideo(), p = ytPlayer();
    if (!v || v.ended || A.audioOnly || isAd()) return;
    if (center) {
      e.preventDefault(); e.stopImmediatePropagation();
      if (!v.paused) { noteManualPause(); A.cmd('pause'); }
      else A.cmd('play', 'user');
      updateCenterTransport(v); schedReport(0); return;
    }
    if (v.paused || !p || typeof p.getPlayerState !== 'function') return;
    var st;
    try { st = p.getPlayerState(); } catch (err) { return; }
    if (st !== 2) return; // consistent player state: let YouTube handle the click
    e.preventDefault();
    e.stopImmediatePropagation();
    console.log('[aay] stale player Play button: honoring user Pause');
    noteManualPause();
    enforceExplicitPause(v);
    schedReport(0);
  }, true);
  document.addEventListener('keydown', function (e) {
    if (BROWSE || e.isTrusted === false || e.repeat) return;
    var t = e.target, v = getVideo();
    if (!v || (t && t.closest && t.closest('input, textarea, [contenteditable]'))) return;
    if (e.key === 'k' || e.key === 'K' || e.key === ' ' ||
        e.key === 'MediaPause' || e.key === 'MediaPlayPause') {
      if (v.paused) {
        PAUSED = false;
        bgWatch.explicitPause = false;
        bgWatch.wanted = true;
        bgWatch.held = false;
        userResumeEligibleUntil = Date.now() + 1500;
        userPauseEligibleUntil = 0;
      } else userPauseEligibleUntil = Date.now() + 2000;
    }
  }, true);
  /* A video that is over pauses by itself. Shortly after a touch on the controls that counted as the user's Pause, and the
   * next video did not come (seen on Dec 30, 2026). */
  function atEnd(v) { return !!v && (v.ended || v.duration > 0 && v.currentTime >= v.duration - 0.25); }
  function noteManualPause() {
    playsSoon.asked++;
    stopCover('pause');
    stopSongStandby();
    AUTO = false; // cancel autoplay still pending during YouTube page load
    selectedWatch.at = 0; // user Pause cancels pending playlist autoplay
    PAUSED = true;
    bgWatch.explicitPause = true;
    bgWatch.wanted = false;
    bgWatch.attempts = 0;
    userPauseEligibleUntil = 0;
    try { if (N && typeof N.userPause === 'function') N.userPause(BRIDGE_TOKEN); } catch (e) {}
    console.log('[aay] intentional YouTube player pause');
  }
  try {
    var origPlay = HTMLMediaElement.prototype.play;
    HTMLMediaElement.prototype.play = function () {
      scriptPlayAt = Date.now();
      return origPlay.apply(this, arguments);
    };
    var origPause = HTMLMediaElement.prototype.pause;
    HTMLMediaElement.prototype.pause = function () {
      // Only the primary player needs playback protection. Auxiliary audio/video
      // must be allowed to stop, especially during stream replacement.
      if (this.tagName !== 'VIDEO' || this !== getVideo()) return origPause.apply(this, arguments);
      var manual = !allowPause && Date.now() <= userPauseEligibleUntil && !atEnd(this);
      if (!allowPause && !manual && holding() && !this.ended) {
        if (this.paused) return; // repeated pause on a silent element is a no-op
        ignored++;
        // YouTube already marked itself paused: resync its UI once the pause is dropped.
        // A blocked pause can be generated by playVideo() itself. Never reset
        // the cooldown here or the repair becomes a self-sustaining loop.
        // No visible icon to repair in background/audio-only mode; an already paused element
        // cannot need a Play-state repair. Real resume is handled by the bounded watchdog.
        var nowMs = Date.now();
        if (nowMs - pauseStorm.since > 10000) { pauseStorm.since = nowMs; pauseStorm.count = 0; pauseStorm.logged = false; }
        ++pauseStorm.count;
        // Coalesce requests before invoking the repair scheduler; repeated player
        // pause calls must not repeatedly enter DOM/player reconciliation.
        if (nowMs >= pauseStorm.repairAt && ((!A.audioOnly && (!A.isBg || A.inPip || A.isCar)) ||
            (A.backgroundAudioMode && pauseStorm.count >= 8))) {
          pauseStorm.repairAt = nowMs + 1000;
          scheduleStateRepair(400);
        }
        if (ignored <= 2) console.log('[aay] pause() ignored x' + ignored +
          ' (bg=' + A.isBg + ' pip=' + A.inPip + ' hold=' + A.hold + ')');
        // One bounded summary per 10 seconds, rather than a line for every 250 calls.
        if (pauseStorm.count >= 50 && !pauseStorm.logged) {
          pauseStorm.logged = true;
          console.log('[aay] pause storm: ' + pauseStorm.count + ' ignored in <10s (mini=' + !!A.isMini +
            ' car=' + !!A.isCar + ' audioOnly=' + !!A.audioOnly + ' transit=' + inTransit() + ')');
        }
        return;
      }
      // Intent is established by a trusted player gesture or an explicit
      // native command, not by the pause() call alone: YouTube and Chromium
      // can issue that same call after an involuntary interruption.
      if (manual) noteManualPause();
      if (allowPause) console.log('[aay] user pause accepted');
      return origPause.apply(this, arguments);
    };
    window.addEventListener('pause', function (e) {
      if (e.target && e.target.tagName === 'VIDEO') {
        console.log('[aay] video paused event: realHidden=' + (Object.getOwnPropertyDescriptor(Document.prototype, 'hidden').get.call(document)) +
          ' focus=' + document.hasFocus() + ' ready=' + e.target.readyState + ' bg=' + A.isBg + ' pip=' + A.inPip + ' hold=' + A.hold);
      }
    }, true);
    window.addEventListener('play', function (e) {
      if (e.target && e.target.tagName === 'VIDEO') console.log('[aay] video play event');
    }, true);
    window.addEventListener('playing', function (e) {
      if (e.target && e.target.tagName === 'VIDEO') scheduleStateRepair(300);
    }, true);
  } catch (e) {}

  // Diagnostic log URLs must not reveal video IDs, search queries, tokens or fragments.
  // Keep only the origin and first route segment; navigation still uses the original URL.
  function logRoute(url) {
    if (url == null) return '[none]';
    try {
      var parsed = new URL(String(url), location.href);
      return parsed.origin + '/' + (parsed.pathname.split('/').filter(Boolean)[0] || '');
    } catch (e) { return '[invalid-url]'; }
  }

  /* ---------- 1c. Taps and player events (for the Logs page), and links that do nothing ---------- */
  // Playlist taps can navigate within the same document, retaining a paused
  // <video> even though the user explicitly selected another track.
  // Arm autoplay only for an actual new video route, never a random page tap.
  var selectedWatch = { at: 0, from: '', to: '' };
  function selectedWatchRoute() {
    if (BROWSE || !selectedWatch.at || Date.now() - selectedWatch.at > 12000) return false;
    var id = urlId();
    return !!(id && id !== selectedWatch.from && (!selectedWatch.to || selectedWatch.to === id));
  }
  function applySelectedWatchPlayback() {
    if (!selectedWatchRoute()) return;
    selectedWatch.at = 0; // one selection, not perpetual autoplay
    AUTO = true;
    PAUSED = false;
    bgWatch.explicitPause = false;
    bgWatch.wanted = true;
    bgWatch.attempts = 0;
    bgWatch.lastAttemptAt = 0;
    console.log('[aay] selected playlist video: autoplay armed');
    var v = getVideo();
    var pv = playerVideo();
    // YouTube may navigate first and replace the media element later. Never
    // resume the previous video while its old media data is still attached.
    if (v && pv && pv.video_id === urlId()) tryPlay(v);
  }
  try {
    document.addEventListener('click', function (e) {
      var t = e.target;
      // A general tap is not proof of a manual quality selection.
      // Quality menu/sheet events are tracked separately below.
      var a = t && t.closest ? t.closest('a[href]') : null;
      var tag = t ? (t.tagName || '').toLowerCase() : '?';
      var host = t && t.closest ? t.closest('[class*="renderer"],[class*="lockup"]') : null;
      console.log('[aay] tap ' + tag + (host ? ' in ' + host.tagName.toLowerCase() : '') + (a ? ' link ' + logRoute(a.getAttribute('href')) : ' (no link)'));
      if (!BROWSE && e.isTrusted !== false) {
        var playlistItem = t && t.closest && t.closest(
          'ytm-playlist-panel-video-renderer, ytm-playlist-video-renderer,' +
          'ytd-playlist-panel-video-renderer, ytm-compact-video-renderer,' +
          '[class*="playlist-video"], [class*="playlist-item"]');
        var candidate = a && a.href;
        var nextId = '';
        try {
          var match = candidate && /[?&]v=([^&#]+)/.exec(candidate);
          if (match) nextId = decodeURIComponent(match[1]);
        } catch (err) {}
        if ((playlistItem || nextId) && (nextId !== urlId() || !nextId)) {
          selectedWatch = { at: Date.now(), from: urlId(), to: nextId };
        }
      }
      if (!a) return;
      var href = a.href, before = location.href;
      // Browse page (under the mini player): a video opens in the player, not here.
      if (BROWSE && /\/watch\?|\/shorts\/|\/live\/|youtu\.be\//.test(href)) {
        e.preventDefault(); e.stopImmediatePropagation();
        try { window.AAYBrowse.open(href, window.__AAY_BROWSE_TOKEN || ''); } catch (x) {}
        return;
      }
      // A video or mix link that YouTube's page ignored (seen with Mix playlists): open it ourselves.
      if (/\/watch\?|[?&]list=|\/playlist\?/.test(href) && href !== before) {
        later(function () {
          if (location.href === before) {
            console.log('[aay] link did nothing after 1.5 s, opening route: ' + logRoute(href));
            location.href = href;
          }
        }, 1500);
      }
    }, true);
    var origPush = history.pushState;
    history.pushState = function (st, title, url) {
      console.log('[aay] page change ' + logRoute(url));
      return origPush.apply(this, arguments);
    };
    ['waiting', 'stalled', 'error', 'emptied', 'loadstart', 'loadedmetadata', 'resize', 'seeking', 'ended'].forEach(function (type) {
      document.addEventListener(type, function (e) {
        var v = e.target;
        if (!v || v.tagName !== 'VIDEO') return;
        var err = v.error ? ' error=' + v.error.code + ' ' + (v.error.message || '') : '';
        console.log('[aay] video ' + type + ' ' + v.videoWidth + 'x' + v.videoHeight + ' t=' + v.currentTime.toFixed(1) +
          ' ready=' + v.readyState + ' net=' + v.networkState + ' paused=' + v.paused + err);
      }, true);
    });
  } catch (e) {}

  /* ---------- 1d. No "Tap to unmute": YouTube mutes videos that start without a tap ---------- */
  // During the first seconds of each video, a mute that did not come from you is undone.
  // A mute you choose later (or the ad skipper's) is left alone.
  try {
    var startedAt = 0, lastTap = 0;
    document.addEventListener('pointerdown', function () { lastTap = Date.now(); }, true);
    document.addEventListener('loadstart', function (e) {
      if (e.target && e.target.tagName === 'VIDEO') startedAt = Date.now();
    }, true);
    var unmute = function (v) {
      if (!v || !v.muted || BROWSE) return;
      // Feed previews (small videos that play by themselves) stay muted, as YouTube intends.
      if (location.pathname !== '/watch' && location.pathname.indexOf('/live/') !== 0) return;
      if (v.closest && v.closest('ytm-inline-playback-renderer,ytm-rich-item-renderer,ytm-video-with-context-renderer,ytm-reel-shelf-renderer,[class*="inline-player"],[class*="preview"]')) return;
      var mainV = document.querySelector('#player-container-id video, #player video, video.html5-main-video');
      if (mainV && v !== mainV) return;
      if (typeof adSped !== 'undefined' && adSped) return;         // the ad skipper muted it
      if (Date.now() - lastTap < 1500) return;                     // you just tapped mute
      if (Date.now() - startedAt > 15000) return;                  // only at the start of a video
      var p = document.getElementById('movie_player') || document.querySelector('.html5-video-player');
      try { if (p && p.unMute) p.unMute(); } catch (e) {}
      try { if (p && p.setVolume && p.getVolume && p.getVolume() === 0) p.setVolume(100); } catch (e) {}
      v.muted = false;
      // The temporary muted-autoplay overlay is hidden by CSS. Never click it
      // programmatically: a second click could mute the playing video again.
      console.log('[aay] unmuted the video (YouTube started it muted)');
    };
    ['volumechange', 'play', 'playing', 'loadedmetadata'].forEach(function (type) {
      document.addEventListener(type, function (e) {
        if (e.target && e.target.tagName === 'VIDEO') later(function () { unmute(e.target); }, 50);
      }, true);
    });
  } catch (e) {}

  /* ---------- 1f. Browse page: no video plays here (feed previews would fight the mini player) ---------- */
  if (BROWSE) {
    // Feed previews cannot play here; hiding them stops their retry/spinner animation,
    // which otherwise redraws the whole browse page continuously (CPU/GPU on car and phone).
    try {
      var noPreview = document.createElement('style');
      noPreview.textContent = 'ytm-inline-playback-renderer,.inline-player-container,' +
        '#inline-preview-player,ytm-inline-player-controls,[class*="inline-playback"] video' +
        '{display:none!important}';
      (document.head || document.documentElement).appendChild(noPreview);
    } catch (e) {}
    try {
      HTMLMediaElement.prototype.play = function () {
        try { this.pause(); } catch (e) {}
        return Promise.reject(new DOMException('Videos play in the AAYoutube player', 'NotAllowedError'));
      };
    } catch (e) {}
    // Blocking play() is not enough: a feed preview still attaches its stream, downloads video
    // and opens a hardware decoder (seen on a Pixel while the mini player played). No media
    // source is ever loaded on the browse page: the decoder and bandwidth stay with the player.
    var browseBlockedLoads = 0;
    try {
      var mp = HTMLMediaElement.prototype;
      Object.defineProperty(mp, 'src', { configurable: true,
        get: function () { return ''; }, set: function () { browseBlockedLoads++; } });
      Object.defineProperty(mp, 'srcObject', { configurable: true,
        get: function () { return null; }, set: function () { browseBlockedLoads++; } });
      mp.load = function () {};
    } catch (e) {}
    A.browseBlockedLoads = function () { return browseBlockedLoads; };
  }

  /* ---------- 1e. Swipe down on the video to enter the in-app mini player ---------- */
  // Listen at capture phase: YouTube can stop propagation and replace its player DOM.
  if (!BROWSE) {
    var swipeStart = null;
    document.addEventListener('touchstart', function(e) {
      swipeStart = null;
      if (e.touches.length !== 1 || A.inPip || A.isMini || A.isCar) return;
      if (!/^\/(watch|live\/)/.test(location.pathname)) return;
      var target = e.target;
      if (!target || !target.closest) return;
      // Full screen (YouTube's own, or the landscape fill): the whole screen is the player.
      var full = !!(document.fullscreenElement || document.webkitFullscreenElement || A.isLand);
      var player = full || target.closest('.html5-video-player,#player-container-id,#player,' +
        'ytm-player,ytm-watch-player,ytm-player-component,#player-control-container,video');
      if (!player) return;
      swipeStart = { x: e.touches[0].clientX, y: e.touches[0].clientY, at: Date.now() };
    }, { capture: true, passive: true });
    document.addEventListener('touchend', function(e) {
      var start = swipeStart;
      swipeStart = null;
      if (!start || !e.changedTouches.length) return;
      var dx = e.changedTouches[0].clientX - start.x;
      var dy = e.changedTouches[0].clientY - start.y;
      if (dy < 75 || Math.abs(dx) > dy * 0.65 || Date.now() - start.at > 1100) return;
      // Like the YouTube app: swipe down from full screen shows the watch page first.
      if (document.fullscreenElement || document.webkitFullscreenElement) {
        try { (document.exitFullscreen || document.webkitExitFullscreen).call(document); } catch (err) {}
        return;
      }
      console.log('[aay] player swipe down -> mini');
      try { if (window.AAYNative) window.AAYNative.mini(BRIDGE_TOKEN); }
      catch (err) { console.warn('[aay] mini bridge failed', err); }
    }, { capture: true, passive: true });
    document.addEventListener('touchcancel', function() { swipeStart = null; }, true);
  }

  /* ---------- 1f. Keep the video in view when a playlist moves on (as AABrowser) ----------
   * On the mobile page the playlist sits under the video. When the next song starts,
   * YouTube scrolls or focuses its row and the video slides off the top. While a
   * playlist plays and the page is at the top, those playlist scrolls are dropped.
   * Everything else on YouTube scrolls normally. */
  if (!BROWSE) (function () {
    var PANEL = 'ytm-playlist-panel-renderer,ytm-playlist-panel-video-renderer,' +
      'ytm-playlist-engagement-panel,[class*="playlist-panel"]';
    function guarding(el) {
      try {
        return /^\/watch/.test(location.pathname) && /[?&]list=/.test(location.search) &&
          (window.scrollY || 0) < 80 && !!el && typeof el.closest === 'function' && !!el.closest(PANEL);
      } catch (e) { return false; }
    }
    var proto = window.Element && Element.prototype;
    if (!proto || proto.__aayPlaylistGuard) return;
    proto.__aayPlaylistGuard = true;
    var scrollIntoView = proto.scrollIntoView;
    if (typeof scrollIntoView === 'function') proto.scrollIntoView = function () {
      if (guarding(this)) return;
      return scrollIntoView.apply(this, arguments);
    };
    var hproto = window.HTMLElement && HTMLElement.prototype;
    var focus = hproto && hproto.focus;
    if (typeof focus === 'function') hproto.focus = function (opts) {
      if (guarding(this)) return focus.call(this, { preventScroll: true });
      return focus.apply(this, arguments);
    };
  })();

  /* ---------- 1g. AABrowser-style tap-to-seek for Android Auto ---------- */
  // The Car App Library surface exposes taps, not horizontal scrubbing gestures.
  // A tap within a visible YouTube progress bar seeks without altering other controls.
  if (!BROWSE) {
    var seekTap = null;
    window.addEventListener('pointerdown', function (e) {
      seekTap = e.isPrimary && A.isCar && /^\/(watch|live\/)/.test(location.pathname) ?
        { id: e.pointerId, x: e.clientX, y: e.clientY, target: e.target } : null;
    }, true);
    window.addEventListener('pointermove', function (e) {
      if (seekTap && e.pointerId === seekTap.id &&
          Math.hypot(e.clientX - seekTap.x, e.clientY - seekTap.y) > 12) seekTap = null;
    }, true);
    window.addEventListener('pointercancel', function () { seekTap = null; }, true);
    window.addEventListener('pointerup', function (e) {
      var t = seekTap; seekTap = null;
      if (!t || t.id !== e.pointerId || !A.isCar || isAd()) return;
      var bar = document.querySelector('.ytPlayerProgressBarDragContainer,.ytp-progress-bar-container,.ytp-progress-bar');
      if (!bar || getComputedStyle(bar).visibility !== 'visible') return;
      var rect = bar.getBoundingClientRect();
      if (rect.width <= 0 || t.x < rect.left || t.x > rect.right || t.y < rect.top || t.y > rect.bottom) return;
      var el = t.target;
      if (el && el.closest && !bar.contains(el) && el.closest('button,a,[role="button"]')) return;
      var v = getVideo();
      if (!v || !isFinite(v.duration) || v.duration <= 0) return;
      var fraction = Math.max(0, Math.min(1,
        (getComputedStyle(bar).direction === 'rtl' ? rect.right - t.x : t.x - rect.left) / rect.width));
      noteUserSeek(v);
      stopCover('the user jumps', true);
      v.currentTime = fraction * v.duration;
      console.log('[aay] car progress tap seeks to ' + Math.round(v.currentTime) + 's');
      schedReport(120);
    }, true);
  }

  // Some Android Auto hosts inject touch events straight into Chromium, bypassing
  // CarFrameLayout.dispatchTouchEvent. Observe them inside the page as well.
  // Neither listener consumes the gesture: settings taps and seeker taps remain native.
  if (!BROWSE) {
    var carControlsTap = null;
    window.addEventListener('pointerdown', function (e) {
      carControlsTap = A.isCar && !A.isMini && !A.inPip && e.isPrimary !== false ?
        { id: e.pointerId, x: e.clientX, y: e.clientY, at: Date.now() } : null;
    }, true);
    window.addEventListener('pointerup', function (e) {
      var t = carControlsTap; carControlsTap = null;
      if (!t || t.id !== e.pointerId || !A.isCar || A.isMini || A.inPip ||
          Math.hypot(e.clientX - t.x, e.clientY - t.y) > 18 || Date.now() - t.at > 700) return;
      if (A.showCarControls) A.showCarControls();
    }, true);
    window.addEventListener('pointercancel', function () { carControlsTap = null; }, true);
  }

  /* ---------- 2. Ads: remove ad data from YouTube's responses before the player sees it ---------- */
  var AD_KEYS = ['adPlacements', 'playerAds', 'adSlots', 'adBreakHeartbeatParams'];
  function strip(o, depth) {
    if (!CFG.blockAds || !o || typeof o !== 'object') return o;
    depth = depth || 0;
    if (depth > 4) return o;
    for (var i = 0; i < AD_KEYS.length; i++) {
      if (AD_KEYS[i] in o) { try { delete o[AD_KEYS[i]]; } catch (e) {} }
    }
    if (o.playerResponse) strip(o.playerResponse, depth + 1);
    if (o.response) strip(o.response, depth + 1);
    if (Array.isArray(o)) { for (var j = 0; j < o.length && j < 5; j++) strip(o[j], depth + 1); }
    return o;
  }

  /* ---------- 2b. Queue for Android Auto: playlist / Mix, or Up next ---------- */
  var Q = { kind: '', items: [], source: '' };
  function textOf(x) {
    if (!x) return '';
    if (typeof x === 'string') return x;
    if (x.simpleText) return x.simpleText;
    if (x.content) return x.content;
    if (x.runs) return x.runs.map(function (r) { return r.text; }).join('');
    return '';
  }
  function grabQueue(o, requestedVideoId) {
    try {
      // Ignore late /next responses from a previous watch route.
      var currentRoute = urlId();
      if (requestedVideoId && currentRoute && requestedVideoId !== currentRoute) return;
      var c = o && o.contents;
      var w = c && (c.singleColumnWatchNextResults || c.twoColumnWatchNextResults);
      if (!w) return;
      var pl = [], up = [], seen = {}, count = 0;
      (function walk(n, depth) {
        if (!n || typeof n !== 'object' || depth > 16 || count > 6000) return;
        count++;
        if (Array.isArray(n)) { for (var i = 0; i < n.length; i++) walk(n[i], depth + 1); return; }
        var r = n.playlistPanelVideoRenderer;
        if (r && r.videoId) { pl.push({ id: r.videoId, t: textOf(r.title), a: textOf(r.shortBylineText || r.longBylineText) }); return; }
        r = n.compactVideoRenderer || n.videoWithContextRenderer;
        if (r && r.videoId) {
          if (!seen[r.videoId]) { seen[r.videoId] = 1; up.push({ id: r.videoId, t: textOf(r.title || r.headline), a: textOf(r.shortBylineText || r.longBylineText) }); }
          return;
        }
        r = n.lockupViewModel;
        if (r && r.contentId && /VIDEO/.test(r.contentType || '')) {
          var md = r.metadata && r.metadata.lockupMetadataViewModel;
          if (!seen[r.contentId]) { seen[r.contentId] = 1; up.push({ id: r.contentId, t: textOf(md && md.title), a: '' }); }
          return;
        }
        for (var k in n) { if (Object.prototype.hasOwnProperty.call(n, k)) walk(n[k], depth + 1); }
      })(w, 0);
      if (pl.length) Q = { kind: 'playlist', items: pl, source: requestedVideoId || currentRoute };
      else if (up.length) Q = { kind: 'upnext', items: up.slice(0, 25), source: requestedVideoId || currentRoute };
      else return;
      console.log('[aay] queue for Android Auto: ' + Q.kind + ', ' + Q.items.length + ' videos');
      schedReport(300);
    } catch (e) {}
  }
  try {
    var yid;
    Object.defineProperty(window, 'ytInitialData', {
      configurable: true,
      get: function () { return yid; },
      set: function (v) { yid = v; if (!BROWSE) grabQueue(v); }
    });
  } catch (e) {}

  try {
    var origParse = JSON.parse;
    JSON.parse = function (text, reviver) {
      var o = origParse.call(JSON, text, reviver);
      try { if (CFG.blockAds && o && typeof o === 'object') strip(o); } catch (e) {}
      try { if (!BROWSE && o && o.contents) grabQueue(o); } catch (e) {}
      return o;
    };
  } catch (e) {}

  try {
    var origFetch = window.fetch;
    window.fetch = function (input) {
      var url = typeof input === 'string' ? input : ((input && input.url) || '');
      var p = origFetch.apply(this, arguments);
      if (!BROWSE && /\/youtubei\/v1\/next/.test(url)) {
        var requestedVideoId = urlId();
        p.then(function (res) {
          try { res.clone().json().then(function (data) {
            grabQueue(data, requestedVideoId);
          }).catch(function () {}); } catch (e) {}
        }).catch(function () {});
      }
      if (!CFG.blockAds || !/\/youtubei\/v1\/(player|next|browse|search|get_watch)/.test(url)) return p;
      return p.then(function (res) {
        try {
          if (!res.ok) return res;
          return res.clone().json().then(function (j) {
            strip(j);
            return new Response(JSON.stringify(j), { status: res.status, statusText: res.statusText, headers: res.headers });
          }).catch(function () { return res; });
        } catch (e) { return res; }
      });
    };
  } catch (e) {}

  try {
    var ipr;
    Object.defineProperty(window, 'ytInitialPlayerResponse', {
      configurable: true,
      get: function () { return ipr; },
      set: function (v) { ipr = strip(v); }
    });
  } catch (e) {}

  /* ---------- 3. Look: hide ad slots, Shorts and promos; Picture-in-picture layout ---------- */
  var CSS_ADS =
    'ytm-promoted-sparkles-web-renderer,ytm-promoted-video-renderer,ytm-companion-slot,ytm-ad-slot-renderer,' +
    'ad-slot-renderer,ytd-ad-slot-renderer,ytd-display-ad-renderer,ytd-promoted-sparkles-web-renderer,' +
    'ytd-promoted-video-renderer,ytd-player-legacy-desktop-watch-ads-renderer,#player-ads,.video-ads,' +
    '.ytp-ad-module,.ytp-ad-overlay-container,ytm-statement-banner-renderer,ytd-banner-promo-renderer' +
    '{display:none!important}';
  var CSS_SHORTS =
    'ytm-reel-shelf-renderer,ytd-reel-shelf-renderer,ytm-shorts-lockup-view-model,ytm-shorts-lockup-view-model-v2,' +
    'ytd-rich-shelf-renderer[is-shorts],ytm-item-section-renderer:has(ytm-reel-shelf-renderer),' +
    'ytm-rich-item-renderer:has(a[href^="/shorts/"]),ytm-video-with-context-renderer:has(a[href^="/shorts/"]),' +
    'ytd-rich-item-renderer:has(a[href^="/shorts/"]),ytd-video-renderer:has(a[href^="/shorts/"]),' +
    'ytm-pivot-bar-item-renderer:has(.pivot-shorts),ytd-guide-entry-renderer:has(a[title="Shorts"]),' +
    'ytd-mini-guide-entry-renderer[aria-label="Shorts"]{display:none!important}';
  var CSS_PROMO =
    'ytm-mealbar-promo-renderer,ytm-upsell-dialog-renderer,ytm-app-promo-renderer,ytd-mealbar-promo-renderer,' +
    'ytd-popup-container ytd-mealbar-promo-renderer{display:none!important}';
  // Hide YouTube's mobile Open App promotion without hiding the search or account controls.
  var CSS_OPEN_APP =
    'ytm-open-app-button,ytm-open-app-button-renderer,ytm-app-button-renderer,' +
    'ytm-mobile-topbar-renderer a[href*="intent://"],' +
    'ytm-mobile-topbar-renderer a[href*="market://"],' +
    'ytm-mobile-topbar-renderer a[aria-label="Open App"],' +
    'ytm-mobile-topbar-renderer button[aria-label="Open App"]{display:none!important}';
  var SMALL_WRAPPERS = '#player-container-id,.player-container,#player-container,ytm-watch-player,' +
    'ytm-player,ytm-player-component,ytm-player-container,.player-size,.player-placeholder';
  // No phone, car or split screen that is used for browsing is this small.
  var SMALL_VIEW = '(max-width:420px) and (max-height:260px)';
  // YouTube's buttons, the shade under them and the loading sign. They can't be used in a small window.
  // Without the weight of an id, so that a video in there stays visible.
  var CONTROLS = ':where(#player-control-container,ytm-custom-control,.player-controls-background,' +
    '#movie_player .ytp-spinner)';
  /* Only the video, filling the window: for the app's class, and (alone) for a small window without it. */
  function smallCss(root, alone) {
    var controls = root + ' ' + CONTROLS + ',' + root + ' ' + CONTROLS + ' :where(*){visibility:hidden!important}';
    if (!alone) return controls;
    var all = function (list, end) { return list.map(function (x) { return root + ' ' + x + (end || ''); }).join(','); };
    var fill = 'position:fixed!important;inset:0!important;width:100vw!important;height:100vh!important;max-width:none!important;' +
      'max-height:none!important;min-height:0!important;margin:0!important;padding:0!important;transform:none!important;';
    var video = ':has(video.html5-main-video)';
    return root + ',' + root + ' body{background:#000!important;overflow:hidden!important}' +
      all(SMALL_WRAPPERS.split(','), video) + '{' + fill + 'background:#000!important;z-index:2147483000!important}' +
      all(SMALL_WRAPPERS.split(','), ':not(' + video + ')') + '{visibility:hidden!important;background:transparent!important}' +
      all(['#player', '#movie_player', '.html5-video-player', '.html5-video-container'], video) + '{' + fill + 'z-index:2147483001!important}' +
      root + ' video.html5-main-video{position:absolute!important;inset:0!important;width:100%!important;height:100%!important;' +
      'max-width:none!important;max-height:none!important;object-fit:contain!important;transform:none!important;' +
      'visibility:visible!important;z-index:2147483002!important}' + controls;
  }
  // A real 16:9 WebView viewport, not a scaled graphics layer, shows the
  // small and PiP video. Do NOT hide every ancestor with visibility:hidden:
  // Chromium's accelerated video surface may disappear even if <video> is visible.
  var CSS_PIP =
    'html.aay-video-only,html.aay-video-only body{background:#000!important;overflow:hidden!important;' +
    'width:100%!important;height:100%!important;margin:0!important;padding:0!important}' +
    'html.aay-video-only #player-container-id,html.aay-video-only .player-container,' +
    'html.aay-video-only #player-container,html.aay-video-only ytm-watch-player,' +
    'html.aay-video-only ytm-player,html.aay-video-only ytm-player-component,' +
    'html.aay-video-only ytm-player-container,html.aay-video-only .player-size{' +
    'position:fixed!important;inset:0!important;width:100vw!important;height:100vh!important;' +
    'max-width:none!important;max-height:none!important;min-height:0!important;' +
    'margin:0!important;padding:0!important;transform:none!important;' +
    'background:#000!important;z-index:2147483000!important}' +
    'html.aay-video-only #player,html.aay-video-only #movie_player,' +
    'html.aay-video-only .html5-video-player,html.aay-video-only .html5-video-container{' +
    'position:fixed!important;inset:0!important;width:100vw!important;height:100vh!important;' +
    'max-width:none!important;max-height:none!important;transform:none!important;' +
    'margin:0!important;padding:0!important;z-index:2147483001!important}' +
    'html.aay-video-only video.html5-main-video{' +
    'position:absolute!important;inset:0!important;width:100%!important;height:100%!important;' +
    'max-width:none!important;max-height:none!important;object-fit:contain!important;' +
    'transform:none!important;visibility:visible!important;z-index:2147483002!important}' +
    'html.aay-video-only .ytp-chrome-top,html.aay-video-only .ytp-chrome-bottom,' +
    'html.aay-video-only .ytp-gradient-top,html.aay-video-only .ytp-gradient-bottom,' +
    'html.aay-video-only .ytp-pause-overlay,html.aay-video-only .ytp-ce-element,' +
    'html.aay-video-only .ytp-cards-teaser,html.aay-video-only .ytp-endscreen-content{' +
    'display:none!important}' +
    'html.aay-fit:not(.aay-video-only) video.html5-main-video{left:0!important;top:0!important;' +
    'width:100%!important;height:100%!important;object-fit:contain!important}' +
    // A wrapper without the video (YouTube's .player-placeholder) would otherwise become a
    // full-screen black box ABOVE the video: Chromium culls the hidden video (black, dropped frames).
    'html.aay-video-only .aay-small-off,html.aay-video-only .aay-small-cover{visibility:hidden!important;' +
    'background:transparent!important;z-index:auto!important;pointer-events:none!important}' +
    smallCss('html.aay-video-only') + 'html.aay-leaving ' + CONTROLS + '{visibility:hidden!important}' +
    // The window becomes small before the app can say so, and big again after it said so: the page's own
    // layout, squeezed into that window, was seen for a moment. This one comes with the size itself.
    (BROWSE ? '' : '@media ' + SMALL_VIEW + '{' + smallCss('html:not(.aay-car)', true) + '}');
  var CSS_COMMENTS =
    'ytm-comments-entry-point-header-renderer,ytm-comment-section-renderer,' +
    'ytm-item-section-renderer[section-identifier="comments-entry-point"],' +
    'ytm-engagement-panel[panel-identifier*="comment" i]{display:none!important}';
  var CSS_END_CARDS =
    '.ytp-ce-element,.ytp-endscreen-content,.ytp-cards-teaser,.ytp-cards-button,' +
    '.ytp-suggested-action,.ytp-paid-content-overlay,.iv-branding{display:none!important}';
  /* GPU: ambient-mode glow, animated/blurred backdrops and shimmer placeholders cost
   * offscreen compositing on every frame while adding nothing to playback. Hardware
   * acceleration itself is untouched. */
  var CSS_EFFECTS =
    '#cinematics,#cinematics-container,#cinematic-container,.ytp-cinematic-container,' +
    'ytm-cinematic-container-renderer,ytd-cinematic-container-renderer,canvas.ytp-ambient-canvas{' +
    'display:none!important}' +
    '*,*::before,*::after{backdrop-filter:none!important;-webkit-backdrop-filter:none!important}' +
    '.shimmer,.ytm-shimmer,ytm-shimmer,.ytp-spinner-container .ytp-spinner-rotator{animation-duration:2s!important}';
  // Nobody sees the page (screen off, app hidden, detached renderer): see markUnseen.
  var CSS_UNSEEN =
    'html.aay-unseen body,html.aay-unseen video{visibility:hidden!important}' +
    'html.aay-unseen *,html.aay-unseen *::before,html.aay-unseen *::after{animation-play-state:paused!important}';
  // Suppress only the muted-autoplay prompt, not normal player volume controls.
  var CSS_UNMUTE =
    '.ytp-unmute,ytm-unmute-button,.ytmUnmuteButton,.ytp-unmute-button,' +
    '[class*="tap-to-unmute" i],[class*="unmute-overlay" i]{display:none!important}';
  // Car screen (wide and short): the player, with YouTube's own controls, fills the whole screen,
  // like the YouTube app held sideways. The rest of the page is under it (back = mini player).
  var CSS_CAR =
    'html.aay-car,html.aay-car body{overflow:hidden!important;background:#000!important}' +
    'html.aay-car #player-container-id,html.aay-car .player-container,html.aay-car #player-container{' +
    'position:fixed!important;top:0!important;left:0!important;right:0!important;bottom:0!important;' +
    'width:100vw!important;height:100vh!important;max-width:none!important;max-height:none!important;' +
    'min-height:0!important;margin:0!important;padding:0!important;transform:none!important;' +
    'background:#000!important;z-index:2147483000!important}' +
    'html.aay-car #player,html.aay-car #movie_player,html.aay-car .html5-video-player{' +
    'width:100vw!important;height:100vh!important;max-width:none!important;max-height:none!important;' +
    'padding:0!important;margin:0!important;top:0!important;left:0!important}' +
    'html.aay-car .html5-video-container{width:100%!important;height:100%!important}' +
    'html.aay-car video.html5-main-video{left:0!important;top:0!important;width:100%!important;' +
    'height:100%!important;object-fit:contain!important}' +
    'html.aay-car #player-control-container{position:fixed!important;top:0!important;left:0!important;' +
    'width:100vw!important;height:100vh!important;z-index:2147483001!important}' +
    // YouTube mobile watch pages use ytm-player and ytm-watch-player wrappers. Without
    // these selectors the player remains at its original short mobile height, leaving
    // the title/queue panel visible below it on wide Android Auto screens.
    'html.aay-car ytm-watch-player,html.aay-car ytm-player,html.aay-car ytm-player-component,' +
    'html.aay-car ytm-watch-player-component,html.aay-car ytm-player-container,' +
    'html.aay-car .player-size,html.aay-car .player-placeholder{' +
    'position:fixed!important;inset:0!important;width:100vw!important;height:100vh!important;' +
    'max-width:none!important;max-height:none!important;min-height:0!important;' +
    'margin:0!important;padding:0!important;aspect-ratio:auto!important;' +
    'transform:none!important;background:#000!important;z-index:2147483000!important}' +
    'html.aay-car ytm-watch,html.aay-car ytm-watch-flexy{' +
    'overflow:hidden!important}' +
    'html.aay-car ytm-watch-metadata,html.aay-car ytm-watch-next-feed,' +
    'html.aay-car ytm-item-section-renderer,html.aay-car ytm-playlist-panel-renderer{' +
    'visibility:hidden!important}';
  // The rules above turn every player-like wrapper into a full-screen black box at the
  // same z-index. A wrapper WITHOUT the video (m.youtube.com spacers such as
  // .player-placeholder/.player-size come after the player in the DOM) then paints over
  // the video: Android Auto showed black while the video decoded and played audio.
  // carGuard() marks those wrappers; the :not(#id) chain outranks the #id rules above.
  var MOBILE_PLAYER_GEAR = '.player-settings-icon,[aria-label="Settings"]';
  var MOBILE_PLAYER_SHEET = '#bottom-sheet,ytm-bottom-sheet-renderer,bottom-sheet-container,' +
    'ytm-bottom-sheet-layout,.bottom-sheet-layout';
  var MOBILE_SHEET_ITEMS = 'button,a,[role="button"],[role="menuitem"],[role="menuitemradio"],[role="option"],' +
    'ytm-menu-item,ytm-sheet-item,ytm-list-item-renderer,yt-list-item';
  function carTargets(roots, items) {
    return roots.split(',').flatMap(function (root) {
      return items.split(',').map(function (item) { return 'html.aay-car ' + root + ' ' + item; });
    }).join(',');
  }
  var CSS_CAR_GUARD =
    'html.aay-car .aay-car-off:not(#aay-x):not(#aay-y){position:static!important;z-index:auto!important;' +
    'background:transparent!important;visibility:hidden!important;width:0!important;height:0!important;' +
    'min-height:0!important;overflow:hidden!important;pointer-events:none!important}' +
    // On the FULL car player, YouTube's control surface MUST receive video taps:
    // its click handler opens the top quality menu and bottom progress bar.
    // Car MINI has no aay-car class; native Compose only intercepts the small rail.
    'html.aay-car #player-control-container{' +
    'background:transparent!important;pointer-events:auto!important}' +
    // Only video-free wrappers should pass touches through to the actual player.
    'html.aay-car .aay-car-clear:not(#aay-x):not(#aay-y){' +
    'background:transparent!important;pointer-events:none!important}' +
    'html.aay-car #player-control-container button,html.aay-car #player-control-container a,' +
    'html.aay-car #player-control-container [role="button"],' +
    'html.aay-car .aay-car-clear button,html.aay-car .aay-car-clear a,' +
    'html.aay-car .aay-car-clear [role="button"],' +
    // YouTube renders settings/quality as custom menu elements, not always <button>.
    // Only real controls and their open menus accept taps; the large backdrop stays transparent.
    'html.aay-car #player-control-container .ytp-settings-button,' +
    'html.aay-car #player-control-container .ytp-popup,' +
    'html.aay-car #player-control-container .ytp-menuitem,' +
    'html.aay-car #player-control-container [role="menuitem"],' +
    'html.aay-car #player-control-container [role="option"],' +
    'html.aay-car #player-control-container ytm-icon-button,' +
    'html.aay-car #player-control-container ytm-menu-item-renderer,' +
    'html.aay-car #player-control-container ytm-menu-popup-renderer,' +
    'html.aay-car .aay-car-clear .ytp-settings-button,' +
    'html.aay-car .aay-car-clear .ytp-popup,' +
    'html.aay-car .aay-car-clear .ytp-menuitem,' +
    'html.aay-car .aay-car-clear [role="menuitem"],' +
    'html.aay-car .aay-car-clear [role="option"],' +
    'html.aay-car .aay-car-clear ytm-icon-button,' +
    'html.aay-car .aay-car-clear ytm-menu-item-renderer,' +
    'html.aay-car .aay-car-clear ytm-menu-popup-renderer{pointer-events:auto!important}' +
    carTargets('#player-control-container,.aay-car-clear,.aay-car-chain', MOBILE_PLAYER_GEAR) +
    '{pointer-events:auto!important}' +
    'html.aay-car .aay-car-settings-layer:not(#aay-x):not(#aay-y){z-index:2147483002!important}' +
    'html.aay-car .aay-car-menu{pointer-events:none!important}' +
    carTargets('.aay-car-menu', MOBILE_SHEET_ITEMS) + '{pointer-events:auto!important}' +
    // During a car tap, briefly expose the native YouTube top/bottom controls.
    // Do not create a fake seeker or move the controls outside the YouTube player.
    'html.aay-car.aay-car-controls .ytp-chrome-top,' +
    'html.aay-car.aay-car-controls .ytp-chrome-bottom,' +
    'html.aay-car.aay-car-controls .ytp-progress-bar-container,' +
    'html.aay-car.aay-car-controls .ytp-gradient-top,' +
    'html.aay-car.aay-car-controls .ytp-gradient-bottom,' +
    'html.aay-car.aay-car-controls #player-control-container,' +
    'html.aay-car.aay-car-controls ytm-player-controls,' +
    'html.aay-car.aay-car-controls .player-controls-top,' +
    'html.aay-car.aay-car-controls .player-controls-bottom{' +
    'opacity:1!important;visibility:visible!important}' +
    'html.aay-car .aay-car-chain:not(#aay-x):not(#aay-y),' +
    'html.aay-car video.html5-main-video:not(#aay-x){visibility:visible!important}';

  var styleEl = null;
  // Fit / Fill / Stretch (AABrowser's video-fit) for a video that fills the screen:
  // our car / landscape layout and YouTube's own fullscreen. Fit is the page default.
  var VFIT_BOX = 'html.aay-car video.html5-main-video,:fullscreen video.html5-main-video,' +
    ':-webkit-full-screen video.html5-main-video';
  function vfitCss(cls, fit) {
    return VFIT_BOX.split(',').map(function (sel) {
      return sel.indexOf('html.') === 0 ? sel.replace('html.', 'html.' + cls + '.') : 'html.' + cls + ' ' + sel;
    }).join(',') + '{left:0!important;top:0!important;width:100%!important;height:100%!important;' +
      'object-fit:' + fit + '!important}';
  }
  var CSS_VFIT = vfitCss('aay-vfill', 'cover') + vfitCss('aay-vstretch', 'fill');
  // Mobile search history and suggestions sometimes inherit Chromium's blue
  // visited/unvisited link colour instead of YouTube's foreground. Scope to
  // the search box and its suggestion rows; don't recolour video descriptions
  // or links elsewhere. Follow the page's own text colour in light mode.
  var SEARCH_TEXT = ':is(ytm-searchbox,ytm-search-box,ytm-searchbox-renderer,ytm-search-box-renderer,' +
    'ytm-searchbox-suggestions,ytm-search-suggestions,ytm-search-suggestion,ytm-search-suggestion-renderer,' +
    'ytm-searchbox-suggestion,ytm-searchbox-suggestion-renderer,#search-suggestions,.search-suggestions,' +
    '.searchbox-suggestions,.searchbox-dropdown,.searchbox-suggestion,.search-suggest,.search-suggest-item,' +
    'ytm-search-history,ytm-search-history-renderer,ytm-search-history-item-renderer,.search-history,.search-history-item,' +
    '[class*="search-suggest" i],[class*="search-history" i],.aay-search-history-row)';
  var SEARCH_CONTENT = ' :is(a,button,span,div,yt-formatted-string,ytm-formatted-string,input)';
  var SEARCH_LIGHT_TEXT = 'var(--yt-spec-text-primary,var(--yt-primary-text-color,CanvasText))';
  var CSS_SEARCH_TEXT = SEARCH_TEXT + ',' + SEARCH_TEXT + SEARCH_CONTENT + '{color:' + SEARCH_LIGHT_TEXT + '!important;}' +
    'html[dark]:not([dark="false"]) ' + SEARCH_TEXT + ',html[dark]:not([dark="false"]) ' + SEARCH_TEXT + SEARCH_CONTENT + '{color:#fff!important;}';

  // Mobile layout experiments may use plain links/divs (no ytm-searchbox tag).
  // Only while the YouTube search field is visible, identify actual history rows
  // by their Remove action, geometry and sibling content. Never read/log search
  // queries or recolour unrelated links. Restore the prior inline style when the
  // search view closes or reuses a row in a different theme.
  var SEARCH_FIELD = 'input[type="search"],input[name="search_query"],input[placeholder*="Search YouTube" i],' +
    'input[aria-label*="Search YouTube" i],[role="searchbox"]';
  var searchPainted = new Map(), searchScopes = new Set();
  var searchOpen = false, searchProbeUntil = 0, searchFramePending = false;
  function onScreen(el) {
    if (!el || !el.getBoundingClientRect) return false;
    var b = el.getBoundingClientRect(), st = getComputedStyle(el);
    return b.width > 0 && b.height > 0 && st.display !== 'none' && st.visibility !== 'hidden';
  }
  function searchRowColor(el) {
    // Use the nearest opaque surface, not the OS preference when YouTube
    // has an explicit opposite theme.
    for (var up = 0, n = el; n && up < 8; n = n.parentElement, up++) {
      var rgb = /rgba?\(\s*(\d+(?:\.\d+)?)[, ]+\s*(\d+(?:\.\d+)?)[, ]+\s*(\d+(?:\.\d+)?)(?:[, /]+\s*([\d.]+))?\s*\)/.exec(getComputedStyle(n).backgroundColor || '');
      if (rgb && (rgb[4] === undefined || Number(rgb[4]) >= 0.85)) {
        var brightness = 0.2126 * Number(rgb[1]) + 0.7152 * Number(rgb[2]) + 0.0722 * Number(rgb[3]);
        return brightness < 128 ? '#ffffff' : '#161616';
      }
    }
    return 'var(--yt-spec-text-primary,var(--yt-primary-text-color,CanvasText))';
  }
  function restoreSearchPaint(el, old) {
    if (!el || !el.style) return;
    if (old.value) el.style.setProperty('color', old.value, old.priority);
    else el.style.removeProperty('color');
  }
  function repairSearchContrast() {
    if (A.isBg || A.audioOnly || A.inPip) return;
    var fields = Array.from(document.querySelectorAll(SEARCH_FIELD));
    var field = fields.find(onScreen), painted = new Map();
    searchOpen = !!field;
    searchScopes.clear();
    if (field) {
      searchScopes.add(field.parentElement || field);
      var actions = Array.from(document.querySelectorAll('a,button,[role="button"],yt-formatted-string,span')).slice(0, 500);
      var rows = new Set(), windowWidth = window.innerWidth || innerWidth || 0;
      actions.forEach(function (remove) {
        // Match only the action caption, never the row's query text.
        var label = (remove.getAttribute && remove.getAttribute('aria-label') || '').trim();
        if (!/^remove$/i.test(label) && !/^remove$/i.test((remove.textContent || '').trim())) return;
        if (!onScreen(remove)) return;
        for (var row = remove.parentElement, i = 0; row && i < 4; row = row.parentElement, i++) {
          if (!row.getBoundingClientRect || !row.querySelectorAll) break;
          var b = row.getBoundingClientRect();
          if (b.width < windowWidth * 0.55 || b.height < 16 || b.height > 120) continue;
          if (row.children && row.children.length < 2 && row.querySelectorAll('a,button,[role="button"]').length < 2) continue;
          rows.add(row); break;
        }
      });
      rows.forEach(function (row) {
        searchScopes.add(row.parentElement || row);
        var colour = searchRowColor(row);
        [row].concat(Array.from(row.querySelectorAll('a,button,span,div,yt-formatted-string,ytm-formatted-string'))).forEach(function (node) {
          if (!node.style || !node.style.setProperty || !node.style.getPropertyValue) return;
          painted.set(node, colour);
          if (!searchPainted.has(node)) searchPainted.set(node, {
            value: node.style.getPropertyValue('color'), priority: node.style.getPropertyPriority('color')
          });
          if (node.style.getPropertyValue('color') !== colour || node.style.getPropertyPriority('color') !== 'important')
            node.style.setProperty('color', colour, 'important');
        });
      });
    }
    searchPainted.forEach(function (old, node) {
      if (!painted.has(node)) { restoreSearchPaint(node, old); searchPainted.delete(node); }
    });
  }
  // A search tap can populate its field and history asynchronously. Repair at
  // the next paint instead of waiting for the low-frequency visual watchdog,
  // and handle arriving rows in the mutation microtask before they are painted.
  // Keep the early probe bounded; afterward observe only the active search
  // scopes, not ordinary playback/feed mutations.
  function scheduleSearchRepair(event) {
    if (A.isBg || A.audioOnly || A.inPip) return;
    if (event) searchProbeUntil = Date.now() + 3500;
    if (searchFramePending) return;
    searchFramePending = true;
    var run = function () {
      searchFramePending = false;
      try { repairSearchContrast(); } catch (e) {}
    };
    if (typeof window.requestAnimationFrame === 'function') window.requestAnimationFrame(run);
    else later(run, 0);
  }
  function searchMutationRepair(records) {
    if (A.isBg || A.audioOnly || A.inPip || !records || !records.length) return;
    var probing = Date.now() < searchProbeUntil;
    var related = searchOpen && records.some(function (record) {
      var target = record.target;
      if (!target) return false;
      for (var scope of searchScopes) {
        if (target === scope || (scope.contains && scope.contains(target)) ||
            (target.contains && target.contains(scope))) return true;
      }
      return false;
    });
    // During initial opening the search field and the list may be siblings
    // inserted at different times. The bounded probe covers those arrivals.
    // Inline color changes do not generate childList records.
    if (probing || related) {
      try { repairSearchContrast(); } catch (e) {}
    }
  }
  A.refreshSearchContrast = repairSearchContrast;
  // Close only a transient menu/sheet, through the page's own close control or
  // scrim. Never delete a DOM dialog or blindly dismiss an account/consent form.
  var TRANSIENT_MENU = 'ytm-menu-popup-renderer,ytm-bottom-sheet-renderer,ytm-bottom-sheet-layout,bottom-sheet-container,#bottom-sheet,.bottom-sheet-layout,.ytp-settings-menu';
  var MENU_ITEM = 'ytm-menu-item,ytm-menu-service-item-renderer,ytm-sheet-item,ytm-list-item-renderer,yt-list-item,[role="menuitem"],button,[role="button"],a';
  var MENU_CLOSE = 'button[aria-label="Close" i],button[aria-label="Dismiss" i],[role="button"][aria-label="Close" i],[aria-label="Close menu" i]';
  var MENU_SCRIM = 'ytw-scrim,ytm-scrim,.bottom-sheet-scrim,.bottom-sheet-backdrop,.scrim,[class*="scrim" i]';
  A.dismissTransientMenu = function () {
    var sheets = Array.from(document.querySelectorAll(TRANSIENT_MENU)).filter(function (sheet) {
      return onScreen(sheet) && sheet.querySelector && !!sheet.querySelector(MENU_ITEM) &&
        !sheet.querySelector('input,textarea,[contenteditable],ytm-confirm-dialog-renderer,yt-confirm-dialog-renderer,[role="alertdialog"]');
    });
    for (var i = sheets.length - 1; i >= 0; i--) {
      var sheet = sheets[i], close = Array.from(sheet.querySelectorAll(MENU_CLOSE)).find(onScreen);
      if (close && close.click) { close.click(); console.log('[aay] transient menu dismissed with close'); return true; }
      for (var parent = sheet, up = 0; parent && up < 3; parent = parent.parentElement, up++) {
        if (!parent.querySelectorAll) continue;
        var scrim = Array.from(parent.querySelectorAll(MENU_SCRIM)).find(function (el) {
          return onScreen(el) && el !== sheet && !(el.contains && el.contains(sheet));
        });
        if (scrim && scrim.click) { scrim.click(); console.log('[aay] transient menu dismissed with scrim'); return true; }
      }
      // Fall back to an Escape event only if the actual menu reacts immediately.
      // The native Back action can still run if the page does not handle it.
      if (typeof KeyboardEvent === 'function' && document.dispatchEvent) {
        document.dispatchEvent(new KeyboardEvent('keydown',{key:'Escape',code:'Escape',bubbles:true,cancelable:true}));
        if (!onScreen(sheet)) return true;
      }
    }
    return false;
  };
  function closeMenuForTransition() {
    try { A.dismissTransientMenu(); } catch (e) {}
  }
  ['focusin','input','click'].forEach(function (event) {
    document.addEventListener(event, scheduleSearchRepair, true);
  });
  function applyVideoFit() {
    var root = document.documentElement;
    if (!root) return;
    root.classList.toggle('aay-vfill', CFG.videoFit === 'fill');
    root.classList.toggle('aay-vstretch', CFG.videoFit === 'stretch');
  }
  function applyCss() {
    var css = CSS_PIP + CSS_CAR + CSS_CAR_GUARD + CSS_UNMUTE + CSS_VFIT + CSS_EFFECTS + CSS_UNSEEN + CSS_SEARCH_TEXT +
      // CSS geometry, not data: SVG URLs (which may be blocked by the page's CSP).
      'html.aay-center-transport .aay-center-relative {position:relative!important;}' +
      'html.aay-center-transport .aay-center-control > * {visibility:hidden!important;}' +
      'html.aay-center-transport .aay-center-control::after {content:"";display:block;position:absolute;left:50%;top:50%;width:44%;height:52%;transform:translate(-50%,-50%);pointer-events:none;box-sizing:border-box;background:white;clip-path:polygon(16% 0,100% 50%,16% 100%);}' +
      'html.aay-center-transport.aay-center-playing .aay-center-control::after {clip-path:none;background:linear-gradient(to right,white 0%,white 34%,transparent 34%,transparent 66%,white 66%,white 100%);}' +
      'html.aay-center-steady :is(#player-container-id,#player,#movie_player,.html5-video-player,ytm-custom-control) :is([class*="spinner" i],ytm-spinner){visibility:hidden!important;}' +
      // Another stream comes, and the last picture goes on until then (cover.js).
      'html.aay-changing :is(#player-container-id,#player,#movie_player,.html5-video-player,ytm-custom-control) :is([class*="spinner" i],ytm-spinner,.ytp-cued-thumbnail-overlay){visibility:hidden!important;}';
    applyVideoFit();
    // Hide promos must control the app-install banners as well as upsell dialogs.
    if (CFG.hidePromos) css += CSS_OPEN_APP;
    if (CFG.blockAds) css += CSS_ADS;
    if (CFG.hideShorts) css += CSS_SHORTS;
    if (CFG.hidePromos) css += CSS_PROMO;
    if (CFG.hideComments) css += CSS_COMMENTS;
    if (CFG.hideEndCards) css += CSS_END_CARDS;
    if (!styleEl) { styleEl = document.createElement('style'); styleEl.id = 'aay-style'; }
    styleEl.textContent = css;
    var root = document.head || document.documentElement;
    if (root && styleEl.parentNode !== root) root.appendChild(styleEl);
  }
  function whenRoot(fn) {
    if (document.documentElement) { fn(); return; }
    var mo = new MutationObserver(function () {
      if (document.documentElement) { mo.disconnect(); fn(); }
    });
    mo.observe(document, { childList: true });
  }
  whenRoot(applyCss);
  document.addEventListener('DOMContentLoaded', function () { later(applyCss); });

  // Shorts open as normal videos (the normal player has the controls and background play).
  function fixShorts() {
    if (!CFG.hideShorts) return;
    var m = location.pathname.match(/^\/shorts\/([\w-]{6,})/);
    if (m) location.replace('/watch?v=' + m[1] + '&aay=1');
  }
  try {
    fixShorts();
    ['pushState', 'replaceState'].forEach(function (k) {
      var orig = history[k];
      history[k] = function () {
        var r = orig.apply(this, arguments);
        later(fixShorts);
        return r;
      };
    });
    window.addEventListener('popstate', fixShorts);
  } catch (e) {}

  /* ---------- 4. Media session: title, artwork and next/previous from YouTube itself ---------- */
  var curMeta = null;
  // AABrowser's WebView compatibility technique: Android WebView may not expose the
  // Media Session API at all. Supply a minimal implementation before YouTube loads,
  // so artist, artwork and playlist transport actions are still reported to MediaCompat.
  try {
    if (!navigator.mediaSession) {
      var virtualSession = {
        metadata: null, playbackState: 'none',
        setActionHandler: function () {}, setPositionState: function () {}
      };
      Object.defineProperty(navigator, 'mediaSession', {
        configurable: true, get: function () { return virtualSession; }
      });
      if (!window.MediaMetadata) {
        window.MediaMetadata = function (values) {
          values = values || {};
          this.title = values.title || '';
          this.artist = values.artist || '';
          this.album = values.album || '';
          this.artwork = values.artwork || [];
        };
      }
    }
    var ms = navigator.mediaSession;
    if (ms) {
      var realProto = typeof MediaSession !== 'undefined' ? MediaSession.prototype : null;
      var desc = realProto && Object.getOwnPropertyDescriptor(realProto, 'metadata');
      curMeta = ms.metadata || null;
      Object.defineProperty(ms, 'metadata', {
        configurable: true,
        get: function () { return curMeta; },
        set: function (m) {
          curMeta = m;
          try { if (desc && desc.set) desc.set.call(ms, m); } catch (e) {}
          schedReport(150);
        }
      });
      var origSet = ms.setActionHandler && ms.setActionHandler.bind(ms);
      ms.setActionHandler = function (action, handler) {
        if (typeof handler === 'function') H[action] = handler;
        else delete H[action];
        try { if (origSet) return origSet(action, handler); } catch (e) {}
      };
    }
  } catch (e) { console.log('[aay] media session compatibility: ' + e); }

  /* ---------- 5. Reporting what the video is doing to the app ---------- */
  var lastId = '';
  function getVideo() {
    return document.querySelector('video.html5-main-video') || document.querySelector('video');
  }
  function urlId() {
    try {
      var u = new URL(location.href);
      var v = u.searchParams.get('v');
      if (v) return v;
      var m = u.pathname.match(/^\/(?:shorts|embed|live)\/([\w-]{6,})/);
      return m ? m[1] : '';
    } catch (e) { return ''; }
  }
  function isAd() {
    var p = document.querySelector('.html5-video-player');
    return !!(p && p.classList.contains('ad-showing'));
  }
  function metaInfo(id) {
    var t = '', a = '', art = '';
    if (curMeta) {
      t = curMeta.title || '';
      a = curMeta.artist || '';
      var arts = curMeta.artwork || [];
      if (arts.length) art = arts[arts.length - 1].src || '';
      // Metadata left over from the previous video: ignore it.
      if (art && id && /ytimg\.com\/vi/.test(art) && art.indexOf(id) < 0) { t = ''; a = ''; art = ''; }
    }
    if (!t) t = (document.title || '').replace(/\s*-\s*YouTube$/, '');
    return { t: t, a: a, art: art };
  }

  var reportTimer = 0;
  function schedReport(ms) {
    if (reportTimer) return;
    reportTimer = setTimeout(function () { reportTimer = 0; try { report(); } catch (e) {} }, ms || 120);
  }
  // The player knows which video it really plays; the page address can lag behind (for example
  // when the next video of a Mix starts while the screen is off).
  function playerVideo() {
    var p = document.getElementById('movie_player') || document.querySelector('.html5-video-player');
    try { var d = p && p.getVideoData && p.getVideoData(); if (d && d.video_id) return d; } catch (e) {}
    return null;
  }
  function queueFor(id, mi) {
    var q = Q.items;
    if (!q.length || (Q.kind === 'upnext' && Q.source && id !== Q.source)) return [];
    var i = -1;
    for (var k = 0; k < q.length; k++) { if (q[k].id === id) { i = k; break; } }
    if (i < 0) {
      if (Q.kind !== 'upnext') return [];
      q = [{ id: id, t: mi.t, a: mi.a }].concat(q); i = 0;
    }
    return q.slice(Math.max(0, i - 10), i + 25);
  }
  var lastSent = null;
  var lastStateJson = '', lastStateAt = 0, STATE_REPEAT_MS = 15000;
  // Nothing on screen shows the position while hidden (Android extrapolates the
  // media-session position): send progress less often; state changes stay instant.
  var BG_PROGRESS_MS = 10000;
  function report() {
    if (!N) return;
    // Away from a watch page, only small feed previews play: they are not "the video". Tell the app
    // nothing is playing (no picture in picture, no media controls for a preview).
    if (!/^\/(watch|live\/)/.test(location.pathname)) {
      bgWatch.id = '';
      bgWatch.wanted = false;
      bgWatch.explicitPause = false;
      // Do not leave a stale video ID in the media service: it would keep
      // trying to recover a ghost stream after navigating away from Watch.
      if (lastSent && lastSent.id) {
        lastSent = { id: '', playing: false, userPaused: false, buffering: false,
          ended: false, queue: [], pos: 0, dur: 0 };
        N.state(JSON.stringify(lastSent), BRIDGE_TOKEN);
      }
      return;
    }
    var v = getVideo();
    var pv = playerVideo();
    var id = (pv && pv.video_id) || urlId();
    if (v && !qualityState.reset) notePosition(v);
    if (id) lastId = id; else if (v && !v.paused) id = lastId; else id = '';
    if (!v || !id) return;
    var mi = metaInfo(id);
    if (pv && pv.video_id === id) {
      if (pv.title) mi.t = pv.title;
      if (pv.author) mi.a = pv.author;
    }
    var d = v.duration;
    if (v.currentTime > 0 && !isAd()) { net.lastPos = v.currentTime; net.lastId = urlId(); }
    var state = {
      id: id, title: mi.t, artist: mi.a, art: mi.art, queue: queueFor(id, mi),
      playing: !v.paused && !v.ended,
      // Persist explicit user Pause across IPC disconnect/reconnect.
      userPaused: !!(bgWatch && bgWatch.explicitPause && v.paused),
      ended: !!v.ended,
      follow: endOf(v),
      buffering: !v.paused && !v.ended && v.readyState < 3,
      stuck: false,
      live: d === Infinity,
      ad: isAd(),
      pos: v.currentTime || 0,
      dur: isFinite(d) ? d : 0,
      rate: standsStill(v) ? still.rate : v.playbackRate || 1,
      next: !!H.nexttrack,
      prev: !!H.previoustrack,
      qualityReloadMs: qualityReloadRemaining(v)
    };
    if (state.buffering && dryState() === 1) state.stuck = true;
    if (state.buffering && dryState() === 2) state.playing = state.buffering = false;
    // The player loads another quality, but its sound goes on from the copy: nothing has stopped.
    var heardAt = window.__aayCover ? window.__aayCover.heardAt() : null;
    if (heardAt !== null) {
      state.playing = true;
      state.userPaused = state.ended = state.buffering = state.stuck = false;
      state.pos = heardAt;
    }
    var json = JSON.stringify(state), sentAt = Date.now();
    lastSent = state;
    // An unchanged state (paused, buffering, ended) is not sent again across the bridge
    // within STATE_REPEAT_MS; any change, including the position, goes out at once.
    if (json === lastStateJson && sentAt - lastStateAt < STATE_REPEAT_MS) { perf.dupReports++; return; }
    lastStateJson = json; lastStateAt = sentAt;
    N.state(json, BRIDGE_TOKEN);
  }

  /* ---------- 6. SponsorBlock ---------- */
  var sb = { id: '', segs: [], request: 0 };
  function sha256hex(s) {
    return crypto.subtle.digest('SHA-256', new TextEncoder().encode(s)).then(function (buf) {
      return Array.prototype.map.call(new Uint8Array(buf), function (b) { return ('0' + b.toString(16)).slice(-2); }).join('');
    });
  }
  function sbLoad(id) {
    if (!CFG.sponsorBlock || !id || sb.id === id) return;
    sb.id = id; sb.segs = [];
    var request = ++sb.request;
    var cats = CFG.sbExtra ? ['sponsor', 'selfpromo', 'interaction', 'intro', 'outro'] : ['sponsor', 'selfpromo', 'interaction'];
    sha256hex(id).then(function (h) {
      return fetch('https://sponsor.ajay.app/api/skipSegments/' + h.slice(0, 4) +
        '?categories=' + encodeURIComponent(JSON.stringify(cats)) +
        '&actionTypes=' + encodeURIComponent('["skip"]'));
    }).then(function (r) { return r.ok ? r.json() : []; }).then(function (list) {
      // Ignore results for an earlier video or a previous category selection.
      if (request !== sb.request || sb.id !== id || !CFG.sponsorBlock) return;
      for (var i = 0; i < list.length; i++) {
        if (list[i].videoID === id) {
          sb.segs = list[i].segments.map(function (s) { return { a: s.segment[0], b: s.segment[1] }; });
        }
      }
      var v = getVideo();
      if (v) sbTick(v); // at once: the next look may be seconds away, and the beginning was heard until then
    }).catch(function () {});
  }
  // Asked for as the video begins to load, so that a part at its start is left out before anything of it is heard.
  window.addEventListener('loadstart', function (e) { if (e.target === getVideo() && /^\/watch/.test(location.pathname)) sbLoad(urlId()); }, true);
  window.addEventListener('loadedmetadata', function (e) { if (e.target === getVideo() && sb.id === urlId()) sbTick(e.target); }, true);
  function sbTick(v) {
    if (!CFG.sponsorBlock || !sb.segs.length || isAd()) return;
    var t = v.currentTime;
    for (var i = 0; i < sb.segs.length; i++) {
      var s = sb.segs[i];
      if (t >= s.a && t < s.b - 0.3) { v.currentTime = s.b; return; }
    }
  }

  /* ---------- 7. Return YouTube Dislike (best effort: depends on the page layout) ---------- */
  var ryd = { id: '', txt: '', request: 0 };
  function fmt(n) {
    if (n >= 1e9) return (n / 1e9).toFixed(1).replace(/\.0$/, '') + 'B';
    if (n >= 1e6) return (n / 1e6).toFixed(1).replace(/\.0$/, '') + 'M';
    if (n >= 1e3) return (n / 1e3).toFixed(1).replace(/\.0$/, '') + 'K';
    return String(n);
  }
  function rydLoad(id) {
    if (!CFG.returnDislike || !id || ryd.id === id) return;
    ryd.id = id; ryd.txt = '';
    var request = ++ryd.request;
    fetch('https://returnyoutubedislikeapi.com/votes?videoId=' + encodeURIComponent(id))
      .then(function (r) { return r.ok ? r.json() : null; })
      .then(function (j) {
        if (request !== ryd.request || ryd.id !== id || !CFG.returnDislike) return;
        if (j && typeof j.dislikes === 'number') { ryd.txt = fmt(j.dislikes); rydApply(); }
      })
      .catch(function () {});
  }
  function rydApply() {
    if (!CFG.returnDislike || !ryd.txt) return;
    var btn = document.querySelector('dislike-button-view-model button, #dislike-button button, button[aria-label*="islike"]');
    if (!btn) return;
    var tag = btn.querySelector('.aay-ryd');
    if (!tag) {
      tag = document.createElement('span');
      tag.className = 'aay-ryd';
      tag.style.cssText = 'margin-left:6px;font-size:1.4rem;font-weight:500';
      btn.appendChild(tag);
    }
    if (tag.textContent !== ryd.txt) tag.textContent = ryd.txt;
  }

  /* ---------- 8. Ads that still get through: skip them, then restore the video ---------- */
  var adSped = false, saved = { rate: 1, muted: false };
  function skipAd() {
    if (!CFG.blockAds) {
      // If the user switches blocking off mid-ad, restore playback speed and mute.
      if (adSped) {
        adSped = false;
        var current = getVideo();
        if (current) { current.playbackRate = saved.rate; current.muted = saved.muted; }
      }
      return;
    }
    var p = document.querySelector('.html5-video-player');
    var v = getVideo();
    if (!p || !v) return;
    if (p.classList.contains('ad-showing')) {
      var b = p.querySelector('.ytp-skip-ad-button, .ytp-ad-skip-button, .ytp-ad-skip-button-modern, .ytp-skip-ad-button__text, .ytp-ad-skip-button-container button');
      if (b) { try { b.click(); } catch (e) {} }
      if (!adSped) { saved.rate = v.playbackRate || 1; saved.muted = v.muted; adSped = true; }
      v.muted = true;
      v.playbackRate = 16;
      if (isFinite(v.duration) && v.duration > 0 && v.duration < 180) {
        try { v.currentTime = Math.max(0, v.duration - 0.05); } catch (e) {}
      }
    } else if (adSped) {
      adSped = false;
      v.playbackRate = saved.rate;
      v.muted = saved.muted;
    }
  }

  // "Video paused. Continue watching?" and the ad-blocker warning dialog.
  function dialogs() {
    var list = document.querySelectorAll('yt-confirm-dialog-renderer,ytm-confirm-dialog-renderer,tp-yt-paper-dialog,ytd-enforcement-message-view-model');
    for (var i = 0; i < list.length; i++) {
      var d = list[i];
      if (d.tagName.toLowerCase() === 'ytd-enforcement-message-view-model') {
        if (CFG.blockAds) {
          var host = d.closest('tp-yt-paper-dialog') || d;
          host.remove();
          var bg = document.querySelector('tp-yt-iron-overlay-backdrop');
          if (bg) bg.remove();
          var v0 = getVideo(); if (v0 && v0.paused) { try { v0.play(); } catch (e) {} }
        }
        continue;
      }
    }
    keepWatching();
  }
  // YouTube asks after a long time without a touch, stops its player and waits for an answer. It is
  // recognised by its words and its button, since the element around them changes from page to page.
  var STILL_THERE = /still watching|continue watching|are you there|toujours l|continuer à regarder|reprendre/;
  function keepWatching() {
    if (BROWSE || CFG.autoContinue === false || PAUSED || bgWatch.explicitPause) return false;
    var buttons = document.querySelectorAll('button,[role="button"]');
    for (var i = 0; i < buttons.length; i++) {
      var label = (buttons[i].textContent || '').trim();
      if (label.length > 24 || !/^(yes|continue|oui|continuer|ok|resume)/i.test(label)) continue;
      for (var box = buttons[i].parentElement, up = 0; box && up < 10; box = box.parentElement, up++) {
        var text = box.textContent || '';
        if (text.length > 400) break; // the page itself, not a question
        if (!STILL_THERE.test(text.toLowerCase())) continue;
        console.log('[aay] answered "Continue watching?"');
        var button = buttons[i], v = getVideo();
        function answer() {
          button.click();
          if (v && v.paused && !v.ended && !bgWatch.held) { try { var p = v.play(); if (p && p.catch) p.catch(function () {}); } catch (e) {} }
        }
        if (v && v.paused) playUnseen(answer); else answer();
        return true;
      }
    }
    return false;
  }
  // It asks only when nobody has touched the page for long. While something plays, somebody listens.
  var presentAt = 0;
  function stillHere(v) {
    if (BROWSE || CFG.autoContinue === false || PAUSED || !v || v.paused || Date.now() - presentAt < 60000) return;
    presentAt = Date.now();
    if (typeof window._lact === 'number') window._lact = presentAt; // YouTube's own time of the last touch
  }

  /* ---------- 9. Wiring: bind the video element, react to page changes ---------- */
  var AUTO = /[?&]aay=1/.test(location.search);       // start playing as soon as ready
  var SEARCH_PLAY = /[?&]aay=play/.test(location.search); // open the first result of a search

  // An explicit Pause never expires after a timer or an unrelated page tap.
  var PAUSED = /[?&]aay=paused/.test(location.search);
  function enforceExplicitPause(v) {
    if (!v) return;
    stopCover('pause');
    stopSongStandby();
    bgWatch.explicitPause = true;
    bgWatch.wanted = false;
    allowPause = true; // bypass background pause interception
    try { v.pause(); } finally { allowPause = false; }
  }

  function tryPlay(v) {
    var n = 0;
    (function step() {
      if (!AUTO || PAUSED || bgWatch.held) return;
      if (v.paused && n++ < 12) {
        try { var pr = v.play(); if (pr && pr.catch) pr.catch(function () {}); } catch (e) {}
        setTimeout(step, 800);
      } else if (!v.paused) { AUTO = false; }
    })();
  }

  function onLoaded(v) {
    refreshSmallVideo(v);
    applySelectedWatchPlayback();
    var id = urlId();
    sbLoad(id);
    rydLoad(id);
    // Apply the saved resolution as soon as the player initializes. Re-run once
    // after YouTube has attached its player API; neither path reloads the page.
    if (!BROWSE) {
      A.applyQuality();
      later(function () { A.applyQuality(); }, 900);
    }
    if (AUTO) tryPlay(v);
    if (!BROWSE) {
      applyPlayerPrefs();
      later(applyPlayerPrefs, 1200); // YouTube resets speed/captions while its player attaches
    }
  }

  /* Player preferences from the Features page: speed, loop, captions. */

  /* YouTube's player can think it is paused while the video plays: background
   * play drops pauses YouTube asks for (resize, mini, PiP, hiding), and a resume
   * done on the <video> directly skips YouTube's own state. Its centre button
   * then shows Play and, in the mini player or PiP, it may stop painting the
   * picture. Tell YouTube to play when the media is actually playing. */
  var stateFixAt = 0, stateRepairPending = false;
  function scheduleStateRepair(delay) {
    if (stateRepairPending || (stateFixAt && Date.now() - stateFixAt < 12000)) return;
    stateRepairPending = true;
    later(function () { stateRepairPending = false; syncPlayerState(); }, delay);
  }
  function syncPlayerState(transitionRepair) {
    if (BROWSE || (A.audioOnly && !A.backgroundAudioMode)) return;
    var v = getVideo(), p = ytPlayer();
    if (!v || !p || typeof p.getPlayerState !== 'function' || typeof p.playVideo !== 'function') return;
    if (v.paused || v.ended || v.readyState < 3 || PAUSED || bgWatch.explicitPause || bgWatch.held ||
        Date.now() <= userPauseEligibleUntil || isAd()) return;
    var st;
    try { st = p.getPlayerState(); } catch (e) { return; }
    if (st !== 2 && st !== 3) return; // 2 = paused, 3 = loading
    var now = Date.now();
    if (!transitionRepair && now - stateFixAt < 12000) return; // normal watchdog cooldown
    stateFixAt = now;
    if (st === 3) { clearStaleLoading(v, p); return; }
    try {
      p.playVideo();
      console.log('[aay] reconciled stale player Play icon');
      later(function () { tellItPlays(v, p); }, 400);
    } catch (e) {}
  }
  // A play() on a video that plays already makes no event, so YouTube goes on thinking it is paused,
  // shows Play and asks for a pause again and again. Give it the events it waits for.
  function tellItPlays(v, p) {
    if (keepWatching()) return; // it has a reason to think so
    function wrong() {
      try { return v === getVideo() && !v.paused && !v.ended && !v.seeking && v.readyState >= 3 && !PAUSED &&
        !bgWatch.explicitPause && !bgWatch.held && Date.now() > userPauseEligibleUntil && p.getPlayerState() === 2; } catch (e) { return false; }
    }
    if (!wrong()) return;
    try { v.dispatchEvent(new Event('play')); v.dispatchEvent(new Event('playing')); } catch (e) {}
    later(function () { console.log('[aay] told YouTube that the video plays: ' + (wrong() ? 'still paused to it' : 'it agrees')); }, 400);
  }
  // YouTube believes that the video still loads, but it has data and moves on. The page's style hides the
  // loading sign already; this only gives YouTube the event it missed. Nothing is asked of its player,
  // and after a few times in vain it is left alone.
  var loading = { src: '', tries: 0 };
  function clearStaleLoading(v, p) {
    var at = v.currentTime;
    function stale() {
      try { return v === getVideo() && !v.paused && !v.ended && !v.seeking && v.readyState >= 3 && v.currentTime > at &&
        p.getPlayerState() === 3; } catch (e) { return false; }
    }
    if (loading.src !== v.currentSrc) loading = { src: v.currentSrc, tries: 0 };
    if (loading.tries >= 4) return;
    later(function () {
      if (!stale()) return;
      loading.tries++;
      try { v.dispatchEvent(new Event('playing')); } catch (e) {}
      later(function () { console.log('[aay] stale loading sign: ' + (stale() ? 'still there' : 'cleared')); }, 400);
    }, 400);
  }
  // Back on the screen, from wherever: YouTube's button must show what the video really does.
  var returnChecks = 0;
  function checkAfterReturn() {
    var serial = ++returnChecks;
    [300, 1300, 3000].forEach(function (ms) {
      later(function () {
        if (serial !== returnChecks || A.isBg) return;
        updateCenterTransport(getVideo());
        if (!keepWatching()) syncPlayerState(true);
      }, ms);
    });
  }
  // Never toggle video opacity as a repaint workaround. On Android that can
  // promote/demote Chromium's hardware video overlay and leave a black Surface.
  // Request a normal geometry update only; frame-stall recovery is separate.
  function repaintVideo(v) {
    if (!v || !v.getBoundingClientRect) return;
    var p = document.getElementById('movie_player') || document.querySelector('.html5-video-player');
    try { if (p && typeof p.setInternalSize === 'function') p.setInternalSize(); } catch (e) {}
    window.dispatchEvent(new Event('resize'));
  }
  function ytPlayer() {
    return document.getElementById('movie_player') || document.querySelector('.html5-video-player');
  }
  function applyPlayerPrefs() {
    if (BROWSE) return;
    var v = getVideo(), p = ytPlayer();
    if (!v) return;
    try { if (v.loop !== !!CFG.loop) v.loop = !!CFG.loop; } catch (e) {}
    var speed = Number(CFG.speed) || 1;
    if (standsStill(v)) still.rate = speed; // for a moment, see A.meet; it gets its speed after that
    else if (!isAd() && v.duration !== Infinity && Math.abs(v.playbackRate - speed) > 0.01) {
      try {
        if (p && typeof p.setPlaybackRate === 'function') p.setPlaybackRate(speed);
        if (Math.abs(v.playbackRate - speed) > 0.01) v.playbackRate = speed;
      } catch (e) {}
    }
    if (CFG.captions === 'on' || CFG.captions === 'off') {
      try {
        if (CFG.captions === 'off') {
          if (p && p.setOption) p.setOption('captions', 'track', {});
          if (p && p.unloadModule) p.unloadModule('captions');
        } else if (p && p.getOption) {
          if (p.loadModule) p.loadModule('captions');
          var cur = p.getOption('captions', 'track');
          var list = p.getOption('captions', 'tracklist') || [];
          if (!(cur && cur.languageCode) && list.length) p.setOption('captions', 'track', list[0]);
        }
      } catch (e) {}
    }
  }
  if (!BROWSE) {
    // Double-tap seek with a custom length. At YouTube's own 10 s nothing is intercepted.
    var lastTap = null, seekHold = null;
    document.addEventListener('seeking', function (e) {
      var h = seekHold;
      if (!h || e.target !== h.v) return;
      if (Date.now() > h.until) { seekHold = null; return; }
      if (Math.abs(h.v.currentTime - h.target) > 1.5) {
        seekHold = null;
        h.v.currentTime = h.target;
      }
    }, true);
    document.addEventListener('touchend', function (e) {
      var secs = Number(CFG.seekSeconds) || 10;
      if (secs === 10 || A.isMini || A.inPip || A.isCar || e.changedTouches.length !== 1 ||
          !/^\/(watch|live\/)/.test(location.pathname)) { lastTap = null; return; }
      var t = e.target, c = e.changedTouches[0];
      var full = !!(document.fullscreenElement || document.webkitFullscreenElement || A.isLand);
      if (!t || !t.closest || t.closest('button,a,[role="button"],[role="slider"],' +
          '.ytp-progress-bar-container,.ytPlayerProgressBarDragContainer') ||
          !(full || t.closest('.html5-video-player,#player-container-id,#player,ytm-player,' +
          '#player-control-container,video'))) { lastTap = null; return; }
      var now = Date.now(), prev = lastTap;
      lastTap = { x: c.clientX, y: c.clientY, at: now };
      if (!prev || now - prev.at > 320 || Math.hypot(c.clientX - prev.x, c.clientY - prev.y) > 48) return;
      lastTap = null;
      var v = getVideo();
      if (!v || isAd() || !isFinite(v.duration)) return;
      var box = v.getBoundingClientRect();
      var third = box.width / 3;
      var dir = c.clientX < box.left + third ? -1 : (c.clientX > box.right - third ? 1 : 0);
      if (!dir) return;
      e.stopPropagation();
      if (e.cancelable) e.preventDefault();
      var target = Math.max(0, Math.min(v.duration - 0.5, v.currentTime + dir * secs));
      noteUserSeek(v);
      stopCover('the user jumps', true);
      v.currentTime = target;
      seekHold = { v: v, target: target, until: now + 700 };
      schedReport(250);
    }, { capture: true, passive: false });
  }

  /* Preserve playback across a YouTube quality/source replacement.
   * Unlike an ordinary seek, a quality change empties/replaces the media resource.
   * Never restore after a seek gesture, a different video, or genuine completion.
   */
  var qualityState = { id: '', position: 0, element: null, reset: null, seekAt: 0 };
  var qualityReload = { id: '', until: 0, observed: false };
  function qualityReloadRemaining(v) {
    if (!v || !v.paused || v.ended || PAUSED || bgWatch.explicitPause || bgWatch.held ||
        !bgWatch.wanted || !qualityReload.observed || qualityReload.id !== qualityVideoId()) return 0;
    return Math.max(0, qualityReload.until - Date.now());
  }
  function qualityVideoId() {
    var pv = playerVideo();
    return (pv && pv.video_id) || urlId();
  }
  function notePosition(v) {
    var id = qualityVideoId();
    if (!id || !v || !isFinite(v.currentTime)) return;
    if (qualityState.id !== id) {
      qualityState.id = id;
      qualityState.position = 0;
      qualityState.reset = null;
      qualityState.element = v;
    }
    if (v.ended) { qualityState.reset = null; return; }
    if (!qualityState.reset || v.currentTime > qualityState.reset.seconds - 4) {
      qualityState.position = Math.max(0, v.currentTime);
    }
  }
  function rememberSourceChange(v, reason) {
    var id = qualityVideoId();
    if (id && id === qualityReload.id && Date.now() < qualityReload.until) qualityReload.observed = true;
    if (BROWSE || !id || id !== qualityState.id || v.ended ||
        qualityState.position < 10 || Date.now() - qualityState.seekAt < 3500) return;
    qualityState.reset = { id: id, seconds: qualityState.position, started: Date.now(), tries: 0 };
    console.log('[aay] video source ' + reason + ': preserving ' + Math.round(qualityState.position) + 's');
  }
  function restoreAfterSourceChange(v) {
    var pending = qualityState.reset;
    if (!pending || !v || v.readyState < 1 || v.seeking) return;
    if (Date.now() - pending.started > 12000 || pending.id !== qualityVideoId() ||
        v.ended || Date.now() - qualityState.seekAt < 3500) {
      qualityState.reset = null;
      return;
    }
    if (v.currentTime >= pending.seconds - 4) {
      qualityState.reset = null;
      return;
    }
    // YouTube restores the position itself on a quality switch. Seeking at the
    // same moment caused a second flush (two 'seeking' events, visible stall), so
    // give it a moment first and only step in if it did not.
    if (!pending.waited && Date.now() - pending.started < 1000) {
      if (!pending.timer) pending.timer = later(function () {
        pending.timer = 0; pending.waited = true; restoreAfterSourceChange(v);
      }, 1000);
      return;
    }
    if (pending.tries++ >= 3) { qualityState.reset = null; return; }
    try {
      v.currentTime = Math.min(pending.seconds, isFinite(v.duration) && v.duration > 0
        ? Math.max(0, v.duration - 0.5) : pending.seconds);
      console.log('[aay] video source restored to ' + Math.round(v.currentTime) + 's');
      schedReport(120);
    } catch (e) {
      console.log('[aay] restore position deferred: ' + e);
    }
  }
  // Android can also reload the entire document when YouTube changes resolution.
  // Kotlin passes the last known position only when the new document is the SAME video.
  A.restoreAt = function (id, seconds) {
    if (BROWSE || !id || id !== qualityVideoId() || !isFinite(seconds) || seconds < 10) return;
    qualityState.id = id;
    qualityState.position = Math.max(qualityState.position, seconds);
    qualityState.reset = { id: id, seconds: seconds, started: Date.now(), tries: 0 }; // allow YouTube's own timestamp restore first
    console.log('[aay] same-video document reload: restoring ' + Math.round(seconds) + 's');
    restoreAfterSourceChange(getVideo());
  };

  function trackNewVideoElement(v) {
    if (!v || qualityState.element === v) return;
    if (qualityState.element && qualityVideoId() === qualityState.id)
      rememberSourceChange(qualityState.element, 'replaced');
    qualityState.element = v;
  }
  // A human seeking to 0 is not a resolution change and must never be undone.
  // Record an actual seek control/shortcut, not an arbitrary tap: a PiP or quality
  // menu gesture immediately before the player's own load/seek is not seek intent.
  var seekIntent = null, seekTapAt = null;
  var SEEK_CONTROL = '.ytp-progress-bar,.ytp-progress-bar-container,.ytPlayerProgressBarDragContainer,' +
    '.ytm-progress-bar, [role="slider"][aria-label*="Seek"], [role="slider"][aria-label*="seek"], .ytp-doubletap-ui, .ytp-seek-overlay';
  function noteUserSeek(v) {
    if (!v) return;
    qualityState.seekAt = Date.now(); qualityState.reset = null;
    seekIntent = { v: v, id: qualityVideoId(), at: qualityState.seekAt };
  }
  function seekControl(e) {
    var t = e.target;
    if (e.isTrusted === false || !t || typeof t.closest !== 'function') return false;
    // Do not mistake volume sliders or settings menu controls for a seek bar.
    return !!t.closest(SEEK_CONTROL) && !t.closest('.ytp-volume-panel,.ytp-volume-slider,[aria-label*="Volume"],input[type="range"][aria-label*="volume"]');
  }
  ['pointerdown', 'pointerup'].forEach(function (type) {
    window.addEventListener(type, function (e) {
      if (seekControl(e)) { noteUserSeek(getVideo()); return; }
      if (e.isTrusted === false || type !== 'pointerup' || e.isPrimary === false) return;
      var t = e.target, v = getVideo();
      // Native double-tap seeking: only two close taps in the same outer third of the video.
      if (!v || !t || !t.closest || !t.closest('video,.html5-video-player,#movie_player,#player-container-id,ytm-player') ||
          t.closest('button,a,[role="button"],[role="dialog"],input,[role="slider"]') ||
          typeof e.clientX !== 'number' || typeof e.clientY !== 'number') { seekTapAt = null; return; }
      var b = v.getBoundingClientRect(), x = e.clientX, y = e.clientY;
      if (!(b.width > 0 && b.height > 0) || x < b.left || x > b.left + b.width || y < b.top || y > b.top + b.height) {
        seekTapAt = null; return;
      }
      var side = x < b.left + b.width / 3 ? -1 : x > b.left + b.width * 2 / 3 ? 1 : 0;
      var now = Date.now(), last = seekTapAt;
      seekTapAt = side ? { v: v, side: side, at: now, x: x, y: y } : null;
      if (side && last && last.v === v && last.side === side && now - last.at <= 350 &&
          Math.hypot(x - last.x, y - last.y) <= 48) { noteUserSeek(v); seekTapAt = null; }
    }, true);
  });
  document.addEventListener('keydown', function (e) {
    var t = e.target;
    if (e.isTrusted !== false && !(t && t.closest && t.closest('input,textarea,[contenteditable]')) &&
        /^(ArrowLeft|ArrowRight|Home|End|[0-9]|j|l)$/i.test(e.key || '')) noteUserSeek(getVideo());
  }, true);

  /* WebView timers may be throttled with the screen off. Check only when the
   * user's last intent was to play; explicit media pauses and completed videos win.
   */
  var bgWatch = { id: '', wanted: false, explicitPause: false, attempts: 0, lastAttemptAt: 0, held: false, pausedAt: 0, playingSince: 0 };
  // Another app took the audio (music, video, call): Chromium paused us. Do not
  // grab focus back; native resumes once the other media has stopped.
  var MEDIA_SETTLE_MS = 2500;
  function recoveryAudioBlocked() {
    try {
      var state = N && typeof N.otherMediaRecoveryState === 'function' ? N.otherMediaRecoveryState(BRIDGE_TOKEN) :
        N && typeof N.otherMediaHold === 'function' && N.otherMediaHold(BRIDGE_TOKEN) ? 2 : 0;
      // A possible tail/transient focus is NOT a hard hold: let Chromium
      // regain focus itself, and do not issue Play until actually eligible.
      if (state === 1) return true;
      if (state === 2) {
        bgWatch.held = true;
        console.log('[aay] external or unverified audio: not resuming');
        return true;
      }
    } catch (e) {}
    return false;
  }
  A.mediaHold = function (on, giveUp) {
    if (on) {
      stopCover('another app has the sound');
      stopSongStandby();
      // Another app (or call) owns audio now. Stop audible playback even when
      // Chromium missed audio focus loss; preserve intent for a later resume.
      var v = getVideo();
      if (v && !v.ended && !v.paused && !PAUSED && !bgWatch.explicitPause)
        bgWatch.wanted = true;
      bgWatch.held = true;
      if (v && !v.paused && !v.ended) {
        allowPause = true;
        try { v.pause(); } finally { allowPause = false; }
        bgWatch.pausedAt = Date.now();
        console.log('[aay] media focus hold: playback yielded');
      }
    } else {
      bgWatch.held = false;
      bgWatch.attempts = 0;
      bgWatch.lastAttemptAt = 0;
      if (giveUp) bgWatch.wanted = false;
      else {
        // YouTube still believes in the pause and would stop the video again at its next tick.
        A.transit(2500);
        stateFixAt = 0;
        later(function () { syncPlayerState(true); }, 500);
      }
    }
    schedReport(0);
  };

  function backgroundWatchdog() {
    if (!A.audioOnly || A.backgroundAudioMode) {
      try { overloadCheck(getVideo()); } catch (e) {}
      try { logPlayingFormat(getVideo()); } catch (e) {}
    }
    // Reconcile YouTube's center Play icon and app status without touching
    // the decoder surface or forcing stream reloads.
    if (!A.audioOnly) try { syncPlayerState(); } catch (e) {}
    // Reconcile the app's play/pause icon with the real element (missed events).
    try {
      var rv = getVideo();
      if (rv && lastSent && lastSent.id && lastSent.playing !== (!rv.paused && !rv.ended)) report();
    } catch (e) {}
    // Only a watch/live page owns an active media session. A stale video
    // element/URL parameter can survive SPA navigation back to YouTube Home.
    if (BROWSE || !/^\/(watch|live\/)/.test(location.pathname)) {
      bgWatch.id = ''; bgWatch.wanted = false; bgWatch.explicitPause = false;
      return;
    }
    var v = getVideo(), id = qualityVideoId();
    if (!v || !id || v.ended) return;
    // An intentionally disabled Background play setting still wins offscreen.
    // In the phone, PiP, mini-player and car, an unexpected pause is recoverable.
    if ((A.isBg || A.hold) && !A.isCar && !A.audioOnly && CFG.backgroundPlay === false) return;
    if (bgWatch.id !== id) {
      bgWatch.id = id; bgWatch.wanted = AUTO || following(id) || (!v.paused && !PAUSED);
      bgWatch.explicitPause = false; bgWatch.attempts = 0; bgWatch.lastAttemptAt = 0;
    }
    if (PAUSED) {
      bgWatch.wanted = false;
      bgWatch.explicitPause = true;
      if (!v.paused) enforceExplicitPause(v);
      return;
    }
    if (!v.paused) {
      bgWatch.wanted = true;
      stillHere(v);
      if (!bgWatch.playingSince) bgWatch.playingSince = Date.now();
      if (Date.now() - bgWatch.playingSince >= 3000) {
        bgWatch.attempts = 0; bgWatch.lastAttemptAt = 0;
      }
      return;
    }
    if (bgWatch.explicitPause || !bgWatch.wanted) return;
    if (bgWatch.held) return;
    // Wait for a known background quality reload to finish before asking Android about residual output.
    if (qualityReloadRemaining(v) > 0) { schedReport(0); return; }
    // Source replacement can abort play() while the media element is empty.
    if (v.readyState === 0 && !v.currentSrc && !v.src) return;
    // Let an audio-focus handoff settle: the other app starts its output shortly
    // after Chromium pauses us, so an instant resume would steal focus back.
    var modeHandoff = fastLayoutRecovery();
    // Surface detach during a car mode handoff is our own pause, not another app's focus: resume fast.
    if (bgWatch.pausedAt && Date.now() - bgWatch.pausedAt < (modeHandoff ? 120 : MEDIA_SETTLE_MS)) return;
    if (recoveryAudioBlocked()) return;
    // Offline: a retry cannot succeed. Keep the intent without growing the backoff; the
    // connection's return resumes playback (A.recoverNetwork / 'online').
    if (!net.online || navigator.onLine === false) return;
    // Never give up solely because a retry limit was reached. Use exponential
    // backoff (up to 60 s) instead of busy-looping when a stream is unavailable.
    var now = Date.now();
    var retryMs = modeHandoff ? 300 : Math.min(60000, 5000 * Math.pow(2, Math.min(bgWatch.attempts, 4)));
    if (bgWatch.lastAttemptAt && now - bgWatch.lastAttemptAt < retryMs) return;
    bgWatch.lastAttemptAt = now;
    bgWatch.attempts++;
    if (keepWatching()) return;
    console.log('[aay] unexpected pause: resume attempt ' + bgWatch.attempts +
      ' (bg=' + A.isBg + ' pip=' + A.inPip + ' mini=' + A.isMini + ' car=' + A.isCar + ')');
    playUnseen(function () {
      if (v !== getVideo() || !v.paused || PAUSED || bgWatch.held) return;
      try { var p = v.play(); if (p && p.catch) p.catch(function (e) {
        console.log('[aay] playback recovery rejected: ' + (e && e.name || 'unknown'));
      }); } catch (e) { console.log('[aay] playback recovery failed: ' + e); }
      schedReport(150);
    });
  }
  A.checkBackgroundPlayback = backgroundWatchdog;

  /* Connection loss: YouTube stalls, then errors and may reset the video to 0 with no
   * duration. On reconnect the same video resumes at its last good position; an explicit
   * user pause is kept. One recovery per reconnect (native callback and 'online' event). */
  var net = { online: true, lastPos: 0, lastId: '', recoveredAt: 0 };
  A.network = function (on) {
    net.online = !!on;
    console.log('[aay] network ' + (on ? 'restored' : 'lost'));
  };
  function playerErrored(v, p) {
    if (v && v.error) return true;
    if (document.querySelector('.ytp-error, .ytm-player-error-message-renderer, .player-error-message-container')) return true;
    var st = null;
    try { st = p && typeof p.getPlayerState === 'function' ? p.getPlayerState() : null; } catch (e) {}
    return !!(v && v.readyState === 0 && !v.currentSrc && !v.src && st !== 1 && st !== 3);
  }
  A.recoverNetwork = function (posSec) {
    net.online = true;
    if (PAUSED || bgWatch.explicitPause) return 'user-paused';
    if (Date.now() - net.recoveredAt < 3000) return 'recent';
    if (!/^\/(watch|live\/)/.test(location.pathname)) return 'not-watch';
    var v = getVideo();
    var p = document.getElementById('movie_player') || document.querySelector('.html5-video-player');
    var id = urlId();
    var known = id && id === net.lastId ? net.lastPos : 0;
    // The app knows only the last report, which is ten seconds old on a hidden page; the page noted the rest.
    var noted = qualityState.id && qualityState.id === qualityVideoId() ? qualityState.position : 0;
    if (posSec > 0 && noted > posSec && noted - posSec < 15) posSec = noted;
    var start = Math.max(0, Math.floor(posSec > 0 ? posSec : (known || (v && v.currentTime) || 0)));
    net.recoveredAt = Date.now();
    bgWatch.attempts = 0; bgWatch.lastAttemptAt = 0; bgWatch.wanted = true; bgWatch.held = false;
    var result;
    if (playerErrored(v, p) && p && typeof p.loadVideoById === 'function' && id) {
      // The player gave up: load the same video again where it was.
      try { p.loadVideoById({ videoId: id, startSeconds: start }); result = 'reloaded@' + start; }
      catch (e) { result = 'reload-failed'; }
    } else if (v && v.paused) {
      if (start > 0 && v.currentTime < 1 && start - v.currentTime > 2) { try { v.currentTime = start; } catch (e) {} }
      requestPlayerPlay(v);
      result = 'resumed@' + start;
    } else if (v && v.readyState < 3) {
      // Still "playing" but starved: re-seek in place so the player fetches again.
      try { v.currentTime = v.currentTime; } catch (e) {}
      result = 'nudged';
    } else {
      result = 'playing';
    }
    console.log('[aay] network recovery: ' + result);
    stateFixAt = 0; scheduleStateRepair(1200); // YouTube's icon after its error screen
    schedReport(300);
    return result;
  };
  window.addEventListener('offline', function () { net.online = false; });
  window.addEventListener('online', function () {
    net.online = true;
    // Fallback for the native callback (e.g. WebView-only); the 3 s guard avoids a double resume.
    setTimeout(function () { if (bgWatch.wanted && !PAUSED) A.recoverNetwork(-1); }, 1500);
  });
  setInterval(backgroundWatchdog, 5000);

  /* ---------- A stream that ran dry ----------
   * A video can "play" and only wait: nothing is loaded any more, and YouTube's player does not ask again. On a phone
   * a song stood still like that for four and a half minutes (Dec 30, 2026). Nothing is heard, so there is nothing to
   * protect: in song mode the smallest picture is asked for at once, and if no sound comes, the stream is loaded anew,
   * a few times, each time later. Another size and back does that at the same place; loading the video itself brings
   * an advertisement and is kept for last (tried on m.youtube.com). What still arrives gets its time. The app shows that it loads,
   * and after the last try that it stands still. Play, a connection that returns and the next video begin anew. */
  var DRY_SMALL_MS = 1500, DRY_SAY_MS = 3000, DRY_ALIVE_MS = 5000, DRY_MOST_MS = 30000,
    DRY_WAITS = [8000, 15000, 30000, 60000, 120000, 120000, 120000, 120000], DRY_START_MS = 12000, DRY_STREAMS = 4;
  var dry = { id: '', pos: 0, since: 0, last: 0, playedAt: 0, tries: 0, small: false, loaded: 0, aliveAt: 0, timer: 0, said: 0 };
  function dryReset(tries) { dry.since = 0; dry.small = false; if (tries) dry.tries = 0; }
  function loadedTo(v) {
    try { return v.buffered && v.buffered.length ? v.buffered.end(v.buffered.length - 1) : 0; } catch (e) { return 0; }
  }
  /** 0: it plays or is not meant to, 1: it is loading again, 2: the last try has failed. */
  function dryState() {
    if (!dry.since || Date.now() - dry.since < DRY_SAY_MS || coveredAt()) return 0;
    return dry.tries >= DRY_WAITS.length && Date.now() - dry.last >= DRY_WAITS[DRY_WAITS.length - 1] ? 2 : 1;
  }
  function dryCheck() {
    var v = getVideo(), id = qualityVideoId(), now = Date.now();
    if (BROWSE || !v || !id || v.ended || PAUSED || bgWatch.explicitPause) dryReset(true);
    else if (isAd()) dryReset();
    else if (dry.id && dry.id !== id) dryReset(true);
    else if (!net.online || navigator.onLine === false) dryReset(true); // the connection's return begins anew
    else if (!v.paused && v.readyState >= 3 && !v.seeking) {
      // One moment of sound is not enough to forget the tries: a stream may run dry again and again.
      if (dry.since) {
        dry.playedAt = now;
        if (now - dry.since > DRY_SAY_MS) console.log('[aay] the stream is back after ' + Math.round((now - dry.since) / 1000) + 's, loads=' + dry.tries);
      }
      dryReset(dry.tries && !dry.since && now - dry.playedAt > 60000);
    } else if (window.__aayCover && window.__aayCover.busy && !coveredAt()) dryReset(); // about to change
    else if (!v.paused && !bgWatch.held) dryWaits(v, id, now);
    else dry.last = Math.max(dry.last, now - DRY_WAITS[0] / 2); // a play after a pause may be all it needs
    dry.id = id;
    var on = !!dry.since;
    if (on && !dry.timer) dry.timer = setInterval(dryCheck, 1000);
    if (!on && dry.timer) { clearInterval(dry.timer); dry.timer = 0; }
    if (dry.said !== dryState()) { dry.said = dryState(); schedReport(0); }
  }
  /** The copy is heard while the player loads. It lasts for half a minute or more: time to load again unheard. */
  function coveredAt() { return window.__aayCover ? window.__aayCover.heardAt() || 0 : 0; }
  function dryWaits(v, id, now) {
    var to = loadedTo(v);
    if (!dry.since || !dry.tries && Math.abs(v.currentTime - dry.pos) > 0.5) {
      dry.since = dry.last = dry.aliveAt = now; dry.pos = v.currentTime; dry.loaded = to; dry.small = false;
      return;
    }
    if (Math.abs(to - dry.loaded) > 0.2) { dry.loaded = to; dry.aliveAt = now; }
    if (!dry.small && !coveredAt() && songWanted() && !isSmall() && now - dry.since >= DRY_SMALL_MS) {
      dry.small = true; dry.last = now;
      console.log('[aay] nothing is heard: the small picture comes now');
      applyPreferredQuality(true);
      return;
    }
    if (dry.tries >= DRY_WAITS.length) return;
    var wait = Math.max(DRY_WAITS[dry.tries], v.readyState && pageHidden() || coveredAt() ? 0 : DRY_START_MS), waited = now - dry.last;
    if (waited < wait || now - dry.aliveAt < DRY_ALIVE_MS && waited < Math.max(wait, DRY_MOST_MS)) return;
    dryLoad(v, id, now);
  }
  function dryLoad(v, id, now) {
    var p = ytPlayer();
    if (!p) return;
    // YouTube's player may have gone back to the start.
    var pos = coveredAt() ? coveredAt() + 1 : dry.pos > 1 && v.currentTime < 1 ? dry.pos : v.currentTime;
    dry.tries++; dry.last = dry.aliveAt = now;
    console.log('[aay] the stream ran dry ' + Math.round((now - dry.since) / 1000) + 's ago: loading it again, try ' + dry.tries +
      ' at ' + Math.round(pos) + 's ready=' + v.readyState + ' net=' + v.networkState);
    // The short pause is ours, no other app's.
    qualityReload = { id: id, until: now + 12000, observed: false };
    if (dry.tries <= DRY_STREAMS && typeof p.setPlaybackQualityRange === 'function' && !playerErrored(v, p)) anew(p);
    else try { p.loadVideoById(v.duration === Infinity ? { videoId: id } : { videoId: id, startSeconds: Math.max(0, pos) }); }
    catch (e) { console.log('[aay] loading again failed: ' + (e && e.name)); }
    schedReport(0);
  }
  /** Another size loads another stream. It is the wanted one again before anything of it can arrive. */
  function anew(p) {
    var chosen = availableQuality(p, desiredQuality()), auto = savedQuality() === 'auto' && !songWanted() && !bgSaverActive();
    // Within the range of Auto YouTube keeps the size that it has: a middle one, after a stream that did not come.
    var other = auto ? qualityNow(p) === 'large' ? 'medium' : 'large' : chosen === 'tiny' ? 'small' : 'tiny';
    try {
      p.setPlaybackQualityRange(other, other);
      qualityApply.key = '';
      applyPreferredQuality(true);
      if (!qualityApply.key) p.setPlaybackQualityRange(auto ? 'tiny' : chosen, chosen);
    } catch (e) { console.log('[aay] loading anew failed: ' + (e && e.name)); }
  }
  /** The user presses Play while nothing loads: now, not at the next try. */
  function dryPlay(v) {
    if (!dry.since || v.readyState >= 3 || isAd()) return false;
    dry.tries = 0;
    dryLoad(v, qualityVideoId(), Date.now());
    return true;
  }
  ['waiting', 'stalled', 'playing', 'loadstart'].forEach(function (type) {
    window.addEventListener(type, function (e) { if (e.target === getVideo()) dryCheck(); }, true);
  });
  setInterval(function () { if (!dry.timer) dryCheck(); }, 5000); // never duplicate the active 1 s recovery check

  // Capturing media events arrive for a newly-created <video> even if the
  // background DOM scan is throttled. Bind once, before its own event handler
  // needs to report play/pause/ended. Only actual VIDEO targets are considered.
  ['loadstart', 'emptied'].forEach(function (eventName) {
    document.addEventListener(eventName, function (e) {
      if (!BROWSE && e.target && e.target.tagName === 'VIDEO') bind(e.target);
    }, true);
  });

  var adObservedPlayer = null, adObserver = null;
  function bind(v) {
    if (!v || v.__aay) return;
    trackNewVideoElement(v);
    if (bgWatch.id !== qualityVideoId()) {
      bgWatch.id = qualityVideoId();
      bgWatch.wanted = !v.paused || following(bgWatch.id);
      bgWatch.explicitPause = false;
      bgWatch.attempts = 0; bgWatch.lastAttemptAt = 0;
    }
    v.__aay = 1;
    refreshSmallVideo(v);
    ['play', 'pause', 'ended', 'waiting', 'playing', 'seeked', 'ratechange',
      'durationchange', 'emptied', 'loadstart'].forEach(function (ev) {
      v.addEventListener(ev, function () {
        if (v !== getVideo()) return; // an old element must not change current playback intent
        if (ev === 'emptied' || ev === 'loadstart') rememberSourceChange(v, ev);
        if (ev === 'ended') { qualityState.reset = null; endOf(v); bgWatch.wanted = false; }
        if (ev === 'playing' && !BROWSE) autoplaySwitch();
        if (ev === 'play') {
          if (bgWatch.held && Date.now() <= userResumeEligibleUntil) {
            // A play the user just asked for: the hold ends, the app learns it from the report.
            bgWatch.held = false;
            PAUSED = false; bgWatch.wanted = true; bgWatch.explicitPause = false;
          } else if (bgWatch.held && Date.now() - scriptPlayAt > 1000) {
            // No script asked for it: Android gave the sound back (a call ended) and the browser plays on.
            console.log('[aay] the sound is ours again: media hold ends');
            PAUSED = false; bgWatch.wanted = true; bgWatch.explicitPause = false;
            A.mediaHold(false);
          } else if (bgWatch.held) {
            // YouTube can issue a delayed play() after another app takes audio.
            allowPause = true;
            try { v.pause(); } finally { allowPause = false; }
          } else if (PAUSED && !AUTO && Date.now() > userResumeEligibleUntil) enforceExplicitPause(v);
          else {
            PAUSED = false;
            bgWatch.wanted = true; bgWatch.explicitPause = false;
            if (!bgWatch.playingSince) bgWatch.playingSince = Date.now();
          }
        }
        if (ev === 'playing') scheduleStateRepair(100);
        // Audio interruption estimate: time from 'waiting' (wanted playback starved) to 'playing'.
        if (ev === 'waiting' && !v.paused && !perf.stallAt) { perf.stalls++; perf.stallAt = Date.now(); }
        if ((ev === 'playing' || ev === 'pause' || ev === 'ended') && perf.stallAt) {
          perf.stallMs += Math.max(0, Date.now() - perf.stallAt); perf.stallAt = 0;
        }
        if (ev === 'pause') {
          bgWatch.pausedAt = Date.now(); bgWatch.playingSince = 0;
          if (fastLayoutRecovery() && !PAUSED && !bgWatch.held && !modeRecoveryTimer) {
            modeRecoveryTimer = setTimeout(function () {
              modeRecoveryTimer = 0;
              if (fastLayoutRecovery()) backgroundWatchdog();
            }, 150);
          }
        }
        if (ev === 'pause' && Date.now() <= userPauseEligibleUntil && !atEnd(v)) noteManualPause();
        updateCenterTransport(v);
        if (ev === 'seeked') {
          resetOverloadWindow();
          if (qualityState.reset) restoreAfterSourceChange(v);
          else notePosition(v);
        }
        schedReport(ev === 'seeked' ? 250 : 120);
      }, true);
    });
    v.addEventListener('loadedmetadata', function () {
      if (v !== getVideo()) return;
      if (PAUSED && !AUTO) enforceExplicitPause(v);
      onLoaded(v);
      restoreAfterSourceChange(v);
      later(function () { if (v === getVideo()) restoreAfterSourceChange(v); }, 300);
      schedReport(120);
    }, true);
    var lastProgressReportAt = 0;
    v.addEventListener('timeupdate', function () {
      if (v !== getVideo()) return;
      if (qualityState.reset) restoreAfterSourceChange(v);
      else notePosition(v);
      sbTick(v);
      // This also notices a new video playing in an existing element (Mix/Autoplay)
      // without waiting for the 30-second heartbeat. Limit cross-process traffic.
      var now = Date.now();
      // Under heavy decode load reports can lag; a wrong play/pause icon is
      // corrected at once instead of waiting for the progress heartbeat.
      if (lastSent && lastSent.id && lastSent.playing !== (!v.paused && !v.ended)) {
        lastProgressReportAt = now;
        report();
      } else if (now - lastProgressReportAt > ((A.isBg || A.audioOnly) && !A.isCar ? BG_PROGRESS_MS : 1400)) {
        lastProgressReportAt = now;
        schedReport(0);
      }
    }, true);
    // Ads are detected from the player's class, not by polling.
    var p = document.querySelector('.html5-video-player');
    if (p !== adObservedPlayer) {
      if (adObserver) adObserver.disconnect();
      adObservedPlayer = p;
      adObserver = null;
      if (p) {
        adObserver = new MutationObserver(function () { skipAd(); });
        adObserver.observe(p, { attributes: true, attributeFilter: ['class'] });
      }
    }
    if (v.readyState >= 1) { onLoaded(v); restoreAfterSourceChange(v); }
    // If the script attaches after YouTube's initial play event, report immediately rather
    // than waiting for the 30-second heartbeat. The media service needs the active state.
    schedReport(120);
  }

  function openFirstResult() {
    if (!SEARCH_PLAY) return;
    var links = document.querySelectorAll('a[href*="/watch?v="]');
    for (var i = 0; i < links.length; i++) {
      var a = links[i];
      if (a.closest('[class*="promoted"],ytm-promoted-sparkles-web-renderer,ad-slot-renderer')) continue;
      SEARCH_PLAY = false;
      location.assign(a.href + (a.href.indexOf('?') < 0 ? '?' : '&') + 'aay=1');
      return;
    }
  }

  var tickTimer = 0, lastNonCriticalDomAt = 0;
  function tick() {
    tickTimer = 0;
    var started = Date.now();
    try {
      var v = getVideo();
      if (v) bind(v);
      // Background audio still needs player bindings and quality recovery,
      // but visual DOM work is unnecessary when the phone is hidden.
      if (v && !BROWSE && (!A.audioOnly || A.backgroundAudioMode || songWanted()) && A.applyQuality) A.applyQuality();
      // Hidden phone, or an audio-only renderer in no window: no visual DOM work.
      if ((A.isBg || A.audioOnly) && !A.inPip && !A.isCar) return;
      updateCenterTransport(v);
      // Playback and ad handling stay responsive. Heavier noncritical UI
      // traversals run at most every 8 s despite YouTube's frequent mutations.
      skipAd();
      syncPlayerState();
      carLayout();
      schedPlace();
      if (Date.now() - lastNonCriticalDomAt >= 8000 * workScale()) {
        lastNonCriticalDomAt = Date.now();
        dialogs();
        repairSearchContrast();
        rydApply();
        openFirstResult();
        landPlaylist();
        reportAccount();
      }
    } catch (e) {}
    finally {
      perf.ticks++;
      perf.tickMs += Math.max(0, Date.now() - started);
      refreshPageObserver();
    }
  }
  // YouTube mutates the page continuously, even when the player is unchanged.
  // Coalesce those mutations to avoid repeated DOM traversal and layout work.
  // Playback, source and route event listeners remain immediate.
  function schedTick() {
    if (tickTimer || (pageHidden() && hiddenTickTimer)) return;
    // Huawei/EMUI WebView pages can mutate constantly even while idle.
    // Coalesce expensive full-page traversals without changing immediate media events.
    // The car layout stays responsive; phone-side nonessential work slows down under pressure.
    tickTimer = setTimeout(tick, ((A.isBg || A.audioOnly) && !A.inPip && !A.isCar) ? 12000 : 1800 * (A.isCar ? 1 : workScale()));
  }

  /* While nothing shows the page (hidden phone, audio-only renderer), YouTube's constant
   * mutations are not observed at all: Chromium stops building mutation records for the
   * whole subtree. A slow keep-alive tick still binds the player and applies quality. */
  var pageObserver = null, pageObserved = false, hiddenTickTimer = 0;
  function pageHidden() { return (A.isBg || A.audioOnly) && !A.inPip && !A.isCar; }
  function stopFrameProbe() {
    ++perf.rvfcEpoch;
    if (perf.rvfcHandle > 0 && perf.rvfcSrc && typeof perf.rvfcSrc.cancelVideoFrameCallback === 'function')
      try { perf.rvfcSrc.cancelVideoFrameCallback(perf.rvfcHandle); } catch (e) {}
    perf.rvfcHandle = 0; perf.rvfcPending = false;
    perf.rvfcTotal = -1; perf.rvfcPrev = -1; perf.rvfcAt = 0; perf.rvfcPrevAt = 0;
    if (perf.frameWindow) perf.frameWindow.visible = false;
    perf.confirmedDropPct = -1; perf.confirmedDropSrc = null;
  }
  function updateOptionalVisualWork(hidden) {
    // Keep media recovery independent of visual diagnostics, geometry and picture retry.
    if (hidden) {
      if (perf.rvfcHandle || perf.rvfcPending || (perf.frameWindow && perf.frameWindow.visible)) stopFrameProbe();
      if (placeTimer) { clearTimeout(placeTimer); placeTimer = 0; }
      if (songRetry) { clearInterval(songRetry); songRetry = 0; }
      if (pipTimer) { clearInterval(pipTimer); pipTimer = 0; pipLast = null; }
    } else if (!BROWSE && (A.isMini || A.inPip) && !pipTimer) {
      pipLast = null; pipFixAt = 0; pipShowReset();
      pipTimer = setInterval(pipCheck, 2000);
    }
  }
  function refreshPageObserver() {
    if (seenChanged()) applyPreferredQuality();
    if (!pageObserver || !document.documentElement) return;
    var hidden = pageHidden();
    markUnseen(hidden && A.isBg);
    updateOptionalVisualWork(hidden);
    if (hidden && pageObserved) {
      pageObserver.disconnect(); pageObserved = false;
      if (tickTimer) { clearTimeout(tickTimer); tickTimer = 0; }
      if (!hiddenTickTimer) hiddenTickTimer = setInterval(tick, 12000); // one media/quality keepalive, not a second delayed timer

    } else if (!hidden && !pageObserved) {
      if (hiddenTickTimer) { clearInterval(hiddenTickTimer); hiddenTickTimer = 0; }
      pageObserver.observe(document.documentElement, { childList: true, subtree: true });
      pageObserved = true;
      if (tickTimer) { clearTimeout(tickTimer); tickTimer = 0; }
      lastNonCriticalDomAt = 0;
      schedTick(); // one prompt visual catch-up, not a stale hidden-period timeout
      if (searchOpen || searchPainted.size || Date.now() < searchProbeUntil) scheduleSearchRepair();
    }
  }
  A.pageObserved = function () { return pageObserved; };
  /* The WebView must look visible to Chromium for background play, so Chromium keeps drawing the
   * page and its video for a screen that is off. Hiding the page's content (its layout stays)
   * leaves nothing to paint; sound is untouched. A touch proves that somebody sees the page. */
  var unseen = false;
  function markUnseen(on) {
    if (on === unseen) return;
    unseen = on;
    document.documentElement.classList.toggle('aay-unseen', on);
  }
  window.addEventListener('pointerdown', function () { if (Date.now() >= unseenTapUntil) markUnseen(false); }, true);

  whenRoot(function () {
    pageObserver = new MutationObserver(function (records) {
      perf.mutations += records ? records.length : 1;
      searchMutationRepair(records);
      schedTick();
    });
    pageObserver.observe(document.documentElement, { childList: true, subtree: true });
    pageObserved = true;
    // The initial audio-only retained document is already invisible. Do not
    // spend a full first keepalive window observing it before disconnecting.
    refreshPageObserver();
    if (pageHidden()) tickTimer = setTimeout(tick, 0); // initial binding/quality pass still required
    else schedTick();
  });

  // Low-frequency WebView telemetry: avoids continuous inspection of the page.
  // Chromium renderer CPU is a separate Android process and MUST be measured
  // externally (ADB); JavaScript timing and dropped frames are not CPU percentages.
  if (!BROWSE) {
    try {
      if (typeof PerformanceObserver === 'function') {
        var po = new PerformanceObserver(function (list) {
          perf.longTasks += list.getEntries().length;
        });
        po.observe({ entryTypes: ['longtask'] });
      }
    } catch (e) {}
    var perfSample = function () {
      var now = Date.now(), span = now - perf.lastAt;
      if (span < 10000) return; // avoid short, misleading samples
      var v = getVideo(), q = null, p = ytPlayer(), codec = '', tier = '';
      try { if (v && v.getVideoPlaybackQuality) q = v.getVideoPlaybackQuality(); } catch (e) {}
      try {
        if (p && p.getPlaybackQuality) tier = String(p.getPlaybackQuality()).slice(0, 12);
        var st = p && p.getStatsForNerds ? p.getStatsForNerds() : null;
        if (st && st.codecs) codec = String(st.codecs).split('/')[0].trim().slice(0, 45);
      } catch (e) {}
      var frames = q && isFinite(q.totalVideoFrames) ? q.totalVideoFrames : -1;
      var dropped = q && isFinite(q.droppedVideoFrames) ? q.droppedVideoFrames : -1;
      var frameId = qualityVideoId();
      var same = v && perf.lastClockSrc === v && perf.frameWindow && perf.frameWindow.id === frameId;
      var countersValid = same && perf.lastFrames >= 0 && perf.lastDropped >= 0 && frames >= perf.lastFrames && dropped >= perf.lastDropped;
      var df = countersValid ? frames - perf.lastFrames : 0;
      var dd = countersValid ? dropped - perf.lastDropped : 0;
      var droppedPct = df && dd <= df ? Math.round(dd / df * 100) : -1;
      var playing = !!(v && !v.paused && !v.ended);
      // Media clock: a player claiming enough data (readyState >= 3, no 'waiting') whose clock
      // still did not move is a silent clock stall, not buffering.
      var ct = v && isFinite(v.currentTime) ? v.currentTime : -1;
      var clockStallMs = 0;
      // Another video, or this one from the start again, has a smaller time: that is no stall.
      if (playing && !v.seeking && v.readyState >= 3 && ct >= 0 && perf.lastClock >= 0 &&
          same && ct >= perf.lastClock && (ct - perf.lastClock) * 1000 < span * (v.playbackRate || 1) * 0.25)
        clockStallMs = span;
      // Actually displayed frames: one requestVideoFrameCallback per window reads the compositor's
      // cumulative presentedFrames (no per-frame callback). -1 when unsupported or not rendered.
      // presentedFrames belongs to one element: a new element cancels the old request and
      // invalidates its readings.
      if (perf.rvfcSrc !== (v || null)) {
        stopFrameProbe(); perf.rvfcSrc = v || null;
      }
      var displayed = perf.rvfcTotal >= 0 && perf.rvfcPrev >= 0 && perf.rvfcTotal >= perf.rvfcPrev ?
        perf.rvfcTotal - perf.rvfcPrev : -1;
      // The RVFC delta belongs to the PREVIOUS diagnostics window, not df/dd from this one.
      // Only compare samples with matching timestamps, source and identity. Hidden rendering
      // may intentionally skip frames, so it must never drive visible-video quality pressure.
      var visible = !A.audioOnly && (!A.isBg || A.inPip || A.isCar);
      var prior = perf.frameWindow, policyDrop = -1;
      if (playing && visible && same && prior.visible && !v.seeking) {
        if (typeof v.requestVideoFrameCallback !== 'function') {
          policyDrop = droppedPct; // legacy browsers without compositor samples
        } else if (prior.pct >= 0 && displayed >= 0 &&
            Math.abs(perf.rvfcPrevAt - prior.start) <= 2000 &&
            Math.abs(perf.rvfcAt - prior.end) <= 2000 &&
            Math.abs(displayed - (prior.frames - prior.dropped)) <= Math.max(10, prior.frames * 0.10)) {
          policyDrop = prior.pct;
        }
      }
      perf.confirmedDropPct = policyDrop; perf.confirmedDropAt = now;
      perf.confirmedDropSrc = v; perf.confirmedDropId = frameId;
      perf.frameWindow = { id: frameId, start: perf.lastAt, end: now, frames: df, dropped: dd,
        pct: droppedPct, visible: visible && playing && !v.seeking };
      if (playing && N && typeof N.perf === 'function') try {
        N.perf(JSON.stringify({ sec: Math.round(span / 1000), ticks: perf.ticks,
          tickMs: Math.round(perf.tickMs), mutations: perf.mutations,
          sourceLoads: perf.sourceLoads, layout: perf.layoutChanges,
          refits: perf.refits, recoveries: perf.paintRecoveries,
          longTasks: perf.longTasks, frames: df, droppedPct: droppedPct, dropPolicyPct: policyDrop,
          // Decoded; presentedEst = decoded minus dropped (an estimate); displayed = compositor count.
          decoded: df, presentedEst: Math.max(0, df - dd), displayed: displayed,
          // Buffering ('waiting' -> 'playing') and silent clock stalls are reported separately.
          bufferEvents: perf.stalls, bufferMs: perf.stallMs + (perf.stallAt ? now - perf.stallAt : 0),
          clockStallMs: clockStallMs,
          dupReports: perf.dupReports, observed: pageObserved, level: perfState.level,
          width: v.videoWidth || 0, height: v.videoHeight || 0,
          codec: codec, tier: tier, audioOnly: !!A.audioOnly,
          centerCount: centerCount, centerPlaying: !v.paused }), BRIDGE_TOKEN);
      } catch (e) {}
      perf.lastAt = now; perf.lastFrames = frames; perf.lastDropped = dropped;
      perf.ticks = 0; perf.tickMs = 0; perf.mutations = 0; perf.sourceLoads = 0;
      perf.layoutChanges = 0; perf.refits = 0; perf.paintRecoveries = 0; perf.longTasks = 0;
      perf.dupReports = 0; perf.stalls = 0; perf.stallMs = 0; if (perf.stallAt) perf.stallAt = now;
      perf.lastClock = ct; perf.lastClockSrc = v || null;
      perf.rvfcPrev = perf.rvfcTotal; perf.rvfcPrevAt = perf.rvfcAt;
      // At most one outstanding request: a hidden or paused video never fires it, and requests
      // must not pile up window after window.
      if (playing && visible && !pageHidden() && !perf.rvfcHandle && typeof v.requestVideoFrameCallback === 'function') try {
        var src = v, epoch = perf.rvfcEpoch;
        perf.rvfcPending = true;
        var handle = v.requestVideoFrameCallback(function (t, md) {
          if (src !== perf.rvfcSrc || epoch !== perf.rvfcEpoch || pageHidden()) return; // obsolete or hidden element
          perf.rvfcHandle = 0; perf.rvfcPending = false;
          if (md && isFinite(md.presentedFrames)) { perf.rvfcTotal = md.presentedFrames; perf.rvfcAt = Date.now(); }
        });
        // A synchronous callback already cleared the request; otherwise keep its handle.
        if (perf.rvfcPending) perf.rvfcHandle = handle || -1;
      } catch (e) {}
    };
    var perfTimer = setInterval(perfSample, perfState.diagMs);
    perfState.restart = function () { clearInterval(perfTimer); perfTimer = setInterval(perfSample, perfState.diagMs); };
  }
  // Fresh position now and then while playing, in case an event was missed.
  setInterval(function () {
    // Media element events and the background watchdog keep audio state
    // current; a hidden phone does not need periodic UI position reports.
    if (BROWSE || pageHidden()) return;
    var v = getVideo();
    // Buffering or seeking: the clock is not moving, media events report the change.
    if (v && !v.paused && !v.seeking && v.readyState >= 3) schedReport(0);
  }, 10000);
  // Route changes can replace the video without raising loadedmetadata.
  window.addEventListener('yt-navigate-finish', function () {
    applySelectedWatchPlayback();
    lastNonCriticalDomAt = 0;
    schedTick();
    schedReport(0);
  });

  /* ---------- 9b. Timed lyrics: use real HTMLVideoElement.currentTime ---------- */
  // Media-session snapshots are infrequent. A dedicated clock is necessary for
  // seeking, buffering and playback rate changes while lyrics are actually visible.
  // Never run this polling loop for the mini-browser or a hidden/plain-text panel.
  // The app moves the position on by itself: a sample goes out when that would be wrong
  // (seek, pause, speed, buffering) and otherwise every LYRIC_REPEAT_MS.
  var lyricClockTimer = 0, lastLyricKey = '', lyricSent = null, LYRIC_REPEAT_MS = 2000, LYRIC_DRIFT_S = 0.12;
  function sendLyricClock() {
    if (!lyricClockTimer || BROWSE || !N || typeof N.lyricsTime !== 'function') return;
    var v = getVideo();
    var pv = playerVideo();
    var id = (pv && pv.video_id) || urlId();
    if (!v || !id || !isFinite(v.currentTime) || isAd()) return;
    // A stalled or paused clock does not move: one sample of it is enough (the app holds the line).
    var still = v.paused || v.ended || v.readyState < 3;
    var key = id + ':' + v.currentTime + ':' + (v.paused || v.ended) + ':' + (v.readyState < 3);
    if (still && key === lastLyricKey) return;
    var now = Date.now(), rate = v.playbackRate || 1;
    var due = lyricSent && lyricSent.at + (now - lyricSent.wall) / 1000 * rate;
    if (!still && lyricSent && lyricSent.id === id && lyricSent.moving && lyricSent.rate === rate &&
        now - lyricSent.wall < LYRIC_REPEAT_MS && Math.abs(v.currentTime - due) < LYRIC_DRIFT_S) return;
    lyricSent = { id: id, at: v.currentTime, wall: now, rate: rate, moving: !still };
    lastLyricKey = key;
    N.lyricsTime(id, v.currentTime, !v.paused && !v.ended,
      v.readyState < 3, v.playbackRate || 1, BRIDGE_TOKEN);
  }
  A.lyricsSync = function (on) {
    if (BROWSE) return;
    if (!on) {
      if (lyricClockTimer) { clearInterval(lyricClockTimer); lyricClockTimer = 0; }
      lyricSent = null;
      return;
    }
    if (lyricClockTimer) return;
    lyricClockTimer = setInterval(sendLyricClock, 250);
    sendLyricClock();
  };

  /* ---------- 10. Commands from the app ---------- */
  // A YouTube MediaSession handler may return successfully without navigating.
  // Verify one change before invoking a single alternate player control.
  // Cancel old timers whenever a newer transport command supersedes them.
  var skipSerial = 0;
  function skipIdentity() {
    var pv = playerVideo();
    return { player: (pv && pv.video_id) || '', route: urlId(), video: getVideo() };
  }
  function hasNavigated(origin) {
    var now = skipIdentity();
    return !!((now.video && origin.video && now.video !== origin.video) ||
      (now.player && now.player !== origin.player && now.player !== origin.route) ||
      (now.route && now.route !== origin.route && now.route !== origin.player));
  }
  function fallbackSkip(direction) {
    var serial = skipSerial, origin = skipIdentity();
    var player = ytPlayer();
    var method = direction === 'next' ? 'nextVideo' : 'previousVideo';
    function clickControl() {
      if (serial !== skipSerial || hasNavigated(origin) ||
          !/^\/(watch|live\/)/.test(location.pathname)) return;
      var selector = direction === 'next' ?
        '.ytp-next-button, ytm-next-button button, button[aria-label^="Next"]' :
        '.ytp-prev-button, ytm-previous-button button, button[aria-label^="Previous"]';
      var button = document.querySelector(selector);
      if (button && !button.disabled && (!button.getAttribute || button.getAttribute('aria-disabled') !== 'true')) {
        button.click();
        console.log('[aay] ' + direction + ' fallback: button');
        return;
      }
      console.log('[aay] ' + direction + ' fallback unavailable');
      // Nothing comes before this video: Previous starts it again instead of doing nothing.
      var v = direction === 'next' ? null : getVideo();
      if (v && !isAd() && isFinite(v.duration) && v.currentTime > 0) v.currentTime = 0;
    }
    if (player && typeof player[method] === 'function') {
      try {
        player[method]();
        console.log('[aay] ' + direction + ' fallback: player API');
        later(clickControl, 2500);
        return;
      } catch (e) { console.log('[aay] ' + direction + ' player API failed'); }
    }
    clickControl();
  }
  /* The last tenth of a second of a song stays in Android's buffer when its video goes, and was heard once more
   * when the player let go of it: silence, a burst of the old song, silence, the new one. So the old one fades out
   * first and plays on unheard until it goes. Not muted: Chromium would stop filling the buffer at once. */
  var hushed = null;
  function endHush() {
    if (!hushed) return;
    var h = hushed; hushed = null;
    try { h.video.volume = h.volume; } catch (e) {}
  }
  function hush() {
    stopCover('next');
    var v = getVideo();
    if (BROWSE || hushed || !v || v.paused || v.ended || v.muted || !(v.volume > 0.001)) return;
    var h = hushed = { video: v, volume: v.volume, at: Date.now() };
    [0.4, 0.1, 0.0002].forEach(function (part, i) {
      var step = function () { if (hushed === h) v.volume = h.volume * part; };
      if (i) later(step, i * 15); else step();
    });
    later(function () { if (hushed === h && Date.now() - h.at > 4500) endHush(); }, 5000); // it did not go after all
  }
  A.hush = hush;
  // Not a volume anybody chose: YouTube would keep it for the next video.
  window.addEventListener('volumechange', function (e) {
    if (hushed && e.target === hushed.video) e.stopImmediatePropagation();
  }, true);
  window.addEventListener('emptied', function (e) { if (hushed && e.target === hushed.video) endHush(); }, true);
  function skip(direction) {
    hush();
    var serial = ++skipSerial;
    var original = skipIdentity();
    var handler = H[direction === 'next' ? 'nexttrack' : 'previoustrack'];
    if (typeof handler !== 'function') {
      console.log('[aay] ' + direction + ' no media handler; player fallback');
      fallbackSkip(direction);
      return;
    }
    try {
      handler();
      console.log('[aay] ' + direction + ' media handler invoked');
    } catch (e) {
      console.log('[aay] ' + direction + ' media handler threw; player fallback');
      fallbackSkip(direction);
      return;
    }
    later(function () {
      if (serial !== skipSerial || hasNavigated(original) ||
          (location.pathname !== '/watch' && location.pathname.indexOf('/live/') !== 0)) return;
      console.log('[aay] ' + direction + ' handler did not advance after 2500ms');
      fallbackSkip(direction);
    }, 2500);
  }
  function next() { skip('next'); }

  /* ---------- What follows the end of a video ----------
   * YouTube's page starts the next one. The app keeps the phone awake meanwhile, and asks here (goOn)
   * when nothing came. 'next': another one has to come. 'wait': only YouTube knows. '': this was the end. */
  var AUTOPLAY_SWITCH = 'button.ytm-autonav-toggle-button-container, button.ytwAutonavToggleButtonHost, ' +
    '.ytm-autonav-toggle-button-container [aria-pressed], .ytp-autonav-toggle-button';
  var FOLLOW_MS = 40000;
  var follow = { how: '', id: '', at: 0 };
  // YouTube's own Autoplay switch. Its page draws it only now and then, so the last look is kept.
  function autoplaySwitch() {
    var seen = '';
    try {
      Array.prototype.some.call(document.querySelectorAll(AUTOPLAY_SWITCH), function (b) {
        var on = b.getAttribute('aria-pressed') || b.getAttribute('aria-checked');
        seen = on === 'true' ? 'on' : on === 'false' ? 'off' : '';
        return !!seen;
      });
      if (seen) { if (localStorage.getItem('aay-autoplay') !== seen) localStorage.setItem('aay-autoplay', seen); return seen; }
      return localStorage.getItem('aay-autoplay') || '';
    } catch (e) { return seen; }
  }
  document.addEventListener('click', function (e) {
    if (!BROWSE && e.target && e.target.closest && e.target.closest(AUTOPLAY_SWITCH)) later(autoplaySwitch, 400);
  }, true);
  // Someone at the page decides alone: a tap on Cancel must not bring the next video.
  document.addEventListener('pointerdown', function () { if (follow.how === 'next') follow.touched = true; }, true);
  function listPlace() {
    var list = (location.search.match(/[?&]list=([^&]+)/) || [])[1] || '';
    if (!list) return '';
    if (/^RD/.test(list)) return 'more'; // a Mix has no end
    try {
      var p = ytPlayer(), ids = p && p.getPlaylist && p.getPlaylist(), at = p && p.getPlaylistIndex ? p.getPlaylistIndex() : -1;
      if (ids && ids.length && at >= 0) return at < ids.length - 1 ? 'more' : 'last';
    } catch (e) {}
    return 'unknown';
  }
  function whatFollows(v) {
    var how = '', list = listPlace(), auto = autoplaySwitch();
    if (!BROWSE && !PAUSED && !bgWatch.explicitPause && !bgWatch.held && !v.loop && !isAd() &&
        /^\/(watch|live\/)/.test(location.pathname))
      how = list ? (list === 'more' ? 'next' : 'wait') : auto === 'on' ? 'next' : auto === 'off' ? '' : 'wait';
    console.log('[aay] video ended: ' + (how || 'nothing') + ' follows (autoplay ' + (auto || 'not seen') + ', playlist ' + (list || 'none') + ')');
    return { how: how, id: played.id || qualityVideoId(), at: Date.now() }; // YouTube may be at the next one already
  }
  // The last timeupdate and pause already see the end, before its event: the first report has to say what follows.
  function endOf(v) {
    if (!v.ended) { follow.open = false; return ''; }
    if (!follow.open) { follow = whatFollows(v); follow.open = true; }
    return follow.how;
  }
  function following(id) {
    return !!(follow.how && id && id !== follow.id && Date.now() - follow.at < FOLLOW_MS && !PAUSED && !bgWatch.explicitPause);
  }
  A.goOn = function () {
    var v = getVideo(), id = qualityVideoId();
    if (follow.how !== 'next' || follow.touched || PAUSED || bgWatch.explicitPause || bgWatch.held || Date.now() - follow.at >= FOLLOW_MS) return;
    if (following(id) || following(urlId())) { backgroundWatchdog(); return; } // it is there already and only has to play
    if (!v || !v.ended) return;
    console.log('[aay] next video: YouTube did not go on, the app does');
    next();
  };
  function prev() {
    var v = getVideo();
    if (v && v.currentTime > 5) {
      ++skipSerial;
      v.currentTime = 0;
      console.log('[aay] previous restarts current video');
      return;
    }
    skip('prev');
  }

  // Prefer YouTube's registered MediaSession Play handler, as AABrowser does.
  // It can update player state when directly calling video.play() is rejected
  // or does not fully wake YouTube's own player UI.
  function requestPlayerPlay(v) {
    if (typeof H.play === 'function') {
      try { H.play(); return; } catch (e) {
        console.log('[aay] YouTube Play handler failed, trying HTML video');
      }
    }
    if (v) {
      try {
        var p = v.play();
        if (p && p.catch) p.catch(function (e) {
          console.log('[aay] Play rejected: ' + (e && e.name || 'unknown'));
        });
      } catch (e) { console.log('[aay] Play failed: ' + e); }
    }
  }
  /* Play was asked for by a person. YouTube's own handler can take that and do nothing, for example on a page that
   * was opened paused for the car's screen (seen on a phone, Dec 30, 2026). Then the video itself is told. */
  function playsSoon(v, how) {
    var asked = ++playsSoon.asked;
    [700, 2200].forEach(function (ms) {
      later(function () {
        if (asked !== playsSoon.asked || v !== getVideo() || !v.paused || v.ended || PAUSED || bgWatch.explicitPause || bgWatch.held || isAd()) return;
        console.log('[aay] Play by ' + how + ' had no effect: told the video itself');
        userResumeEligibleUntil = Date.now() + 1500;
        try { var p = v.play(); if (p && p.catch) p.catch(function (e) { console.log('[aay] Play rejected: ' + (e && e.name || 'unknown')); }); } catch (e) {}
      }, ms);
    });
  }
  playsSoon.asked = 0;
  A.cmd = function (c, arg) {
    if (c === 'play' && arg === 'recovery' && (PAUSED || bgWatch.explicitPause || bgWatch.held || recoveryAudioBlocked())) return;
    restEnds('command');
    playsSoon.asked++;
    if (c !== 'play') stopCover(c);
    var v = getVideo();
    try {
      switch (c) {
        case 'play': ++skipSerial; PAUSED = false; bgWatch.explicitPause = false; bgWatch.wanted = true; bgWatch.attempts = 0; bgWatch.lastAttemptAt = 0; if (bgWatch.held && arg !== 'user') { console.log('[aay] Play deferred while other media holds focus'); break; } if (bgWatch.held) { bgWatch.held = false; userResumeEligibleUntil = Date.now() + 1500; console.log('[aay] user Play ends media hold'); } if (!v) AUTO = true; else if (arg !== 'user' || !dryPlay(v)) { requestPlayerPlay(v); if (arg === 'user') playsSoon(v, 'command'); } stateFixAt = 0; scheduleStateRepair(800); break;
        case 'pause': AUTO = false; selectedWatch.at = 0; PAUSED = true; userPauseEligibleUntil = 0; bgWatch.explicitPause = true; bgWatch.wanted = false; ++skipSerial; if (v) enforceExplicitPause(v); break;
        case 'seek': if (v) { noteUserSeek(v); v.currentTime = arg; } break;
        case 'rate': if (v) v.playbackRate = arg; break;
        case 'next': PAUSED = false; bgWatch.explicitPause = false; bgWatch.wanted = true; next(); break;
        case 'prev': PAUSED = false; bgWatch.explicitPause = false; bgWatch.wanted = true; prev(); break;
      }
    } catch (e) {}
    schedReport(200);
  };

  A.__cfg = function () { return CFG; };
  A.config = function (c) {
    var oldSponsor = CFG.sponsorBlock, oldExtra = CFG.sbExtra, oldDislike = CFG.returnDislike;
    var oldQuality = CFG.preferredQuality, oldMetered = !!CFG.metered, oldAudioCompatibility = CFG.audioCompatibility;
    for (var k in c) { if (Object.prototype.hasOwnProperty.call(c, k)) CFG[k] = c[k]; }
    if (CFG.audioCompatibility !== oldAudioCompatibility) resetAudioHint();
    applyCss();
    applyPlayerPrefs();
    if (oldSponsor !== CFG.sponsorBlock || oldExtra !== CFG.sbExtra) {
      sb.request++;
      sb.id = ''; sb.segs = [];
      if (CFG.sponsorBlock) sbLoad(urlId());
    }
    if (oldDislike !== CFG.returnDislike) {
      ryd.request++;
      ryd.id = ''; ryd.txt = '';
      if (!CFG.returnDislike) {
        document.querySelectorAll('.aay-ryd').forEach(function (tag) { tag.remove(); });
      } else {
        rydLoad(urlId());
      }
    }
    writeYouTubeQuality(savedQuality());
    // Picked in the app's settings: now. Another network's own quality can wait.
    if (CFG.preferredQuality !== oldQuality && !!CFG.metered === oldMetered && !A.isBg) applyPreferredQuality(true);
    A.setBg(A.isBg);
    skipAd();
    schedTick();
  };

  // Set by the app as soon as the screen starts to leave (before PiP or the background kick in).
  A.setHold = function (on) { A.hold = !!on; };

  /* Landscape watch page (not the filled video): after the next video in a Mix or
   * playlist, YouTube collapses the queue into a small "Next:" bar and leaves the
   * right column empty. Expand it once per video, only when it is that collapsed bar. */
  var landPlaylistFor = '', landPlaylistTries = 0;
  function landPlaylist() {
    if (BROWSE || A.isLand || A.isMini || A.inPip || A.isCar) return;
    if (!/^\/watch/.test(location.pathname) || innerWidth <= innerHeight) return;
    var m = location.search.match(/[?&]v=([^&]+)/), vid = m ? m[1] : '';
    if (!vid || !/[?&]list=/.test(location.search)) return;
    if (landPlaylistFor !== vid) { landPlaylistFor = vid; landPlaylistTries = 0; }
    if (landPlaylistTries >= 4) return;
    var panel = document.querySelector('ytm-playlist-panel-renderer') ||
      document.querySelector('ytm-playlist-panel-entry-point') ||
      document.querySelector('[class*="playlist-panel"]');
    if (!panel) return;
    var r = panel.getBoundingClientRect();
    var text = (panel.textContent || '').trim();
    var collapsed = r.height > 0 && r.height < innerHeight * 0.3 && /^\s*Next\s*:/i.test(text) ||
      !!panel.querySelector('[aria-expanded="false"]');
    if (!collapsed) { landPlaylistTries = 4; return; }
    landPlaylistTries++;
    var target = panel.querySelector('[aria-expanded="false"]') || panel;
    try { target.click(); } catch (e) {}
  }

  // While in picture in picture, check every 2 s that video frames still arrive. If the sound
  // plays but the picture is stuck (black), seek to the current position: that restarts the
  // video decoder without stopping the sound for more than a moment.
  var pipTimer = 0, pipLast = null, pipFixAt = 0;
  /* PiP display check: the decoder can keep producing frames into a surface Android no longer
   * shows (black PiP while the sound and frame counter run). One requestVideoFrameCallback per
   * check, never more than one outstanding, tells whether a frame was actually composited. */
  var pipShow = { pending: false, src: null, handle: 0, framesAtRequest: -1, misses: 0 };
  function pipShowReset() {
    if (pipShow.pending && pipShow.src && typeof pipShow.src.cancelVideoFrameCallback === 'function')
      try { pipShow.src.cancelVideoFrameCallback(pipShow.handle); } catch (e) {}
    pipShow.pending = false; pipShow.src = null; pipShow.handle = 0; pipShow.framesAtRequest = -1; pipShow.misses = 0;
  }
  function pipShowCheck(v, i) {
    if (!A.inPip || v.paused || typeof v.requestVideoFrameCallback !== 'function' || i.frames < 0) { pipShowReset(); return false; }
    if (pipShow.src !== v) pipShowReset();
    if (pipShow.pending) {
      // Decoded on, nothing composited since the request: the picture is not reaching the window.
      if (i.frames > pipShow.framesAtRequest + 2) pipShow.misses++;
      return pipShow.misses >= 2;
    }
    pipShow.pending = true; pipShow.src = v; pipShow.framesAtRequest = i.frames;
    try {
      pipShow.handle = v.requestVideoFrameCallback(function () {
        if (pipShow.src !== v) return;
        pipShow.pending = false; pipShow.misses = 0;
      });
    } catch (e) { pipShow.pending = false; }
    return false;
  }
  // Rebuild the video's compositing layer (forces Chromium to re-attach its output) and refit.
  function refreshVideoCompositing(v) {
    try { v.style.setProperty('transform', 'translateZ(0)', 'important'); } catch (e) {}
    setTimeout(function () { try { v.style.removeProperty('transform'); } catch (e) {} repaintVideo(v); }, 60);
    refitAt = 0;
    refitSmall(v);
  }
  var smallVideo = null, smallRoute = '';
  // YouTube may replace the video/decoder on Next without leaving mini or PiP.
  // A new decoder needs the same viewport treatment as the original one.
  function refreshSmallVideo(v) {
    if (!(A.isMini || A.inPip) || !v) return;
    var pv = playerVideo();
    var id = (pv && pv.video_id) || urlId() || '';
    if (smallVideo === v && smallRoute === id) return;
    smallVideo = v;
    smallRoute = id;
    pipLast = null;
    pipFixAt = 0;
    refitAt = 0;
    liftAncestors(v, true);
    document.documentElement.classList.add('aay-video-only');
    // Never recreate the WebView or restart audio during a playlist transition.
    repaintVideo(v);
    later(function () {
      if ((A.isMini || A.inPip) && getVideo() === v) {
        refitAt = 0;
        refitSmall(v);
      }
    }, 350);
  }
  function videoInfo(v) {
    var q = v.getVideoPlaybackQuality ? v.getVideoPlaybackQuality() : null;
    var r = v.getBoundingClientRect();
    return {
      frames: q ? q.totalVideoFrames : -1,
      dropped: q ? q.droppedVideoFrames : -1,
      t: v.currentTime,
      text: v.videoWidth + 'x' + v.videoHeight + ' frames=' + (q ? q.totalVideoFrames : '?') +
        ' dropped=' + (q ? q.droppedVideoFrames : '?') + ' ready=' + v.readyState +
        ' box=' + Math.round(r.left) + ',' + Math.round(r.top) + ' ' + Math.round(r.width) + 'x' + Math.round(r.height) +
        ' vis=' + getComputedStyle(v).visibility + ' realHidden=' +
        Object.getOwnPropertyDescriptor(Document.prototype, 'hidden').get.call(document) +
        ' win=' + innerWidth + 'x' + innerHeight
    };
  }
  // Mini player and PiP share one watchdog: re-fit the video to the small window if
  // YouTube re-rendered its player (autoplay, Mix, navigation), and restart the
  // picture when sound plays but no new frames arrive (black/frozen window).
  function smallFits(v) {
    var r = v.getBoundingClientRect();
    return r.width >= innerWidth * 0.9 && r.height >= innerHeight * 0.9 &&
      Math.abs(r.left) <= innerWidth * 0.1 && Math.abs(r.top) <= innerHeight * 0.1;
  }
  var refitAt = 0;
  function refitSmall(v) {
    var now = Date.now();
    if (now - refitAt < 6000) return;
    refitAt = now;
    perf.refits++;
    liftAncestors(v, true);
    document.documentElement.classList.add('aay-video-only');
    var p = document.getElementById('movie_player') || document.querySelector('.html5-video-player');
    try { if (p && p.setInternalSize) p.setInternalSize(); } catch (e) {}
    window.dispatchEvent(new Event('resize'));
  }
  function pipCheck() {
    if (pageHidden()) { pipLast = null; return; }
    var v = getVideo();
    if (!v) return;
    // Hidden (Home, screen off): Chromium stops decoding frames on purpose. Restarting
    // the picture there would only interrupt background audio every few seconds.
    // PiP remains visible even when Chromium reports the document hidden
    // because the Activity is not full-screen. Keep checking its video frames.
    // Ordinary background playback must remain untouched for battery/audio safety.
    if (realHidden() && !A.inPip) {
      pipLast = null;
      return;
    }
    refreshSmallVideo(v);
    // YouTube can toggle our root classes during SPA navigation. Restore CSS
    // immediately even when the throttled geometry refit is on cooldown.
    if ((A.isMini || A.inPip) && !document.documentElement.classList.contains('aay-video-only'))
      document.documentElement.classList.add('aay-video-only');
    if ((A.isMini || A.inPip) && !smallFits(v)) refitSmall(v);
    if (A.isMini || A.inPip) smallGuard(v);
    syncPlayerState();
    var i = videoInfo(v);
    if (pipLast && !v.paused && i.t > pipLast.t + 0.5 && i.frames >= 0 && i.frames === pipLast.frames) {
      var now = Date.now();
      console.log('[aay] pip: sound plays but no new video frames (' + i.text + ')');
      if (now - pipFixAt > 6000) {
        pipFixAt = now;
        perf.paintRecoveries++;
        console.log('[aay] pip: restarting the picture');
        try { v.currentTime = v.currentTime; } catch (e) {}
        repaintVideo(v);
      }
    }
    if (pipShowCheck(v, i)) {
      var t = Date.now();
      console.log('[aay] pip: frames decoded but not displayed (' + i.text + ')');
      if (t - pipFixAt > 6000) {
        pipFixAt = t;
        perf.paintRecoveries++;
        console.log('[aay] pip: refreshing video compositing (video stays visible)');
        pipShowReset();
        refreshVideoCompositing(v);
      }
    }
    pipLast = i;
  }

  // position:fixed only covers the window when no ancestor has a transform, contain or filter.
  // lift() removes those from the ancestors of [v] (and puts back the ones in [store]).
  function lift(store, v, on) {
    store.forEach(function (el) {
      el.style.removeProperty('transform'); el.style.removeProperty('contain'); el.style.removeProperty('filter');
      el.style.removeProperty('will-change');
    });
    var done = [];
    if (!on || !v) return done;
    for (var el = v.parentElement; el && el !== document.documentElement; el = el.parentElement) {
      var cs = getComputedStyle(el);
      if (cs.transform !== 'none' || (cs.contain && cs.contain !== 'none') || cs.filter !== 'none' || cs.willChange.indexOf('transform') >= 0) {
        el.style.setProperty('transform', 'none', 'important');
        el.style.setProperty('contain', 'none', 'important');
        el.style.setProperty('filter', 'none', 'important');
        el.style.setProperty('will-change', 'auto', 'important');
        done.push(el);
      }
    }
    return done;
  }
  var lifted = [];
  function liftAncestors(v, on) { lifted = lift(lifted, v, on); }

  // Mini player / PiP: only the wrappers holding the video may fill the window. Others (a
  // placeholder, a second player) are made invisible, and anything else found covering the
  // video centre is hidden too. Videos inside always stay visible (visibility:visible).
  var smallCoverLogged = '';
  function smallGuard(v) {
    var list = document.querySelectorAll('.aay-small-off,.aay-small-cover');
    for (var i = 0; i < list.length; i++) {
      if (!v || list[i].classList.contains('aay-small-cover') || list[i].contains(v)) {
        list[i].classList.remove('aay-small-off'); list[i].classList.remove('aay-small-cover');
      }
    }
    if (!v) { smallCoverLogged = ''; return 0; }
    var off = 0, wrappers = document.querySelectorAll(SMALL_WRAPPERS);
    for (var j = 0; j < wrappers.length; j++) {
      var w = wrappers[j];
      if (w && w.classList && w !== v && !w.contains(v)) { mark(w, 'aay-small-off', true); off++; }
    }
    return off + smallCover(v);
  }
  // Whatever still lies over the picture, one layer after the other: in its middle and towards its corners.
  function smallCover(v) {
    if (typeof document.elementFromPoint !== 'function') return 0;
    var r = v.getBoundingClientRect(), found = 0;
    if (!(r.width > 0 && r.height > 0)) return 0;
    [[0.5, 0.5], [0.15, 0.2], [0.85, 0.2], [0.15, 0.8], [0.85, 0.8]].forEach(function (at) {
      for (var layer = 0; layer < 4; layer++) {
        if (!coverAt(v, r.left + r.width * at[0], r.top + r.height * at[1])) break;
        found++;
      }
    });
    return found;
  }
  function coverAt(v, x, y) {
    var hit = document.elementFromPoint(x, y);
    var player = (v.closest && v.closest('.html5-video-player')) || null;
    if (!hit || hit === v || (hit.contains && hit.contains(v)) || (player && player.contains(hit))) return false;
    if (hit.classList && hit.classList.contains('aay-small-cover')) return false; // marked, and still there
    var name = (hit.tagName || '?') + (hit.id ? '#' + hit.id : '') +
      (typeof hit.className === 'string' && hit.className ? '.' + hit.className.trim().split(/\s+/).slice(0, 3).join('.') : '');
    if (smallCoverLogged !== name) { smallCoverLogged = name; console.log('[aay] small video covered by ' + name + ': hiding it'); }
    perf.smallCovers++;
    mark(hit, 'aay-small-cover', true);
    return true;
  }

  /* Android shrinks the app into the floating window from the place where the video is. It has to know that
   * place before: it is told whenever the video has moved (another video, scrolled, turned, made big again). */
  var placeTimer = 0, placeSent = '';
  function smallView() { return innerWidth <= 420 && innerHeight <= 260; }
  function videoPlace() {
    var v = getVideo();
    if (BROWSE || !v || A.isMini || A.inPip || A.isCar || A.isBg || smallView() || !/^\/(watch|live\/)/.test(location.pathname)) return null;
    var r = v.getBoundingClientRect();
    if (!(r.width > 0 && r.height > 0)) return null;
    return [r.left, r.top, r.width, r.height, innerWidth, innerHeight].map(function (n) { return Math.round(n * 10) / 10; });
  }
  function reportPlace() {
    placeTimer = 0;
    if (pageHidden()) return;
    var p = videoPlace(), text = p ? p.join() : '';
    if (!p || text === placeSent || !N || typeof N.place !== 'function') return;
    placeSent = text;
    try { N.place(p[0], p[1], p[2], p[3], p[4], p[5], BRIDGE_TOKEN); } catch (e) {}
  }
  function schedPlace(ms) { if (!BROWSE && !pageHidden() && !A.isMini && !A.inPip && !A.isCar && !placeTimer) placeTimer = later(reportPlace, ms === undefined ? 250 : ms); }
  if (!BROWSE) {
    window.addEventListener('scroll', function () { schedPlace(); }, true);
    window.addEventListener('resize', function () { schedPlace(); });
    document.addEventListener('fullscreenchange', function () { schedPlace(); });
    ['loadedmetadata', 'resize', 'playing'].forEach(function (ev) {
      window.addEventListener(ev, function (e) { if (e.target && e.target.tagName === 'VIDEO') schedPlace(); }, true);
    });
  }
  // The move into the floating window begins: nothing but the picture may be on it.
  var leaveTimer = 0;
  A.leaving = function () {
    if (BROWSE) return;
    closeMenuForTransition();
    clearTimeout(leaveTimer);
    armPipRecovery();
    document.documentElement.classList.add('aay-leaving');
    leaveTimer = later(stayed, 2500); // or it was given up
  };
  function stayed() { clearTimeout(leaveTimer); document.documentElement.classList.remove('aay-leaving'); }

  // Car screen: the video fills the screen on a watch page (not in the mini player).
  var carOn = false, carBox = null, carLifted = [], carVideo = null, carGuarded = -1, carMenuVideo = null;
  function playerBox() {
    return document.getElementById('player-container-id') || document.querySelector('.player-container') ||
      document.getElementById('player-container') || document.getElementById('movie_player');
  }
  // Same wrappers the car CSS makes full-screen black boxes.
  var CAR_WRAPPERS = '#player-container-id,.player-container,#player-container,ytm-watch-player,' +
    'ytm-player,ytm-player-component,ytm-watch-player-component,ytm-player-container,' +
    '.player-size,.player-placeholder';
  function mark(el, name, on) {
    if (!el || !el.classList || el.classList.contains(name) === !!on) return;
    el.classList.toggle(name, !!on);
  }
  function unmarkAll(name) {
    var list = document.querySelectorAll('.' + name);
    for (var i = 0; i < list.length; i++) mark(list[i], name, false);
  }
  // Only wrappers that contain the video stay black full-screen boxes. One holding just
  // YouTube's controls loses its background; one holding neither is hidden.
  function carGuard(v) {
    if (!v) {
      unmarkAll('aay-car-off'); unmarkAll('aay-car-clear'); unmarkAll('aay-car-chain');
      unmarkAll('aay-car-menu'); unmarkAll('aay-car-settings-layer');
      carMenuVideo = null;
      return 0;
    }
    var chain = [];
    for (var el = v.parentElement; el && el !== document.body && el !== document.documentElement; el = el.parentElement)
      chain.push(el);
    var old = document.querySelectorAll('.aay-car-chain');
    for (var i = 0; i < old.length; i++) if (chain.indexOf(old[i]) < 0) mark(old[i], 'aay-car-chain', false);
    chain.forEach(function (c) { mark(c, 'aay-car-chain', true); });
    var ctl = document.getElementById('player-control-container');
    var gear = Array.from(document.querySelectorAll('.player-settings-icon,.ytp-settings-button'));
    // A settings sheet can be mounted outside the player as a sibling. Only
    // allow its actionable children, not the sheet's full-screen backdrop.
    if (carMenuVideo !== v) carMenuVideo = null;
    var sheets = carMenuVideo ? Array.from(document.querySelectorAll(MOBILE_PLAYER_SHEET)) : [];
    var previousSheets = document.querySelectorAll('.aay-car-menu');
    for (var k = 0; k < previousSheets.length; k++)
      if (sheets.indexOf(previousSheets[k]) < 0) mark(previousSheets[k], 'aay-car-menu', false);
    sheets.forEach(function (sheet) { mark(sheet, 'aay-car-menu', true); });
    var settingsControls = gear.concat(sheets);
    var controls = ctl ? [ctl].concat(settingsControls) : settingsControls;
    var list = document.querySelectorAll(CAR_WRAPPERS), off = 0;
    for (var j = 0; j < list.length; j++) {
      var w = list[j];
      var hasVideo = w.contains(v), hasControls = controls.some(function (c) { return w === c || w.contains(c); });
      mark(w, 'aay-car-off', !hasVideo && !hasControls);
      mark(w, 'aay-car-clear', !hasVideo && hasControls);
      mark(w, 'aay-car-settings-layer', !hasVideo && settingsControls.some(function (c) { return w.contains(c); }));
      if (!hasVideo) off++;
    }
    return off;
  }
  function carLayout() {
    // Phone landscape reuses the car's fill-the-screen layout, without car behaviour.
    // Mini-player is always a phone-screen concept: the VirtualDisplay (car screen) has its
    // own WebView (FullscreenCarPresentation) that is never in mini mode. So when the phone
    // WebView enters mini mode we always suppress the car layout here, even if A.isCar=true,
    // so the phone doesn't apply fullscreen hit targets while showing the mini player.
    var on = !!((A.isCar && !A.isCarPage) || A.isLand) && !A.isMini && !A.inPip && !BROWSE && /^\/(watch|live\/)/.test(location.pathname);
    var box = on ? playerBox() : null;
    var v = on ? getVideo() : null;
    var guarded;
    // On phones this runs after many YouTube DOM mutations; avoid three
    // document-wide car-guard queries when car mode has never been active.
    if (!on && !carOn && !carBox && !carVideo) return;
    if (on === carOn && box === carBox && v === carVideo) {
      // YouTube adds wrappers after the player: guard them on every DOM change.
      guarded = carGuard(on ? v : null);
      if (on && guarded !== carGuarded) {
        carGuarded = guarded;
        console.log('[aay] car guard: ' + guarded + ' wrapper(s) without the video neutralised');
      }
      return;
    }
    var changed = on !== carOn;
    carOn = on; carBox = box; carVideo = v;
    carLifted = lift(carLifted, box, on);
    if (document.documentElement) {
      document.documentElement.classList.toggle('aay-car', on);
      if (!on) document.documentElement.classList.remove('aay-car-controls');
    }
    guarded = carGuard(on ? v : null);
    if (on && guarded !== carGuarded) {
      carGuarded = guarded;
      console.log('[aay] car guard: ' + guarded + ' wrapper(s) without the video neutralised');
    }
    if (changed) {
      console.log('[aay] car screen: video fills the screen=' + on);
      fixLayout();
    }
  }
  // Native car surfaces sometimes deliver taps to WebView without triggering
  // YouTube's mobile overlay click. Reveal the existing YouTube controls,
  // preserving its real quality picker, seeker and other button handlers.
  var carControlsTimer = 0;
  A.showCarControls = function () {
    if (BROWSE || !carOn || A.isMini || A.inPip) return;
    var p = document.getElementById('movie_player') || document.querySelector('.html5-video-player');
    try { if (p && typeof p.showControls === 'function') p.showControls(); } catch (e) {}
    try { if (p && p.classList) p.classList.remove('ytp-autohide'); } catch (e) {}
    if (!document.documentElement) return;
    document.documentElement.classList.add('aay-car-controls');
    if (carControlsTimer) clearTimeout(carControlsTimer);
    carControlsTimer = setTimeout(function () {
      carControlsTimer = 0;
      if (document.documentElement) document.documentElement.classList.remove('aay-car-controls');
    }, 6500);
  };
  A.car = function (on) {
    var entering = !!on && !A.isCar;
    A.isCar = !!on;
    if (!A.isCar && document.documentElement) document.documentElement.classList.remove('aay-car-controls');
    carLayout();
    // Android Auto can take over an existing background-audio WebView.
    // Undo our own tiny-only quality cap before the projected video is shown.
    A.setBg(A.isBg);
    // Surface reconnects (PPUIHOST re-setup) trigger a Chromium video pause even
    // when the user never tapped pause. The pause fires after car(true) with
    // holding()=false, so the interceptor cannot block it. Clear the stateFixAt
    // cooldown and schedule a delayed recovery: if the video is paused but the
    // user never asked to pause, resume it after the surface settles.
    if (entering) {
      later(function () {
        if (!A.isCar) return;
        var v = getVideo(), p = ytPlayer();
        if (!v || !p) return;
        if (!v.paused || v.ended || PAUSED || bgWatch.explicitPause || bgWatch.held || isAd()) return;
        try {
          if (typeof p.getPlayerState === 'function' && p.getPlayerState() !== 2) return;
        } catch (e) { return; }
        if (recoveryAudioBlocked()) return;
        console.log('[aay] car reconnect: resuming after surface-reconnect pause');
        requestPlayerPlay(v);
      }, 700);
    }
  };
  // Android Auto: the watch page (player + playlist) instead of the filled video.
  A.carPage = function (on) {
    A.isCarPage = !!on;
    carLayout();
    window.dispatchEvent(new Event('resize'));
    var p = document.getElementById('movie_player') || document.querySelector('.html5-video-player');
    [0, 300].forEach(function (ms) { later(function () {
      try { if (p && p.setInternalSize) p.setInternalSize(); } catch (e) {}
      window.dispatchEvent(new Event('resize'));
    }, ms); });
  };

  /* YouTube's fullscreen / minimise button while sideways or on Android Auto.
   * There the app itself fills the screen (it is not Chromium fullscreen), so
   * YouTube's minimise has nothing to leave and opens its "more videos" panel.
   * Like AABrowser's fullscreen and back, the button instead switches between
   * the filled video and the watch page with its playlist. Portrait phone and
   * Chromium's real fullscreen keep YouTube's own behaviour. */
  if (!BROWSE) (function () {
    var FS_BUTTON = '.fullscreen-icon,.ytp-fullscreen-button,[class*="fullscreen-button" i],' +
      '[class*="FullscreenButton"],button[aria-label*="full screen" i],button[aria-label*="fullscreen" i]';
    function fsButton(e) {
      var t = e.target;
      if (!t || typeof t.closest !== 'function') return null;
      return t.closest(FS_BUTTON);
    }
    function owned() {
      if (A.isMini || A.inPip || !/^\/(watch|live\/)/.test(location.pathname)) return false;
      if (document.fullscreenElement || document.webkitFullscreenElement) return false;
      return !!A.isCar || window.innerWidth > window.innerHeight;
    }
    // YouTube must not see the press at all, or its own fullscreen handler runs.
    ['pointerdown', 'pointerup', 'mousedown', 'mouseup', 'touchstart', 'touchend'].forEach(function (type) {
      window.addEventListener(type, function (e) {
        if (fsButton(e) && owned()) e.stopImmediatePropagation();
      }, { capture: true, passive: true });
    });
    window.addEventListener('click', function (e) {
      if (!fsButton(e) || !owned()) return;
      e.preventDefault();
      e.stopImmediatePropagation();
      if (N && typeof N.fsToggle === 'function') N.fsToggle(BRIDGE_TOKEN);
    }, true);
  })();

  // Phone held sideways on a watch page: the video and YouTube's controls fill the screen.
  A.land = function (on) {
    A.isLand = !!on;
    carLayout();
    window.dispatchEvent(new Event('resize'));
    var p = document.getElementById('movie_player') || document.querySelector('.html5-video-player');
    [0, 300].forEach(function (ms) { later(function () {
      try { if (p && p.setInternalSize) p.setInternalSize(); } catch (e) {}
      window.dispatchEvent(new Event('resize'));
    }, ms); });
  };
  // Reflow against measured car dimensions after transferring a mini WebView.
  A.refitCar = function () {
    if (!A.isCar || BROWSE || A.isMini) return;
    // A viewport resize must never silently expand a car mini player.
    carLayout();
    window.dispatchEvent(new Event('resize'));
    var p = document.getElementById('movie_player') || document.querySelector('.html5-video-player');
    try { if (p && p.setInternalSize) p.setInternalSize(); } catch (e) {}
    try { if (p && p.setSize) p.setSize(); } catch (e) {}
    var v = getVideo();
    if (v) {
      var r = v.getBoundingClientRect();
      console.log('[aay] car viewport=' + window.innerWidth + 'x' + window.innerHeight +
        ' video=' + Math.round(r.width) + 'x' + Math.round(r.height));
    }
  };

  // After the small layout ends, YouTube keeps the small video size it measured (black border
  // around a small picture). Tell it the size changed a few times while the window grows back,
  // and if the picture still does not fill the player, stretch it ourselves.
  var layoutRevision = 0;
  // Native WebView resizes already emit their own events. A synthetic event is
  // useful once for each changed target geometry; repeating it on identical
  // dimensions can make YouTube relayout/pause hundreds of times.
  var resizes = { revision: -1, width: 0, height: 0, player: null };
  function resizeOnce(revision, p, full) {
    var w = window.innerWidth || innerWidth, h = window.innerHeight || innerHeight;
    if (resizes.revision === revision && resizes.width === w && resizes.height === h && resizes.player === p) return false;
    resizes = { revision: revision, width: w, height: h, player: p };
    try { if (p && p.setInternalSize) p.setInternalSize(); } catch (e) {}
    if (full) try { if (p && p.setSize) p.setSize(); } catch (e) {}
    window.dispatchEvent(new Event('resize'));
    return true;
  }
  function fixLayout() {
    var revision = ++layoutRevision;
    [150, 500, 1000, 2000].forEach(function (ms) {
      later(function () {
        // A later mini/PiP transition supersedes this delayed fullscreen resize.
        if (revision !== layoutRevision || A.isMini || A.inPip) return;
        var p = document.getElementById('movie_player') || document.querySelector('.html5-video-player');
        resizeOnce(revision, p, true);
        var v = getVideo();
        if (ms === 2000 && v && p) {
          var vr = v.getBoundingClientRect(), pr = p.getBoundingClientRect();
          if (pr.width > 0 && vr.width < pr.width * 0.92 && vr.height < pr.height * 0.92) {
            console.log('[aay] video smaller than the player after resize (' + Math.round(vr.width) + 'x' + Math.round(vr.height) +
              ' in ' + Math.round(pr.width) + 'x' + Math.round(pr.height) + '): stretching it');
            document.documentElement.classList.add('aay-fit');
          }
        }
      }, ms);
    });
  }
  function smallLayout() {
    var on = !!(A.inPip || A.isMini);
    perf.layoutChanges++;
    var revision = ++layoutRevision;
    liftAncestors(getVideo(), on);
    smallGuard(on ? getVideo() : null);
    if (!on) { smallVideo = null; smallRoute = ''; }
    document.documentElement.classList.toggle('aay-video-only', on);
    document.documentElement.classList.toggle('aay-mini', !!A.isMini && !A.inPip);
    document.documentElement.classList.toggle('aay-pip', !!A.inPip);
    // Clear YouTube's cached video dimensions when Android resizes into PiP.
    if (on && !pageHidden() && !pipTimer) { pipLast = null; pipFixAt = 0; pipShowReset(); pipTimer = setInterval(pipCheck, 2000); }
    if (!on && pipTimer) { clearInterval(pipTimer); pipTimer = 0; pipLast = null; pipShowReset(); }
    if (on) {
      document.documentElement.classList.remove('aay-fit');
      // Recalculate YouTube's internal player size after native WebView resizes.
      [0, 150, 450].forEach(function (ms) { later(function () {
        if (revision !== layoutRevision) return;
        var p = document.getElementById('movie_player') || document.querySelector('.html5-video-player');
        resizeOnce(revision, p, false);
        var v = getVideo();
        if (ms === 450 && v && !smallFits(v)) { refitAt = 0; refitSmall(v); }
        if (ms === 450 && v) syncPlayerState(); // no forced compositor-layer change
      }, ms); });
    } else { fixLayout(); schedPlace(700); }
  }

  // Returning from a hidden state (screen, app switch) can leave the small window
  // black while audio plays: re-sample frames so the watchdog can restart it.
  document.addEventListener('visibilitychange', function () {
    if (!(A.isMini || A.inPip)) return;
    if (Object.getOwnPropertyDescriptor(Document.prototype, 'hidden').get.call(document)) return;
    pipLast = null;
    later(function () { if (A.isMini || A.inPip) repaintVideo(getVideo()); }, 300);
    later(pipCheck, 1200);
    later(pipCheck, 2600);
  });

  // On mini -> full, Chromium/YouTube may pause when the video Surface is
  // resized. Capture actual playback intent BEFORE the change. Recover only
  // a dropped stream, never a user's explicit Pause or an audio-focus handoff.
  var miniExpandSerial = 0;
  A.mini = function (on) {
    if (A.isMini === !!on) return; // duplicate native state is not a new Surface transition
    if (on) closeMenuForTransition();
    var leavingMini = A.isMini && !on;
    var v = leavingMini ? getVideo() : null;
    var resume = !!(v && !v.paused && !v.ended && !PAUSED &&
      !bgWatch.explicitPause && !bgWatch.held);
    var serial = ++miniExpandSerial;
    if (leavingMini) A.transit(3800); // includes native resize and the last delayed layout correction
    A.isMini = !!on;
    // The fullscreen layout can invalidate YouTube's control state more than once.
    // Reconcile at the existing bounded post-resize checkpoints below, independently
    // of a previous watchdog repair (which has a 12 s cooldown).
    var expandId = leavingMini ? qualityVideoId() : '', expandRoute = leavingMini ? urlId() : '';
    smallLayout();
    carLayout();
    A.setBg(A.isBg);
    if (leavingMini && v) {
      [500, 1400, 2900].forEach(function (ms) { later(function () {
        if (serial !== miniExpandSerial || A.isMini || A.inPip || A.audioOnly || PAUSED ||
            bgWatch.explicitPause || bgWatch.held || Date.now() <= userPauseEligibleUntil || isAd()) return;
        var current = getVideo();
        if (!current || current !== v || current.ended || qualityVideoId() !== expandId || urlId() !== expandRoute) return;
        updateCenterTransport(current);
        if (!current.paused) {
          // The final viewport/quality change can mark YouTube paused again after an earlier
          // repair. At most three checks per expansion, and only if the media is really playing.
          syncPlayerState(true);
          schedReport(0);
          return;
        }
        if (!resume || recoveryAudioBlocked()) return; // expanding a paused video never starts it
        // Reset only an involuntary transition pause. No seeking or reloading.
        console.log('[aay] mini expand: restoring interrupted playback');
        bgWatch.wanted = true;
        requestPlayerPlay(current);
        schedReport(0);
      }, ms); });
    }
  };

  A.pip = function (on) {
    if (A.inPip === !!on) return; // avoid redundant WebView/codec resize requests
    if (on) closeMenuForTransition();
    if (on || A.inPip) armPipRecovery();
    A.inPip = !!on;
    smallLayout();
    stayed();
    carLayout();
    var v = getVideo();
    if (v) console.log('[aay] pip=' + !!on + ' video ' + videoInfo(v).text);
    if (on) {
      later(function () { var w = getVideo(); if (w) console.log('[aay] pip after layout: ' + videoInfo(w).text); }, 1500);
    }
    checkAfterReturn();
    A.setBg(A.isBg);
  };

  /* ---------- 11. Video quality preference ----------
   * Request 720p on first play and retain deliberate YouTube quality-menu choices.
   * YouTube may temporarily lower the decoded stream for bandwidth/device limits;
   * never mistake its adaptive changes for a user's preference.
   */
  var qualityLabels = {
    '144': 'tiny', '240': 'small', '360': 'medium', '480': 'large',
    '720': 'hd720', '1080': 'hd1080', '1440': 'hd1440',
    '2160': 'hd2160', '4320': 'highres'
  };
  var qualityApply = { player: null, key: '', last: '', at: 0 };
  var qualityOrder = ['tiny', 'small', 'medium', 'large', 'hd720', 'hd1080', 'hd1440', 'hd2160', 'highres'];
  function savedQuality() {
    var q = CFG.preferredQuality || 'hd720';
    return q === 'auto' || Object.values(qualityLabels).indexOf(q) >= 0 ? q : 'hd720';
  }
  /* On mobile data, a video that starts while nobody can see it (app hidden, not in a small window or
   * the car) comes in 360p: a third of the data, and still a picture when the user comes back, because it
   * stays until that video is paused or ends. Never on live streams or during an ad, and only after a
   * minute, or 20 s with the screen off. */
  var BG_SAVER_DELAY = 60000, BG_SAVER_SCREEN_OFF_DELAY = 20000, BG_SAVER_QUALITY = 'medium';
  function bgSaverDelay() {
    return perfState.level >= 2 || bgSaver.screenOff ? BG_SAVER_SCREEN_OFF_DELAY : perfState.level === 1 ? 30000 : BG_SAVER_DELAY;
  }
  var bgSaver = { screenOff: false, since: 0 };
  function realHidden() {
    try { return Object.getOwnPropertyDescriptor(Document.prototype, 'hidden').get.call(document); }
    catch (e) { return false; }
  }
  function bgSaverActive() {
    if ((A.audioOnly && !A.backgroundAudioMode) || !A.isBg || A.isCar || A.inPip || (A.isMini && !A.backgroundAudioMode) || CFG.backgroundPlay === false) return false;
    if (!CFG.metered || !bgSaver.since || Date.now() - bgSaver.since < bgSaverDelay()) return false;
    if (isAd()) return false;
    var v = getVideo();
    if (!v || !isFinite(v.duration)) return false; // never on live streams
    return true;
  }
  /* ---------- Smart Song Mode ----------
   * In the background and in the car's music mode nobody sees the picture, yet it is about five sixths of what is
   * loaded at 720p. YouTube gives everybody the sound alone only with Premium, and the separate song of a music
   * video has another length. So the same video plays on with its smallest picture: same sound, same place,
   * same queue and lyrics. Once somebody looks again, the usual picture is back. The app decides when
   * (SmartSongPolicy), and cover.js carries the sound over both changes. If that is not possible, nothing
   * changes until the next video.
   *
   * 144p is as small as it gets. YouTube's web player offers nothing below it and always loads a picture; a page
   * that says it is hidden is stopped, not played as sound alone (read on m.youtube.com, Dec 30, 2026). At 144p the
   * picture was about 57 kbit/s and the sound 127: some 25 of 82 MB an hour. */
  var SONG_LEAST_S = 60, SONG_RETRY_MS = 30000, SONG_RETRY_BACK_MS = 5000, SONG_WAIT_MS = 24000, SONG_MOST_H = 240,
    SONG_BACK_S = 10, PHONE_WARM_MS = 15000; // somebody waits for the picture: that much sound is enough, a new stream comes in two to five seconds
  A.songModeActive = startsSmall;
  var song = { since: 0, screenOff: false, stored: startsSmall, key: '', fails: 0, retryAt: 0, retryBackAt: 0, why: '',
    budgetId: '', audioReference: 0, warmStarted: false,
    made: startsSmall ? urlId() : '', // the video that song mode made small, until somebody has seen it in its own quality
    before: '', lifted: '', wish: '', tries: 0, triedAt: 0, lookUntil: 0, lookedAt: 0, drawing: 0, drawnFor: 0, confirmed: '', image: null, imageId: '', warmId: '', warmUntil: 0 };
  /** When the picture was called for, for the log and its limit in the emulator check. */
  function lookedAt(anew) { if (anew || !song.lookedAt) song.lookedAt = Date.now(); }
  /* The app's window has just opened: first the page is drawn, then the copies are made. On a slow device they kept
   * the window empty for up to a second (filmed on an emulator). In the car nothing is drawn yet when it is asked for. */
  function drawsFirst() {
    lookedAt(false);
    if (song.drawnFor === song.lookedAt || A.isCar || carSound() || typeof window.requestAnimationFrame !== 'function') return false;
    if (song.drawing === song.lookedAt) return true;
    var asked = song.drawing = song.lookedAt, go = function () {
      if (song.lookedAt !== asked || song.drawnFor === asked) return;
      song.drawnFor = asked;
      applyPreferredQuality();
    };
    window.requestAnimationFrame(function () { window.requestAnimationFrame(function () { later(go, 0); }); });
    later(go, 600);
    return true;
  }
  function notLookedAt() { return pageHidden() && Date.now() >= song.lookUntil; }
  /* Prepare one sharp placeholder. On a phone, warm the audio-only spare briefly
   * after becoming small or waking the screen, not throughout a long background session. */
  function phoneWarm(id) {
    return !!id && songModeOn() && song.warmId === id && Date.now() < song.warmUntil && !song.screenOff &&
      !A.isCar && !carSound() && isSmall() && !isAd() && !PAUSED && !bgWatch.explicitPause && !bgWatch.held &&
      qualityVideoId() === id;
  }
  function stopSongStandby() {
    var cover = window.__aayCover;
    if (cover && cover.stopStandby) cover.stopStandby();
  }
  function warmPhoneReturn(id) {
    if (song.screenOff || A.isCar || carSound() || !pageHidden() || !id) return;
    // One warm window per phone absence (or screen wake), not another 15 s
    // of secondary audio decoding on every track in a long playlist.
    if (!song.warmStarted) {
      song.warmStarted = true;
      song.warmUntil = Date.now() + PHONE_WARM_MS;
    }
    if (Date.now() < song.warmUntil) song.warmId = id;
  }
  function syncSongBudget(id) {
    if (!id || song.budgetId === id) return;
    song.budgetId = id;
    song.fails = 0; song.retryAt = 0; song.retryBackAt = 0; song.audioReference = 0;
  }
  function readyForLook() {
    var cover = window.__aayCover, id = qualityVideoId();
    if (!cover || !A.songModeActive || !id || !songWanted()) return;
    if (cover.standby && isSmall()) {
      if (carSound()) cover.standby(getVideo, function () { return carSound() && A.songModeActive && isSmall() && !isAd(); });
      else if (!song.screenOff && !A.isCar) {
        if (song.warmId !== id) warmPhoneReturn(id);
        if (phoneWarm(id)) cover.standby(getVideo, function () { return phoneWarm(id); });
      }
    }
    if (song.imageId === id) return;
    song.imageId = id;
    song.image = null;
    // One bounded, local still from the actual video, if a good frame is already available.
    var v = getVideo();
    if (v && v.readyState >= 2 && v.videoHeight > SONG_MOST_H && v.videoWidth && document.createElement) {
      try {
        var frame = document.createElement('canvas'), scale = Math.min(1, 1280 / Math.max(v.videoWidth, v.videoHeight));
        frame.width = Math.round(v.videoWidth * scale); frame.height = Math.round(v.videoHeight * scale);
        frame.getContext('2d', { alpha: false }).drawImage(v, 0, 0, frame.width, frame.height);
        song.image = frame;
      } catch (e) {}
    }
    if (song.image || typeof Image !== 'function') return;
    var names = ['hq720', 'hqdefault'];
    (function load() {
      var image = new Image(), name = names.shift();
      image.onload = function () { if (song.imageId !== id) return; if (image.naturalWidth > 256 && image.naturalHeight > 144) { song.image = image; applyPreferredQuality(); } else if (names.length) load(); };
      image.onerror = function () { if (song.imageId === id && names.length) load(); };
      image.src = 'https://i.ytimg.com/vi/' + id + '/' + name + '.jpg';
    })();
  }
  function songWanted() {
    if (Date.now() < song.lookUntil || !songModeOn() || !A.songModeActive || !pageHidden() || isAd()) return false;
    var v = getVideo();
    return !(v && v.duration === Infinity); // a live stream
  }
  function isSmall() { return !!song.key && qualityApply.last === song.key && song.key.indexOf(qualityVideoId() + ':') === 0; }
  function qualityNow(p) { try { return p.getPlaybackQuality() || ''; } catch (e) { return ''; } }
  function pictureSizeReady(v, h) {
    return !!v && v.readyState >= 2 && (Math.min(v.videoWidth, v.videoHeight) >= h ||
      Math.max(v.videoWidth, v.videoHeight) >= Math.ceil(h * 16 / 9));
  }
  /** The quality to ask for by name, as the video is seen and still as small as song mode makes it; '' if all is well.
   *  Asked what is on now and not how it came: over the small window, the mini player, the car's screen or straight.
   *  Auto alone brings nothing back: YouTube stays at 144p as long as that is allowed (seen on a phone). */
  function pictureOwed(p, id) {
    if (!p || !id || notLookedAt() || songWanted()) return '';
    // The smallest was asked for last: that is what comes, whatever is still there.
    var asked = isSmall(), now = asked ? 0 : qualityHeight[qualityNow(p)] || 0, auto = savedQuality() === 'auto', made = song.made === id;
    if (now > SONG_MOST_H && !made) return '';
    if (!now && !asked || auto && !made) return '';
    var want = desiredQuality();
    if (auto) {
      var usual = qualityHeight[song.before] > SONG_MOST_H ? song.before : CFG.metered ? 'large' : 'hd720';
      if (want === 'auto' || qualityHeight[usual] < qualityHeight[want]) want = usual;
    }
    want = availableQuality(p, want);
    var wantedHeight = qualityHeight[want] || 0;
    if (made && now >= wantedHeight && wantedHeight > SONG_MOST_H) {
      var v = getVideo(), visual = window.__aayCover;
      var key = id + ':' + want + ':' + savedQuality() + ':' + song.lookedAt;
      // A high player label and even videoWidth/Height can be stale during
      // a surface/source change. Only a completed sharp reveal clears owed.
      if (pictureSizeReady(v, wantedHeight) &&
          (!visual || !visual.showSharpLook || song.confirmed === key)) {
        song.made = '';
        song.image = null; song.imageId = '';
        return '';
      }
      return want;
    }
    return wantedHeight > (now || SONG_MOST_H) ? want : '';
  }
  function sharpLookOptions(id, chosen) {
    lookedAt(false);
    var preference = savedQuality(), target = qualityHeight[chosen] || 0, asked = song.lookedAt;
    var key = id + ':' + chosen + ':' + preference + ':' + asked;
    function same() {
      return qualityVideoId() === id && song.lookedAt === asked && !isAd() && !notLookedAt() && songModeOn() &&
        savedQuality() === preference;
    }
    return { key: key, since: asked, image: song.imageId === id ? song.image : null,
      minHeight: target, ready: function () {
        return !isSmall() && (qualityHeight[qualityNow(ytPlayer())] || 0) >= target;
      }, same: same, onReady: function () {
        if (!same()) return;
        song.confirmed = key;
        applyPreferredQuality();
      } };
  }
  function stopCover(why, stay) { if (window.__aayCover && window.__aayCover.busy) window.__aayCover.stop(why, stay); }
  // The page is often seen again a moment before the app says so.
  function seenChanged() {
    if (BROWSE || !song) return; // this script may still be starting
    var hidden = pageHidden();
    if (hidden === !!song.since) return;
    song.since = hidden ? Date.now() : 0;
    if (hidden) {
      song.warmId = ''; song.warmUntil = 0; song.warmStarted = false;
      song.lookedAt = song.lookUntil = song.drawing = song.drawnFor = 0;
      song.confirmed = '';
      var visual = window.__aayCover;
      if (visual && visual.endSharpLook) visual.endSharpLook();
    } else lookedAt(false);
    if (!hidden && song.stored && !song.made) song.made = qualityVideoId(); // it began small, and was asked nothing yet
    songStore();
    return !hidden;
  }
  // YouTube reads the quality of its next video from here, so that one starts small, or big again, by itself.
  function songStore() {
    var on = songWanted();
    if (on === song.stored) return;
    song.stored = on;
    writeYouTubeQuality(on ? SONG_TIERS[songFloor] : CFG.preferredQuality || 'hd720');
  }
  /** Hiding the page from the browser costs a tenth of a second of sound, and a new stream would need it twice. */
  function songPending(v, any) {
    var cover = window.__aayCover;
    if (!cover || !songModeOn() || !song.screenOff && !any || !song.since || song.fails >= 2) return false;
    if (cover.busy) return true;
    if (isSmall() || !v || v.paused || v.duration - v.currentTime < SONG_LEAST_S || Date.now() < song.retryAt) return false;
    return Date.now() - song.since < SONG_WAIT_MS && /^(|little loaded)$/.test(cover.ready(v));
  }
  // YouTube has the same sound at about 130 and at 48 to 70 kbit/s.
  function poorer(before, now) { return before > 0 && now > 0 && now < before * 0.75; }
  /** Answers whether the change is made or on its way; false: not now, it waits like every other change. */
  function changeCovered(key, chosen) {
    var cover = window.__aayCover, v = getVideo(), p = ytPlayer(), id = qualityVideoId(), small = songWanted();
    // Back to the picture is asked for again as long as somebody looks, whatever went wrong on the way there.
    if (!cover || small && song.fails >= 2 || navigator.onLine === false) return false;
    if (cover.busy) return true;
    if (Date.now() < (small ? song.retryAt : song.retryBackAt)) return false;
    if (small && !(v.duration - v.currentTime >= SONG_LEAST_S)) return false;
    var actual = '', sound = cover.soundRate(v);
    if (small && sound > 0) song.audioReference = Math.max(song.audioReference, sound);
    var audioReference = song.audioReference || sound;
    try { actual = p.getPlaybackQuality(); } catch (e) {}
    if (small && qualityHeight[actual] > SONG_MOST_H) song.before = actual;
    if (small && !isSmall() && qualityHeight[actual] <= qualityHeight[chosen]) {
      qualityApply.player = p;
      qualityApply.key = qualityApply.last = song.key = key; // it started like this
      song.made = id;
      return true;
    }
    if (!small && !(cover.showSharpLook && qualityHeight[chosen] > SONG_MOST_H) && drawsFirst()) return true;
    var transitionStart = Date.now(), changing = { small: small, cancelled: false };
    song.changing = changing;
    var why = cover.start(getVideo, function () {
      // A delayed callback from a disappeared mode must not make a needless stream change.
      if (song.changing === changing && !changing.cancelled && id === qualityVideoId() && small === songWanted()) applyPreferredQuality(true);
    }, function (how, heard) {
      if (song.changing === changing) song.changing = null;
      var transitionMs = Date.now() - transitionStart;
      if (how === 'covering') {
        if (song.budgetId === id && id === qualityVideoId()) song.fails++;
        // The copy ended and the new stream is not there: it goes on from here, and nothing is heard twice.
        if (id === qualityVideoId() && heard > qualityState.position) {
          qualityState.position = dry.pos = heard;
          if (qualityState.reset) qualityState.reset.seconds = heard;
        }
      }
      if (how === 'loading' && !changing.cancelled && song.budgetId === id && id === qualityVideoId()) { song.retryAt = Date.now() + SONG_RETRY_MS; song.retryBackAt = Date.now() + SONG_RETRY_BACK_MS; }
      schedReport(0);
      // Diagnostics: resolution, bitrate, decoded frames, transition duration, fallback reason.
      // No personal media details (no title, channel or URL).
      var diag = { from: actual || '?', to: chosen, outcome: how, cancelledBeforeChange: changing.cancelled, durationMs: transitionMs, audioKbpsBefore: sound, fails: song.fails, floor: songFloor };
      try {
        var vNow = getVideo();
        if (vNow) {
          var q = typeof vNow.getVideoPlaybackQuality === 'function' ? vNow.getVideoPlaybackQuality() : null;
          if (q) { diag.decodedFrames = q.totalVideoFrames; diag.droppedFrames = q.droppedVideoFrames; }
          diag.resolution = vNow.videoWidth + 'x' + vNow.videoHeight;
        }
        var cs = cover.stats(vNow);
        diag.audioKbps = cs.rate; diag.audioHeldBytes = cs.held; diag.audioAllBytes = cs.all;
      } catch (e) {}
      console.log('[aay] song transition: ' + JSON.stringify(diag));
      if (small && how === 'done' && id === qualityVideoId() && songWanted()) warmPhoneReturn(id);
      if (small && how === 'done') later(function () {
        var nowRate = cover.soundRate(getVideo());
        // The picture may go, the sound may not: take the next size, which comes with the better sound.
        if (id !== qualityVideoId() || !songWanted() || PAUSED || bgWatch.explicitPause || bgWatch.held ||
            !poorer(audioReference, nowRate) || songFloor >= SONG_TIERS.length - 1) return;
        songFloor++;
        try { localStorage.setItem('aay-song-tier', String(songFloor)); } catch (e) {}
        song.stored = null;
        songStore();
        applyPreferredQuality();
      }, 3000);
      later(function () { applyPreferredQuality(); }, 300); // somebody may have looked meanwhile
    }, function () { return qualityVideoId() === id && !isAd(); }, null, small ? 0 : SONG_BACK_S,
      small ? null : sharpLookOptions(id, chosen));
    if (!why || why !== song.why) console.log('[aay] smart song mode ' + (small ? 'begins' : 'ends') + ': ' + (why || actual + ' to ' + chosen));
    song.why = why;
    if (why && song.changing === changing) song.changing = null;
    return !why;
  }
  // A real seek wins over the cover. The player's own seeks during a quality reload
  // must not turn off the only audio that is ready, even after a PiP/menu tap.
  window.addEventListener('seeking', function (e) {
    var intent = seekIntent;
    if (intent && e.target === getVideo() && e.target === intent.v &&
        qualityVideoId() === intent.id && Date.now() - intent.at < 1500) {
      seekIntent = null;
      stopCover('the user jumps', true);
    }
  }, true);

  /* PiP and the mini player are small windows: above 1080p both turned black
   * (720p rendered fine). Like the YouTube app, cap them at 720p. */
  var PIP_MAX_QUALITY = 'hd720';
  /* Runtime overload fallback: the capability probe is only a prediction. If a tier
   * above 1080p stalls with data buffered, or drops most frames, lower the device
   * limit one tier and remember it (also hides that tier from the next page load). */
  var qualityHeight = { tiny: 144, small: 240, medium: 360, large: 480, hd720: 720,
    hd1080: 1080, hd1440: 1440, hd2160: 2160, highres: 4320 };
  var deviceCapH = 0;
  var nativeCaps = !!(CFG.decodeCaps && typeof CFG.decodeCaps === 'object');
  try { if (!nativeCaps) deviceCapH = parseInt(localStorage.getItem('aay-max-smooth-h') || '0', 10) || 0; } catch (e) {}
  // Heat: Android thermal status >= SEVERE (3) caps quality at 1080p until it cools.
  var THERMAL_SEVERE = 3, THERMAL_CAP = 1080;
  var thermalHot = (parseInt(CFG.thermal, 10) || 0) >= THERMAL_SEVERE;
  A.thermal = function (status) {
    var hot = (parseInt(status, 10) || 0) >= THERMAL_SEVERE;
    if (hot === thermalHot) return;
    thermalHot = hot;
    console.log('[aay] device ' + (hot ? 'hot: capping quality at 1080p' : 'cooled: quality limit lifted'));
    applyPreferredQuality(hot);
  };
  function effectiveCap() {
    var cap = deviceCapH;
    if (thermalHot) cap = cap ? Math.min(cap, THERMAL_CAP) : THERMAL_CAP;
    var perfCap = PERF_CAP_H[perfState.level] || 0;
    if (perfCap) cap = cap ? Math.min(cap, perfCap) : perfCap;
    return cap;
  }
  // The app's adaptive performance level (see AdaptivePerformance.kt). Only a change of
  // the quality ceiling touches quality; repeated equal levels do nothing.
  A.perfLevel = function (level, diagMs, optional) {
    // Earlier main CPU/memory pressure slows optional work only. No quality cap.
    if (typeof optional === 'boolean') perfState.optional = optional;
    var next = Math.max(0, Math.min(3, parseInt(level, 10) || 0));
    var ms = parseInt(diagMs, 10);
    if (ms >= 30000 && ms <= 120000 && ms !== perfState.diagMs) {
      perfState.diagMs = ms;
      if (perfState.restart) perfState.restart();
    }
    if (next === perfState.level) return;
    var capChanged = (PERF_CAP_H[next] || 0) !== (PERF_CAP_H[perfState.level] || 0);
    console.log('[aay] performance level ' + perfState.level + ' -> ' + next);
    perfState.level = next;
    if (capChanged) applyPreferredQuality();
  };
  function capForDevice(q) {
    var cap = effectiveCap();
    // Auto under a cap stays adaptive: the chosen tier is only a ceiling.
    if (!cap || (q !== 'auto' && (qualityHeight[q] || 0) <= cap)) return q;
    var best = 'tiny';
    qualityOrder.forEach(function (l) { if (qualityHeight[l] <= cap) best = l; });
    return best;
  }
  /* Gradual, sustained-only fallback (8K -> 4K -> 1440p -> 1080p -> 720p):
   *  - a window is 8 s; TWO bad windows in a row are needed (no reaction to spikes);
   *  - bad = stalled although >3 s is buffered (decoder, not network) or >50% dropped;
   *  - 60 s cooldown after a step; never below 720p;
   *  - after 3 min of clean playback the limit steps back up (session-only with
   *    native caps, so the saved preference and next sessions are untouched). */
  var OVERLOAD_WINDOW_MS = 8000, OVERLOAD_COOLDOWN_MS = 60000, OVERLOAD_RECOVER_MS = 180000;
  var stepDown = { 4320: 2160, 2880: 2160, 2160: 1440, 1440: 1080, 1080: 720 };
  var stepUp = { 720: 1080, 1080: 1440, 1440: 2160, 2160: 4320 };
  var overload = { at: 0, t: 0, frames: 0, dropped: 0, bad: 0, coolUntil: 0, goodSince: 0, video: null, id: '' };
  function resetOverloadWindow() {
    overload.at = 0; overload.bad = 0; overload.goodSince = 0;
  }
  function overloadSample(v, now, frames, dropped) {
    overload.at = now; overload.t = v.currentTime; overload.frames = frames; overload.dropped = dropped;
  }
  function overloadCheck(v) {
    var p = document.getElementById('movie_player') || document.querySelector('.html5-video-player');
    if (!p || !v || v.paused || v.ended || v.seeking || isAd()) { resetOverloadWindow(); return; }
    var id = qualityVideoId();
    if (overload.video !== v || overload.id !== id) {
      resetOverloadWindow(); overload.video = v; overload.id = id;
    }
    var cur = '';
    try { if (typeof p.getPlaybackQuality === 'function') cur = p.getPlaybackQuality(); } catch (e) {}
    var h = qualityHeight[cur] || 0;
    var now = Date.now(), q = null;
    try { q = typeof v.getVideoPlaybackQuality === 'function' ? v.getVideoPlaybackQuality() : null; } catch (e) {}
    var frames = q ? q.totalVideoFrames : 0, dropped = q ? q.droppedVideoFrames : 0;
    // Decoder replacement/seek resets counters; never interpret that as overload.
    if (frames < overload.frames || dropped < overload.dropped || v.currentTime < overload.t - 0.5) resetOverloadWindow();
    if (!overload.at) { overloadSample(v, now, frames, dropped); return; }
    if (now - overload.at < OVERLOAD_WINDOW_MS) return;
    var ahead = 0;
    try { if (v.buffered && v.buffered.length) ahead = v.buffered.end(v.buffered.length - 1) - v.currentTime; } catch (e) {}
    var moved = v.currentTime - overload.t, df = frames - overload.frames, dd = dropped - overload.dropped;
    var stalled = ahead > 3 && moved < (now - overload.at) / 1000 * 0.25;
    var visible = !A.audioOnly && (!A.isBg || A.inPip || A.isCar);
    var corroborated = typeof v.requestVideoFrameCallback !== 'function' ||
        (perf.confirmedDropSrc === v && perf.confirmedDropId === id && now - perf.confirmedDropAt <= perfState.diagMs * 2 && perf.confirmedDropPct > 50);
    var dropping = visible && corroborated && df > 60 && dd <= df && dd / df > 0.5;
    overloadSample(v, now, frames, dropped);
    if (!stalled && !dropping) {
      overload.bad = 0;
      if (!overload.goodSince) overload.goodSince = now;
      // Conditions improved: allow the next tier again (never above the saved choice).
      if (deviceCapH && now - overload.goodSince >= OVERLOAD_RECOVER_MS && now >= overload.coolUntil) {
        var up = stepUp[deviceCapH];
        deviceCapH = up && up < 4320 ? up : 0;
        overload.goodSince = now; overload.coolUntil = now + OVERLOAD_COOLDOWN_MS;
        console.log('[aay] playback stable: quality limit ' + (deviceCapH ? 'raised to ' + deviceCapH + 'p' : 'removed'));
        applyPreferredQuality();
      }
      return;
    }
    overload.goodSince = 0;
    if (h <= 720 || ++overload.bad < 2 || now < overload.coolUntil) return;
    var lower = stepDown[h] || 720;
    if (deviceCapH && deviceCapH <= lower) return;
    deviceCapH = lower;
    overload.bad = 0; overload.coolUntil = now + OVERLOAD_COOLDOWN_MS;
    // With Android's codec list the menu is already right; a stall (heat, a bad
    // stream) only lowers THIS session, so 8K is offered again next time.
    if (!nativeCaps) try { localStorage.setItem('aay-max-smooth-h', String(lower)); } catch (e) {}
    console.log('[aay] ' + cur + ' overloads this device (' + (stalled ? 'stalled with ' + Math.round(ahead) +
      's buffered' : Math.round(dd * 100 / df) + '% frames dropped') + '): limit now ' + lower + 'p');
    applyPreferredQuality(true);
  }
  A.overloadCheck = overloadCheck;
  // Diagnostics: what actually plays (codec, tier, size, fps), once per change.
  var lastFormat = '';
  function logPlayingFormat(v) {
    var p = document.getElementById('movie_player') || document.querySelector('.html5-video-player');
    if (!p || !v || !v.videoWidth) return;
    var codec = '', fps = '', q = '';
    try { if (typeof p.getPlaybackQuality === 'function') q = p.getPlaybackQuality(); } catch (e) {}
    try {
      var st = typeof p.getStatsForNerds === 'function' ? p.getStatsForNerds() : null;
      if (st) {
        codec = String(st.codecs || '').split('/')[0].trim();
        var m = /@\s*(\d+)/.exec(String(st.resolution || '')); if (m) fps = m[1];
      }
    } catch (e) {}
    var key = qualityVideoId() + '|' + q + '|' + v.videoWidth + 'x' + v.videoHeight + '|' + codec;
    if (key === lastFormat) return;
    lastFormat = key;
    console.log('[aay] playing ' + (q || '?') + ' ' + v.videoWidth + 'x' + v.videoHeight +
      (fps ? '@' + fps : '') + (codec ? ' codec=' + codec : '') +
      ' limit=' + (effectiveCap() || 'none') + (thermalHot ? ' hot' : ''));
  }
  A.logPlayingFormat = logPlayingFormat;
  /* Auto asks YouTube for every tier, and then YouTube no longer looks at the size of the picture: on a car
   * screen 613 pixels high, and for a song nobody watches, it went up to 4K. So Auto ends in the car at the
   * first tier that fills the screen, 720p at least. Music mode keeps the same limit, because another one
   * would load the stream again on the way there and back. */
  function carSound() { return A.audioOnly && !A.backgroundAudioMode; }
  function carCeiling() {
    if (!A.isCar && !carSound()) return '';
    var side = Math.min(window.innerWidth || 0, window.innerHeight || 0) * (window.devicePixelRatio || 1);
    for (var i = qualityOrder.indexOf('hd720'); i < qualityOrder.length; i++)
      if (qualityHeight[qualityOrder[i]] >= side) return qualityOrder[i];
    return '';
  }
  /* On the phone's own screen the same: without a limit Auto went up to 4K for the small window, the sound had to
   * wait for all of it, and stopped in the background (seen on a phone, Dec 30, 2026). It ends at the tier that about
   * fills the screen, and at 1080p: the small window can't show more, so a larger one had to be loaded anew there.
   * More than that is a choice in the quality menu. */
  function phoneCeiling() {
    if (A.isCar || carSound()) return '';
    var s = window.screen, side = s ? Math.min(s.width || 0, s.height || 0) * (window.devicePixelRatio || 1) : 0;
    return side > 0 && side * 0.8 <= 720 ? 'hd720' : 'hd1080';
  }
  function desiredQuality() {
    if (songWanted()) return SONG_TIERS[songFloor];
    if (bgSaverActive()) return BG_SAVER_QUALITY;
    var q = capForDevice(savedQuality());
    var most = savedQuality() === 'auto' ? carCeiling() || phoneCeiling() : '';
    if (most && (q === 'auto' || qualityOrder.indexOf(q) > qualityOrder.indexOf(most))) q = most;
    if ((A.inPip || A.isMini) && (q === 'auto' || qualityOrder.indexOf(q) > qualityOrder.indexOf(PIP_MAX_QUALITY)))
      return PIP_MAX_QUALITY;
    return q;
  }
  /* A video may not offer the saved tier (e.g. 4K saved, video only has 1080p).
   * Use the best tier at or below it, else the lowest above it. The saved
   * preference itself is unchanged, so the next 4K video gets 4K again. */
  // While a stream loads YouTube may name fewer, and in a second one more: that made two changes of one (seen in a car).
  var offers = { id: '', levels: [] };
  function inResponse(p, id) {
    try {
      var r = p.getPlayerResponse();
      return r.videoDetails.videoId !== id ? [] : r.streamingData.adaptiveFormats.map(function (f) { return f.quality; });
    } catch (e) { return []; }
  }
  function availableQuality(p, want) {
    if (want === 'auto') return want;
    var levels = [], id = qualityVideoId();
    try { if (typeof p.getAvailableQualityLevels === 'function') levels = p.getAvailableQualityLevels() || []; } catch (e) {}
    if (levels.length && levels.indexOf(want) < 0) levels = levels.concat(inResponse(p, id));
    levels = levels.filter(function (q) { return qualityOrder.indexOf(q) >= 0; });
    if (offers.id !== id) offers = { id: id, levels: [] };
    levels.forEach(function (q) { if (offers.levels.indexOf(q) < 0) offers.levels.push(q); });
    levels = offers.levels;
    if (!levels.length || levels.indexOf(want) >= 0) return want;
    var w = qualityOrder.indexOf(want), below = '';
    levels.forEach(function (q) {
      var i = qualityOrder.indexOf(q);
      if (i <= w && (!below || i > qualityOrder.indexOf(below))) below = q;
    });
    // Never choose a tier ABOVE the stored maximum just because a video lacks
    // an exact match. The lowest available stream is a YouTube fallback only.
    return below || 'tiny';
  }
  /* Another quality is another stream: YouTube loads it from scratch, and the sound stops for up to two
   * seconds. So while a video is heard, the app changes nothing by itself: not for a small window, the
   * background, the way back or a cooler phone. The next video, or this one once it is paused, gets it.
   * [now] is for the user's own choice and for a picture that this phone can't play or show. */
  var qualityWaits = '', songRetry = 0;
  function heard(v, id) {
    if (!v || v.ended) return false;
    if (loudNow) return false; // another page is heard: this one may load what it wants
    // A pause nobody asked for (a resize, another app's sound) ends by itself: it must not end in a reload.
    if (v.paused && (PAUSED || bgWatch.explicitPause || !bgWatch.wanted)) return false;
    var asked = qualityApply.last.indexOf(id + ':') === 0;
    if (stream.video !== v) return asked;
    // It made no sound yet, or has just begun and YouTube's player was not ready to be asked before.
    return !!stream.playingAt && (asked || Date.now() - stream.playingAt > 1500);
  }
  function blackInSmallWindow(p) {
    try { return (A.inPip || A.isMini) && !A.isCar && qualityHeight[p.getPlaybackQuality()] > 1080; } catch (e) { return false; }
  }
  /** Back from song mode it waits only until enough is loaded, and asks again for as long as somebody looks. */
  function askAgain() {
    if (!pageHidden() && !songRetry) songRetry = setInterval(function () {
      if (pictureOwed(ytPlayer(), qualityVideoId())) return applyPreferredQuality();
      clearInterval(songRetry); songRetry = 0;
    }, 2000);
  }
  function applyPreferredQuality(now) {
    if (BROWSE) return;
    // Capture the visible edge before calculating pictureOwed or creating a visual guard.
    // Native visibility messages can arrive before the DOM observer runs.
    seenChanged();
    var p = document.getElementById('movie_player') || document.querySelector('.html5-video-player');
    if (!p) return;
    // Preserve the already buffered stream while the renderer is detached. Only a video that was
    // asked nothing yet gets the limit of Auto, as it loads.
    var small = songWanted(), qualityId = qualityVideoId();
    syncSongBudget(qualityId);
    var owed = pictureOwed(p, qualityId);
    var visual = window.__aayCover;
    if (song.changing && visual && visual.loading && song.changing.small !== small) {
      // The original player still owns the sound. No need to fade to a copy or reload.
      song.changing.cancelled = true;
      visual.stop('visibility reversed before quality change', true);
    }
    if (song.imageId && song.imageId !== qualityId) { song.image = null; song.imageId = ''; }
    if (small) {
      if (visual && visual.endSharpLook) visual.endSharpLook();
      readyForLook();
    }
    if (owed && visual && visual.showSharpLook && qualityHeight[owed] > SONG_MOST_H) {
      var look = sharpLookOptions(qualityId, owed);
      visual.showSharpLook(getVideo, look, look.same);
    }
    if (carSound() && !small && !owed && (savedQuality() !== 'auto' || qualityApply.last.indexOf(qualityVideoId() + ':') === 0)) return;
    var chosen = owed || availableQuality(p, desiredQuality());
    if (!small && !owed && visual && visual.endSharpLook && chosen !== 'auto' &&
        (qualityHeight[chosen] || 0) <= SONG_MOST_H) visual.endSharpLook();
    // Each video uses its highest available tier at or below the saved
    // maximum. Only Auto is adaptive, including under temporary device/PiP
    // ceilings. A lower-res video must never change the persisted maximum.
    var adaptive = savedQuality() === 'auto' && !bgSaverActive() && !small && !owed;
    var low = adaptive ? 'tiny' : chosen;
    var high = adaptive ? (chosen === 'auto' ? 'highres' : chosen) : chosen;
    var key = qualityId + ':' + low + '-' + high;
    if (owed) askAgain();
    // A visual guard may still await fresh frames after the label already
    // changed. Do not reload an already requested/decoded tier just to
    // accelerate the reveal. Explicit quality or actual unavailable tiers
    // continue to use the existing preference/availability rules.
    var currentPicture = getVideo(), owedHeight = qualityHeight[owed] || 0;
    if (owed && !isSmall() && currentPicture && qualityApply.key === key &&
        (qualityHeight[qualityNow(p)] || 0) >= owedHeight && pictureSizeReady(currentPicture, owedHeight)) return;
    // Asked for by name already, and still small: YouTube did not take it. Not without end, a video may have no more.
    if (owed && qualityApply.key === key && Date.now() - song.triedAt > 8000 && song.tries < 4) { song.tries++; song.triedAt = Date.now(); qualityApply.key = ''; }
    // What a video has to offer changes while its new stream loads, what the user wants does not: once is enough.
    if (!now && !owed && !small && !adaptive && qualityId && song.lifted === qualityId && song.wish === desiredQuality() && Date.now() - song.triedAt < 15000) return;
    if (qualityApply.player === p && qualityApply.key === key) return;
    var activeVideo = getVideo();
    // Back in its own quality, Auto may choose again. That loads nothing anew: what plays is within the range.
    var eased = adaptive && qualityId && song.lifted === qualityId && qualityHeight[qualityNow(p)] > SONG_MOST_H &&
      (chosen === 'auto' || qualityHeight[qualityNow(p)] <= qualityHeight[chosen]);
    if (now !== true && !eased && heard(activeVideo, qualityId) && !blackInSmallWindow(p)) {
      if ((small || owed) && changeCovered(key, chosen)) return;
      if (qualityWaits !== key) console.log('[aay] quality ' + chosen + ' waits for ' +
        (owed ? 'enough sound to carry over, a pause or the next video' : 'a pause or the next video'));
      qualityWaits = key;
      return;
    }
    qualityWaits = '';
    // Any automatic tier change on a playing video swaps YouTube's source: the brief pause and
    // our own audio tail must not pass for another app's media (mini player, full, background).
    if (qualityId && qualityApply.last.indexOf(qualityId + ':') === 0 &&
        qualityApply.last !== key && activeVideo && !activeVideo.paused && !activeVideo.ended) {
      qualityReload = { id: qualityId, until: Date.now() + 12000, observed: false };
    }
    try {
      if (activeVideo && !activeVideo.paused && typeof p.getPlaybackQuality === 'function')
        console.log('[aay] quality asked while playing: ' + chosen + ' was ' + p.getPlaybackQuality());
      if (typeof p.setPlaybackQualityRange === 'function') {
        p.setPlaybackQualityRange(low, high);
      } else if (typeof p.setPlaybackQuality === 'function') {
        p.setPlaybackQuality(chosen === 'auto' ? 'default' : chosen);
      } else return; // YouTube's API is not ready; the next DOM tick will retry.
      qualityApply.player = p;
      qualityApply.key = key;
      qualityApply.at = Date.now();
      if (small) { song.key = key; song.made = qualityId; song.tries = 0; }
      if (small || eased) song.lifted = '';
      if (owed) { song.lifted = qualityId; song.wish = desiredQuality(); song.triedAt = Date.now(); }
      var appliedAt = qualityApply.at;
      // Record actual vs requested quality for diagnosis, without forcing more
      // source changes when the server/device cannot serve the requested tier.
      later(function () {
        try {
          if (qualityApply.player === p && qualityApply.key === key && qualityApply.at === appliedAt && typeof p.getPlaybackQuality === 'function')
            console.log('[aay] quality requested=' + chosen + ' actual=' + p.getPlaybackQuality());
        } catch (e) {}
      }, 1500);
      if (qualityApply.last !== key) {
        qualityApply.last = key;
        console.log('[aay] preferred video quality=' + chosen +
          ' (video=' + qualityVideoId() + ')');
      }
    } catch (e) {
      // Player API is private/unstable; never interrupt playback when unavailable.
    }
  }
  A.applyQuality = function () { applyPreferredQuality(); };
  // YouTube often starts a video at 480p although 720p was asked for. Asking again loads the stream
  // anew, which nobody hears while the video is paused on purpose. Once per video.
  var sharpened = '';
  function sharpen() {
    var v = getVideo(), p = ytPlayer(), id = qualityVideoId();
    if (BROWSE || A.isBg || A.inPip || A.isMini || A.isCar || !v || !v.paused || v.ended || !PAUSED || !id || sharpened === id ||
        !p || typeof p.getPlaybackQuality !== 'function' || isAd()) return;
    var chosen = availableQuality(p, desiredQuality()), actual = '';
    try { actual = p.getPlaybackQuality(); } catch (e) {}
    if (chosen === 'auto' || qualityOrder.indexOf(actual) < 0 || actual === chosen) return;
    sharpened = id;
    qualityApply.key = '';
    console.log('[aay] paused: quality ' + actual + ' becomes ' + chosen);
    applyPreferredQuality();
  }
  window.addEventListener('pause', function (e) {
    if (e.target === getVideo()) later(sharpen, 600);
  }, true);
  function menuQuality(text) {
    var label = String(text || '').replace(/\s+/g, ' ').trim();
    // A parent settings row such as "Quality 720p" is not a resolution pick.
    if (/quality/i.test(label) || label.length > 64) return null;
    if (/^auto(?:\s*\([^)]*\))?$/i.test(label)) return 'auto';
    // Mobile YouTube uses labels such as "1080p60", "1080p HDR", "2160p (4K)" and
    // "1080p Premium" / "Enhanced bitrate"; nested text or badges can add whitespace.
    var m = /^(144|240|360|480|720|1080|1440|2160|4320)p(?:\s*(?:24|25|30|50|60|120|fps|hdr|hd|4k|8k|premium|enhanced|bitrate|\([^)]*\)))*$/i.exec(label);
    return m ? qualityLabels[m[1]] : null;
  }
  // One place that records the user's resolution choice (menu, bottom sheet,
  // YouTube's own saved pick, or a player change right after a tap).
  function adoptUserQuality(q, source) {
    if (!q || BROWSE) return;
    var changed = CFG.preferredQuality !== q;
    CFG.preferredQuality = q;
    writeYouTubeQuality(q);
    if (N && typeof N.quality === 'function') { // explicit pick: always persisted natively
      try { N.quality(q, BRIDGE_TOKEN); } catch (e) {}
    }
    // Log every explicit choice, including picking the same resolution again.
    console.log('[aay] user selected video quality=' + q + ' (' + source + ')');
    // Smooth switch: YouTube performs the change itself and keeps playing from its
    // buffer. Only lock the range if it did not land on the chosen tier.
    later(function () {
      var p = document.getElementById('movie_player') || document.querySelector('.html5-video-player');
      var current = '';
      try { if (p && typeof p.getPlaybackQuality === 'function') current = p.getPlaybackQuality(); } catch (e) {}
      if (p && q !== 'auto' && current === q && !bgSaverActive()) {
        qualityApply.player = p;
        qualityApply.key = qualityVideoId() + ':' + q + '-' + q;
        qualityApply.last = qualityApply.key;
        qualityApply.at = Date.now();
        console.log('[aay] quality ' + q + ' applied by YouTube; no re-force');
        return;
      }
      qualityApply.key = '';
      applyPreferredQuality(true);
    }, 1500);
  }
  A.adoptUserQuality = adoptUserQuality;
  // The mobile watch page uses ytm-menu-item and yt-list-item variants;
  // restricting to ytm-select-menu-item-renderer silently lost preferences.
  var QUALITY_MENU = '.ytp-quality-menu .ytp-menuitem, .ytp-settings-menu .ytp-menuitem,' +
    'ytm-select-menu-item-renderer, ytm-menu-service-item-renderer,' +
    'ytm-menu-item, ytm-sheet-item, ytm-list-item-renderer,' +
    '[role="menuitemradio"], [role="option"]';
  var SHEET = '#bottom-sheet, ytm-bottom-sheet-renderer, bottom-sheet-container, ' +
    'ytm-bottom-sheet-layout, [role="dialog"], .bottom-sheet-layout';
  var PLAYER_SETTINGS = 'button.player-settings-icon, .player-settings-icon, ' +
    '.ytp-settings-button, [aria-label="Settings"]';
  var qualityMenuOpenedAt = 0, qualityMenuOpenedVideo = '';
  function recentSettingsTap() {
    return qualityMenuOpenedAt && Date.now() - qualityMenuOpenedAt < 7000 &&
      qualityMenuOpenedVideo === qualityVideoId();
  }
  function qualityFromTap(target) {
    var item = target.closest(QUALITY_MENU);
    if (item) {
      var q0 = menuQuality(item.textContent);
      if (!q0 && item.getAttribute) q0 = menuQuality(item.getAttribute('aria-label'));
      if (!q0 && target !== item) q0 = menuQuality(target.textContent);
      if (q0) return q0;
    }
    // New mobile bottom sheet: plain divs. Walk up a few levels inside the sheet.
    if (!target.closest(SHEET) && !recentSettingsTap()) return null;
    for (var el = target, i = 0; el && i < 5; el = el.parentElement, i++) {
      var q = menuQuality(el.textContent || (el.getAttribute && el.getAttribute('aria-label')));
      if (q) return q;
      if (el.matches && el.matches(SHEET)) break;
    }
    return null;
  }
  var SPEED_MENU = '.ytp-playback-speed-menu,[data-panel="playback-speed"],[aria-label="Playback speed" i]';
  var SPEED_ITEM = '.ytp-menuitem,ytm-select-menu-item-renderer,ytm-menu-item,ytm-sheet-item,' +
    'ytm-list-item-renderer,yt-list-item,[role="menuitemradio"],[role="option"],[role="radio"],button,[role="button"]';
  var speedMenuChoice = null;
  function rememberChosenSpeed(event, target) {
    if (event.isTrusted !== true || !CFG.rememberSpeed || isAd()) return;
    var id = qualityVideoId(), video = getVideo(), item = target.closest(SPEED_ITEM);
    if (!id || !video || video.duration === Infinity) return;
    if (target.closest(PLAYER_SETTINGS)) { speedMenuChoice = null; return; }
    if (target.closest('[disabled],[aria-disabled="true"]')) return;
    var label = (item || target).getAttribute && (item || target).getAttribute('aria-label');
    var title = String((item || target).textContent || '').trim();
    if (recentSettingsTap() && (/^playback speed(?:\b|$)/i.test(label || '') ||
        /^playback speed(?:\b|$)/i.test(title))) {
      speedMenuChoice = { id: id, video: video, until: Date.now() + 15000 };
      return;
    }
    var anchored = speedMenuChoice && speedMenuChoice.id === id && speedMenuChoice.video === video &&
      Date.now() <= speedMenuChoice.until;
    if (!item || (!target.closest(SPEED_MENU) && !(anchored && target.closest(SHEET)))) return;
    function exactRate(value) {
      value = String(value || '').trim();
      if (/^normal(?: speed)?$/i.test(value)) return 1;
      var match = /^(0[.,](?:5|75)|1(?:[.,](?:0|25|5|75))?|2(?:[.,]0)?)(?:\s*[x×])?$/i.exec(value);
      return match ? Number(match[1].replace(',', '.')) : 0;
    }
    var rate = exactRate(label) || exactRate(title);
    if (!rate) return;
    speedMenuChoice = null;
    if (Math.abs(rate - (Number(CFG.speed) || 1)) < 0.01) return;
    // Capture runs before the menu's own handler; do not let a concurrent
    // preference apply restore the old speed while the choice is being made.
    CFG.speed = rate;
    try { if (N && typeof N.speed === 'function') N.speed(rate, BRIDGE_TOKEN); } catch (err) {}
  }
  document.addEventListener('click', function (event) {
    if (BROWSE || !event.target || !event.target.closest) return;
    var target = event.target;
    if (carOn && event.isTrusted === true) {
      if (target.closest(PLAYER_SETTINGS)) {
        carMenuVideo = getVideo();
        carGuard(carMenuVideo);
      } else if (carMenuVideo && !target.closest(MOBILE_PLAYER_SHEET) && !target.closest('.ytp-popup')) {
        carMenuVideo = null;
        carGuard(getVideo());
      }
    }
    rememberChosenSpeed(event, target);
    var q = qualityFromTap(target);
    if (target.closest(PLAYER_SETTINGS) && !q) {
      if (event.isTrusted !== false) {
        qualityMenuOpenedAt = Date.now();
        qualityMenuOpenedVideo = qualityVideoId();
        A.qualityTapChoice = '';
      }
      return; // opening Settings is not itself a quality selection
    }
    var inQualityMenu = !!target.closest(QUALITY_MENU) || !!target.closest(SHEET);
    if (!inQualityMenu && (!recentSettingsTap() || !q)) return;
    if (event.isTrusted !== false) {
      A.qualityTapAt = Date.now();
      A.qualityTapVideo = qualityVideoId();
    }
    if (q && event.isTrusted !== false) {
      A.qualityTapChoice = q; // only a specific choice can update saved max
      adoptUserQuality(q, 'menu');
      qualityMenuOpenedAt = 0; // do not treat later unrelated taps as quality picks
    }
  }, true);
  // A reload of the same video (new source, same player and id) must get the saved
  // quality again before it buffers; otherwise YouTube may pick 4K on its own.
  function adoptQualityAfterTap(tapAt, tapVideo) {
    if (A.qualityTapAt !== tapAt || qualityVideoId() !== tapVideo) return; // newer tap / other video
    if (bgSaverActive() || A.inPip || A.isMini) return;             // our caps, not a pick
    var p = document.getElementById('movie_player') || document.querySelector('.html5-video-player');
    var current = '';
    try { if (p && typeof p.getPlaybackQuality === 'function') current = p.getPlaybackQuality(); } catch (e) {}
    if (!qualityHeight[current] || current === savedQuality()) return;
    // A quality change observed after a settings tap is not proof of intent:
    // ABR/YouTube can lower the actual tier at that moment. Only an exact
    // menu choice or YouTube's own explicit preference write can change max.
    console.log('[aay] observed quality=' + current + ' after tap; saved maximum=' +
      savedQuality() + ' unchanged');
  }
  ['emptied', 'loadstart'].forEach(function (type) {
    document.addEventListener(type, function (e) {
      if (!e.target || e.target.tagName !== 'VIDEO') return;
      if (type === 'loadstart') perf.sourceLoads++; // resource reset proxy, NOT codec instantiation
      // Our own range change also reloads the source: never re-apply in a loop.
      if (Date.now() - qualityApply.at < 3000) return;
      // A reload right after the user's own tap on the same video is THEIR quality
      // change (any menu layout): adopt it instead of forcing the old saved tier.
      var tapVideo = A.qualityTapVideo || '';
      if (A.qualityTapAt && Date.now() - A.qualityTapAt < 5000 && tapVideo && tapVideo === qualityVideoId()) {
        var at = A.qualityTapAt;
        later(function () { adoptQualityAfterTap(at, tapVideo); }, 1800);
        return;
      }
      qualityApply.key = '';
      applyPreferredQuality();
    }, true);
  });

  A.setBg = function (on, screenOff) {
    if (!on) restEnds('back');
    var wasBg = A.isBg;
    A.isBg = !!on;
    if (!A.isBg && wasBg) {
      startPhoneReturn();
      checkAfterReturn();
    }
    if (A.isBg) phoneReturn = null;
    if (A.isBg && !wasBg) {
      closeMenuForTransition();
      bgSaver.since = Date.now();
      bgSaver.screenOff = !!screenOff;
    } else if (!A.isBg) {
      bgSaver.since = 0;
    }
    var waking = song.screenOff && !screenOff;
    song.screenOff = !!screenOff;
    if (A.isBg && song.screenOff) { song.warmId = ''; song.warmUntil = 0; stopSongStandby(); }
    if (A.isBg && waking) {
      song.warmStarted = false;
      if (isSmall()) warmPhoneReturn(qualityVideoId());
    }
    applyPreferredQuality();
    refreshPageObserver();
    // Catch up with the DOM once when returning to the foreground.
    if (wasBg && !A.isBg) schedTick();
  };

})();

