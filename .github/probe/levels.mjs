// What does YouTube's player say a video has, and what happens if more is asked for than it has?
import { chromium, devices } from 'playwright-core';
const b = await chromium.launch({ channel: 'chrome', headless: false, args: ['--autoplay-policy=no-user-gesture-required'] });
const { defaultBrowserType, ...pixel } = devices['Pixel 7'];
for (const id of ['dQw4w9WgXcQ', 'jNQXAC9IVRw', 'fJ9rUzIMcZQ', '9bZkp7q19f0']) {
  const g = await (await b.newContext({ ...pixel, deviceScaleFactor: 1, locale: 'en-US' })).newPage();
  await g.addInitScript(() => { localStorage.setItem('yt-player-quality', JSON.stringify({ data: JSON.stringify({ quality: 144, previousQuality: 144 }), expiration: Date.now() + 1e9, creation: Date.now() })); });
  await g.goto('https://m.youtube.com/watch?v=' + id); 
  const look = () => g.evaluate(() => { const p = document.querySelector('#movie_player'), v = document.querySelector('video'); let f = [], d = [];
    try { f = [...new Set(p.getPlayerResponse().streamingData.adaptiveFormats.filter(x => x.height).map(x => x.height + '/' + x.quality + '/' + x.qualityLabel))]; } catch (e) { f = String(e); }
    try { d = p.getAvailableQualityData().map(x => x.quality + (x.isPlayable ? '' : '!')); } catch (e) { d = String(e); }
    return JSON.stringify({ levels: p.getAvailableQualityLevels(), data: d, now: p.getPlaybackQuality(), h: v.videoHeight, ready: v.readyState, t: v.currentTime, formats: f }); });
  await g.waitForTimeout(7000); console.log('LEV', id, 'start', await look());
  await g.evaluate(() => document.querySelector('#movie_player').setPlaybackQualityRange('tiny', 'tiny')); await g.waitForTimeout(6000); console.log('LEV', id, 'tiny', await look());
  await g.evaluate(() => document.querySelector('#movie_player').setPlaybackQualityRange('hd1080', 'hd1080'));
  for (const ms of [100, 700, 1500, 5000]) { await g.waitForTimeout(ms); console.log('LEV', id, 'asked 1080, +' + ms, await look()); }
  for (const n of ['maxresdefault', 'hq720', 'sddefault', 'hqdefault']) console.log('LEV', id, n, await g.evaluate(async (u) => { const i = new Image(); const t = performance.now(); await new Promise(r => { i.onload = i.onerror = r; i.src = u; }); return i.naturalWidth + 'x' + i.naturalHeight + ' ' + Math.round(performance.now() - t) + ' ms ' + ((performance.getEntriesByName(u)[0] || {}).transferSize); }, `https://i.ytimg.com/vi/${id}/${n}.jpg`));
  await g.close();
}
await b.close();
