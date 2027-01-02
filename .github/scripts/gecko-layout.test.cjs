const test=require("node:test"),assert=require("node:assert/strict"),fs=require("node:fs"),vm=require("node:vm"),path=require("node:path");
const source=fs.readFileSync(path.join(__dirname,"../../gecko/src/main/assets/decoder-lab/layout.js"),"utf8");
function setup(button=true){
 const el=(parentElement=null)=>{const classes=new Set();return {parentElement,isConnected:true,classList:{add:k=>classes.add(k),remove:k=>classes.delete(k),contains:k=>classes.has(k)},appendChild(){},remove(){}}};
 const root=el(),parent=el(root),video=Object.assign(el(parent),{paused:false,ended:false,muted:false,autoplay:true,duration:100,currentTime:25,seekable:{length:1},pause(){this.paused=true;}});let click=0,listener,disconnect,observe=0,unobserve=0;const replies=[],events=new Map();
 const port={onMessage:{addListener:f=>listener=f},onDisconnect:{addListener:f=>disconnect=f},postMessage:m=>replies.push(m)};
 vm.runInNewContext(source,{URL,setInterval:()=>1,clearInterval:()=>{},location:{href:"https://m.youtube.com/"},document:{documentElement:root,querySelector:s=>s===".html5-main-video"?video:button&&s.includes("miniplayer")?{click(){click++}}:null,querySelectorAll:()=>[video],addEventListener:(name,fn)=>events.set(name,fn),removeEventListener:name=>events.delete(name),createElement:()=>el()},MutationObserver:class{observe(){observe++}disconnect(){unobserve++}},browser:{runtime:{connectNative:()=>port}}});
 return {root,parent,video,replies,events,send:m=>listener(m),disconnect:()=>disconnect(),get clicks(){return click},get observed(){return observe},get unobserved(){return unobserve}};
}
test("PiP uses and restores the same video, no reparent or load",()=>{const h=setup();h.send({kind:"pip",enabled:true});assert.equal(h.video.parentElement,h.parent);assert(h.video.classList.contains("aay-gecko-pip-video"));assert(h.root.classList.contains("aay-gecko-pip"));assert.equal(h.observed,1);h.send({kind:"pip",enabled:false});assert(!h.video.classList.contains("aay-gecko-pip-video"));assert(!h.root.classList.contains("aay-gecko-pip"));assert.equal(h.unobserved,1);});
test("Home uses native mini without stopping the current media",()=>{const h=setup();h.send({kind:"home"});assert.equal(h.clicks,1);assert.equal(h.replies.at(-1).ok,true);assert.equal(h.video.paused,false);});
test("Unavailable mini never navigates away or pauses",()=>{const h=setup(false);h.send({kind:"home"});assert.equal(h.clicks,0);assert.equal(h.replies.at(-1).ok,false);assert.equal(h.video.paused,false);});
test("Disconnect restores presentation",()=>{const h=setup();h.send({kind:"pip",enabled:true});h.disconnect();assert(!h.root.classList.contains("aay-gecko-pip"));});
test("Browsing mode mutes and pauses only the browsing document",()=>{const player=setup(),browse=setup();browse.send({kind:"browse",enabled:true});assert(browse.video.muted);assert(browse.video.paused);assert(!browse.video.autoplay);assert(!player.video.paused);assert(!player.video.muted);browse.disconnect();assert(!browse.events.has("play"));assert(!browse.events.has("click"));});
test("Only trusted video link clicks are routed to the original player",()=>{const h=setup();h.send({kind:"browse",enabled:true});let prevented=0;const click=(href,isTrusted=true)=>h.events.get("click")({isTrusted,target:{closest:()=>({href})},preventDefault(){prevented++},stopImmediatePropagation(){}});click("https://evil.example/watch?v=abc");click("https://m.youtube.com/watch?v=abc",false);click("https://m.youtube.com/results?search_query=test");assert.equal(prevented,0);click("https://m.youtube.com/watch?v=abcdefghijk");assert.equal(prevented,1);assert.equal(h.replies.at(-1).kind,"browseVideo");assert.equal(h.replies.at(-1).url,"https://m.youtube.com/watch?v=abcdefghijk");});

test("Gecko car descriptor matches supported and existing legacy capabilities",()=>{
 const descriptor=fs.readFileSync(path.join(__dirname,"../../gecko/src/main/res/xml/gecko_automotive_app_desc.xml"),"utf8");
 const uses=Array.from(descriptor.matchAll(/<uses\s+name="([^"]+)"/g),m=>m[1]);
 assert.deepEqual(uses.sort(),["media","navigation","notification","projection","service","template"]);
});
test("Gecko car overlays use plain Box without unnecessary constraint subcomposition",()=>{
 for(const file of ["GeckoFullscreenCarPresentation.kt","GeckoLegacyProjectionActivity.kt"]){
  const source=fs.readFileSync(path.join(__dirname,"../../gecko/src/main/java/com/aayoutube/app",file),"utf8");
  assert(!source.includes("BoxWithConstraints"),file);
  assert(source.includes(".align(Alignment.TopStart)"),file);
  assert(source.includes(".align(Alignment.BottomCenter)"),file);
 }
});

test("PiP leaves player ancestors visible instead of hiding the whole document",()=>{assert(!source.includes("body *{visibility:hidden"));assert(source.includes("aay-gecko-pip-ancestor > :not"));});
test("DOM notification seek commands are bounded and browsing cannot use them",()=>{const h=setup();h.send({kind:"seekForward",seconds:10});assert.equal(h.video.currentTime,35);assert.equal(h.replies.at(-1).ok,true);h.send({kind:"seekBack",seconds:60});assert.equal(h.video.currentTime,0);h.send({kind:"browse",enabled:true});h.send({kind:"seekForward",seconds:10});assert.equal(h.video.currentTime,0);assert.equal(h.replies.at(-1).ok,false);});

test("Notification media style and transport state share the same skip capability",()=>{const service=fs.readFileSync(path.join(__dirname,"../../gecko/src/main/java/com/aayoutube/app/GeckoPlaybackService.kt"),"utf8");assert(service.includes("if(GeckoHost.canSkip(true)) actions=actions or PlaybackState.ACTION_SKIP_TO_NEXT"));assert(service.includes("val next=GeckoHost.canSkip(true)"));assert(service.includes("val previous=GeckoHost.canSkip(false)"));assert(service.includes("if(Build.VERSION.SDK_INT>=31)builder.setForegroundServiceBehavior"));});

test("Browse and player keep stable SurfaceView backends and pre-attach overlay ordering",()=>{const base=path.join(__dirname,"../../gecko/src/main/java/com/aayoutube/app");const browse=fs.readFileSync(path.join(base,"GeckoBrowseSession.kt"),"utf8");const main=fs.readFileSync(path.join(base,"GeckoMainActivity.kt"),"utf8");assert(!browse.includes("setViewBackend("));assert(!main.includes("setViewBackend("));assert(main.indexOf("setZOrderMediaOverlay(true)")<main.indexOf("player.setSession("));});

test("Car visibility is internal and never starts an idle foreground service",()=>{const base=path.join(__dirname,"../../gecko/src/main/java/com/aayoutube/app");const service=fs.readFileSync(path.join(base,"GeckoPlaybackService.kt"),"utf8"),host=fs.readFileSync(path.join(base,"GeckoHost.kt"),"utf8");assert(!service.includes("ACTION_CAR_ATTACHED"));assert(!service.includes("ACTION_CAR_DETACHED"));assert(service.includes("if(attached){stopping=false;if(GeckoHost.playing)refresh()}"));assert(host.includes("visibility(phoneStarted,phoneBrowserVisible)"));assert(service.includes("if(GeckoHost.supports(GeckoMediaSession.Feature.SEEK_TO)) actions=actions or PlaybackState.ACTION_SEEK_TO or PlaybackState.ACTION_FAST_FORWARD or PlaybackState.ACTION_REWIND"));});

test("Car projection releases the display through its original owning session and handles busy display",()=>{const base=path.join(__dirname,"../../gecko/src/main/java/com/aayoutube/app");for(const name of ["GeckoFullscreenCarService.kt","GeckoLegacyProjectionActivity.kt"]){const s=fs.readFileSync(path.join(base,name),"utf8");assert(s.includes("displayOwner = session"));assert(s.includes("owner?.releaseDisplay(gd)"));assert(!s.includes("GeckoHost.session?.releaseDisplay(gd)"));assert(s.includes("catch (_: IllegalStateException)"));}const modern=fs.readFileSync(path.join(base,"GeckoFullscreenCarService.kt"),"utf8");assert(modern.indexOf("nextPresentation.onSurfaceReady =")<modern.indexOf("nextPresentation.show()"));});
