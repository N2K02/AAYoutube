// Does it work with YouTube's own mobile page? One public video, played like a visitor does. If YouTube asks
// for a sign-in or a check, that is the end of it.
import fs from 'node:fs'; import { spawn } from 'node:child_process'; import { chromium, devices } from 'playwright-core';
const env = { ...process.env, PULSE_SINK: 'real' };
const old = process.argv[2] === 'old', dir = old ? '.github/probe/old-' : 'app/src/main/assets/';
const say = (...x) => console.log(old ? 'OLD' : 'NEW', ...x);
const b = await chromium.launch({ channel: 'chrome', headless: false, ignoreDefaultArgs: ['--mute-audio'], env, args: ['--autoplay-policy=no-user-gesture-required'] });
const { defaultBrowserType, ...pixel } = devices['Pixel 7'];
const g = await (await b.newContext({ ...pixel, locale: 'en-US' })).newPage(), t0 = Date.now(), at = () => ((Date.now() - t0) / 1000).toFixed(2);
g.on('console', m => /^\[aay\]/.test(m.text()) && say(at(), m.text()));
await g.addInitScript(() => { window.__AAY_CFG = { backgroundPlay: true, blockAds: false, sponsorBlock: false, returnDislike: false, preferredQuality: 'auto', autoContinue: true };
  window.AAYNative = { state() {}, perf() {}, account() {} };
  window.workers = 0; const add = MediaSource.prototype.addSourceBuffer; MediaSource.prototype.addSourceBuffer = function (t) { window.audioType = (window.audioType || '') + '|' + t; return add.apply(this, arguments); }; const W = window.Worker; if (W) window.Worker = class extends W { constructor(...a) { super(...a); window.workers++; } }; });
await g.addInitScript({ path: dir + 'cover.js' }); await g.addInitScript({ path: dir + 'aay.js' });
const rec = spawn('parec', ['-d', 'real.monitor', '--format=s16le', '--rate=48000', '--channels=1', '--latency-msec=20']), out = fs.createWriteStream((old ? 'realold' : 'real') + '.raw'); rec.stdout.pipe(out); const began = Date.now();
await g.goto('https://m.youtube.com/watch?v=dQw4w9WgXcQ');
const look = () => g.evaluate(() => { const v = document.querySelector('video'), p = document.getElementById('movie_player'); let s = {}; try { s = p.getStatsForNerds(); } catch (e) { s = { codecs: 'no stats ' + e.message }; }
  let status = ''; try { const r = p.getPlayerResponse(); status = r.playabilityStatus.status + ' ' + (r.playabilityStatus.reason || ''); } catch (e) { status = String(e.message); }
  let levels = ''; try { levels = p.getAvailableQualityLevels().join(','); } catch (e) {}
  return { status, src: v && v.currentSrc.slice(0, 30), at: v && +v.currentTime.toFixed(2), paused: v && v.paused, ahead: v && v.buffered.length ? +(v.buffered.end(v.buffered.length - 1) - v.currentTime).toFixed(1) : 0, size: v && v.videoWidth + 'x' + v.videoHeight,
    kbps: v && window.__aayCover.soundRate(v), type: window.audioType, quality: p && p.getPlaybackQuality && p.getPlaybackQuality(), levels, ad: !!document.querySelector('.ad-showing'), cover: v && window.__aayCover.ready(v), workers: window.workers }; });
await g.waitForTimeout(8000); let s = await look(); say(at(), JSON.stringify(s));
if (s.paused && /^OK/.test(s.status)) { await g.evaluate(() => document.getElementById('movie_player').playVideo && document.getElementById('movie_player').playVideo()); }
await g.waitForTimeout(12000); s = await look(); say(at(), JSON.stringify(s));
await g.screenshot({ path: 'real.png' });
// A small window, then the background, while the picture is large. Then nothing arrives any more.
if (/^OK/.test(s.status) && !s.paused) {
  await g.evaluate(() => { __aay.pip(true); }); await g.waitForTimeout(2500); say(at(), 'small window', JSON.stringify(await look()));
  await g.evaluate(() => { __aay.pip(false); __aay.setBg(true, false); __aay.audioMode(false, true); setTimeout(() => __aay.songMode(true), 4000); });
  await g.waitForTimeout(5000); say(at(), 'background', JSON.stringify(await look()));
  let held = 0; await g.route(/videoplayback/, () => { held++; }); say(at(), 'requests hang from now on');
  for (let i = 0; i < 9; i++) { await g.waitForTimeout(4000); say(at(), 'held=' + held, JSON.stringify(await look())); }
  await g.unroute(/videoplayback/); say(at(), 'the network answers new requests again');
  for (let i = 0; i < 12; i++) { await g.waitForTimeout(4000); say(at(), JSON.stringify(await look())); }
  say(at(), 'comes back'); await g.evaluate(() => { __aay.setBg(false); __aay.audioMode(false, false); __aay.songMode(false); });
  for (let i = 0; i < 8; i++) { await g.waitForTimeout(4000); say(at(), 'full', JSON.stringify(await look())); }
}
rec.kill(); await b.close(); out.end();
