package com.aayoutube.app

import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.content.Context
import android.view.View
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.AudioAttributes
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.analytics.AnalyticsListener
import androidx.media3.ui.PlayerView
import org.json.JSONObject
import org.mozilla.geckoview.*
import java.io.File

/** Opt-in phone measurement lab. No production playback handoff or credential transfer. */
@androidx.annotation.OptIn(UnstableApi::class)
class DecoderLabActivity : ComponentActivity() {
    companion object {
        private var runtime: GeckoRuntime? = null
        private const val EXTENSION = "decoder-lab@n2k02.dev"
        private fun runtime(context: Context): GeckoRuntime {
            runtime?.let { return it }
            val config = File(context.filesDir, "decoder-lab-gecko.yaml")
            config.writeText("prefs:\n  media.suspend-background-video.enabled: true\n  media.suspend-background-video.delay-ms: 1000\n")
            return GeckoRuntime.create(context.applicationContext, GeckoRuntimeSettings.Builder()
                .configFilePath(config.absolutePath).remoteDebuggingEnabled(false).build()).also { runtime = it }
        }
    }
    private var gecko: GeckoSession? = null
    private var geckoView: GeckoView? = null
    private var nativePlayer: ExoPlayer? = null
    private var nativeView: PlayerView? = null
    private var panel by mutableStateOf<View?>(null)
    private var status by mutableStateOf("Choose a test engine")
    private var engine by mutableStateOf("")
    private var visible = false
    private var generation = 0
    private var audioOnly by mutableStateOf(false)
    private var videoReleased = false
    private val handler = Handler(Looper.getMainLooper())
    private var clockAt = 0L
    private var lastPos = 0L
    private fun log(s: String) = AppLog.add("DECODER-LAB", s)
    private val sampler = object : Runnable {
        override fun run() {
            if (WebHost.carProjectionActive() || WebHost.snapshot.value.playing || WebHost.snapshot.value.buffering) {
                closeEngine(); finish(); return
            }
            nativePlayer?.let { p ->
                val now = SystemClock.elapsedRealtime()
                val pos = p.currentPosition
                if (clockAt > 0 && p.isPlaying) log("media3 visible=$visible audioOnly=$audioOnly videoSelected=${p.currentTracks.isTypeSelected(C.TRACK_TYPE_VIDEO)} audioSelected=${p.currentTracks.isTypeSelected(C.TRACK_TYPE_AUDIO)} videoReleased=$videoReleased elapsedMs=${now-clockAt} clockProgressMs=${pos-lastPos}")
                clockAt = now; lastPos = pos
            }
            handler.postDelayed(this, 10000)
        }
    }
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (!BuildConfig.DEBUG || WebHost.carProjectionActive()) { finish(); return }
        WebHost.cmd("pause")
        handler.postDelayed(sampler, 10000)
        setContent {
            AAYoutubeTheme {
                var source by remember { mutableStateOf("https://storage.googleapis.com/exoplayer-test-media-0/BigBuckBunny_320x180.mp4") }
                Surface(Modifier.fillMaxSize()) {
                    Column(Modifier.fillMaxSize().safeDrawingPadding().padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                            Text("Decoder lab", style = MaterialTheme.typography.titleLarge)
                            Text("AAYouTube", style = MaterialTheme.typography.titleMedium)
                        }
                        Text(status)
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Button(onClick = { startGecko() }) { Text("GeckoView") }
                            OutlinedButton(onClick = { finish() }) { Text("Exit") }
                        }
                        OutlinedTextField(source, { source = it }, label = { Text("Direct HTTPS test media") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Button(onClick = { startNative(source) }) { Text("Media3") }
                            if (engine == "media3") OutlinedButton(onClick = { audioOnly = !audioOnly; applyNativeMode() }) { Text(if (audioOnly) "Restore video" else "Audio only") }
                        }
                        val current = panel
                        if (current != null) key(current) { AndroidView(factory = { current }, modifier = Modifier.weight(1f).fillMaxWidth()) }
                    }
                }
            }
        }
    }
    private fun startGecko() {
        if (WebHost.carProjectionActive()) return
        WebHost.cmd("pause"); closeEngine()
        val mine = generation
        try {
            val rt = runtime(this)
            val session = GeckoSession(GeckoSessionSettings.Builder().suspendMediaWhenInactive(false).build())
            gecko = session
            val view = GeckoView(this)
            geckoView = view
            session.open(rt); view.setSession(session)
            panel = view; engine = "gecko"; status = "Initializing Gecko diagnostics"
            rt.webExtensionController.ensureBuiltIn("resource://android/assets/decoder-lab/", EXTENSION).accept(
                { extension ->
                    if (generation == mine && gecko === session && extension != null) {
                        session.webExtensionController.setMessageDelegate(extension, object : WebExtension.MessageDelegate {
                            override fun onMessage(nativeApp: String, message: Any, sender: WebExtension.MessageSender): GeckoResult<Any>? {
                                if (generation != mine || sender.session !== session || nativeApp != "decoderLab") return null
                                val d = message as? JSONObject ?: return null
                                val kind = d.optString("kind").takeIf { it == "gecko-decoded" || it == "browser-total" } ?: return null
                                val elapsed = d.optLong("elapsedMs", -1); val advance = d.optLong("advanceMs", -1); val frames = d.optLong("frames", -1)
                                val verdict = DecoderLabEvidence.classify(elapsed, advance, frames, d.optDouble("rate"), d.optBoolean("same"))
                                log("gecko visible=$visible hidden=${d.optBoolean("hidden")} counter=$kind elapsedMs=${elapsed.coerceIn(-1,120000)} clockProgressMs=${advance.coerceIn(-1,600000)} frames=${frames.coerceIn(-1,600000)} evidence=$verdict")
                                return null
                            }
                        }, "decoderLab")
                        status = "Play a video, then leave the app"
                        session.loadUri("https://m.youtube.com/")
                        session.setActive(visible)
                    }
                },
                { _ -> if (generation == mine) { closeEngine(); status = "Gecko diagnostics failed" } }
            )
        } catch (_: Exception) { closeEngine(); status = "Gecko startup failed" }
          catch (_: LinkageError) { closeEngine(); status = "Gecko native library unavailable" }
    }
    private fun startNative(source: String) {
        val uri = android.net.Uri.parse(source.trim())
        if (uri.scheme != "https" || uri.host.isNullOrBlank() || uri.userInfo != null) { status = "Use a direct HTTPS media URL"; return }
        if (WebHost.carProjectionActive()) return
        WebHost.cmd("pause"); closeEngine()
        try {
            val p = ExoPlayer.Builder(this).build()
            nativePlayer = p
            val view = PlayerView(this); nativeView = view; view.player = p
            panel = view; engine = "media3"; videoReleased = false; audioOnly = false
            p.setAudioAttributes(AudioAttributes.DEFAULT, true)
            p.addAnalyticsListener(object : AnalyticsListener {
                override fun onVideoDecoderInitialized(eventTime: AnalyticsListener.EventTime, decoderName: String, initializedTimestampMs: Long, initializationDurationMs: Long) {
                    videoReleased = false; log("media3 video decoder initialized")
                }
                override fun onVideoDecoderReleased(eventTime: AnalyticsListener.EventTime, decoderName: String) {
                    videoReleased = true; log("media3 video decoder released")
                }
            })
            p.setMediaItem(MediaItem.fromUri(uri)); p.prepare(); applyNativeMode()
            status = "Press Play; toggle Audio only or leave the app"
        } catch (_: Exception) { closeEngine(); status = "Media3 startup failed" }
    }
    private fun applyNativeMode() {
        val p = nativePlayer ?: return
        p.trackSelectionParameters = p.trackSelectionParameters.buildUpon()
            .setTrackTypeDisabled(C.TRACK_TYPE_VIDEO, audioOnly || !visible).build()
    }
    override fun onStart() {
        super.onStart(); visible = true
        if (WebHost.carProjectionActive()) { closeEngine(); finish(); return }
        gecko?.setActive(true); applyNativeMode()
    }
    override fun onStop() { visible = false; gecko?.setActive(false); applyNativeMode(); super.onStop() }
    private fun closeEngine() {
        generation++; panel = null
        geckoView?.releaseSession(); geckoView = null; gecko?.close(); gecko = null
        nativeView?.player = null; nativeView = null; nativePlayer?.release(); nativePlayer = null
        engine = ""; clockAt = 0; lastPos = 0
    }
    override fun onDestroy() { handler.removeCallbacks(sampler); closeEngine(); super.onDestroy() }
}
