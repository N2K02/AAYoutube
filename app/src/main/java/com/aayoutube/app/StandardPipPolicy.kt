package com.aayoutube.app

/** PiP sizing is owned by Android's WindowManager. This policy only validates
 * the transition source: a tiny mini-player, car window or stale WebView bounds
 * must never be used as the source rectangle of standard 16:9 phone PiP. */
internal object StandardPipPolicy {
    private const val MIN_SOURCE_WIDTH_DP = 240f
    private const val MIN_SOURCE_HEIGHT_DP = 135f

    /**
     * Whether leaving the app opens the small window. Not while Android Auto has the player, as video or as music: the
     * window would show a silent copy, which has to load and follow the car all the time.
     */
    fun opens(wanted: Boolean, watchTab: Boolean, playing: Boolean, watchPage: Boolean, onPhone: Boolean, carPlays: Boolean): Boolean =
        wanted && watchTab && playing && watchPage && onPhone && !carPlays

    /** An open window goes once the car has the page: before that, Chromium would take the player for hidden. */
    fun closes(floating: Boolean, carPlays: Boolean, pageInCar: Boolean, openMs: Long, waitedMs: Long): Boolean =
        floating && carPlays && openMs >= SETTLED_MS && (pageInCar || waitedMs >= CLOSE_LIMIT_MS)

    /**
     * Android says "in the window" a little before it calls onPictureInPictureModeChanged ([reported]). Until then the time
     * of the last window stood here, and a new one was sent away while it opened: Android then never opened the app again.
     */
    fun openMs(reported: Boolean, sinceMs: Long, nowMs: Long): Long = if (reported) nowMs - sinceMs else 0L

    /** Sent away while it is still opening, the window hung on an Android 16 emulator, and the app could not be opened. */
    const val SETTLED_MS = 4_000L
    const val CLOSE_LOOK_MS = 250L
    const val CLOSE_AGAIN_MS = 10_000L
    const val CLOSE_LIMIT_MS = 6_000L

    fun isValidSource(widthPx: Int, heightPx: Int, density: Float): Boolean {
        if (widthPx <= 0 || heightPx <= 0 || !density.isFinite() || density <= 0f) return false
        return widthPx / density >= MIN_SOURCE_WIDTH_DP &&
            heightPx / density >= MIN_SOURCE_HEIGHT_DP
    }

    /** Where YouTube's page has the video, in CSS pixels, with the size of the page's window at that moment. */
    data class VideoPlace(
        val left: Double, val top: Double, val width: Double, val height: Double,
        val pageWidth: Double, val pageHeight: Double,
    ) {
        val usable: Boolean get() = listOf(left, top, width, height, pageWidth, pageHeight).all { it.isFinite() } &&
            width > 0 && height > 0 && pageWidth > 0 && pageHeight > 0
    }

    data class Hint(val left: Int, val top: Int, val width: Int, val height: Int)

    /**
     * The part of the window that turns into the floating window. Android only accepts it with the floating
     * window's own shape (16:9) and at least its size. Otherwise it covers the move with the app's icon and
     * shrinks the whole page. The floating window shows the whole video, with bars if it has another shape,
     * so this is the video with those bars where there is room for them.
     * [viewLeft].. is the page's place in the window, in px. Null while the page and its report disagree
     * (a rotation, or the way back from the floating window): Android keeps the last good one then.
     */
    fun fullHint(place: VideoPlace, viewLeft: Int, viewTop: Int, viewWidth: Int, viewHeight: Int, density: Float): Hint? {
        if (!place.usable || viewWidth <= 0 || viewHeight <= 0) return null
        val scale = viewWidth / place.pageWidth
        if (kotlin.math.abs(place.pageHeight * scale - viewHeight) > viewHeight * 0.03) return null
        val middleX = (place.left + place.width / 2) * scale
        val middleY = (place.top + place.height / 2) * scale
        val videoWidth = place.width * scale
        val videoHeight = place.height * scale
        if (videoWidth > viewWidth * 1.02 || middleX < 0 || middleX > viewWidth || middleY < 0 || middleY > viewHeight) return null
        var width = maxOf(videoWidth, videoHeight * 16 / 9)
        if (width > viewWidth || width * 9 / 16 > viewHeight) width = minOf(videoWidth, videoHeight * 16 / 9)
        // A hair inside: rounded outwards, a line of the page would show along the edge.
        return shaped(middleX, middleY, width - 4, viewLeft, viewTop, viewWidth, viewHeight, density)
    }

    /** The app's own small player shows nothing but the video. It can be a little smaller than the floating window. */
    fun miniHint(left: Int, top: Int, width: Int, height: Int, windowWidth: Int, windowHeight: Int, density: Float): Hint? {
        if (width <= 0 || height <= 0 || !density.isFinite() || density <= 0f) return null
        return shaped(left + width / 2.0, top + height / 2.0, maxOf(width.toDouble(), MINI_HINT_WIDTH_DP * density),
            0, 0, windowWidth, windowHeight, density)
    }

    private fun shaped(middleX: Double, middleY: Double, width: Double,
        areaLeft: Int, areaTop: Int, areaWidth: Int, areaHeight: Int, density: Float): Hint? {
        val w = width.toInt().coerceAtMost(areaWidth)
        val h = Math.round(w * 9 / 16.0).toInt()
        if (h > areaHeight || !isValidSource(w, h, density)) return null
        return Hint(
            areaLeft + Math.round(middleX - w / 2.0).toInt().coerceIn(0, areaWidth - w),
            areaTop + Math.round(middleY - h / 2.0).toInt().coerceIn(0, areaHeight - h), w, h)
    }

    /** A little more than the smallest floating window the manifest asks for. */
    private const val MINI_HINT_WIDTH_DP = 244.0
}
