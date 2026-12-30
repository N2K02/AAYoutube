package com.aayoutube.app

import android.animation.ValueAnimator
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorFilter
import android.graphics.Paint
import android.graphics.PixelFormat
import android.graphics.Rect
import android.graphics.drawable.Drawable
import android.os.Handler
import android.os.SystemClock
import android.view.ViewGroup
import android.webkit.WebView

/** When the car's screen shows its new page. Pure, so it is unit-testable. */
internal object CarStartPolicy {
    /** As long as the old page may be heard, and a little more. */
    const val LIMIT_MS = HandoverPolicy.MAX_MS + 3_000L
    /** Nobody is heard meanwhile: rather the page as it is, with whatever it has to say. */
    const val ALONE_MS = 9_000L
    /** So long it may still get its own quality, once it is the one that is heard. */
    const val SHARP_MS = 2_500L
    const val LOOK_MS = 120L
    const val FADE_MS = 300L

    /** What the page says about its video: [height] and [wanted] in lines, as YouTube names its qualities. */
    data class Page(val ready: Int, val paused: Boolean, val seeking: Boolean, val ad: Boolean,
        val height: Int, val wanted: Int, val frames: Int)

    /** Only a page that is loaded anew for a video. One that was there already has its own cover (cover.js). */
    fun covers(newPage: Boolean, watchPage: Boolean, id: String, plays: Boolean): Boolean =
        newPage && watchPage && id.isNotBlank() && plays

    /** Why the still picture goes now, or null: it stays. [frames]: pictures decoded at the look before. */
    fun lifts(sinceMs: Long, handover: Boolean, sinceHeardMs: Long, userPaused: Boolean, page: Page?, frames: Int): String? = when {
        sinceMs >= LIMIT_MS -> "it took too long"
        userPaused && (page == null || page.ready >= 2) -> "paused"
        handover -> null
        page != null && page.ad && page.ready >= 3 -> "an advertisement"
        page != null && page.ready >= 3 && !page.paused && !page.seeking && frames >= 0 && page.frames > frames &&
            (page.height >= page.wanted || sinceHeardMs >= SHARP_MS) -> "the video plays"
        sinceMs >= ALONE_MS && sinceHeardMs >= SHARP_MS -> "the page is slow"
        else -> null
    }

    /** [ready, paused, seeking, ad, height, wanted, frames], from `shows` in aay.js. */
    fun parse(raw: String?): Page? = runCatching {
        val a = org.json.JSONArray(raw)
        Page(a.getInt(0), a.getInt(1) == 1, a.getInt(2) == 1, a.getInt(3) == 1, a.getInt(4), a.getInt(5), a.getInt(6))
    }.getOrNull()
}

/**
 * The video's still picture over the car's screen, while a new page loads there.
 *
 * A page cannot move to another screen. When the car shows the video for the first time it loads its own, and that was
 * seen on a drive (Dec 30, 2026): the page being built, 144p, nothing, 360p, a jump to the place that is heard, 720p.
 * The sound goes on from the old page all the while, so the picture only has to come in once it is right.
 *
 * It is drawn over the frame and is no view: the page gets every touch, and nothing about its window changes.
 */
internal class CarStart(
    private val main: Handler,
    private val handover: () -> Boolean,
    private val userPaused: () -> Boolean,
    private val page: () -> WebView?,
) {
    private var frame: ViewGroup? = null
    private var still: Still? = null
    private var shownAt = 0L
    private var heardAt = 0L
    private var frames = -1
    private var round = 0
    private var id = ""
    private val changed = { still?.let { it.picture = picture(); it.invalidateSelf() }; Unit }
    private val sharp by lazy { MediaArtworkLoader(width = WIDTH, onChanged = changed) }
    // Old videos have no wide picture.
    private val plain by lazy { MediaArtworkLoader(width = WIDTH / 2, onChanged = changed) }
    private val look = Runnable { look() }

    val shown: Boolean get() = still != null

    /** Ahead of time, so that the picture is there at the press. */
    fun prepare(video: String) {
        if (!video.matches(Regex("[A-Za-z0-9_-]{11}")) || video == id) return
        id = video
        sharp.request("https://i.ytimg.com/vi/$video/hq720.jpg")
        plain.request("https://i.ytimg.com/vi/$video/hqdefault.jpg")
    }

    private fun picture(): Bitmap? = if (id.isBlank()) null else sharp.bitmapFor("https://i.ytimg.com/vi/$id/hq720.jpg")
        ?: plain.bitmapFor("https://i.ytimg.com/vi/$id/hqdefault.jpg")

    fun show(over: ViewGroup, video: String) {
        prepare(video)
        remove()
        frame = over
        still = Still(over).also { it.picture = picture(); over.overlay.add(it) }
        shownAt = SystemClock.elapsedRealtime()
        heardAt = 0L
        frames = -1
        AppLog.add("VIEW", "Car start: still picture up, loaded=${still?.picture != null}")
        main.postDelayed(look, CarStartPolicy.LOOK_MS)
    }

    private fun look() {
        if (still == null) return
        val now = SystemClock.elapsedRealtime()
        val changesOver = handover()
        if (!changesOver && heardAt == 0L) heardAt = now
        val turn = ++round
        fun judge(seen: CarStartPolicy.Page?) {
            if (still == null || turn != round) return
            val why = CarStartPolicy.lifts(now - shownAt, changesOver, if (heardAt == 0L) 0L else now - heardAt, userPaused(), seen, frames)
            frames = seen?.frames ?: -1
            if (why == null) main.postDelayed(look, CarStartPolicy.LOOK_MS) else lift(why, seen)
        }
        val web = page()
        if (web == null) { judge(null); return }
        // A page that is just being built may not answer: then the next look decides.
        val silent = Runnable { judge(null) }
        main.postDelayed(silent, SILENT_MS)
        web.evaluateJavascript("window.__aay&&window.__aay.shows?window.__aay.shows():null") {
            main.removeCallbacks(silent)
            judge(CarStartPolicy.parse(it))
        }
    }

    private fun lift(why: String, seen: CarStartPolicy.Page?) {
        val gone = still ?: return
        val over = frame
        AppLog.add("VIEW", "Car start: still picture down after ${SystemClock.elapsedRealtime() - shownAt} ms, $why" +
            (seen?.let { ", ${it.height} of ${it.wanted} lines" } ?: ""))
        still = null
        frame = null
        round++
        main.removeCallbacks(look)
        ValueAnimator.ofInt(255, 0).apply {
            duration = CarStartPolicy.FADE_MS
            addUpdateListener { gone.alpha = it.animatedValue as Int }
            addListener(object : android.animation.AnimatorListenerAdapter() {
                override fun onAnimationEnd(animation: android.animation.Animator) { over?.overlay?.remove(gone) }
            })
            start()
        }
    }

    /** The window goes, or another page: without a fade. */
    fun remove() {
        val gone = still ?: return
        frame?.overlay?.remove(gone)
        still = null
        frame = null
        round++
        main.removeCallbacks(look)
        AppLog.add("VIEW", "Car start: still picture gone with its page")
    }

    /** Black, with the video's picture where the video will be. A 4:3 picture loses its own black bars. */
    private class Still(private val over: ViewGroup) : Drawable() {
        var picture: Bitmap? = null
        private val paint = Paint(Paint.FILTER_BITMAP_FLAG)
        private var level = 255

        override fun draw(canvas: Canvas) {
            val width = over.width
            val height = over.height
            if (width <= 0 || height <= 0) return
            paint.color = Color.argb(level, 0, 0, 0)
            canvas.drawRect(0f, 0f, width.toFloat(), height.toFloat(), paint)
            val bitmap = picture ?: return
            val cut = (bitmap.height - bitmap.width * 9 / 16).coerceAtLeast(0) / 2
            val wide = minOf(width, height * 16 / 9)
            val tall = wide * 9 / 16
            paint.alpha = level
            canvas.drawBitmap(bitmap, Rect(0, cut, bitmap.width, bitmap.height - cut),
                Rect((width - wide) / 2, (height - tall) / 2, (width + wide) / 2, (height + tall) / 2), paint)
        }

        override fun setAlpha(alpha: Int) { level = alpha; invalidateSelf() }
        override fun setColorFilter(filter: ColorFilter?) { paint.colorFilter = filter }
        @Deprecated("Deprecated in Java")
        override fun getOpacity(): Int = PixelFormat.TRANSLUCENT
        init { setBounds(0, 0, BIG, BIG) }
    }

    private companion object {
        const val WIDTH = 960
        const val SILENT_MS = 600L
        const val BIG = 8_192
    }
}
