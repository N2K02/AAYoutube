// What does YouTube's own player do with a range: does it load anew, does it climb by itself? No app script in the page.
import { chromium, devices } from 'playwright-core';
const b = await chromium.launch({ channel: 'chrome', headless: false, args: ['--autoplay-policy=no-user-gesture-required'] });
const { defaultBrowserType, ...pixel } = devices['Pixel 7'];
const g = await (await b.newContext({ ...pixel, locale: 'en-US' })).newPage(), t0 = Date.now(), at = () => ((Date.now() - t0) / 1000).toFixed(1);
await g.goto('https://m.youtube.com/watch?v=dQw4w9WgXcQ'); await g.waitForTimeout(6000);
await g.evaluate(() => { window.ev = []; for (const t of ['emptied', 'loadstart', 'waiting', 'playing', 'seeking', 'resize']) window.addEventListener(t, e => { if (e.target.tagName === 'VIDEO') ev.push(t + '@' + e.target.currentTime.toFixed(1)); }, true);
  const p = document.getElementById('movie_player'); p.playVideo(); });
const look = () => g.evaluate(() => { const v = document.querySelector('video'), p = document.getElementById('movie_player'); return `${p.getPlaybackQuality()} ${v.videoHeight}p t=${v.currentTime.toFixed(1)} ahead=${v.buffered.length ? (v.buffered.end(v.buffered.length - 1) - v.currentTime).toFixed(1) : 0} ${ev.splice(0).join(' ')}`; });
for (const [low, high] of [['tiny', 'tiny'], ['tiny', 'hd1080'], ['large', 'hd1080'], ['tiny', 'tiny'], ['hd720', 'hd720'], ['tiny', 'hd1080'], ['tiny', 'tiny']]) {
  await g.evaluate(([l, h]) => document.getElementById('movie_player').setPlaybackQualityRange(l, h), [low, high]);
  console.log('RANGE', at(), low, high);
  for (let i = 0; i < 5; i++) { await g.waitForTimeout(i ? 4000 : 500); console.log('RANGE', at(), '  ', await look()); }
}
await b.close();
// 1798616906
