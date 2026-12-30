// A stream that hangs: which way of asking again brings it back, at its place and without another advertisement? No app script.
import { chromium, devices } from 'playwright-core';
const { defaultBrowserType, ...pixel } = devices['Pixel 7'];
const WAYS = {
  nothing: () => {},
  seekTo: (p, v) => p.seekTo(100, true),
  element: (p, v) => { v.currentTime = 100.2; },
  sizes: (p) => { p.setPlaybackQualityRange('small', 'small'); },
  sizesTwice: (p) => { p.setPlaybackQualityRange('small', 'small'); setTimeout(() => p.setPlaybackQualityRange('tiny', 'tiny'), 3000); },
  same: (p) => { p.setPlaybackQualityRange('tiny', 'tiny'); },
  stopPlay: (p) => { p.stopVideo(); p.playVideo(); },
  stopSeekPlay: (p) => { p.stopVideo(); p.seekTo(100, true); p.playVideo(); },
  load: (p) => { p.loadVideoById({ videoId: 'dQw4w9WgXcQ', startSeconds: 100 }); },
};
const b = await chromium.launch({ channel: 'chrome', headless: false, args: ['--autoplay-policy=no-user-gesture-required'] });
for (const hangsOn of [false, true]) await Promise.all(Object.entries(WAYS).map(async ([name, way]) => {
  const c = await b.newContext({ ...pixel, locale: 'en-US' }), g = await c.newPage();
  try {
    await g.goto('https://m.youtube.com/watch?v=dQw4w9WgXcQ'); await g.waitForTimeout(6000);
    await g.evaluate(() => { const p = document.getElementById('movie_player'); p.playVideo(); p.setPlaybackQualityRange('tiny', 'tiny'); });
    await g.waitForTimeout(6000);
    let asked = 0; const hang = () => { asked++; }; await g.route(/videoplayback/, hang);
    await g.evaluate(() => { document.getElementById('movie_player').seekTo(100, true); });
    await g.waitForTimeout(8000);
    const before = asked;
    if (!hangsOn) await g.unroute(/videoplayback/); else asked = 0;
    let went = 0; g.on('request', r => { if (/videoplayback/.test(r.url())) went++; });
    await g.evaluate(`(${way})(document.getElementById('movie_player'), document.querySelector('video'))`);
    const out = [];
    for (const ms of [500, 1000, 1500, 2000, 4000, 4000]) { await g.waitForTimeout(ms); out.push(await g.evaluate(() => { const v = document.querySelector('video'), p = document.getElementById('movie_player'); return `${v.currentTime.toFixed(1)}/${v.readyState}${v.paused ? 'P' : ''}/${v.videoHeight}/${p.getPlayerState()}${document.querySelector('.ad-showing') ? '/AD' : ''}`; }) + ' req=' + went); }
    console.log('AGAIN', hangsOn ? 'hangs on ' : 'answered ', name.padEnd(12), 'asked before', before, '|', out.join(' | '));
  } catch (e) { console.log('AGAIN', name, String(e).slice(0, 120)); }
  await c.close();
}));
await b.close();
