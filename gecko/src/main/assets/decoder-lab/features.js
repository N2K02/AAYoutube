// Gecko isolated content script. No visibility spoofing or duplicate player.
(() => {
  "use strict";
  let cfg=null, pending=false, video=null, style=null, sbKey="", sb=[], rydKey="", dislikes=null;
  let appliedRoute="", appliedSpeed=null, appliedQuality=null, appliedCaptions=null, appliedLoop=null, retryQualityAt=0, retryCaptionsAt=0;
  const id=()=>{const u=new URL(location.href);const v=u.pathname==="/watch"?u.searchParams.get("v"):(u.pathname.match(/^\/(?:live|shorts)\/([A-Za-z0-9_-]{11})\/?$/)||[])[1];return /^[A-Za-z0-9_-]{11}$/.test(v||"")?v:"";};
  const ad=()=>!!document.querySelector(".html5-video-player.ad-showing");
  const channel=()=>String(navigator.mediaSession?.metadata?.artist||"").slice(0,200);
  let rateAppliedAt=0,rateExpected=1,rateTimer=null;
  const player=()=>{const p=document.getElementById("movie_player")||document.querySelector(".html5-video-player");return p&&(p.wrappedJSObject||p);};
  const css={
    hideShorts:"ytm-reel-shelf-renderer,ytd-reel-shelf-renderer,ytm-shorts-lockup-view-model,ytd-rich-section-renderer:has(a[href^='/shorts/']),ytm-pivot-bar-item-renderer:has(a[href^='/shorts']),ytm-pivot-bar-item-renderer:has(a[href='/shorts/']),ytd-guide-entry-renderer:has(a[href^='/shorts']),ytd-mini-guide-entry-renderer:has(a[href^='/shorts'])",
    hidePromos:"ytm-promoted-sparkles-web-renderer,ytd-promoted-sparkles-web-renderer,ytm-companion-ad-renderer,ytd-display-ad-renderer",
    hideComments:"ytm-comments-entry-point-header-renderer,ytm-comment-section-renderer,ytd-comments",
    hideEndCards:".ytp-ce-element,.ytp-endscreen-content"
  };
  function updateStyle(){
    if(!style){style=document.createElement("style");style.id="aay-gecko-preferences";document.documentElement.appendChild(style);}
    let rules=Object.keys(css).filter(k=>cfg[k]).map(k=>css[k]+"{display:none!important}").join("\n");
    if(cfg.fit==="fill"||cfg.fit==="stretch")rules+="\n.html5-video-player video{object-fit:"+(cfg.fit==="fill"?"cover":"fill")+"!important}";
    const zoom=Number(cfg.zoom);if(Number.isFinite(zoom)&&zoom>=50&&zoom<=200&&zoom!==100)rules+="\nhtml{text-size-adjust:"+zoom+"%!important}";
    if(style.textContent!==rules)style.textContent=rules;
  }
  function setPlayer(v){
    const route=id();
    if(!v||ad()||!route||v.readyState<1)return;
    if(video!==v||appliedRoute!==route){
      video=v;appliedRoute=route;appliedSpeed=null;appliedQuality=null;appliedCaptions=null;appliedLoop=null;
      retryQualityAt=0;retryCaptionsAt=0;clearTimeout(rateTimer);
    }
    const p=player(),rate=Number(cfg.speed),now=Date.now();
    if(appliedLoop!==!!cfg.loopVideo){v.loop=!!cfg.loopVideo;appliedLoop=v.loop;}
    if(appliedSpeed!==rate&&Number.isFinite(rate)&&rate>=.5&&rate<=2){
      rateAppliedAt=now;rateExpected=rate;
      try{v.playbackRate=rate;appliedSpeed=rate;}catch(_){}
    }
    const q=cfg.quality;
    if(appliedQuality!==q&&now>=retryQualityAt){
      retryQualityAt=now+5000;
      try{
        if(p&&typeof p.setPlaybackQualityRange==="function"&&["auto","tiny","small","medium","large","hd720","hd1080","hd1440","hd2160","highres"].includes(q)){
          p.setPlaybackQualityRange(q==="auto"?"tiny":q,q==="auto"?"highres":q);
          appliedQuality=q;
        }
      }catch(_){}
    }
    if(appliedCaptions!==cfg.captions&&now>=retryCaptionsAt){
      retryCaptionsAt=now+5000;
      try{
        if(cfg.captions==="default"){appliedCaptions=cfg.captions;}
        else if(cfg.captions==="off"){
          if(p&&typeof p.unloadModule==="function")p.unloadModule("captions");
          for(const t of v.textTracks)t.mode="disabled";
          if(v.textTracks.length||p&&typeof p.unloadModule==="function")appliedCaptions=cfg.captions;
        }else if(cfg.captions==="on"){
          if(p&&typeof p.loadModule==="function")p.loadModule("captions");
          if(p&&typeof p.getOption==="function"&&typeof p.setOption==="function"){
            const tracks=p.getOption("captions","tracklist");if(tracks&&tracks.length){p.setOption("captions","track",tracks[0]);appliedCaptions=cfg.captions;}
          }else if(v.textTracks.length){v.textTracks[0].mode="showing";appliedCaptions=cfg.captions;}
        }
      }catch(_){}
    }
  }
  async function communities(){
    const current=id(),sk=cfg.sponsorBlock&&current?current+":"+!!cfg.sponsorExtra:"",rk=cfg.returnDislike?current:"";
    if(sk!==sbKey){sbKey=sk;sb=[];
      if(sk)try{
        const hash=Array.from(new Uint8Array(await crypto.subtle.digest("SHA-256",new TextEncoder().encode(current))),x=>x.toString(16).padStart(2,"0")).join("");
        const cats=cfg.sponsorExtra?["sponsor","selfpromo","interaction","intro","outro"]:["sponsor","selfpromo","interaction"];
        const r=await fetch("https://sponsor.ajay.app/api/skipSegments/"+hash.slice(0,4)+"?categories="+encodeURIComponent(JSON.stringify(cats))+"&actionTypes=%5B%22skip%22%5D",{credentials:"omit"});
        const data=r.ok?await r.json():[];
        if(sbKey===sk&&Array.isArray(data)){const match=data.find(x=>x.videoID===current);sb=(match&&Array.isArray(match.segments)?match.segments:[]).slice(0,300).map(x=>x.segment).filter(x=>Array.isArray(x)&&x.length===2&&x.every(Number.isFinite)&&x[0]>=0&&x[1]>x[0]);}
      }catch(_){}
    }
    if(rk!==rydKey){rydKey=rk;dislikes=null;document.querySelectorAll(".aay-gecko-ryd").forEach(x=>x.remove());
      if(rk)try{const r=await fetch("https://returnyoutubedislikeapi.com/votes?videoId="+encodeURIComponent(current),{credentials:"omit"});const j=r.ok?await r.json():null;if(rydKey===rk&&j&&Number.isFinite(j.dislikes)&&j.dislikes>=0)dislikes=j.dislikes;}catch(_){}
    }
  }
  function tick(){
    if(!cfg)return;
    if(!cfg.returnDislike||rydKey!==id())document.querySelectorAll(".aay-gecko-ryd").forEach(x=>x.remove());
    const v=document.querySelector(".html5-main-video")||document.querySelector("#movie_player video")||document.querySelector("video");
    if(v){
      if(cfg.blockAds&&ad()){const b=document.querySelector(".ytp-skip-ad-button,.ytp-ad-skip-button,.ytp-ad-skip-button-modern");if(b)b.click();}
      if(!ad()&&cfg.sponsorBlock&&sbKey.startsWith(id()+":")&&!v.paused&&Number.isFinite(v.duration)){
        const s=sb.find(x=>v.currentTime>=x[0]&&v.currentTime<x[1]-.3&&x[1]<v.duration);if(s)v.currentTime=s[1];
      }
      if(cfg.autoContinue){for(const d of document.querySelectorAll("yt-confirm-dialog-renderer,ytm-confirm-dialog-renderer,tp-yt-paper-dialog")){
        if(/video paused[.\s]*continue watching/i.test(d.textContent||"")){const b=Array.from(d.querySelectorAll("button")).find(x=>/^(yes|continue)$/i.test((x.textContent||"").trim()));if(b)b.click();}
      }}
      setPlayer(v);
    }
    if(cfg.returnDislike&&rydKey===id()&&dislikes!==null){const b=document.querySelector("dislike-button-view-model button,#dislike-button button,button[aria-label^='Dislike' i],button[aria-label^='Disliked' i]");if(b){let s=b.querySelector(".aay-gecko-ryd");if(!s){s=document.createElement("span");s.className="aay-gecko-ryd";s.style.marginLeft="6px";b.appendChild(s);}s.textContent=new Intl.NumberFormat(undefined,{notation:"compact"}).format(dislikes);}}
  }
  async function refresh(){
    if(pending)return;pending=true;
    try{const c=await browser.runtime.sendNativeMessage("decoderLab",{kind:"preferences",id:id(),channel:channel()});if(c&&typeof c==="object"){cfg=c;updateStyle();tick();void communities();}}catch(_){}finally{pending=false;}
  }
  window.addEventListener("ratechange",e=>{
    if(!cfg?.rememberSpeed||e.target!==video||ad()||!id()||Date.now()-rateAppliedAt<1500)return;
    const selected=id(),v=video,rate=Number(v.playbackRate);
    if(!Number.isFinite(rate)||rate<.25||rate>2||Math.abs(rate-rateExpected)<.01)return;
    clearTimeout(rateTimer);
    rateTimer=setTimeout(()=>{
      if(!cfg?.rememberSpeed||id()!==selected||video!==v||ad()||Math.abs(v.playbackRate-rate)>.01)return;
      rateExpected=rate;
      browser.runtime.sendNativeMessage("decoderLab",{kind:"rememberSpeed",id:selected,channel:channel(),rate}).then(()=>refresh()).catch(()=>{});
    },400);
  },true);
  window.addEventListener("loadedmetadata",()=>{tick();void refresh();},true);
  window.addEventListener("timeupdate",e=>{if(cfg&&e.target===video&&!document.hidden)tick();},true);
  setInterval(refresh,5000);setInterval(tick,1000);void refresh();
})();
