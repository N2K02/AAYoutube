package com.aayoutube.app

import android.os.SystemClock
import android.view.View
import android.view.ViewTreeObserver
import android.webkit.WebView

/** When the first drawing in a window of another size may be shown. Pure, so it is unit-testable. */
internal class FirstPictureGate(private val oldWidth: Int, private val startedAtMs: Long, private val limitMs: Long) {
    enum class Step { WAIT, ASK_PAGE, DRAW }

    private var asked = false
    private var ready = false

    /** Before every drawing. [pageWidth] is the page's size in the window that is about to be drawn. */
    fun beforeDraw(pageWidth: Int, nowMs: Long): Step = when {
        ready || nowMs - startedAtMs >= limitMs -> Step.DRAW
        pageWidth == oldWidth || asked -> Step.WAIT
        else -> Step.ASK_PAGE.also { asked = true }
    }

    /** The page's own answer: does it have the new size yet? If not, it is asked again before the next drawing. */
    fun pageSays(cssWidth: Double?, expectedCssWidth: Double): Boolean {
        val right = cssWidth != null && cssWidth.isFinite() && kotlin.math.abs(cssWidth - expectedCssWidth) <= 2
        if (!right) asked = false
        return right
    }

    fun pageIsReady() { ready = true }
}

/**
 * Into the floating window and back: Android goes on showing the app's last picture, cut to the video, until
 * the app draws in the new size. The page needs a moment longer for that than the app around it, and what the
 * app drew meanwhile was a black window or a piece of the page. So the app's first drawing waits for the page.
 */
internal object FirstPicture {
    /** Longer than a page needs; a page that hangs must not keep the window from being drawn. */
    const val LIMIT_MS = 400L

    /** Ends the wait of the move before this one: two quick moves must not add up. */
    private var forgetLast: (() -> Unit)? = null

    fun waitFor(root: View, web: WebView) {
        forgetLast?.invoke()
        val start = SystemClock.uptimeMillis()
        val gate = FirstPictureGate(web.width, start, LIMIT_MS)
        val observer = root.viewTreeObserver
        lateinit var listener: ViewTreeObserver.OnPreDrawListener
        fun finish() {
            (if (observer.isAlive) observer else root.viewTreeObserver).removeOnPreDrawListener(listener)
            forgetLast = null
            root.invalidate()
        }
        forgetLast = ::finish
        listener = ViewTreeObserver.OnPreDrawListener {
            when (gate.beforeDraw(web.width, SystemClock.uptimeMillis())) {
                FirstPictureGate.Step.DRAW -> {
                    AppLog.add("VIDEO", "First picture in the new window size after ${SystemClock.uptimeMillis() - start} ms")
                    finish()
                    true
                }
                FirstPictureGate.Step.WAIT -> false
                FirstPictureGate.Step.ASK_PAGE -> {
                    val expected = web.width / web.resources.displayMetrics.density.toDouble()
                    web.evaluateJavascript("innerWidth") { width ->
                        if (gate.pageSays(width?.toDoubleOrNull(), expected)) {
                            web.postVisualStateCallback(start, object : WebView.VisualStateCallback() {
                                override fun onComplete(requestId: Long) {
                                    gate.pageIsReady()
                                    root.invalidate()
                                }
                            })
                        }
                    }
                    false
                }
            }
        }
        observer.addOnPreDrawListener(listener)
        root.postDelayed({ if (gate.beforeDraw(web.width, SystemClock.uptimeMillis()) == FirstPictureGate.Step.DRAW) root.invalidate() }, LIMIT_MS + 20)
    }
}
