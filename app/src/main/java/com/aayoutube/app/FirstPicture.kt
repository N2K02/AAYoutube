package com.aayoutube.app

import android.graphics.Bitmap
import android.graphics.Rect
import android.graphics.drawable.BitmapDrawable
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.PixelCopy
import android.view.View
import android.view.ViewTreeObserver
import android.view.Window
import android.webkit.WebView

/** When the first drawing in a window of another size may be shown. Pure, so it is unit-testable. */
internal class FirstPictureGate(
    /** The page's width before the move, or null if the window has its new size already. */
    private val oldWidth: Int?,
    private val startedAtMs: Long,
) {
    enum class Step { WAIT, ASK_PAGE, SHOW_COVER, DRAW }

    private var asked = false
    private var ready = false
    private var covered = false

    /** Before every drawing. [pageWidth] is the page's size in the window that is about to be drawn. */
    fun beforeDraw(pageWidth: Int, nowMs: Long): Step = when {
        ready || nowMs - startedAtMs >= (if (covered) COVER_LIMIT_MS else LIMIT_MS) -> Step.DRAW
        pageWidth == oldWidth -> Step.WAIT
        !asked -> Step.ASK_PAGE.also { asked = true }
        covered -> Step.SHOW_COVER
        else -> Step.WAIT
    }

    /** The page's own answer: does it have the new size yet? If not, it is asked again before the next drawing. */
    fun pageSays(cssWidth: Double?, expectedCssWidth: Double): Boolean {
        val right = cssWidth != null && cssWidth.isFinite() && kotlin.math.abs(cssWidth - expectedCssWidth) <= 2
        if (!right) asked = false
        return right
    }

    fun pageIsReady() { ready = true }

    /** The last picture of the video is at hand: it can stand in the window until the page is ready. */
    fun coverIsThere() { covered = true }

    companion object {
        /** Longer than a page needs; a page that hangs must not keep the window from being drawn. */
        const val LIMIT_MS = 400L
        const val COVER_LIMIT_MS = 1_200L
    }
}

/**
 * Into the floating window and back. The page needs a moment longer for its new size than the app around it,
 * and what the app drew meanwhile was a black window. So the app's first drawing waits for the page: Android goes
 * on showing the last one, cut to the video.
 *
 * Android 17 does so for as long as it takes. Older ones sometimes stop cutting before the app has drawn, and
 * a piece of the page is seen. There the video's last picture covers the window until the page is ready.
 */
internal object FirstPicture {
    /** Ends the wait of the move before this one: two quick moves must not add up. */
    private var forgetLast: (() -> Unit)? = null

    private fun small(web: WebView): Boolean {
        val density = web.resources.displayMetrics.density
        return web.width <= SMALL_WIDTH_DP * density && web.height <= SMALL_HEIGHT_DP * density
    }

    /** [video]: where the video is in the window now, on the way into the floating window. */
    fun waitFor(window: Window, web: WebView, floating: Boolean, video: Rect?) {
        forgetLast?.invoke()
        val root = window.decorView
        val start = SystemClock.uptimeMillis()
        val gate = FirstPictureGate(web.width.takeIf { small(web) != floating }, start)
        val observer = root.viewTreeObserver
        var cover: BitmapDrawable? = null
        var over = false
        lateinit var listener: ViewTreeObserver.OnPreDrawListener
        fun finish() {
            over = true
            (if (observer.isAlive) observer else root.viewTreeObserver).removeOnPreDrawListener(listener)
            cover?.let { root.overlay.remove(it) }
            forgetLast = null
            root.invalidate()
        }
        forgetLast = ::finish
        listener = ViewTreeObserver.OnPreDrawListener {
            when (gate.beforeDraw(web.width, SystemClock.uptimeMillis())) {
                FirstPictureGate.Step.DRAW -> {
                    AppLog.add("VIDEO", "First picture in the new window size after " +
                        "${SystemClock.uptimeMillis() - start} ms${if (cover?.callback != null) ", covered" else ""}")
                    finish()
                    true
                }
                FirstPictureGate.Step.WAIT -> false
                FirstPictureGate.Step.SHOW_COVER -> {
                    cover?.takeIf { it.callback == null || it.bounds.width() != root.width }?.let {
                        it.setBounds(0, 0, root.width, root.height)
                        root.overlay.add(it)
                    }
                    true
                }
                FirstPictureGate.Step.ASK_PAGE -> {
                    askPage(web, gate, root, start)
                    false
                }
            }
        }
        observer.addOnPreDrawListener(listener)
        for (limit in listOf(FirstPictureGate.LIMIT_MS, FirstPictureGate.COVER_LIMIT_MS))
            root.postDelayed({ if (!over) root.invalidate() }, limit + 20)
        if (floating && video != null && Build.VERSION.SDK_INT < 37 && small(web) != floating)
            lastPicture(window, video) { picture ->
                if (!over) {
                    cover = BitmapDrawable(root.resources, picture)
                    gate.coverIsThere()
                    root.invalidate()
                }
            }
    }

    private fun askPage(web: WebView, gate: FirstPictureGate, root: View, id: Long) {
        val expected = web.width / web.resources.displayMetrics.density.toDouble()
        web.evaluateJavascript("innerWidth") { width ->
            if (!gate.pageSays(width?.toDoubleOrNull(), expected)) {
                root.invalidate()
                return@evaluateJavascript
            }
            web.postVisualStateCallback(id, object : WebView.VisualStateCallback() {
                override fun onComplete(requestId: Long) {
                    gate.pageIsReady()
                    root.invalidate()
                }
            })
        }
    }

    /** The window still holds the last drawing of its old size. */
    private fun lastPicture(window: Window, video: Rect, use: (Bitmap) -> Unit) {
        val (width, height) = PlayerTransitionPolicy.captureSize(video.width(), video.height())
        if (width <= 0 || height <= 0) return
        runCatching {
            val picture = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
            PixelCopy.request(window, video, picture, { result ->
                if (result == PixelCopy.SUCCESS) use(picture)
            }, Handler(Looper.getMainLooper()))
        }
    }

    // As the page's own rule for a small window, SMALL_VIEW in aay.js.
    private const val SMALL_WIDTH_DP = 420
    private const val SMALL_HEIGHT_DP = 260
}
