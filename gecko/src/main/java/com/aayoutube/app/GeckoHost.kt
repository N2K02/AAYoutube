package com.aayoutube.app

import android.content.Context
import android.content.Intent
import android.util.Log
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.os.PowerManager
import android.os.Build
import android.app.ActivityManager
import androidx.compose.runtime.*
import org.json.JSONObject
import org.mozilla.geckoview.*
import java.io.File

internal data class GeckoInfoSample(
    val kind:String, val hidden:Boolean, val elapsedMs:Long, val advanceMs:Long,
    val frames:Long, val atMs:Long,
)

/** A single process-owned Gecko session. No alternate renderer or stream. */
internal object GeckoHost {
    private const val HOME = "https://m.youtube.com/"
    private lateinit var context: Context
    private var runtime: GeckoRuntime? = null
    var browserDataBusy by mutableStateOf(false)
        private set
    var browserDataMessage by mutableStateOf("")
        private set
    private var forceFreshHome=false
    private var maintenancePlaceholder:GeckoSession?=null
    var session: GeckoSession? = null
        private set
    private var media by mutableStateOf<MediaSession?>(null)

    // ---- Car projection state -----------------------------------------------
    /** Whether Android Auto video projection is connected. */
    private var carShownState by mutableStateOf(false)
    val carShown: Boolean get() = carShownState
    private var phoneStarted=false
    private var phoneBrowserVisible=false
    fun setCarShown(value:Boolean){
        if(carShown==value)return
        carShownState=value
        visibility(phoneStarted,phoneBrowserVisible)
        GeckoPlaybackService.instance?.carVisibilityChanged(value)
    }
    /** Called by the modern FullscreenCarService when it expects video projection. */
    fun expectCarVideo() { log("car video projection expected") }
    // ---- End car state ------------------------------------------------------
    val hasMedia get() = media != null
    var fullscreen by mutableStateOf(false)
        private set
    var lyricTrack by mutableStateOf<GeckoLyricTrack?>(null)
        private set
    var lyricClock=GeckoLyricClock()
        private set
    var videoId by mutableStateOf("")
        private set
    private var lastPageVideoId by mutableStateOf("")
    val watchSelected get()=lastPageVideoId.isNotEmpty()
    fun favourite(){GeckoLibrary.toggle(videoId,title,artist)}
    fun openSaved(id:String,seconds:Long=0){GeckoLibrary.url(id,seconds)?.let(::open)}
    var backgroundAudio by mutableStateOf(true)
        private set
    var recoveryEnabled by mutableStateOf(true)
        private set
    var thermalLevel by mutableIntStateOf(0)
        private set
    private var stalls=0
    private var retryUsed=false
    private var pauseRequested=false
    private var browserVisible by mutableStateOf(false)
    private var lastRecovery=0L
    private var thermalChanged=0L
    private var thermalCalm=Long.MIN_VALUE/2
    private var screenVisible by mutableStateOf(false)
    private var lastSessionActive by mutableStateOf<Boolean?>(null)
    private var lastPriority:Int?=null
    private var hiddenSince=-1L
    private var songReduced=false
    private fun resetSong(){songReduced=false;hiddenSince=if(browserVisible)-1L else SystemClock.elapsedRealtime();decoderSample=null;evidence="No valid sample"}
    fun clearSongReduction(){songReduced=false}
    private fun considerSong(hidden:Boolean,decoded:Boolean,verdict:String){
        if(songReduced||hiddenSince<0L)return
        val age=SystemClock.elapsedRealtime()-hiddenSince
        if(GeckoPolicy.songReduction(GeckoPreferences.smartSong,backgroundAudio,playing,!browserVisible&&hidden,decoded&&verdict=="frames-observed",age)){
            songReduced=true;log("Smart Song: hidden decoded frames remain; keeping stream quality for continuity")
        }
    }
    private val handler=Handler(Looper.getMainLooper())
    private val thermalSample=object:Runnable{
        override fun run(){
            if(!playing || session==null) return
            val now=SystemClock.elapsedRealtime()
            val thermal=if(Build.VERSION.SDK_INT>=29) context.getSystemService(PowerManager::class.java).currentThermalStatus else 0
            val memory=ActivityManager.MemoryInfo().also{context.getSystemService(ActivityManager::class.java).getMemoryInfo(it)}
            val decision=GeckoPolicy.thermal(thermal,if(memory.lowMemory) 2 else 0,thermalLevel,thermalChanged,thermalCalm,now)
            if(decision>=0){
                val target=(decision/4)%4
                val action=decision%4
                if(target<thermalLevel && thermalCalm==Long.MIN_VALUE/2) thermalCalm=now
                if(target>=thermalLevel) thermalCalm=Long.MIN_VALUE/2
                if(action==1 || action==3){
                    thermalLevel=if(action==1) target else (thermalLevel-1).coerceAtLeast(target)
                    thermalChanged=now;thermalCalm=Long.MIN_VALUE/2
                    log("thermal=$thermal level=$thermalLevel reason=${decision/16}")
                }
            }
            handler.postDelayed(this,15000)
        }
    }
    fun changeBackgroundAudio(value:Boolean){
        backgroundAudio=value;context.getSharedPreferences("gecko_settings",Context.MODE_PRIVATE).edit().putBoolean("background_audio",value).apply()
        context.getSharedPreferences("aay_features",Context.MODE_PRIVATE).edit().putBoolean("backgroundPlay",value).apply()
        if(!value)clearSongReduction()
        if(GeckoPolicy.pauseForVisibility(value,screenVisible,playing)) pause()
    }
    fun changeRecoveryEnabled(value:Boolean){
        recoveryEnabled=value;context.getSharedPreferences("gecko_settings",Context.MODE_PRIVATE).edit().putBoolean("recovery_enabled",value).apply()
    }
    private fun resetRecovery(){stalls=0;retryUsed=false;pauseRequested=false}
    private fun considerRecovery(verdict:String,hidden:Boolean){
        if(verdict!="clock-stalled" || hidden){stalls=0;return}
        stalls=(stalls+1).coerceAtMost(3)
        val now=SystemClock.elapsedRealtime()
        if(GeckoPolicy.recover(playing,foreground&&browserVisible,recoveryEnabled,!pauseRequested,!retryUsed,stalls,now-lastRecovery)){
            retryUsed=true;lastRecovery=now;log("bounded recovery requested");media?.play()
        }
    }
    var features by mutableLongStateOf(0L)
        private set
    var positionMs by mutableLongStateOf(-1L)
        private set
    var durationMs = -1L
        private set
    var speed = 1f
        private set
    var artist = ""
        private set
    private fun resetMediaState() { features=0; positionMs=-1; durationMs=-1; speed=1f; artist="" }
    private var foreground = false
    private var generation = 0
    private var ready = false
    private var pendingUri = HOME
    var authenticationActive by mutableStateOf(false)
        private set
    private var currentPageIsYoutube=false
    private var canGoBack=false
    private var layoutPort by mutableStateOf<WebExtension.Port?>(null)
    private var phonePip by mutableStateOf(false)
    private var phoneMini by mutableStateOf(false)
    private var domNext=false
    private var domPrevious=false
    private var domSeek=false
    private fun clearTransport(){domNext=false;domPrevious=false;domSeek=false}
    fun canSkip(forward:Boolean)=hasMedia&&GeckoPolicy.skipAvailable(supports(if(forward)MediaSession.Feature.NEXT_TRACK else MediaSession.Feature.PREVIOUS_TRACK),supports(MediaSession.Feature.SEEK_TO)&&positionMs>=0,watchSelected&&layoutPort!=null&&(if(forward)domNext else domPrevious),watchSelected&&layoutPort!=null&&domSeek)
    private fun skipTrack(forward:Boolean){
        if(!hasMedia)return
        val nativeTrack=supports(if(forward)MediaSession.Feature.NEXT_TRACK else MediaSession.Feature.PREVIOUS_TRACK)
        val nativeSeek=supports(MediaSession.Feature.SEEK_TO)&&positionMs>=0
        val domTrack=watchSelected&&layoutPort!=null&&(if(forward)domNext else domPrevious)
        val domSeekAvailable=watchSelected&&layoutPort!=null&&domSeek
        when(GeckoPolicy.skipRoute(GeckoPreferences.skipSeeks,nativeTrack,nativeSeek,domTrack,domSeekAvailable)){
            1->if(forward)media?.nextTrack() else media?.previousTrack()
            2->seek(GeckoPolicy.skip(positionMs,durationMs,forward,GeckoPreferences.seekSeconds))
            3->sendLayout(if(forward)"next" else "previous")
            4->sendLayout(if(forward)"seekForward" else "seekBack",seconds=GeckoPreferences.seekSeconds)
        }
    }
    private var layoutExtension:WebExtension?=null
    private var browse:GeckoBrowseSession?=null
    val canUseAppMini get()=layoutPort!=null&&playing&&watchSelected&&!authenticationActive&&!carShown
    fun newBrowseSession(onVideo:(String)->Unit):GeckoBrowseSession? {
        if(browserDataBusy)return null
        val rt=runtime?:return null
        val ext=layoutExtension?:return null
        browse?.close()
        return GeckoBrowseSession(rt,ext,onVideo).also{browse=it}
    }
    fun releaseBrowse(session:GeckoBrowseSession){if(browse===session)browse=null;session.close()}
    fun browseHome(){browse?.home()}
    fun browseBack()=browse?.back()==true
    private fun sendLayout(kind:String,enabled:Boolean=false,seconds:Int=10):Boolean {
        val port=layoutPort?:return false
        if(!currentPageIsYoutube||authenticationActive)return false
        return runCatching{port.postMessage(JSONObject().put("kind",kind).put("enabled",enabled).put("seconds",seconds));true}.getOrDefault(false)
    }
    fun phonePipLayout(enabled:Boolean){
        if(phonePip==enabled)return
        phonePip=enabled;log("pip layout requested=$enabled playing=$playing explicitPause=$pauseRequested")
        sendLayout("pip",phonePip||phoneMini)
    }
    fun phoneMiniLayout(enabled:Boolean){
        if(phoneMini==enabled)return
        phoneMini=enabled
        sendLayout("pip",phonePip||phoneMini)
    }
    fun homeFromRail(){
        if(!playing||authenticationActive){home();return}
        exitFullscreen()
        if(!sendLayout("home"))log("Home: native miniplayer bridge unavailable; keeping playback")
    }
    private fun pageKind(url:String?){
        val auth=GeckoPolicy.authenticationPage(url)
        if(auth!=authenticationActive){authenticationActive=auth;log(if(auth)"account navigation started" else "account navigation ended")}
        val wasYoutube=currentPageIsYoutube
        currentPageIsYoutube=GeckoPolicy.playbackPage(url)
        if(!currentPageIsYoutube&&(wasYoutube||hasMedia||playing)){
            clearTransport()
            val old=media
            media=null
            videoId="";lastPageVideoId="";lyricTrack=null;lyricClock=GeckoLyricClock()
            title="AAYouTube";fullscreen=false;resetMediaState();resetRecovery();resetSong();pauseRequested=true
            old?.pause()
            updatePlaying(false)
            GeckoPlaybackService.instance?.finishPlayback()
            log("media cleared outside YouTube playback")
        }
    }
    var pageProgress by mutableIntStateOf(0)
        private set
    var pageLoading by mutableStateOf(false)
        private set
    var pageProblem by mutableStateOf("")
        private set
    private var loadEpoch=0
    private var pageStartedAt=0L
    private var lastPageProgressAt=0L
    private fun armLoadWatchdog(s:GeckoSession,epoch:Int){
        handler.postDelayed({
            if(session===s&&loadEpoch==epoch&&pageLoading){
                val idle=SystemClock.elapsedRealtime()-lastPageProgressAt
                if(GeckoPolicy.loadStalled(pageLoading,idle)){
                    if(pageProblem!="Page loading stalled"){pageProblem="Page loading stalled";log("page load stalled progress=$pageProgress")}
                }
                armLoadWatchdog(s,epoch)
            }
        },20000L)
    }
    fun reloadPage(){
        if(!ready||playing)return
        pageProblem="";log("manual reload requested");session?.reload()
    }
    fun uiEvent(event:String){log("ui=$event")}
    private var extensionMessageSeen=false
    var playing by mutableStateOf(false)
        private set
    var title by mutableStateOf("AAYouTube")
        private set
    var status by mutableStateOf("Starting Gecko")
        private set
    val diagnosticPresentation get()=when {
        carShown -> "Android Auto projection"
        phonePip -> "Picture-in-picture"
        phoneMini && screenVisible -> "In-app mini player"
        browserVisible -> "Phone browser"
        screenVisible -> "Phone settings / covered browser"
        else -> "Background / screen not visible"
    }
    val diagnosticSession get()=when(lastSessionActive){true->"Active requested";false->"Inactive requested";null->"Not established"}
    val diagnosticExtension get()=if(layoutPort!=null) "Connected" else "Not connected"
    var diagnosticService by mutableStateOf("Not running")
        private set
    fun serviceDiagnostic(value:String){if(diagnosticService!=value){diagnosticService=value;log("service=$value")}}
    var diagnosticLastMediaEvent by mutableStateOf("No media event")
        private set
    var diagnosticLastPause by mutableStateOf("No pause recorded")
        private set
    var diagnosticUnexpectedPauses by mutableIntStateOf(0)
        private set
    var diagnosticPageEvent by mutableStateOf("No page event")
        private set
    var decoderSample by mutableStateOf<GeckoInfoSample?>(null)
        private set
    var evidence by mutableStateOf("No valid sample")
        private set
    var logs by mutableStateOf("")
        private set
    private val history = ArrayDeque<String>()
    private fun log(s: String) { Log.i("AAYouTube-Gecko",s); history.addLast(s); if(history.size>80) history.removeFirst(); logs=history.joinToString("\n") }
    fun allowed(url: String): Boolean = GeckoPolicy.allowedNavigation(url)
    private fun loadInitial(s:GeckoSession,mine:Int,message:String){
        if(generation!=mine || session!==s)return
        status=message
        if(!ready){ready=true;s.loadUri(pendingUri)}
    }
    fun ensure(ctx: Context): GeckoSession {
        if(browserDataBusy)return maintenancePlaceholder?:GeckoSession().also{maintenancePlaceholder=it}
        session?.let { return it }
        context=ctx.applicationContext
        GeckoLibrary.init(context)
        GeckoPreferences.init(context)
        LyricsPrefs.init(context)
        status="Starting Gecko"
        val prefs=context.getSharedPreferences("gecko_settings",Context.MODE_PRIVATE)
        backgroundAudio=prefs.getBoolean("background_audio",context.getSharedPreferences("aay_features",Context.MODE_PRIVATE).getBoolean("backgroundPlay",true));recoveryEnabled=prefs.getBoolean("recovery_enabled",true)
        resetRecovery()
        val rt=runtime ?: run {
            val config=File(context.filesDir,"gecko-config.yaml")
            config.writeText(GeckoRuntimeProfile.YAML)
            GeckoRuntime.create(context,GeckoRuntimeSettings.Builder().configFilePath(config.absolutePath).remoteDebuggingEnabled(false).consoleOutput(false).lowMemoryDetection(true).build()).also { runtime=it }
        }
        val s=GeckoSession(GeckoSessionSettings.Builder().usePrivateMode(false).suspendMediaWhenInactive(false)
            .userAgentMode(if(GeckoPreferences.desktop) GeckoSessionSettings.USER_AGENT_MODE_DESKTOP else GeckoSessionSettings.USER_AGENT_MODE_MOBILE)
            .viewportMode(if(GeckoPreferences.desktop) GeckoSessionSettings.VIEWPORT_MODE_DESKTOP else GeckoSessionSettings.VIEWPORT_MODE_MOBILE).build())
        session=s;fullscreen=false;lastSessionActive=null;lastPriority=null;pageProgress=0;pageLoading=false;pageProblem="";authenticationActive=false;currentPageIsYoutube=false;canGoBack=false
        ready=false; pendingUri=if(!forceFreshHome&&context.getSharedPreferences("aay_features",Context.MODE_PRIVATE).getBoolean("resumeLastPage",false)) GeckoLibrary.url(GeckoLibrary.lastId,GeckoLibrary.lastSeconds)?:HOME else HOME
        forceFreshHome=false
        val mine=++generation
        s.contentDelegate=object : GeckoSession.ContentDelegate {
            override fun onFullScreen(session:GeckoSession,fullScreen:Boolean){if(GeckoHost.session===session)fullscreen=fullScreen&&currentPageIsYoutube}
            override fun onTitleChange(session: GeckoSession,title: String?) {
                if(GeckoHost.session===session&&currentPageIsYoutube) { GeckoHost.title=title?.take(200)?.ifBlank { "AAYouTube" } ?: "AAYouTube"; GeckoPlaybackService.instance?.refresh() }
            }
        }
        extensionMessageSeen=false
        s.progressDelegate=object:GeckoSession.ProgressDelegate {
            override fun onPageStart(session:GeckoSession,url:String){
                if(GeckoHost.session!==session)return
                pageKind(url)
                pageStartedAt=SystemClock.elapsedRealtime();lastPageProgressAt=pageStartedAt;pageProgress=0;pageLoading=true;pageProblem=""
                val epoch=++loadEpoch
                log("page start")
                armLoadWatchdog(session,epoch)
            }
            override fun onProgressChange(session:GeckoSession,progress:Int){
                if(GeckoHost.session!==session)return
                val next=progress.coerceIn(0,100)
                if(next>pageProgress){lastPageProgressAt=SystemClock.elapsedRealtime();pageProblem=""}
                if(next/25!=pageProgress/25)log("page progress=$next")
                pageProgress=next
            }
            override fun onPageStop(session:GeckoSession,success:Boolean){
                if(GeckoHost.session!==session)return
                loadEpoch++;pageLoading=false;pageProblem=if(success)"" else "Page failed to load"
                if(success)pageProgress=100
                log("page stop success=$success elapsedMs=${SystemClock.elapsedRealtime()-pageStartedAt}")
            }
        }
        s.navigationDelegate=object : GeckoSession.NavigationDelegate {
            override fun onLocationChange(session:GeckoSession,url:String?,perms:List<GeckoSession.PermissionDelegate.ContentPermission>,hasUserGesture:Boolean){
                if(GeckoHost.session===session)pageKind(url)
            }
            override fun onCanGoBack(session:GeckoSession,canGoBack:Boolean){
                if(GeckoHost.session===session)GeckoHost.canGoBack=canGoBack
            }
            override fun onLoadRequest(session: GeckoSession,request: GeckoSession.NavigationDelegate.LoadRequest): GeckoResult<AllowOrDeny> {
                if(GeckoHost.session!==session)return GeckoResult.deny()
                if(!allowed(request.uri)){log("navigation denied by origin policy");return GeckoResult.deny()}
                if(request.target==GeckoSession.NavigationDelegate.TARGET_WINDOW_NEW){
                    // Keep trusted user-initiated links in our existing browser profile.
                    // Never replay form data or read authentication parameters.
                    if(GeckoPolicy.allowedPopup(request.uri,request.triggerUri,request.hasUserGesture,request.isRedirect)){
                        val url=request.uri
                        handler.post{if(GeckoHost.session===session)session.loadUri(url)}
                        log("trusted new-window navigation opened in current tab")
                    }else log("unrequested new window blocked")
                    return GeckoResult.deny()
                }
                return GeckoResult.allow()
            }
        }
        s.mediaSessionDelegate=object : MediaSession.Delegate {
            override fun onActivated(session: GeckoSession,mediaSession: MediaSession) { if(GeckoHost.session===session&&currentPageIsYoutube) { if(media!==mediaSession) { resetMediaState();resetRecovery() }; media=mediaSession } }
            override fun onFeatures(session: GeckoSession,mediaSession: MediaSession,features: Long) { if(GeckoHost.session===session && media===mediaSession) { GeckoHost.features=features; GeckoPlaybackService.instance?.refresh() } }
            override fun onPositionState(session: GeckoSession,mediaSession: MediaSession,state: MediaSession.PositionState) {
                if(GeckoHost.session===session && media===mediaSession) {
                    durationMs=GeckoPolicy.milliseconds(state.duration)
                    positionMs=GeckoPolicy.position(state.position,durationMs)
                    speed=GeckoPolicy.rate(state.playbackRate)
                    GeckoPlaybackService.instance?.refreshState()
                }
            }
            override fun onMetadata(session: GeckoSession,mediaSession: MediaSession,meta: MediaSession.Metadata) {
                if(GeckoHost.session===session && media===mediaSession) {
                    title=meta.title?.take(200)?.ifBlank { "AAYouTube" } ?: "AAYouTube"
                    artist=meta.artist?.take(200).orEmpty()
                    GeckoPlaybackService.instance?.refresh()
                }
            }
            override fun onDeactivated(session: GeckoSession,mediaSession: MediaSession) { if(GeckoHost.session===session && media===mediaSession) { diagnosticLastMediaEvent="Media session deactivated";log("media deactivated pip=$phonePip visible=$screenVisible");media=null; resetMediaState(); updatePlaying(false) } }
            override fun onPlay(session: GeckoSession,mediaSession: MediaSession) {
                if(GeckoHost.session!==session)return
                if(!GeckoPolicy.allowPlayback(currentPageIsYoutube,authenticationActive)){mediaSession.pause();return}
                if(media!==mediaSession){resetMediaState();resetRecovery()}
                media=mediaSession;pauseRequested=false;diagnosticLastMediaEvent="Playing";if(!playing)log("media play pip=$phonePip visible=$screenVisible");updatePlaying(true)
            }
            override fun onPause(session: GeckoSession,mediaSession: MediaSession) { if(GeckoHost.session===session && media===mediaSession){if(playing){diagnosticLastMediaEvent="Paused";if(!pauseRequested)diagnosticLastPause="Gecko pause callback; no app request recorded";if(!pauseRequested&&diagnosticUnexpectedPauses<Int.MAX_VALUE)diagnosticUnexpectedPauses++;log("media pause pip=$phonePip visible=$screenVisible explicit=$pauseRequested")};updatePlaying(false)} }
            override fun onStop(session: GeckoSession,mediaSession: MediaSession) { if(GeckoHost.session===session && media===mediaSession){diagnosticLastMediaEvent="Stopped";log("media stop pip=$phonePip visible=$screenVisible explicit=$pauseRequested");updatePlaying(false)} }
        }
        s.open(rt)
        // A broken extension must never leave a blank browser indefinitely.
        handler.postDelayed({if(!ready)loadInitial(s,mine,"Gecko running; extension still initializing")},5000L)
        rt.webExtensionController.ensureBuiltIn("resource://android/assets/decoder-lab/","decoder-lab@n2k02.dev").accept({ extension ->
            if(generation==mine && session===s && extension!=null) {
                layoutExtension=extension
                s.webExtensionController.setMessageDelegate(extension,object : WebExtension.MessageDelegate {
                    override fun onConnect(port:WebExtension.Port){
                        val sender=port.sender
                        if(generation!=mine||session!==s||sender.session!==s||!GeckoPolicy.allowedExtension(sender.url,sender.isTopLevel)){port.disconnect();return}
                        layoutPort?.disconnect()
                        layoutPort=port;clearTransport()
                        port.setDelegate(object:WebExtension.PortDelegate{
                            override fun onPortMessage(message:Any,port:WebExtension.Port){
                                if(layoutPort!==port||session!==s||generation!=mine||!currentPageIsYoutube)return
                                val data=message as? JSONObject?:return
                                when(data.optString("kind")){
                                    "ready"->sendLayout("pip",phonePip||phoneMini)
                                    "pipApplied"->log("PiP video layout applied="+data.optBoolean("ok"))
                                    "homeResult"->log("Home native miniplayer requested="+data.optBoolean("ok"))
                                    "transportState"->{val n=data.optBoolean("next");val p=data.optBoolean("previous");val k=data.optBoolean("seek");if(n!=domNext||p!=domPrevious||k!=domSeek){domNext=n;domPrevious=p;domSeek=k;GeckoPlaybackService.instance?.refresh()}}
                                    "transportResult"->log("DOM transport accepted="+data.optBoolean("ok"))
                                    "layoutMedia"->{
                                        val event=data.optString("event").takeIf{it in setOf("pause","playing","waiting","resize")}?:return
                                        val hidden=data.optBoolean("hidden")
                                        val readyState=data.optInt("ready").coerceIn(0,4)
                                        diagnosticPageEvent="$event · "+(if(hidden)"document hidden" else "document visible")+" · ready $readyState/4"
                                        log("layout media event=$event hidden=$hidden ready=$readyState")
                                    }
                                }
                            }
                            override fun onDisconnect(port:WebExtension.Port){if(layoutPort===port){layoutPort=null;clearTransport();GeckoPlaybackService.instance?.refresh()}}
                        })
                    }
                    override fun onMessage(nativeApp: String,message: Any,sender: WebExtension.MessageSender): GeckoResult<Any>? {
                        if(generation!=mine || sender.session!==s || nativeApp!="decoderLab" || !currentPageIsYoutube || !GeckoPolicy.allowedExtension(sender.url,sender.isTopLevel)) return null
                        val d=message as? JSONObject ?: return null
                        if(!extensionMessageSeen){extensionMessageSeen=true;log("extension messaging active")}
                        if(d.optString("kind")=="lyricClock"){
                            val id=d.optString("id");val pos=d.optLong("positionMs",-1);val rate=d.optDouble("rate")
                            if(id==videoId&&id.isNotEmpty()&&pos in 0L..604800000L&&rate.isFinite()&&rate in 0.25..4.0){lyricClock=GeckoLyricClock(id,pos,d.optBoolean("moving"),rate.toFloat(),SystemClock.elapsedRealtime())}
                            return null
                        }
                        if(d.optString("kind")=="preferences"){
                            val id=d.optString("id")
                            val channel=if(id.isNotEmpty()&&id==lastPageVideoId)d.optString("channel").take(200).ifBlank{artist} else ""
                            return GeckoResult.fromValue(GeckoPreferences.json(channel,false) as Any)
                        }
                        if(d.optString("kind")=="rememberSpeed"){
                            val id=d.optString("id");val rate=d.optDouble("rate")
                            if(id.isNotEmpty()&&id==videoId&&rate.isFinite()&&rate in .25..2.0)
                                GeckoPreferences.recordSpeed(d.optString("channel").take(200).ifBlank{artist},rate.toFloat())
                            return null
                        }
                        if(d.optString("kind")=="playerState"){
                            val id=d.optString("id").takeIf(GeckoLibrary::validId).orEmpty()
                            if(id!=lastPageVideoId){clearTransport();lastPageVideoId=id;videoId="";lyricTrack=null;lyricClock=GeckoLyricClock();resetRecovery();resetSong();GeckoPlaybackService.instance?.refresh()}
                            if(id.isNotEmpty() && d.optBoolean("played")){
                                val duration=d.optLong("durationMs",-1)
                                val name=d.optString("title").take(200).removeSuffix(" - YouTube")
                                val author=d.optString("artist").take(200).ifBlank{artist}
                                val candidate=GeckoLyricTrack(id,name,author,duration,d.optBoolean("live"),d.optBoolean("ad"))
                                if(candidate.title.isNotBlank()&&candidate!=lyricTrack)lyricTrack=candidate
                            }
                            if(d.optBoolean("ad")){lyricClock=GeckoLyricClock();return null}
                            val seconds=d.optLong("position",-1)
                            if(d.optBoolean("playing") && id.isNotEmpty() && seconds in 0L..604800L){
                                videoId=id;GeckoLibrary.record(id,d.optString("title").take(200),artist,seconds)
                            } else if(id.isNotEmpty() && id==videoId && seconds in 0L..604800L && d.optBoolean("played")) {
                                GeckoLibrary.record(id,d.optString("title").take(200),artist,seconds)
                            }
                            return null
                        }
                        val kind=d.optString("kind").takeIf { it=="gecko-decoded" || it=="browser-total" } ?: return null
                        val elapsed=d.optLong("elapsedMs",-1); val advance=d.optLong("advanceMs",-1); val frames=d.optLong("frames",-1)
                        evidence=GeckoPolicy.evidence(elapsed,advance,frames,d.optDouble("rate"),d.optBoolean("same"),kind=="gecko-decoded")
                        decoderSample=if(evidence=="unknown")null else GeckoInfoSample(kind,d.optBoolean("hidden"),elapsed,advance,frames,SystemClock.elapsedRealtime())
                        considerRecovery(evidence,d.optBoolean("hidden",true))
                        considerSong(d.optBoolean("hidden",false),kind=="gecko-decoded",evidence)
                        log("counter=$kind hidden=${d.optBoolean("hidden")} elapsedMs=${elapsed.coerceIn(-1,120000)} clockProgressMs=${advance.coerceIn(-1,600000)} frames=${frames.coerceIn(-1,600000)} evidence=$evidence")
                        return null
                    }
                },"decoderLab")
                log("built-in extension registered")
                loadInitial(s,mine,"Gecko ${BuildConfig.GECKO_VERSION}")
            } else loadInitial(s,mine,"Gecko running; diagnostics unavailable")
        },{ _ -> loadInitial(s,mine,"Gecko running; diagnostics unavailable") })
        return s
    }
    fun visibility(started: Boolean,browserVisible: Boolean) {
        phoneStarted=started;phoneBrowserVisible=browserVisible
        val active=GeckoPolicy.sessionActive(started,carShown)
        if(foreground!=started||this.browserVisible!=(started&&browserVisible||carShown))log("visibility started=$started browser=$active")
        foreground=started
        val wasVisible=this.browserVisible
        this.browserVisible=started&&browserVisible||carShown
        if(wasVisible!=this.browserVisible||hiddenSince<0L&&!this.browserVisible)resetSong()
        screenVisible=started||carShown
        if(GeckoPolicy.pauseForVisibility(backgroundAudio,screenVisible,playing)) pause("visibility policy")
        val s=session
        if(s!=null && active!=lastSessionActive){lastSessionActive=active;s.setActive(active)}
        syncPriority()
    }
    fun reassertVisibleSession(){if(screenVisible){session?.setActive(true);lastSessionActive=true;log("visible PiP session reasserted")}}
    private fun syncPriority(){
        val s=session?:return
        val priority=if(GeckoPolicy.highPriority(foreground,playing))GeckoSession.PRIORITY_HIGH else GeckoSession.PRIORITY_DEFAULT
        if(lastPriority!=priority){lastPriority=priority;s.setPriorityHint(priority)}
    }
    fun open(url: String) { if(!browserDataBusy&&allowed(url)) { clearTransport();videoId="";lyricTrack=null;lyricClock=GeckoLyricClock();lastPageVideoId="";resetRecovery();resetSong();pendingUri=url; if(ready) session?.loadUri(url) } }
    fun search(query: String) { open("https://m.youtube.com/results?search_query=${java.net.URLEncoder.encode(query,"UTF-8")}") }
    fun home()=open(HOME)
    fun back() { if(fullscreen) session?.exitFullScreen() else if(canGoBack) session?.goBack() else if(authenticationActive) home() }
    fun exitFullscreen(){if(fullscreen) session?.exitFullScreen()}
    fun changeDesktopMode(){
        val s=session?:return
        s.settings.userAgentMode=if(GeckoPreferences.desktop) GeckoSessionSettings.USER_AGENT_MODE_DESKTOP else GeckoSessionSettings.USER_AGENT_MODE_MOBILE
        s.settings.viewportMode=if(GeckoPreferences.desktop) GeckoSessionSettings.VIEWPORT_MODE_DESKTOP else GeckoSessionSettings.VIEWPORT_MODE_MOBILE
    }
    fun play() { pauseRequested=false;media?.play() }
    fun pause(source:String="app control") { pauseRequested=true;stalls=0;diagnosticLastPause="App request: $source";log("pause requested by app source=$source");media?.pause() }
    fun supports(feature: Long) = features and feature != 0L
    fun next()=skipTrack(true)
    fun previous()=skipTrack(false)
    fun seek(ms: Long) { if(supports(MediaSession.Feature.SEEK_TO)) GeckoPolicy.seek(ms,durationMs)?.let { media?.seekTo(it / 1000.0,false) } }
    fun stopPlayback() { pauseRequested=true;stalls=0;media?.stop(); updatePlaying(false); GeckoPlaybackService.instance?.finishPlayback() }
    fun clearBrowserData(action:GeckoBrowserDataAction,detachView:()->Unit){
        val rt=runtime
        if(!GeckoBrowserDataPolicy.canStart(browserDataBusy,carShown,rt!=null)){browserDataMessage="Browser data cannot be cleared right now.";return}
        browserDataBusy=true;browserDataMessage="";forceFreshHome=true
        fun complete(success:Boolean){
            maintenancePlaceholder=null
            browserDataMessage=if(success)action.success else "Could not finish clearing browser data. Please retry."
            status="Browser data maintenance finished";browserDataBusy=false
            log("browser data action=${action.name} success=$success")
        }
        try{
            detachView()
            closeBrowser("Clearing browser data")
            requireNotNull(rt).storageController.clearData(action.flags).accept({handler.post{complete(true)}},{handler.post{complete(false)}})
        }catch(_:RuntimeException){complete(false)}
    }
    fun quit(){if(!browserDataBusy)closeBrowser("Stopped")}
    private fun closeBrowser(finalStatus:String) {
        browse?.close();browse=null
        layoutPort?.disconnect();layoutPort=null;phonePip=false;phoneMini=false;layoutExtension=null;clearTransport()
        GeckoSleep.cancel();fullscreen=false;lyricTrack=null;lyricClock=GeckoLyricClock();videoId="";lastPageVideoId="";generation++; ready=false; handler.removeCallbacks(thermalSample)
        val oldSession=session;val oldMedia=media
        session=null;media=null;resetMediaState();playing=false;lastSessionActive=null;lastPriority=null;loadEpoch++;pageLoading=false;pageProblem=""
        decoderSample=null;evidence="No valid sample";diagnosticLastMediaEvent="Session closed";diagnosticPageEvent="No page event";screenVisible=false;browserVisible=false;phoneStarted=false;phoneBrowserVisible=false;carShownState=false;hiddenSince=-1L;songReduced=false;foreground=false;thermalLevel=0;thermalChanged=0;thermalCalm=Long.MIN_VALUE/2
        GeckoPlaybackService.instance?.finishPlayback()
        oldMedia?.stop();oldSession?.close();authenticationActive=false;currentPageIsYoutube=false;canGoBack=false;status=finalStatus
    }
    private fun updatePlaying(value: Boolean) {
        if(value && (!GeckoPolicy.allowPlayback(currentPageIsYoutube,authenticationActive)||GeckoPolicy.pauseForVisibility(backgroundAudio,screenVisible,true))) {
            pause();return
        }
        val changed=playing!=value
        playing=value
        if(!value){decoderSample=null;evidence="No valid sample"}
        if(changed){handler.removeCallbacks(thermalSample);if(value) handler.post(thermalSample) else stalls=0}
        syncPriority()
        GeckoPlaybackService.instance?.let {
            if(value && GeckoPolicy.canStartPlaybackService(foreground,carShown) && changed) runCatching { context.startForegroundService(Intent(context,GeckoPlaybackService::class.java)) }
            it.refresh(); return
        }
        if(value && GeckoPolicy.canStartPlaybackService(foreground,carShown)) {
            try { context.startForegroundService(Intent(context,GeckoPlaybackService::class.java)) }
            catch(_:RuntimeException) { media?.pause(); playing=false; log("Media service unavailable") }
        } else if(value) { media?.pause(); playing=false; log("Background start rejected without media service") }
    }
}
