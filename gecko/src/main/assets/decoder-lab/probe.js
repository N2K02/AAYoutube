(() => {
  "use strict";
  let previous = null, playedId = "";
  const isAd = () => !!document.querySelector(".html5-video-player.ad-showing");
  const mainVideo = () => document.querySelector(".html5-main-video") || document.querySelector("#movie_player video") || document.querySelector("video");
  function reportPlayer() {
    const v = mainVideo();
    const u = new URL(location.href);
    const id = u.pathname === "/watch" ? u.searchParams.get("v") : (u.pathname.match(/^\/(?:shorts|live)\/([A-Za-z0-9_-]{11})\/?$/)||[])[1];
    const valid = /^[A-Za-z0-9_-]{11}$/.test(id||"") ? id : "";
    if (!valid || playedId !== valid) playedId = "";
    const playing = !!(valid && v && !v.paused && !v.ended && v.readyState >= 2 && !isAd());
    if (playing) playedId=valid;
    const position = v && Number.isFinite(v.currentTime) ? Math.floor(v.currentTime) : -1;
    browser.runtime.sendNativeMessage("decoderLab",{kind:"playerState",id:valid,playing,played:!!valid&&playedId===valid&&!isAd(),position,title:document.title.slice(0,200),artist:String(navigator.mediaSession?.metadata?.artist||"").slice(0,200),durationMs:v&&Number.isFinite(v.duration)?Math.floor(v.duration*1000):-1,live:!!v&&v.duration===Infinity,ad:!!isAd()}).catch(()=>{});
  }
  window.addEventListener("play",reportPlayer,true);
  window.addEventListener("pause",reportPlayer,true);
  window.addEventListener("seeked",reportPlayer,true);
  setInterval(reportPlayer,5000);
  reportPlayer();
  function reportClock(){
    if(document.hidden||!playedId)return;
    const v=mainVideo();
    if(!v||isAd())return;
    const u=new URL(location.href);
    if(u.pathname!=="/watch"||u.searchParams.get("v")!==playedId)return;
    browser.runtime.sendNativeMessage("decoderLab",{kind:"lyricClock",id:playedId,positionMs:Math.floor(v.currentTime*1000),rate:v.playbackRate,moving:!v.paused&&!v.ended&&!v.seeking&&v.readyState>=3}).catch(()=>{});
  }
  setInterval(reportClock,1000);
  function sample() {
    const v = mainVideo();
    if (!v || isAd() || v.paused || v.ended || v.seeking || v.readyState < 3 || v.muted || v.volume === 0) { previous = null; return; }
    let count = -1;
    const kind = typeof v.mozDecodedFrames === "number" ? "gecko-decoded" : "browser-total";
    try {
      const n = kind === "gecko-decoded" ? v.mozDecodedFrames : v.getVideoPlaybackQuality().totalVideoFrames;
      if (Number.isSafeInteger(n) && n >= 0) count = n;
    } catch (_) {}
    const next = {v, src:v.currentSrc, route:location.href, clock:v.currentTime, count, kind, rate:v.playbackRate, hidden:document.hidden, at:performance.now()};
    const p = previous; previous = next;
    if (!p) return;
    const same = p.v === v && p.src === next.src && p.route === next.route && p.rate === next.rate &&
      p.hidden === next.hidden && p.kind === kind && count >= p.count && p.count >= 0;
    browser.runtime.sendNativeMessage("decoderLab", {kind,same,hidden:next.hidden,elapsedMs:Math.round(next.at-p.at),
      advanceMs:Math.round((next.clock-p.clock)*1000),frames:same?count-p.count:-1,rate:next.rate}).catch(() => {});
  }
  ["seeking","emptied","loadstart","pause","waiting","ratechange","visibilitychange","yt-navigate-finish"].forEach(e =>
    window.addEventListener(e, () => { previous = null; }, true));
  setInterval(sample, 10000);
})();
