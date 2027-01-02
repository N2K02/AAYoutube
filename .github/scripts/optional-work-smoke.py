#!/usr/bin/env python3
"""Actual Chromium DOM/lifecycle fixture; no remote media, no audio source.
The production asset runs against a synthetic local video element and fake
media metadata/clock. A test-only hostname replacement allows loopback.
"""
import importlib.util
import json
import os
import shutil
import tempfile
from pathlib import Path

ROOT = Path(__file__).resolve().parents[2]
ASSET = ROOT / "app/src/main/assets/aay.js"
spec = importlib.util.spec_from_file_location("audio_fixture", Path(__file__).with_name("audio-compatibility-smoke.py"))
helper = importlib.util.module_from_spec(spec)
spec.loader.exec_module(helper)

def main():
    chrome = next((shutil.which(n) for n in ("google-chrome", "google-chrome-stable", "chromium", "chromium-browser") if shutil.which(n)), None)
    if not chrome:
        raise SystemExit("Chromium required for optional work smoke")
    original = ASSET.read_text()
    host_guard = r"if (!/(^|\.)youtube\.com$/.test(location.hostname)) return;"
    assert original.count(host_guard) == 1
    code = original.replace(host_guard, "if (location.hostname !== '127.0.0.1') return;", 1)
    fixture = r'''<!doctype html><meta charset="utf-8">
<meta http-equiv="Content-Security-Policy" content="default-src 'none'; script-src 'unsafe-inline'; style-src 'unsafe-inline'; connect-src 'self'">
<div id="movie_player"><video class="html5-main-video"></video><button class="player-control-play-pause-icon">Play</button></div>
<script>
history.replaceState(null,'','/watch?v=synthetic01');
window.__AAY_CFG={decodeCaps:{},backgroundPlay:true,preferredQuality:'hd1080',sponsorBlock:false,returnDislike:false};
const v=document.querySelector('video');
const p=document.querySelector('#movie_player');
for(const [k,value] of Object.entries({paused:false,ended:false,readyState:4,currentTime:20,duration:300,seeking:false,videoWidth:1920,videoHeight:1080,currentSrc:'synthetic'}))
 Object.defineProperty(v,k,{value,writable:true,configurable:true});
let centerQueries=0,qualityCalls=0,requested=[],cancelled=[],intervals=new Map(),next=0,now=100000;
const nativeFetch=window.fetch.bind(window);
const realSetTimeout=window.setTimeout.bind(window);
const orig=Document.prototype.querySelectorAll;
Document.prototype.querySelectorAll=function(s){if(s.includes('.player-control-play-pause-icon'))centerQueries++;return orig.call(this,s);};
Date.now=()=>now;
window.setInterval=(f,ms)=>{let id=++next;intervals.set(id,{f,ms});return id;};
window.clearInterval=id=>intervals.delete(id);
const run=()=>{for(const item of [...intervals.values()])item.f();};
v.requestVideoFrameCallback=fn=>{let id=++next;requested.push({id,fn});return id;};
v.cancelVideoFrameCallback=id=>cancelled.push(id);
v.getVideoPlaybackQuality=()=>({totalVideoFrames:100,droppedVideoFrames:0});
p.setPlaybackQualityRange=()=>qualityCalls++;
window.AAYNative={perf(){},state(){},place(){}};
</script><script>''' + code + r'''</script><script>
(async()=>{
 const check=(x,msg)=>{if(!x)throw Error(msg);};
 const a=window.__aay;
 const pause=()=>new Promise(r=>realSetTimeout(r,20));
 const advance=()=>{now+=31000;v.currentTime+=31;run();};
 try{
  check(a&&a.pageObserved(),'visible observer');advance();await pause();
  check(requested.length===1,'visible compositor probe');
  const quality=qualityCalls;
  a.perfLevel(0,30000,true);check(qualityCalls===quality,'optional level changed quality');
  a.setBg(true);await pause();
  check(!a.pageObserved(),'hidden observer');
  check(cancelled.includes(requested[0].id),'hidden frame callback not cancelled');
  const queries=centerQueries;
  for(let i=0;i<3;i++){advance();v.dispatchEvent(new Event('playing',{bubbles:true}));await pause();}
  const hiddenQueries=centerQueries-queries;check(hiddenQueries===0,'hidden center DOM traversals');
  check(requested.length===1,'hidden compositor probes');
  a.pip(true);await pause();advance();
  check(a.pageObserved(),'PiP observer did not resume');
  check(requested.length>1,'PiP compositor did not resume');
  const active=a.perf().rvfcHandle;
  requested[0].fn(0,{presentedFrames:999999});
  check(active>0&&a.perf().rvfcHandle===active,'stale callback cleared new probe');
  a.pip(false);a.setBg(true);await pause();check(!a.pageObserved(),'repeat hidden');
  a.setBg(false);await pause();check(a.pageObserved(),'foreground observer did not resume');
  await nativeFetch('/result',{method:'POST',headers:{'content-type':'application/json'},body:JSON.stringify({ok:true,evidence:{hiddenCenterQueries:hiddenQueries,hiddenNewProbes:0,visibleProbeResumed:true,optionalQualityUnchanged:true}})});
 }catch(e){await nativeFetch('/result',{method:'POST',headers:{'content-type':'application/json'},body:JSON.stringify({ok:false,error:String(e)})});}
})();
</script>'''
    with tempfile.TemporaryDirectory(prefix="aay-hidden-work-") as tmp:
        d=Path(tmp)
        page=d/"fixture.html"
        page.write_text(fixture)
        evidence=helper.await_browser(chrome,page,d/"profile",timeout=45)
        out=Path(os.environ.get("CHECK_OUT","/tmp/aay-optional-work"))
        out.mkdir(parents=True,exist_ok=True)
        (out/"optional-work.json").write_text(json.dumps(evidence,indent=2))
        print("OPTIONAL WORK BROWSER",json.dumps(evidence))

if __name__=="__main__":
    main()
