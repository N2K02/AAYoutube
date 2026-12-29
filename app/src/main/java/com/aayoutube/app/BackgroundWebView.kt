package com.aayoutube.app

import android.content.Context
import android.os.SystemClock
import android.view.InputDevice
import android.view.MotionEvent
import android.view.View
import android.webkit.WebView

/**
 * Match AABrowser's primary WebView behavior: Android Auto and phone/launcher
 * lifecycle transitions must not pause the Chromium renderer or hide its
 * window. Playback controls still pause the actual HTML video on user request.
 *
 * WebHost may explicitly freeze an idle page via pauseForIdle(), and destroys
 * the entire WebView during Quit. These are different from Android calling
 * onPause() as the projected window changes focus.
 */
class BackgroundWebView(context: Context) : WebView(context) {
    override fun onPause() {
        // AABrowser's deliberate no-op, independent of projection/playing flags.
    }

    override fun onWindowVisibilityChanged(visibility: Int) {
        // A window that is really shown always gets its picture back.
        if (visibility == View.VISIBLE) unseen = false
        // AABrowser always tells Chromium its primary WebView remains visible.
        super.onWindowVisibilityChanged(if (unseen) View.INVISIBLE else View.VISIBLE)
        if (visibility == View.VISIBLE) invalidate()
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        AppLog.add("SURFACE", "Player page in a window")
    }

    override fun onDetachedFromWindow() {
        super.onDetachedFromWindow()
        AppLog.add("SURFACE", "Player page in no window")
    }

    /**
     * Playing where nobody can see it: Chromium may know, and then decodes only the sound.
     * Only UnseenVideo sets this; it takes it back when playback does not simply go on.
     */
    var unseen = false
        set(value) {
            if (field == value) return
            field = value
            super.onWindowVisibilityChanged(if (value) View.INVISIBLE else View.VISIBLE)
            if (!value) invalidate()
        }

    /** A tap for Chromium only, past the app's own touch handling: see UnseenVideo. */
    fun tapUnseenPage() {
        val at = SystemClock.uptimeMillis()
        val x = width / 2f
        val y = height / 2f
        for ((action, ms) in listOf(MotionEvent.ACTION_DOWN to 0L, MotionEvent.ACTION_UP to 40L)) {
            val event = MotionEvent.obtain(at, at + ms, action, x, y, 0)
            event.source = InputDevice.SOURCE_TOUCHSCREEN
            super.onTouchEvent(event)
            event.recycle()
        }
    }

    /** Explicit idle cleanup is the only caller allowed to pause this WebView. */
    fun pauseForIdle() = super.onPause()
}
