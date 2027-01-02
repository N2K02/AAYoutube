const test=require("node:test"),assert=require("node:assert/strict"),fs=require("node:fs"),vm=require("node:vm"),path=require("node:path");
const source=fs.readFileSync(path.join(__dirname,"../../gecko/src/main/assets/decoder-lab/features.js"),"utf8");
const flush=()=>new Promise(resolve=>setImmediate(resolve));
async function setup(){
  let config={speed:1.5,quality:"hd720",captions:"off",loopVideo:false,returnDislike:false,sponsorBlock:false};
  const timers=new Map(),quality=[],events=[],style={textContent:""};let speed=1, speedWrites=0,captionWrites=0,clock=10000,ready=4;
  const video={get readyState(){return ready;},get playbackRate(){return speed;},set playbackRate(v){speed=v;speedWrites++;},loop:false,textTracks:[],paused:false,duration:120,currentTime:3};
  const player={setPlaybackQualityRange:(a,b)=>quality.push([a,b]),unloadModule:()=>captionWrites++};
  const ctx={URL,location:{href:"https://m.youtube.com/watch?v=12345678901"},navigator:{},Date:{now:()=>clock},setTimeout,clearTimeout,
    window:{addEventListener:(key,fn)=>events.push([key,fn])},document:{hidden:false,createElement:()=>style,documentElement:{appendChild(){}},getElementById:()=>player,
    querySelector:s=>s===".html5-main-video"?video:null,querySelectorAll:()=>[]},
    setInterval:(fn,ms)=>timers.set(ms,fn),browser:{runtime:{sendNativeMessage:async()=>({...config})}}};
  vm.runInNewContext(source,ctx);await flush();
  return {video,player,quality,get speedWrites(){return speedWrites;},get captionWrites(){return captionWrites;},
    async change(c){config={...config,...c};clock+=6000;await timers.get(5000)();await flush();},
    tick(){clock+=6000;timers.get(1000)();},setReady(v){ready=v;}};
}
test("changing quality does not overwrite speed or captions",async()=>{
  const h=await setup();assert.equal(h.speedWrites,1);assert.equal(h.captionWrites,1);
  await h.change({quality:"tiny"});assert.deepEqual(h.quality,[["hd720","hd720"],["tiny","tiny"]]);
  assert.equal(h.speedWrites,1);assert.equal(h.captionWrites,1);
  await h.change({quality:"hd720"});assert.equal(h.quality.length,3);assert.equal(h.speedWrites,1);
});
test("unavailable player quality method is retried without rewriting speed",async()=>{
  const h=await setup();const original=h.player.setPlaybackQualityRange;delete h.player.setPlaybackQualityRange;
  await h.change({quality:"hd1080"});assert.equal(h.quality.length,1);
  h.player.setPlaybackQualityRange=original;h.tick();assert.deepEqual(h.quality.at(-1),["hd1080","hd1080"]);assert.equal(h.speedWrites,1);
});
