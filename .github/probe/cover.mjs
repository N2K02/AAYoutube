// The sound of a desktop browser while the stand-in page changes its picture quality: cover.mjs [plain|cover] [mp4|webm]
import https from 'node:https'; import fs from 'node:fs'; import { spawn } from 'node:child_process'; import { chromium } from 'playwright-core';
const [mode, kind] = process.argv.slice(2), webm = kind === 'webm', port = 8000 + (mode === 'plain' ? 1 : 2) + (webm ? 10 : 0);
let html = fs.readFileSync('.github/scripts/standin_page.html', 'utf8').replaceAll('DURATION', '100').replace('CODEC', 'avc1.42c01f');
if (webm) html = html.replace('video/mp4; codecs="avc1.42c01f"', 'video/webm; codecs="vp9"').replace('audio/mp4; codecs="mp4a.40.2"', 'audio/webm; codecs="opus"').replaceAll('m4s', 'webm');
const server = https.createServer({ key: fs.readFileSync('key.pem'), cert: fs.readFileSync('cert.pem') }, (q, r) => {
  const p = q.url.split('?')[0], f = 'media/' + kind + p;
  if (/(m4s|webm)$/.test(p) && fs.existsSync(f)) return setTimeout(() => r.end(fs.readFileSync(f)), 300);
  if (p === '/watch') { r.setHeader('content-type', 'text/html'); return r.end(html); }
  r.statusCode = 404; r.end();
}).listen(port);
const sink = mode + kind, env = { ...process.env, PULSE_SINK: sink };
const b = await chromium.launch({ channel: 'chrome', headless: false, ignoreDefaultArgs: ['--mute-audio'], env,
  args: ['--autoplay-policy=no-user-gesture-required', `--host-resolver-rules=MAP * 127.0.0.1:${port}`] });
const g = await (await b.newContext({ ignoreHTTPSErrors: true })).newPage(), t0 = Date.now(), at = () => ((Date.now() - t0) / 1000).toFixed(2);
g.on('console', m => /cover|done/.test(m.text()) && console.log(sink, at(), m.text())); g.on('pageerror', e => console.log('ERR', e.message));
await g.addInitScript({ path: 'app/src/main/assets/cover.js' });
const rec = spawn('parec', ['-d', sink + '.monitor', '--format=s16le', '--rate=48000', '--channels=1', '--latency-msec=20']), out = fs.createWriteStream(sink + '.raw');
rec.stdout.pipe(out);
await g.goto('https://m.youtube.com/watch?v=standin0001'); await g.waitForTimeout(8000);
for (const q of ['tiny', 'hd720', 'tiny', 'hd720']) {
  const said = await g.evaluate(([q, mode]) => {
    const v = () => document.querySelector('video'), p = document.getElementById('movie_player'); window.t = [v().currentTime, performance.now()];
    if (mode === 'plain') { p.setPlaybackQualityRange(q); return 'plain'; }
    return window.__aayCover.start(v, () => p.setPlaybackQualityRange(q), ok => console.log('done ' + ok)) || 'started';
  }, [q, mode]);
  await g.waitForTimeout(7000);
  console.log(sink, at(), q, said, 'position against the clock, volume, speed, width:', JSON.stringify(await g.evaluate(() => {
    const v = document.querySelector('video'); return [Math.round((v.currentTime - window.t[0]) * 1000 - (performance.now() - window.t[1])), v.volume, v.playbackRate, v.videoWidth]; })));
}
rec.kill(); await b.close(); server.close(); out.end();
