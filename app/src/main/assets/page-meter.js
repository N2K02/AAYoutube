/*
 * Experimental builds only, before aay.js: which part of YouTube's own page keeps working when nobody
 * sees it. A minute after the page was hidden, and every five minutes from then on, it listens for
 * ten seconds and writes a few log lines. The rest of the time everything passes straight through.
 */
(function () {
  'use strict';
  if (window.top !== window.self || window.__aayMeter) return;
  if (!/(^|\.)youtube\.com$/.test(location.hostname)) return;
  var LISTEN_MS = 10000, BUSY_MS = 1500, FIRST_MS = 60000, SECOND_MS = 45000, AGAIN_MS = 300000, LINES = 8;
  var now = performance.now.bind(performance), timeout = window.setTimeout.bind(window);
  var hiddenNow = Object.getOwnPropertyDescriptor(Document.prototype, 'hidden');
  var items = null, depth = 0, kinds = typeof WeakMap === 'function' ? new WeakMap() : null;

  function note(key, ms, sample) {
    var item = items[key] || (items[key] = { key: key, count: 0, ms: 0, from: '' });
    item.count++;
    item.ms += ms;
    if (sample && !item.from) item.from = sample;
  }
  // Where the caller is in YouTube's script: "name file:line:column", without the address.
  function caller() {
    return String(new Error().stack || '').split('\n').slice(3, 6).map(function (line) {
      var m = /at (?:(.*?) \()?.*?([\w.-]*):(\d+):(\d+)\)?$/.exec(line.trim());
      return m ? (m[1] || '') + ' ' + m[2] + ':' + m[3] + ':' + m[4] : '';
    }).join(' < ').slice(0, 170);
  }
  function measured(key, fn, self, args, from) {
    if (!items || depth) return fn.apply(self, args);
    var start = now();
    depth++;
    try { return fn.apply(self, args); } finally { depth--; if (items) note(key, now() - start, from); }
  }
  ['setTimeout', 'setInterval', 'requestAnimationFrame', 'requestIdleCallback'].forEach(function (name) {
    var real = window[name];
    if (typeof real !== 'function') return;
    window[name] = function (fn, ms) {
      if (typeof fn !== 'function') return real.apply(window, arguments);
      var args = Array.prototype.slice.call(arguments);
      var key = name + ' ' + (typeof ms === 'number' ? Math.round(ms) : 0);
      var from = name === 'setInterval' || items && !(items[key] && items[key].from) ? caller() : '';
      args[0] = function () { return measured(key, fn, this, arguments, from); };
      return real.apply(window, args);
    };
  });
  // The video reports its position several times a second, and every listener of the page runs then.
  try {
    var media = HTMLMediaElement.prototype, add = media.addEventListener, drop = media.removeEventListener;
    var wrap = function (type, fn) {
      if (typeof fn !== 'function' || !kinds) return fn;
      var known = kinds.get(fn);
      if (!known) kinds.set(fn, known = {});
      return known[type] || (known[type] = function () { return measured('video ' + type, fn, this, arguments, ''); });
    };
    media.addEventListener = function (type, fn, options) { return add.call(this, type, wrap(type, fn), options); };
    media.removeEventListener = function (type, fn, options) { return drop.call(this, type, wrap(type, fn), options); };
  } catch (e) {}
  // Streams: how much is loaded, and of what.
  try {
    var source = MediaSource.prototype.addSourceBuffer, append = SourceBuffer.prototype.appendBuffer;
    MediaSource.prototype.addSourceBuffer = function (type) {
      var buffer = source.apply(this, arguments);
      if (kinds) kinds.set(buffer, String(type).split(';')[0]);
      return buffer;
    };
    SourceBuffer.prototype.appendBuffer = function (data) {
      var key = 'append ' + (kinds && kinds.get(this) || 'data');
      if (items) { note(key, 0); items[key].bytes = (items[key].bytes || 0) + (data.byteLength || 0); }
      return measured(key, append, this, arguments, '');
    };
  } catch (e) {}
  // How much of the time the page's thread is taken, whoever takes it.
  function busy(done) {
    var channel = new MessageChannel(), start = now(), last = start, taken = 0, pieces = 0;
    channel.port1.onmessage = function () {
      var t = now();
      if (t - last > 0.5) { taken += t - last; pieces++; }
      last = t;
      if (t - start < BUSY_MS) channel.port2.postMessage(0);
      else { channel.port1.close(); done(Math.round(taken * 100 / (t - start)), pieces); }
    };
    channel.port2.postMessage(0);
  }
  function unseen() { try { return hiddenNow.get.call(document); } catch (e) { return false; } }
  function listen(done) {
    items = {};
    var start = now();
    timeout(function () {
      var span = now() - start, all = items;
      items = null;
      var list = Object.keys(all).map(function (key) { return all[key]; }).sort(function (a, b) { return b.ms - a.ms || b.count - a.count; });
      var total = list.reduce(function (sum, item) { return sum + item.ms; }, 0);
      busy(function (percent, pieces) {
        console.log('[aay] page work: ' + Math.round(total / span * 1000) + ' ms/s in ' + list.length + ' kinds, thread busy ' +
          percent + '% in ' + pieces + ' pieces');
        list.slice(0, LINES).forEach(function (item) {
          console.log('[aay] page work: ' + item.key + ' x' + item.count + ' ' + Math.round(item.ms) + ' ms' +
            (item.bytes ? ' ' + Math.round(item.bytes / 1024) + ' KB' : '') + (item.from ? ' from ' + item.from : ''));
        });
        done();
      });
    }, LISTEN_MS);
  }
  // The first look is at the page as YouTube made it, the second at what the app leaves of it, so one
  // try on a phone shows what the app saves (aay.js, "position once a second").
  var meter = window.__aayMeter = { listen: listen, plain: true };
  var since = 0, last = 0;
  (function look() {
    var t = now();
    if (!unseen()) { since = last = 0; meter.plain = true; }
    else if (!since) since = t;
    if (since && t - since >= FIRST_MS && (!last || t - last >= (meter.plain ? 0 : meter.again ? AGAIN_MS : SECOND_MS))) {
      meter.again = !!last;
      last = t;
      console.log('[aay] page work ' + (meter.plain ? 'without' : 'with') + ' the app\'s saving');
      listen(function () { meter.plain = false; timeout(look, 5000); });
    } else timeout(look, 5000);
  })();
})();
