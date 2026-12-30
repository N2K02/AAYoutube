// What is seen when somebody comes back to the video: YouTube's own page, filmed. "old" is test version 9.
import { chromium, devices } from 'playwright-core'; import { execFileSync } from 'node:child_process'; import fs from 'node:fs';
const old = process.argv[2] === 'old', dir = old ? '.github/probe/old-' : 'app/src/main/assets/', say = (...x) => console.log(old ? 'V9 ' : 'NEW', ...x);
const b = await chromium.launch({ channel: 'chrome', headless: false, args: ['--autoplay-policy=no-user-gesture-required'] });
const { defaultBrowserType, ...pixel } = devices['Pixel 7'];
const g = await (await b.newContext({ ...pixel, deviceScaleFactor: 1, locale: 'en-US' })).newPage(), t0 = Date.now(), at = () => ((Date.now() - t0) / 1000).toFixed(1);
g.on('console', m => /sound cover|copy waits|transition|quality asked|picture|song mode|pageerror/.test(m.text()) && say(at(), m.text().slice(0, 170)));
g.on('pageerror', e => say('ERROR', String(e).slice(0, 200)));
await g.addInitScript(() => { window.__AAY_CFG = { backgroundPlay: true, blockAds: false, sponsorBlock: false, returnDislike: false, preferredQuality: 'auto', autoContinue: true };
  window.AAYNative = { state() {}, perf() {}, account() {} }; });
await g.addInitScript({ path: dir + 'cover.js' }); await g.addInitScript({ path: dir + 'aay.js' });
await g.goto('https://m.youtube.com/watch?v=dQw4w9WgXcQ'); await g.waitForTimeout(12000);
await g.evaluate(() => { __aay.car(true); }); await g.waitForTimeout(3000); await g.evaluate(() => { __aay.audioMode(true, false); __aay.car(false); __aay.setBg(true, false); __aay.songMode(true); });
await g.waitForTimeout(22000);
for (const way of ['Music to Video', 'again']) {
  await g.evaluate((car) => { window.seen = []; const start = performance.now();
    window.sampler = setInterval(() => { const v = document.querySelector('video.html5-main-video') || document.querySelector('video'), k = document.querySelector('canvas.aay-still'), s = document.querySelector('[class*=spinner i]');
      const vis = s && s.getBoundingClientRect().width > 0 && getComputedStyle(s).visibility !== 'hidden' && getComputedStyle(s).display !== 'none' && +getComputedStyle(s).opacity > 0;
      seen.push([Math.round(performance.now() - start), k ? +(+getComputedStyle(k).opacity).toFixed(2) : -1, v.readyState, v.seeking ? 1 : 0, +v.currentTime.toFixed(2), v.videoHeight, +(__aayCover.heardAt() || 0).toFixed(2), vis ? 1 : 0]); }, 50);
    window.pressed = performance.now(); console.log('[aay] song mode: PRESSED'); if (__aay.expectLook) __aay.expectLook(); setTimeout(() => { __aay.audioMode(false, false); __aay.car(true); __aay.setBg(false); __aay.songMode(false); }, 500); }, true);
  const shots = [], began = Date.now();
  while (Date.now() - began < 11000) { const clip = await g.evaluate(() => { const r = document.querySelector('video').getBoundingClientRect(); return { x: Math.max(0, r.left), y: Math.max(0, r.top), width: Math.min(innerWidth, Math.max(50, r.width)), height: Math.max(50, Math.min(innerHeight, r.height)) }; });
    const t = Date.now() - began; try { shots.push([t, await g.screenshot({ clip, type: 'png', timeout: 3000 })]); } catch (e) { shots.push([t, null]); } }
  const seen = await g.evaluate(() => { clearInterval(sampler); return seen; });
  let none = 0, sign = 0, last = 0; for (const [t, k, ready, seeking, , , , vis] of seen) { const d = t - last; last = t; if (k <= 0.5 && (ready < 2)) none += d; if (vis) sign += d; }
  say(way + ':', 'no picture', none, 'ms, loading sign', sign, 'ms, canvas from', (seen.find(x => x[1] >= 0) || [])[0], 'to', (seen.filter(x => x[1] >= 0).at(-1) || [])[0], 'heights', [...new Set(seen.map(x => x[5]))].join('>'));
  say(way + ' samples [ms, canvas, ready, seeking, player, height, copy, sign]', JSON.stringify(seen.filter((x, i) => !i || x[1] !== seen[i - 1][1] || x[2] !== seen[i - 1][2] || x[3] !== seen[i - 1][3] || x[5] !== seen[i - 1][5] || x[7] !== seen[i - 1][7]).slice(0, 45)));
  // Light of each picture: 0 is black.
  const light = shots.map(([t, png]) => { if (!png) return [t, -1]; fs.writeFileSync(old ? 'o.png' : 'n.png', png); const raw = execFileSync('ffmpeg', ['-loglevel', 'error', '-i', old ? 'o.png' : 'n.png', '-vf', 'scale=16:9,format=gray', '-f', 'rawvideo', '-']); return [t, Math.round(raw.reduce((x, y) => x + y) / raw.length)]; });
  say(way + ' light', light.map(x => x.join(':')).join(' '));
  await g.evaluate(() => { __aay.audioMode(true, false); __aay.car(false); __aay.setBg(true, false); __aay.songMode(true); }); await g.waitForTimeout(22000);
}
await b.close();
// 1798622610
