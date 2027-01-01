package com.aayoutube.app

/**
 * Where the video is now. A hidden page reports its position only every ten seconds or so, and whoever
 * loads the page again or skips from the last report repeats or skips that much.
 */
internal class PositionClock {
    private var id = ""
    private var posMs = -1L
    private var at = 0L

    /** A report of the page itself, [now] in the device's running time. */
    fun note(s: Snap, now: Long) {
        id = s.id
        posMs = s.posMs
        at = now
    }

    fun positionMs(s: Snap, now: Long): Long {
        // A position that no report gave is from a seek a moment ago.
        val moves = s.playing && !s.buffering && !s.ad && !s.live && !s.ended && s.id == id && s.posMs == posMs
        if (!moves) return s.posMs
        return NativeMediaPolicy.clock(0, posMs, s.durMs, now, at, s.rate)
            ?: extrapolateKotlin(posMs, s.durMs, now, at, s.rate)
    }

    companion object {
        /** Without a report for longer than this, something is wrong and nothing is assumed. */
        const val LONGEST_MS = 20_000L

        internal fun extrapolateKotlin(posMs: Long, durMs: Long, now: Long, at: Long, rate: Float): Long {
            val moved = ((now - at).coerceIn(0L, LONGEST_MS) * rate).toLong()
            return (posMs + moved).coerceAtMost(if (durMs > 0L) maxOf(posMs, durMs - 1_000L) else Long.MAX_VALUE)
        }
    }
}
