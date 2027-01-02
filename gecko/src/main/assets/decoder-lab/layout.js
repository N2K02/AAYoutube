// Presentation-only changes to the existing first-party player. No media reload or clone.
(() => {
  "use strict";
  const video = () => document.querySelector(".html5-main-video") || document.querySelector("#movie_player video") || document.querySelector("video");
  const root = document.documentElement;
  let active=false, target=null, ancestors=[], sheet=null, observer=null;
  const css = "html.aay-gecko-pip,html.aay-gecko-pip body{margin:0!important;padding:0!important;overflow:hidden!important;background:#000!important}" +
    "html.aay-gecko-pip body *{visibility:hidden!important}" +
    "html.aay-gecko-pip .aay-gecko-pip-ancestor{transform:none!important;filter:none!important;perspective:none!important;contain:none!important;clip-path:none!important;overflow:visible!important;z-index:auto!important}" +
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
  let port;
  try {
    port=browser.runtime.connectNative("decoderLab");
    port.onMessage.addListener(m=>{
      if(m?.kind==="pip")port.postMessage({kind:"pipApplied",ok:setPip(m.enabled===true)});
      else if(m?.kind==="home")port.postMessage({kind:"homeResult",ok:home()});
    });
    port.onDisconnect.addListener(()=>setPip(false));
    port.postMessage({kind:"ready"});
  } catch (_) {setPip(false);}
})();
