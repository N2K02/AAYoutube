#!/usr/bin/env python3
"""Real Chromium compositing of the production visual guard, entirely synthetic.

No video/audio source, WebView navigation, URL, private frame or network access.
Only the visual guard block from the actual app asset is executed in a local
fixture. The red/blue rectangles represent low/HD frames, not media.
"""
import os
import shutil
import struct
import subprocess
import tempfile
import zlib
from pathlib import Path

ROOT = Path(__file__).resolve().parents[2]
ASSET = ROOT / "app/src/main/assets/cover.js"
OUT = Path(os.environ.get("CHECK_OUT", "/tmp/aay-visual-return"))
OUT.mkdir(parents=True, exist_ok=True)


def pixels(path):
    """Decode Chromium's un-interlaced RGB/RGBA PNG without extra packages."""
    raw = path.read_bytes()
    assert raw[:8] == b"\x89PNG\r\n\x1a\n"
    at = 8
    pieces = []
    while at < len(raw):
        size = struct.unpack(">I", raw[at:at+4])[0]
        kind = raw[at+4:at+8]
        data = raw[at+8:at+8+size]
        if kind == b"IHDR":
            w, h, depth, color, _, _, interlace = struct.unpack(">IIBBBBB", data)
            assert depth == 8 and color in (2, 6) and interlace == 0
            bpp = 3 if color == 2 else 4
        elif kind == b"IDAT":
            pieces.append(data)
        at += size+12
    data = zlib.decompress(b"".join(pieces))
    stride = w*bpp
    rows = []
    prev = bytearray(stride)
    at = 0
    for _ in range(h):
        filt = data[at]; at += 1
        row = bytearray(data[at:at+stride]); at += stride
        for i in range(stride):
            a = row[i-bpp] if i >= bpp else 0
            b = prev[i]
            c = prev[i-bpp] if i >= bpp else 0
            if filt == 1: pred = a
            elif filt == 2: pred = b
            elif filt == 3: pred = (a+b)//2
            elif filt == 4:
                p = a+b-c
                pa,pb,pc = abs(p-a),abs(p-b),abs(p-c)
                pred = a if pa <= pb and pa <= pc else b if pb <= pc else c
            elif filt == 0: pred = 0
            else: raise AssertionError(f"unsupported PNG filter {filt}")
            row[i] = (row[i] + pred) & 255
        rows.append(row);prev=row
    return lambda x,y: tuple(rows[y][x*bpp:x*bpp+3])


def fixture(visual, scenario):
    return """<!doctype html><meta charset=utf-8>
<style>body{margin:0;background:#fff}#movie_player{position:absolute;left:20px;top:30px;width:400px;height:240px;background:#a22}
#frame{position:absolute;left:0;top:0;width:240px;height:135px;background:#d02020;z-index:0}
#empty{height:0}</style><div id="movie_player"><div id="empty"><div id="frame"></div></div></div>
<script>
var guarded = fn => { try { return fn(); } catch(e) { console.error(e); } };
function calmly() {} function log() {}
""" + visual + """
const scenario = """ + repr(scenario) + """;
const v = document.querySelector('#frame');
Object.assign(v,{videoWidth:1280,videoHeight:720,readyState:4,paused:false,seeking:false,currentSrc:'old',currentTime:12});
let ready=true, serial=0, pending=new Map(), revealed=0;
v.requestVideoFrameCallback=fn=>{pending.set(++serial,fn);return serial;};
v.cancelVideoFrameCallback=id=>pending.delete(id);
const send=(w,h)=>{const item=pending.entries().next().value;if(item){pending.delete(item[0]);item[1](performance.now(),{width:w,height:h});}};
const still=document.createElement('canvas');still.width=1280;still.height=720;
const g=still.getContext('2d');g.fillStyle='#20a040';g.fillRect(0,0,1280,720);
const old=()=>pending.values().next().value;
showSharpLook(()=>v,{key:'synthetic',minHeight:720,image:scenario==='loading'?null:still,
  ready:()=>ready,onReady:()=>{revealed++;document.title='revealed';}},()=>true);
let stale=old();
setTimeout(()=>{v.currentSrc='new-low';v.videoWidth=256;v.videoHeight=144;ready=false;if(stale){for(const [id,fn] of pending) if(fn===stale)pending.delete(id);stale(performance.now(),{width:1280,height:720});}},25);
if(scenario==='fresh'){
 setTimeout(()=>{v.currentSrc='new-hd';v.videoWidth=1280;v.videoHeight=720;ready=true;
  v.style.width='400px';v.style.height='240px';v.style.background='#1450b4';},230);
 setTimeout(()=>{send(1280,720);send(1280,720);},410);
}
</script>"""


def main():
    chrome = next((shutil.which(n) for n in ("google-chrome", "google-chrome-stable", "chromium", "chromium-browser") if shutil.which(n)), None)
    if not chrome:
        raise SystemExit("Chromium is required for the visual return smoke")
    code = ASSET.read_text()
    visual = code[code.index("  var SOFT_MS ="):code.index("  function ahead(v, buffered)")]
    assert "function showSharpLook" in visual
    with tempfile.TemporaryDirectory(prefix="aay-visual-") as td:
        for scenario, budget, expected in (
            ("stale", 500, (32,160,64)),
            ("loading", 500, (16,19,26)),
            ("fresh", 850, (20,80,180)),
        ):
            page = Path(td)/f"{scenario}.html"
            page.write_text(fixture(visual, scenario))
            image = OUT/f"sharp-return-{scenario}.png"
            cmd = [chrome, "--headless=new", "--no-sandbox", "--disable-gpu",
                   "--hide-scrollbars", "--disable-background-networking",
                   "--disable-component-update", "--no-first-run",
                   "--host-resolver-rules=MAP * ~NOTFOUND",
                   "--window-size=640,480", "--force-device-scale-factor=1",
                   "--run-all-compositor-stages-before-draw", f"--virtual-time-budget={budget}",
                   f"--user-data-dir={Path(td)/scenario}", f"--screenshot={image.resolve()}", page.as_uri()]
            result = subprocess.run(cmd, capture_output=True, text=True, timeout=45)
            if result.returncode or not image.exists():
                raise AssertionError(result.stderr[-2000:])
            sample = pixels(image)
            # Across the real 400x240 viewport, including the former tiny
            # 240x135 corner. Avoid letterbox borders and loading-text center.
            for x,y in ((70,70),(380,210),(200,195)):
                actual = sample(x,y)
                assert all(abs(a-b)<=5 for a,b in zip(actual,expected)), (scenario,x,y,actual,expected)
            print(f"ok: real Chromium {scenario}, correct viewport pixels {expected}", flush=True)


if __name__ == "__main__":
    main()
