package com.aayoutube.app

import android.app.KeyguardManager
import android.content.Context
import android.graphics.PixelFormat
import android.hardware.display.DisplayManager
import android.hardware.display.VirtualDisplay
import android.media.ImageReader
import android.media.projection.MediaProjection
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.view.Surface
import android.view.WindowManager
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

/**
 * The Google Maps or Waze that already runs on the phone, as Android's own "Share one app" hands it over.
 *
 * Android allows one virtual display for each yes of the user, so it is made once and stays. While no card is on
 * the car's screen it draws into [Nowhere]: without any surface Android would no longer say when the map comes
 * back to the phone's screen, and the card would stay away.
 * Logged without places, routes or street names: they are only in the picture, which goes nowhere else.
 */
internal object RunningMap {
    /** [width] and [height] are the shared window's own. */
    data class State(val sharing: Boolean = false, val visible: Boolean = false, val width: Int = 0, val height: Int = 0)

    /** Sharing one app instead of the whole screen came with Android 14. */
    val supported: Boolean get() = Build.VERSION.SDK_INT >= 34

    private val main by lazy { Handler(Looper.getMainLooper()) }
    private val _state = MutableStateFlow(State())
    val state: StateFlow<State> = _state
    /** Hidden on the car's screen, by the card's own button or the one in the video controls. A new yes shows it again. */
    val closed = MutableStateFlow(false)
    /** The user has answered the note on the phone, or ended the sharing: no second note for the same drive. */
    val answered = MutableStateFlow(false)
    /** Whether a car's screen shows our playing video. Without it nothing leads to a map app. */
    val carVideo = CarVideoOnScreen()
    private var app: Context? = null
    private var projection: MediaProjection? = null
    private var display: VirtualDisplay? = null
    private var surface: Surface? = null
    private var nowhere: Nowhere? = null
    private var onEnd: () -> Unit = {}
    private val forget = Runnable { stop("no video in the car for ${MapCardPolicy.KEEP_MS / 60_000} min") }

    private val callback = object : MediaProjection.Callback() {
        override fun onStop() = ended("Android", byAndroid = true)

        override fun onCapturedContentResize(width: Int, height: Int) {
            // Android says so again whenever the card's own size changes.
            if (width != _state.value.width || height != _state.value.height) log("shared window ${width}x$height")
            _state.value = _state.value.copy(width = width, height = height)
        }

        override fun onCapturedContentVisibilityChanged(isVisible: Boolean) {
            log("shared app " + if (isVisible) "is seen on the phone" else "is not seen on the phone (${phone()})")
            _state.value = _state.value.copy(visible = isVisible)
        }
    }

    /** From the foreground service only: Android refuses it otherwise. */
    fun start(context: Context, granted: MediaProjection, onEnd: () -> Unit) {
        this.onEnd = {} // the service goes on with the new yes
        stop("shared again")
        app = context.applicationContext
        projection = granted
        this.onEnd = onEnd
        granted.registerCallback(callback, main)
        val (width, height) = screen(context)
        val card = surface
        val first = card ?: Nowhere(main).also { nowhere = it }.surface
        display = runCatching {
            granted.createVirtualDisplay("AAYoutube map card",
                if (card == null) Nowhere.WIDTH else width, if (card == null) Nowhere.HEIGHT else height, context.resources.displayMetrics.densityDpi,
                DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR, first, null, main)
        }.onFailure { log("sharing failed: ${it.javaClass.simpleName}") }.getOrNull()
        if (display == null) return stop("no display")
        closed.value = false
        answered.value = true
        // Until Android says otherwise: the app that was picked has just come to the front.
        _state.value = State(sharing = true, visible = true, width = width, height = height)
        log("sharing started, screen ${width}x$height, card waits=${surface == null}")
        if (surface == null) main.postDelayed(forget, MapCardPolicy.KEEP_MS)
    }

    /** The card's surface, in the size that it is drawn. A second card (Android Auto replaces its window) takes over. */
    fun show(on: Surface, width: Int, height: Int) {
        main.removeCallbacks(forget)
        surface = on
        draw(on, width, height)
        nowhere?.close()
        nowhere = null
    }

    private fun draw(on: Surface, width: Int, height: Int) {
        val d = display ?: return
        runCatching {
            d.surface = on
            d.resize(width, height, app?.resources?.displayMetrics?.densityDpi ?: 320)
        }.onFailure { log("surface refused: ${it.javaClass.simpleName}") }
    }

    fun hide(from: Surface) {
        if (surface !== from) return
        surface = null
        if (display != null) {
            val idle = nowhere ?: Nowhere(main).also { nowhere = it }
            draw(idle.surface, Nowhere.WIDTH, Nowhere.HEIGHT)
            main.removeCallbacks(forget)
            main.postDelayed(forget, MapCardPolicy.KEEP_MS)
        }
    }

    /** The player is gone or the switch is off: the next video in the car may ask again. */
    fun forgetAnswers() {
        answered.value = false
        closed.value = false
    }

    fun stop(why: String, byUser: Boolean = false) {
        val p = projection ?: return
        ended(why, byUser)
        runCatching { p.stop() }
    }

    private fun ended(why: String, byUser: Boolean = false, byAndroid: Boolean = false) {
        val p = projection ?: return
        projection = null
        answered.value = MapCardPolicy.answeredAfterEnd(byUser, byAndroid, phoneInUse())
        log("sharing stopped: $why (${phone()}), asks again=${!answered.value}")
        main.removeCallbacks(forget)
        runCatching { p.unregisterCallback(callback) }
        runCatching { display?.release() }
        display = null
        nowhere?.close()
        nowhere = null
        _state.value = State()
        onEnd().also { onEnd = {} }
    }

    /** A few pixels that nobody looks at. Each picture is given back unread, so that Android never waits for it. */
    private class Nowhere(handler: Handler) {
        private val reader = ImageReader.newInstance(WIDTH, HEIGHT, PixelFormat.RGBA_8888, 2).apply {
            setOnImageAvailableListener({ runCatching { it.acquireLatestImage()?.close() } }, handler)
        }
        val surface: Surface = reader.surface
        fun close() = reader.close()

        companion object { const val WIDTH = 18; const val HEIGHT = 40 }
    }

    private fun phoneInUse(): Boolean {
        val c = app ?: return true
        return c.getSystemService(KeyguardManager::class.java)?.isKeyguardLocked != true &&
            c.getSystemService(PowerManager::class.java)?.isInteractive == true
    }

    /** Android stops the sharing when the phone locks, without saying so. */
    private fun phone(): String {
        val c = app ?: return "phone unknown"
        val locked = c.getSystemService(KeyguardManager::class.java)?.isKeyguardLocked == true
        val on = c.getSystemService(PowerManager::class.java)?.isInteractive == true
        return "phone locked=$locked screen on=$on"
    }

    private fun screen(context: Context): Pair<Int, Int> {
        val metrics = context.resources.displayMetrics
        return runCatching {
            if (Build.VERSION.SDK_INT < 30) return@runCatching metrics.widthPixels to metrics.heightPixels
            context.getSystemService(WindowManager::class.java).maximumWindowMetrics.bounds.let { it.width() to it.height() }
        }.getOrDefault(metrics.widthPixels to metrics.heightPixels)
    }

    fun log(message: String) = AppLog.add("MAP", message)
}
