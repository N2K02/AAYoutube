// Presentation-only changes to the existing first-party player. No media reload or clone.
(() => {
  "use strict";
  const video = () => document.querySelector(".html5-main-video") || document.querySelector("#movie_player video") || document.querySelector("video");
  const root = document.documentElement;
  let active=false, target=null, ancestors=[], sheet=null, observer=null;
  const css = "html.aay-gecko-pip,html.aay-gecko-pip body{margin:0!important;padding:0!important;overflow:hidden!important;background:#000!important}" +
    "html.aay-gecko-pip .aay-gecko-pip-ancestor > :not(.aay-gecko-pip-ancestor):not(.aay-gecko-pip-video){visibility:hidden!important}" +
    "html.aay-gecko-pip .aay-gecko-pip-ancestor{visibility:visible!important;transform:none!important;filter:none!important;perspective:none!important;contain:none!important;clip-path:none!important;overflow:visible!important;z-index:auto!important}" +
    "html.aay-gecko-pip video.aay-gecko-pip-video{visibility:visible!important;display:block!important;position:fixed!important;inset:0!important;width:100vw!important;height:100vh!important;max-width:none!important;max-height:none!important;min-width:0!important;min-height:0!important;object-fit:contain!important;transform:none!important;z-index:2147483647!important;background:#000!important}";
  function clearTarget(){
    if(target)target.classList.remove("aay-gecko-pip-video");
    for(const n of ancestors)n.classList.remove("aay-gecko-pip-ancestor");
    target=null;ancestors=[];
  }
  function apply(){
    const v=video();
    if(v===target&&v&&v.isConnected)return true;
    clearTarget();
    if(!v)return false;
    target=v;v.classList.add("aay-gecko-pip-video");
    for(let n=v.parentElement;n&&n!==root;n=n.parentElement){n.classList.add("aay-gecko-pip-ancestor");ancestors.push(n);}
    return true;
  }
  function setPip(on){
    active=on;
    if(!on){observer?.disconnect();observer=null;clearTarget();root.classList.remove("aay-gecko-pip");sheet?.remove();sheet=null;return true;}
    if(!sheet){sheet=document.createElement("style");sheet.textContent=css;root.appendChild(sheet);}
    const ok=apply();
    if(ok)root.classList.add("aay-gecko-pip");
    if(!observer){observer=new MutationObserver(()=>{if(active){if(apply())root.classList.add("aay-gecko-pip");else root.classList.remove("aay-gecko-pip");}});observer.observe(root,{childList:true,subtree:true});}
    return ok;
  }
  function home(){
    if(active)return false;
    const v=video();
    if(!v||v.paused||v.ended)return false;
    // Ask YouTube's own miniplayer to minimize the existing player.
    const button=document.querySelector(".ytp-miniplayer-button:not([disabled]),ytm-player-control-miniplayer-button button:not([disabled]),button[aria-label='Miniplayer' i]:not([disabled]),button[aria-label='Minimize player' i]:not([disabled])");
    if(!button)return false;
    button.click();
    return true;
  }
  let port, browsing=false, transportTimer=null, lastLayoutEvent=0;
  function transportCapabilities(){
    const v=video(),node=document.querySelector("#movie_player")||document.querySelector(".html5-video-player"),p=node&&(node.wrappedJSObject||node);
    const seek=!!(v&&Number.isFinite(v.duration)&&v.duration>0&&v.seekable?.length);
    return {v,p,next:!!v&&typeof p?.nextVideo==="function",previous:!!v&&typeof p?.previousVideo==="function",seek};
  }
  function reportTransport(){
    if(browsing)return;
    const {next,previous,seek}=transportCapabilities();
    // Native side deduplicates changes; repeat bounded reports after same-document navigation resets.
    try{port.postMessage({kind:"transportState",next,previous,seek});}catch(_){}
  }
  function transport(kind,seconds){
    if(browsing)return false;
    const c=transportCapabilities();
    try{
      if(kind==="next"&&c.next){c.p.nextVideo();return true;}
      if(kind==="previous"&&c.previous){c.p.previousVideo();return true;}
      if((kind==="seekForward"||kind==="seekBack")&&c.seek){const n=Math.min(60,Math.max(1,Number.isFinite(Number(seconds))?Number(seconds):10));c.v.currentTime=Math.min(c.v.duration,Math.max(0,c.v.currentTime+(kind==="seekForward"?n:-n)));return true;}
    }catch(_){}
    return false;
  }
  function layoutEvent(e){
    const current=active?target:video();
    if(browsing||!current||e.target!==current)return;
    const now=Date.now();if(e.type==="resize"&&now-lastLayoutEvent<1000)return;lastLayoutEvent=now;
    try{port.postMessage({kind:"layoutMedia",event:e.type,hidden:!!document.hidden,ready:current.readyState});}catch(_){}
  }
  const stopMedia = v=>{if(v&&typeof v.pause==="function"){v.muted=true;v.autoplay=false;v.pause();}};
  const mediaGuard=e=>stopMedia(e.target);
  function videoLink(raw){
    try{const u=new URL(raw,location.href);
      if(u.protocol!=="https:"||u.username||u.password||u.port||!["www.youtube.com","m.youtube.com","youtube.com","music.youtube.com","youtu.be"].includes(u.hostname))return null;
      if(u.pathname==="/watch"||/^\/(shorts|live|embed)\//.test(u.pathname)||u.hostname==="youtu.be"&&u.pathname.length>1)return u.href;
    }catch(_){}
    return null;
  }
  function browseClick(e){
    if(!browsing||!e.isTrusted)return;
    const link=e.target?.closest?.("a[href]"),url=link&&videoLink(link.href);
    if(!url)return;
    e.preventDefault();e.stopImmediatePropagation();
    port.postMessage({kind:"browseVideo",url});
  }
  function setBrowse(on){
    if(browsing===on)return;
    browsing=on;
    if(on){
      setPip(false);
      document.querySelectorAll("video,audio").forEach(stopMedia);
      document.addEventListener("play",mediaGuard,true);
      document.addEventListener("click",browseClick,true);
    }else{
      document.removeEventListener("play",mediaGuard,true);
      document.removeEventListener("click",browseClick,true);
    }
  }
  try {
    port=browser.runtime.connectNative("decoderLab");
    port.onMessage.addListener(m=>{
      if(m?.kind==="browse")setBrowse(m.enabled===true);
      else if(m?.kind==="pip"&&!browsing)port.postMessage({kind:"pipApplied",ok:setPip(m.enabled===true)});
      else if(m?.kind==="home")port.postMessage({kind:"homeResult",ok:home()});
      else if(["next","previous","seekForward","seekBack"].includes(m?.kind))port.postMessage({kind:"transportResult",ok:transport(m.kind,m.seconds)});
    });
    const mediaEvents=["pause","playing","waiting","resize"];
    for(const e of mediaEvents)document.addEventListener(e,layoutEvent,true);
    port.onDisconnect.addListener(()=>{if(transportTimer!==null)clearInterval(transportTimer);for(const e of mediaEvents)document.removeEventListener(e,layoutEvent,true);setBrowse(false);setPip(false);});
    port.postMessage({kind:"ready"});
    transportTimer=setInterval(reportTransport,1500);reportTransport();
  } catch (_) {setPip(false);}
})();
