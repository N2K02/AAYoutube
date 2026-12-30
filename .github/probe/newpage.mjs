// The car's new page, on YouTube's own site and a mobile line: which qualities it goes through until it plays. "json": as YouTube itself stores a choice.
import { chromium, devices } from 'playwright-core';
const kind = process.argv[2] || 'plain', dir = 'app/src/main/assets/', say = (...x) => console.log('PAGE ' + kind, ...x);
const b = await chromium.launch({ channel: 'chrome', headless: false, args: ['--autoplay-policy=no-user-gesture-required'] });
const { defaultBrowserType, ...pixel } = devices['Pixel 7'];
const ctx = await b.newContext({ ...pixel, deviceScaleFactor: 1, locale: 'en-US' });
const t0 = Date.now(), at = () => ((Date.now() - t0) / 1000).toFixed(1);
async function open(car, url, quiet) {
  const g = await ctx.newPage(); const cdp = await ctx.newCDPSession(g); await cdp.send('Network.enable');
  await cdp.send('Network.emulateNetworkConditions', { offline: false, latency: 90, downloadThroughput: 6e6 / 8, uploadThroughput: 2e6 / 8 });
  await cdp.send('Emulation.setCPUThrottlingRate', { rate: 3 });
  g.on('console', m => /quality|video (emptied|loadstart|loadedmetadata|resize|waiting|playing)|new stream|sound now|playing /.test(m.text()) && say(at(), car ? 'CAR' : 'OLD', m.text().slice(0, 150)));
  await g.addInitScript(([car, quiet, kind]) => { window.__AAY_CAR = car; window.__AAY_SONG_MODE = !car; window.__AAY_AUDIO_ONLY = false; window.__AAY_QUIET_UNTIL = quiet ? Date.now() + 19000 : 0;
    window.__AAY_CFG = { backgroundPlay: true, blockAds: false, sponsorBlock: false, returnDislike: false, preferredQuality: 'hd720', autoContinue: true };
    window.AAYNative = { state() {}, perf() {}, account() {} };
    if (kind === 'json' && car) { const set = Storage.prototype.setItem; Storage.prototype.setItem = function (k, v) {
      if (k === 'yt-player-quality' && /"data":"hd720"/.test(v)) { const o = JSON.parse(v); o.data = JSON.stringify({ quality: 720, previousQuality: 240 }); v = JSON.stringify(o); } return set.call(this, k, v); }; }
  }, [car, quiet, kind]);
  await g.addInitScript({ path: dir + 'cover.js' }); await g.addInitScript({ path: dir + 'aay.js' });
  await g.goto(url, { waitUntil: 'commit' }); return g;
}
const old = await open(false, 'https://m.youtube.com/watch?v=dQw4w9WgXcQ&aay=1', false); await old.waitForTimeout(25000);
const place = await old.evaluate(() => document.querySelector('video').currentTime);
say(at(), 'the car, old page at', place.toFixed(1), await old.evaluate(() => localStorage.getItem('yt-player-quality')));
const began = Date.now(), car = await open(true, `https://m.youtube.com/watch?v=dQw4w9WgXcQ&t=${Math.floor(place + 4)}s&aay=1`, true);
await car.evaluate(() => { const start = performance.now(); window.seen = []; setInterval(() => { const v = document.querySelector('video'), p = document.getElementById('movie_player'); let q = ''; try { q = p.getPlaybackQuality(); } catch (e) {}
  seen.push([Math.round(performance.now()), q, v ? v.readyState : -1, v ? v.videoHeight : 0, v ? +v.currentTime.toFixed(1) : 0, JSON.stringify(window.__aay.shows())]); }, 100); });
await car.waitForTimeout(16000);
const seen = await car.evaluate(() => seen);
say('samples [ms, quality, ready, height, time, shows]', JSON.stringify(seen.filter((x, i) => !i || x[1] !== seen[i - 1][1] || x[2] !== seen[i - 1][2] || x[3] !== seen[i - 1][3] || Math.abs(x[4] - seen[i - 1][4]) > 1).slice(0, 40)));
await b.close();
