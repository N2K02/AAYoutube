#!/usr/bin/env python3
"""Actual Chromium APIs + local synthesized audio samples. No remote media."""
import base64
import json
import os
import shutil
import subprocess
import tempfile
import time
from http.server import BaseHTTPRequestHandler, HTTPServer
from pathlib import Path

ROOT = Path(__file__).resolve().parents[2]
OUT = Path(os.environ.get("CHECK_OUT", "/tmp/aay-audio-compatibility"))
OUT.mkdir(parents=True, exist_ok=True)
ASSET = ROOT / "app/src/main/assets/aay.js"


def await_browser(chrome, page, profile, timeout=45):
    """Wait for the real asynchronous decoder, not a virtual-time DOM snapshot."""
    result = []
    payload = page.read_bytes()

    class Fixture(BaseHTTPRequestHandler):
        def log_message(self, *_args):
            pass

        def do_GET(self):
            if self.path != "/fixture":
                self.send_error(404)
                return
            self.send_response(200)
            self.send_header("Content-Type", "text/html; charset=utf-8")
            self.send_header("Content-Length", str(len(payload)))
            self.end_headers()
            self.wfile.write(payload)

        def do_POST(self):
            if self.path != "/result":
                self.send_error(404)
                return
            try:
                length = int(self.headers.get("Content-Length", "-1"))
                if not 0 < length <= 65536:
                    raise ValueError("invalid result size")
                value = json.loads(self.rfile.read(length))
                if not isinstance(value, dict):
                    raise ValueError("invalid result object")
            except (ValueError, OSError) as exc:
                value = {"ok": False, "error": str(exc)}
            result.append(value)
            self.send_response(204)
            self.end_headers()

    with HTTPServer(("127.0.0.1", 0), Fixture) as server, tempfile.TemporaryFile(mode="w+b") as logs:
        server.timeout = 0.25
        url = f"http://127.0.0.1:{server.server_port}/fixture"
        process = subprocess.Popen([chrome, "--headless=new", "--no-sandbox", "--disable-gpu",
            "--disable-background-networking", "--disable-component-update", "--no-first-run",
            "--host-resolver-rules=MAP * ~NOTFOUND, EXCLUDE 127.0.0.1",
            f"--user-data-dir={profile}", url], stdout=subprocess.DEVNULL, stderr=logs,
            start_new_session=True)
        deadline = time.monotonic() + timeout
        try:
            while not result and time.monotonic() < deadline and process.poll() is None:
                server.handle_request()
        finally:
            # Kill the private browser process group even if a child is still decoding.
            import signal
            try:
                os.killpg(process.pid, signal.SIGTERM)
            except ProcessLookupError:
                pass
            try:
                process.wait(timeout=5)
            except subprocess.TimeoutExpired:
                os.killpg(process.pid, signal.SIGKILL)
                process.wait(timeout=5)
        if not result:
            logs.seek(max(0, logs.seek(0, os.SEEK_END) - 3000))
            raise AssertionError(("decoder completion timed out or browser exited", logs.read().decode(errors="replace")))
        if result[0].get("ok") is not True:
            raise AssertionError(("browser audio smoke failed", result[0]))
        return result[0]["evidence"]


def run():
    chrome = next((shutil.which(x) for x in ("google-chrome", "google-chrome-stable", "chromium", "chromium-browser") if shutil.which(x)), None)
    if not chrome:
        raise SystemExit("Chrome required for actual audio capability smoke")
    code = ASSET.read_text()
    # Run the exact production negotiation block, with a local test page,
    # rather than any network navigation or protected music.
    policy = code[code.index("  var resetAudioHint ="):code.index("  var CFG = window.__AAY_CFG")]
    with tempfile.TemporaryDirectory(prefix="aay-audio-") as name:
        tmp = Path(name)
        # A short fixed non-musical test tone, encoded in the two requested
        # formats. Never copy audio from a service or load a remote source.
        samples = {}
        for file, codec, args in (("tone.m4a", "aac", ["-profile:a", "aac_low"]), ("tone.webm", "libopus", [])):
            target = tmp / file
            subprocess.run(["ffmpeg", "-v", "error", "-y", "-f", "lavfi", "-i",
                            "sine=frequency=440:sample_rate=48000:duration=0.25", "-c:a", codec,
                            *args, str(target)], check=True, timeout=25)
            samples[file] = base64.b64encode(target.read_bytes()).decode()
        for choice in ("auto", "aac-lc", "opus"):
            page = tmp / (choice + ".html")
            page.write_text("""<!doctype html><meta charset=utf-8><pre id=result>pending</pre><script>
const types={'aac-lc':'audio/mp4; codecs="mp4a.40.2"',opus:'audio/webm; codecs="opus"'};
const choice=""" + json.dumps(choice) + """;
window.__AAY_CFG={decodeCaps:{},audioCompatibility:choice};
const element=document.createElement('audio');
const originals={};
for(const k of Object.keys(types)) originals[k]={mse:MediaSource.isTypeSupported(types[k]),can:element.canPlayType(types[k])};
""" + policy + """
const data=""" + json.dumps(samples) + """;
(async()=>{
 const check=(value,message)=>{if(!value)throw Error(message);};
 const evidence={choice,originals,actual:{},decoded:{}};
 for(const k of Object.keys(types)){
  const original=originals[k], preferred=originals[choice];
  const shouldRestrict=choice!=='auto' && k!==choice;
  const ms=MediaSource.isTypeSupported(types[k]), can=element.canPlayType(types[k]);
  check(ms===(shouldRestrict&&preferred.mse?false:original.mse),'unexpected MSE answer: '+k);
  check(can===(shouldRestrict&&preferred.can==='probably'?'':original.can),'unexpected canPlayType answer: '+k);
  evidence.actual[k]={ms,can};
 }
 // Decode both actual local samples. This is a Chromium codec regression
 // test, not merely a capability-query test.
 const context=new OfflineAudioContext(1,12000,48000);
 for(const [file,kind] of [['tone.m4a','aac-lc'],['tone.webm','opus']]){
  const bytes=Uint8Array.from(atob(data[file]),x=>x.charCodeAt(0));
  const decoded=await context.decodeAudioData(bytes.buffer);
  const signal=decoded.getChannelData(0);
  check(decoded.duration>0.15&&signal.some(x=>Math.abs(x)>0.001),'empty synthetic audio '+kind);
  evidence.decoded[kind]=decoded.duration;
 }
 check(Object.keys(evidence.decoded).length===2,'AAC and Opus must both decode');
 document.getElementById('result').textContent='AUDIO-COMPATIBILITY-REAL-OK '+JSON.stringify(evidence);
 await fetch('/result',{method:'POST',headers:{'Content-Type':'application/json'},body:JSON.stringify({ok:true,evidence})});
})().catch(async e=>{
 document.getElementById('result').textContent='AUDIO-COMPATIBILITY-FAIL '+e;
 await fetch('/result',{method:'POST',headers:{'Content-Type':'application/json'},body:JSON.stringify({ok:false,error:String(e)})});
});
</script>""")
            evidence = await_browser(chrome, page, tmp / ("profile-" + choice))
            if evidence.get("choice") != choice or set(evidence.get("decoded", {})) != {"aac-lc", "opus"}:
                raise AssertionError(("incomplete decoder evidence", evidence))
            (OUT / ("audio-compatibility-" + choice + ".json")).write_text(json.dumps(evidence, indent=2))
            print("AUDIO-COMPATIBILITY-REAL-OK", evidence, flush=True)


if __name__ == "__main__":
    run()
