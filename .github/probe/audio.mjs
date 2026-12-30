// Does YouTube's own player ever leave the picture out? One public video, played like a visitor does, without our scripts.
// If YouTube asks for a sign-in or a check, that is the end of it.
import { chromium, devices } from 'playwright-core';
const b = await chromium.launch({ channel: 'chrome', headless: false, args: ['--autoplay-policy=no-user-gesture-required'] });
const { defaultBrowserType, ...pixel } = devices['Pixel 7'];
const x = await b.newContext({ ...pixel, locale: 'en-US' }), g = await x.newPage();
await g.addInitScript(() => {
  let unseen = false; // Playwright keeps every page visible: YouTube's code reads these, and hears the event
  for (const [k, on, off] of [['hidden', true, false], ['visibilityState', 'hidden', 'visible']]) Object.defineProperty(document, k, { get: () => unseen ? on : off });
  document.hasFocus = () => !unseen;
  window.hide = () => { unseen = true; document.dispatchEvent(new Event('visibilitychange', { bubbles: true })); window.dispatchEvent(new Event('blur')); };
  window.got = { audio: 0, video: 0, types: {} };
  const add = MediaSource.prototype.addSourceBuffer, kinds = new WeakMap(), append = SourceBuffer.prototype.appendBuffer;
  MediaSource.prototype.addSourceBuffer = function (t) { const s = add.apply(this, arguments); kinds.set(s, /^audio/.test(t) ? 'audio' : 'video'); window.got.types[t] = 1; return s; };
  SourceBuffer.prototype.appendBuffer = function (d) { window.got[kinds.get(this)] += d.byteLength; return append.apply(this, arguments); };
});
await g.goto('https://m.youtube.com/watch?v=dQw4w9WgXcQ');
const look = () => g.evaluate(() => { const v = document.querySelector('video'), p = document.getElementById('movie_player'); let status = '';
  try { const r = p.getPlayerResponse(); status = r.playabilityStatus.status + ' ' + (r.playabilityStatus.reason || ''); } catch (e) { status = String(e); }
  return { status, hidden: document.hidden, at: v && +v.currentTime.toFixed(1), end: v && v.buffered.length ? +v.buffered.end(v.buffered.length - 1).toFixed(1) : 0, paused: v && v.paused, size: v && v.videoWidth + 'x' + v.videoHeight,
    quality: p && p.getPlaybackQuality && p.getPlaybackQuality(), got: { ...window.got, types: Object.keys(window.got.types) } }; });
await g.waitForTimeout(12000); let s = await look(); console.log(JSON.stringify(s));
if (s.paused && /^OK/.test(s.status)) { await g.evaluate(() => document.getElementById('movie_player').playVideo()); await g.waitForTimeout(5000); s = await look(); console.log(JSON.stringify(s)); }
if (/^OK/.test(s.status) && !s.paused) {
  console.log('player', JSON.stringify(await g.evaluate(() => { const p = document.getElementById('movie_player'), r = p.getPlayerResponse(), flags = (window.ytcfg && ytcfg.get('EXPERIMENT_FLAGS')) || {};
    return { levels: p.getAvailableQualityLevels(), methods: Object.keys(p).filter(k => typeof p[k] === 'function' && /audio|video|background|quality/i.test(k)),
      playability: Object.keys(r.playabilityStatus), says: JSON.stringify(r.playabilityStatus).slice(0, 700),
      flags: Object.keys(flags).filter(k => /audio_?only|background/i.test(k)).map(k => k + '=' + flags[k]).slice(0, 40),
      formats: (r.streamingData.adaptiveFormats || []).map(f => f.itag + ' ' + f.mimeType.split(';')[0] + ' ' + (f.qualityLabel || f.audioQuality)).join(', ') }; })));
  const src = await g.evaluate(async () => { const u = window.ytcfg && ytcfg.get('PLAYER_JS_URL') || [...document.scripts].map(s => s.src).find(s => /base\.js|player/.test(s)); if (!u) return 'no script'; const t = await (await fetch(u)).text();
    return u + ' ' + t.length + '\n   ' + [...t.matchAll(/audio_?only|"light"|background_?audio|disable_?video|visibilityState/gi)].slice(0, 25).map(m => t.slice(m.index - 70, m.index + 90).replace(/\s+/g, ' ')).join('\n   '); });
  console.log('code mentions:\n   ' + src);
  await g.evaluate(() => document.getElementById('movie_player').setPlaybackQualityRange('tiny', 'tiny'));
  await g.waitForTimeout(8000); let a = await look(); console.log('144p', JSON.stringify(a));
  await g.waitForTimeout(20000); let c = await look(); console.log('144p, a minute seen', JSON.stringify(c), 'video', c.got.video - a.got.video, 'sound', c.got.audio - a.got.audio, 'for', (c.end - a.end).toFixed(1), 's');
  await g.evaluate(() => window.hide()); await g.waitForTimeout(3000); a = await look(); console.log('the page says it is hidden', JSON.stringify(a));
  if (a.paused) { await g.evaluate(() => document.getElementById('movie_player').playVideo()); }
  await g.waitForTimeout(150000); c = await look(); console.log('144p, unseen', JSON.stringify(c), 'video', c.got.video - a.got.video, 'sound', c.got.audio - a.got.audio, 'for', (c.end - a.end).toFixed(1), 's');
}
await b.close();
