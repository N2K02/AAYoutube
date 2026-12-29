package com.aayoutube.app

import android.app.Application
import android.app.Presentation
import android.hardware.display.DisplayManager
import android.hardware.display.VirtualDisplay
import android.view.ViewGroup
import android.view.WindowManager
import android.webkit.WebView
import android.widget.FrameLayout

/**
 * A window nobody sees, for a player that is heard but in no other window: Music on Android Auto after Video,
 * the old player while another screen loads its own, an app swiped away while it plays.
 *
 * Chromium takes a WebView that left its window for hidden. It pauses the video then and stops every later
 * play within a tenth of a second: on a Pixel, Video to Music stayed silent for minutes. In here it stays
 * attached. The display has no surface, so nothing is drawn.
 */
internal class ParkingWindow(private val app: () -> Application) {
    private var display: VirtualDisplay? = null
    private var window: Presentation? = null
    private var frame: FrameLayout? = null

    /** Ahead of time: the first layout of a new window comes later than Chromium's look at its visibility. */
    fun prepare() {
        if (frame != null) return
        runCatching {
            val context = app()
            val metrics = context.resources.displayMetrics
            val made = context.getSystemService(DisplayManager::class.java).createVirtualDisplay(
                "AAYoutube parked player", metrics.widthPixels, metrics.heightPixels, metrics.densityDpi, null,
                DisplayManager.VIRTUAL_DISPLAY_FLAG_OWN_CONTENT_ONLY)
            display = made
            val box = FrameLayout(context)
            window = Presentation(context, made.display).apply {
                window?.addFlags(WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE)
                setContentView(box)
                show()
            }
            frame = box
            AppLog.add("SURFACE", "Parking window ready")
        }.onFailure {
            AppLog.add("SURFACE", "No parking window: ${it.javaClass.simpleName}")
            release()
        }
    }

    fun holds(w: WebView?): Boolean = w != null && frame != null && w.parent === frame

    /** Out of its old window and in here in one go, in its old size: YouTube pauses when that changes. */
    fun take(w: WebView) {
        prepare()
        val size = FrameLayout.LayoutParams(w.width.coerceAtLeast(1), w.height.coerceAtLeast(1))
        (w.parent as? ViewGroup)?.removeView(w)
        val box = frame ?: return
        box.addView(w, size)
        AppLog.add("SURFACE", "Player parked, attached=${w.isAttachedToWindow}")
    }

    /** Only without a player in it. */
    fun releaseIfEmpty() { if (frame?.childCount == 0) release() }

    fun release() {
        frame?.removeAllViews()
        frame = null
        runCatching { window?.dismiss() }
        window = null
        runCatching { display?.release() }
        display = null
    }
}
