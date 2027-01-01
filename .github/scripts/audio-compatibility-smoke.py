#!/usr/bin/env python3
"""Actual Chromium APIs + local synthesized audio samples. No remote media."""
import base64
import json
import os
import shutil
import subprocess
import tempfile
from pathlib import Path

ROOT = Path(__file__).resolve().parents[2]
OUT = Path(os.environ.get("CHECK_OUT", "/tmp/aay-audio-compatibility"))
OUT.mkdir(parents=True, exist_ok=True)
ASSET = ROOT / "app/src/main/assets/aay.js"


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
 // Real decoder of our own short tone, via browser APIs. Require at least
 // one supported decode and verify samples are actually present/nonzero.
 const context=new OfflineAudioContext(1,12000,48000);
 for(const [file,kind] of [['tone.m4a','aac-lc'],['tone.webm','opus']]){
  try{
   const bytes=Uint8Array.from(atob(data[file]),x=>x.charCodeAt(0));
   const decoded=await context.decodeAudioData(bytes.buffer);
   const signal=decoded.getChannelData(0);
   check(decoded.duration>0.15&&signal.some(x=>Math.abs(x)>0.001),'empty synthetic audio '+kind);
   evidence.decoded[kind]=decoded.duration;
  } catch(e){
   if(originals[kind].can==='probably')throw e;
  }
 }
 check(Object.keys(evidence.decoded).length>0,'no synthetic decoder available');
 document.getElementById('result').textContent='AUDIO-COMPATIBILITY-REAL-OK '+JSON.stringify(evidence);
})().catch(e=>document.getElementById('result').textContent='AUDIO-COMPATIBILITY-FAIL '+e);
</script>""")
            result = subprocess.run([chrome, "--headless=new", "--no-sandbox", "--disable-gpu",
                "--disable-background-networking", "--disable-component-update", "--no-first-run",
                "--host-resolver-rules=MAP * ~NOTFOUND", "--virtual-time-budget=10000",
                "--run-all-compositor-stages-before-draw", f"--user-data-dir={tmp / ('profile-' + choice)}",
                "--dump-dom", page.as_uri()], capture_output=True, text=True, timeout=60)
            # Script includes the marker literal; only accept the actual rendered result.
            import re
            actual = re.search(r'<pre id="result">AUDIO-COMPATIBILITY-REAL-OK ([^<]+)</pre>', result.stdout)
            if result.returncode or not actual:
                raise AssertionError((choice, re.search(r'<pre id="result">([^<]+)</pre>', result.stdout), result.stderr[-1500:]))
            evidence = json.loads(actual.group(1))
            (OUT / ("audio-compatibility-" + choice + ".json")).write_text(json.dumps(evidence, indent=2))
            print("AUDIO-COMPATIBILITY-REAL-OK", evidence, flush=True)


if __name__ == "__main__":
    run()
