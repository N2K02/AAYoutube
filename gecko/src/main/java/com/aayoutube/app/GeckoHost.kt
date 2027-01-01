package com.aayoutube.app

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.util.Log
import androidx.compose.runtime.*
import org.json.JSONObject
import org.mozilla.geckoview.*
import java.io.File

/** A single process-owned Gecko session. No alternate renderer or stream. */
internal object GeckoHost {
    private const val HOME = "https://m.youtube.com/"
    private lateinit var context: Context
    private var runtime: GeckoRuntime? = null
    var session: GeckoSession? = null
        private set
    private var media: MediaSession? = null
    val hasMedia get() = media != null
    var features: Long = 0L
        private set
    var positionMs = -1L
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
    var playing by mutableStateOf(false)
        private set
    var title by mutableStateOf("AAYouTube")
        private set
    var status by mutableStateOf("Starting Gecko")
        private set
    var evidence by mutableStateOf("No valid sample")
        private set
    var logs by mutableStateOf("")
        private set
    private val history = ArrayDeque<String>()
    private fun log(s: String) { Log.i("AAYouTube-Gecko",s); history.addLast(s); if(history.size>80) history.removeFirst(); logs=history.joinToString("\n") }
    fun allowed(url: String): Boolean = runCatching {
        val u=Uri.parse(url)
        u.scheme=="https" && u.userInfo==null && u.host?.lowercase() in setOf("youtube.com","www.youtube.com","m.youtube.com","youtu.be","accounts.google.com","consent.google.com","consent.youtube.com")
    }.getOrDefault(false)
    fun ensure(ctx: Context): GeckoSession {
        session?.let { return it }
        context=ctx.applicationContext
        val rt=runtime ?: run {
            val config=File(context.filesDir,"gecko-config.yaml")
            config.writeText("prefs:\n  media.suspend-background-video.enabled: true\n  media.suspend-background-video.delay-ms: 1000\n")
            GeckoRuntime.create(context,GeckoRuntimeSettings.Builder().configFilePath(config.absolutePath).remoteDebuggingEnabled(false).build()).also { runtime=it }
        }
        val s=GeckoSession(GeckoSessionSettings.Builder().suspendMediaWhenInactive(false).userAgentMode(GeckoSessionSettings.USER_AGENT_MODE_MOBILE).build())
        session=s
        ready=false; pendingUri=HOME
        val mine=++generation
        s.contentDelegate=object : GeckoSession.ContentDelegate {
            override fun onTitleChange(session: GeckoSession,title: String?) {
                if(GeckoHost.session===session) { GeckoHost.title=title?.take(200)?.ifBlank { "AAYouTube" } ?: "AAYouTube"; GeckoPlaybackService.instance?.refresh() }
            }
        }
        s.navigationDelegate=object : GeckoSession.NavigationDelegate {
            override fun onLoadRequest(session: GeckoSession,request: GeckoSession.NavigationDelegate.LoadRequest): GeckoResult<AllowOrDeny> =
                if(allowed(request.uri)) GeckoResult.allow() else GeckoResult.deny()
        }
        s.mediaSessionDelegate=object : MediaSession.Delegate {
            override fun onActivated(session: GeckoSession,mediaSession: MediaSession) { if(GeckoHost.session===session) { if(media!==mediaSession) resetMediaState(); media=mediaSession } }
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
            override fun onDeactivated(session: GeckoSession,mediaSession: MediaSession) { if(GeckoHost.session===session && media===mediaSession) { media=null; resetMediaState(); updatePlaying(false) } }
            override fun onPlay(session: GeckoSession,mediaSession: MediaSession) { if(GeckoHost.session===session) { media=mediaSession; updatePlaying(true) } }
            override fun onPause(session: GeckoSession,mediaSession: MediaSession) { if(GeckoHost.session===session && media===mediaSession) updatePlaying(false) }
            override fun onStop(session: GeckoSession,mediaSession: MediaSession) { if(GeckoHost.session===session && media===mediaSession) updatePlaying(false) }
        }
        s.open(rt)
        rt.webExtensionController.ensureBuiltIn("resource://android/assets/decoder-lab/","decoder-lab@n2k02.dev").accept({ extension ->
            if(generation==mine && session===s && extension!=null) {
                s.webExtensionController.setMessageDelegate(extension,object : WebExtension.MessageDelegate {
                    override fun onMessage(nativeApp: String,message: Any,sender: WebExtension.MessageSender): GeckoResult<Any>? {
                        if(generation!=mine || sender.session!==s || nativeApp!="decoderLab") return null
                        val d=message as? JSONObject ?: return null
                        val kind=d.optString("kind").takeIf { it=="gecko-decoded" || it=="browser-total" } ?: return null
                        val elapsed=d.optLong("elapsedMs",-1); val advance=d.optLong("advanceMs",-1); val frames=d.optLong("frames",-1)
                        evidence=GeckoPolicy.evidence(elapsed,advance,frames,d.optDouble("rate"),d.optBoolean("same"),kind=="gecko-decoded")
                        log("counter=$kind hidden=${d.optBoolean("hidden")} elapsedMs=${elapsed.coerceIn(-1,120000)} clockProgressMs=${advance.coerceIn(-1,600000)} frames=${frames.coerceIn(-1,600000)} evidence=$evidence")
                        return null
                    }
                },"decoderLab")
                status="Gecko ${BuildConfig.GECKO_VERSION}"
                ready=true; s.loadUri(pendingUri)
            } else if(generation==mine && session===s) {
                status="Gecko running; diagnostics unavailable"
                ready=true; s.loadUri(pendingUri)
            }
        },{ _ -> if(generation==mine && session===s) {
            status="Gecko running; diagnostics unavailable"
            ready=true; s.loadUri(pendingUri)
        } })
        return s
    }
    fun visibility(started: Boolean,browserVisible: Boolean) {
        foreground=started
        session?.setActive(GeckoPolicy.visible(started,!browserVisible))
        session?.setPriorityHint(if(started || playing) GeckoSession.PRIORITY_HIGH else GeckoSession.PRIORITY_DEFAULT)
    }
    fun open(url: String) { if(allowed(url)) { pendingUri=url; if(ready) session?.loadUri(url) } }
    fun home()=open(HOME)
    fun back() { session?.goBack() }
    fun play() { media?.play() }
    fun pause() { media?.pause() }
    fun supports(feature: Long) = features and feature != 0L
    fun next() { if(supports(MediaSession.Feature.NEXT_TRACK)) media?.nextTrack() }
    fun previous() { if(supports(MediaSession.Feature.PREVIOUS_TRACK)) media?.previousTrack() }
    fun seek(ms: Long) { if(supports(MediaSession.Feature.SEEK_TO)) GeckoPolicy.seek(ms,durationMs)?.let { media?.seekTo(it / 1000.0,false) } }
    fun stopPlayback() { media?.stop(); updatePlaying(false); GeckoPlaybackService.instance?.finishPlayback() }
    fun quit() {
        generation++; ready=false; media?.stop(); media=null; resetMediaState(); playing=false
        GeckoPlaybackService.instance?.finishPlayback()
        session?.close(); session=null; status="Stopped"
    }
    private fun updatePlaying(value: Boolean) {
        playing=value
        session?.setPriorityHint(if(foreground || playing) GeckoSession.PRIORITY_HIGH else GeckoSession.PRIORITY_DEFAULT)
        GeckoPlaybackService.instance?.let {
            if(value && foreground) runCatching { context.startForegroundService(Intent(context,GeckoPlaybackService::class.java)) }
            it.refresh(); return
        }
        if(value && foreground) {
            try { context.startForegroundService(Intent(context,GeckoPlaybackService::class.java)) }
            catch(_:RuntimeException) { media?.pause(); playing=false; log("Media service unavailable") }
        } else if(value) { media?.pause(); playing=false; log("Background start rejected without media service") }
    }
}
