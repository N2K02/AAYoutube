const test=require("node:test"),assert=require("node:assert/strict"),fs=require("node:fs"),vm=require("node:vm"),path=require("node:path");
const source=fs.readFileSync(path.join(__dirname,"../../gecko/src/main/assets/decoder-lab/layout.js"),"utf8");
function setup(button=true){
 const el=(parentElement=null)=>{const classes=new Set();return {parentElement,isConnected:true,classList:{add:k=>classes.add(k),remove:k=>classes.delete(k),contains:k=>classes.has(k)},appendChild(){},remove(){}}};
 const root=el(),parent=el(root),video=Object.assign(el(parent),{paused:false,ended:false});let click=0,listener,disconnect,observe=0,unobserve=0;const replies=[];
 const port={onMessage:{addListener:f=>listener=f},onDisconnect:{addListener:f=>disconnect=f},postMessage:m=>replies.push(m)};
 vm.runInNewContext(source,{document:{documentElement:root,querySelector:s=>s===".html5-main-video"?video:button&&s.includes("miniplayer")?{click(){click++}}:null,createElement:()=>el()},MutationObserver:class{observe(){observe++}disconnect(){unobserve++}},browser:{runtime:{connectNative:()=>port}}});
 return {root,parent,video,replies,send:m=>listener(m),disconnect:()=>disconnect(),get clicks(){return click},get observed(){return observe},get unobserved(){return unobserve}};
}
test("PiP uses and restores the same video, no reparent or load",()=>{const h=setup();h.send({kind:"pip",enabled:true});assert.equal(h.video.parentElement,h.parent);assert(h.video.classList.contains("aay-gecko-pip-video"));assert(h.root.classList.contains("aay-gecko-pip"));assert.equal(h.observed,1);h.send({kind:"pip",enabled:false});assert(!h.video.classList.contains("aay-gecko-pip-video"));assert(!h.root.classList.contains("aay-gecko-pip"));assert.equal(h.unobserved,1);});
test("Home uses native mini without stopping the current media",()=>{const h=setup();h.send({kind:"home"});assert.equal(h.clicks,1);assert.equal(h.replies.at(-1).ok,true);assert.equal(h.video.paused,false);});
test("Unavailable mini never navigates away or pauses",()=>{const h=setup(false);h.send({kind:"home"});assert.equal(h.clicks,0);assert.equal(h.replies.at(-1).ok,false);assert.equal(h.video.paused,false);});
test("Disconnect restores presentation",()=>{const h=setup();h.send({kind:"pip",enabled:true});h.disconnect();assert(!h.root.classList.contains("aay-gecko-pip"));});
