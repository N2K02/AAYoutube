const test=require("node:test");
const assert=require("node:assert/strict");
const fs=require("node:fs");
const vm=require("node:vm");
const path=require("node:path");
const source=fs.readFileSync(path.join(__dirname,"../../gecko/src/main/assets/decoder-lab/probe.js"),"utf8");
function setup({main=null,other=null,ad=false}={}){
  const events=[], timers=new Map();
  let now=0;
  const ctx={URL,location:{href:"https://m.youtube.com/watch?v=12345678901"},
    navigator:{},performance:{now:()=>now},window:{addEventListener(){}},
    document:{title:"Video",hidden:false,querySelector(s){
      if(s===".html5-video-player.ad-showing")return ad?{}:null;
      if(s===".html5-main-video")return main;
      if(s==="video")return other;
      return null;
    }},setInterval(fn,ms){timers.set(ms,fn)},browser:{runtime:{sendNativeMessage(_,data){events.push(data);return Promise.resolve();}}}};
  vm.runInNewContext(source,ctx);
  return {events,tick(ms){now+=ms;timers.get(ms)()}};
}
function video(){return {paused:false,ended:false,seeking:false,readyState:4,muted:false,volume:1,currentTime:0,duration:120,playbackRate:1,mozDecodedFrames:0,currentSrc:"test"}}
test("empty page reports selection without throwing",()=>{
  const h=setup();assert.equal(h.events[0].playing,false);assert.equal(h.events[0].position,-1);h.tick(10000);
});
test("main video preferred over preview",()=>{
  const main=video(),other=video();main.currentTime=12;other.currentTime=30;
  const h=setup({main,other});assert.equal(h.events[0].position,12);
  h.tick(10000);main.currentTime+=10;main.mozDecodedFrames+=300;h.tick(10000);
  assert.equal(h.events.at(-1).frames,300);assert.equal(h.events.at(-1).same,true);
});
test("ad video does not record playing or frame evidence",()=>{
  const h=setup({main:video(),ad:true});assert.equal(h.events[0].playing,false);
  h.tick(10000);h.tick(10000);assert.equal(h.events.length,1);
});
