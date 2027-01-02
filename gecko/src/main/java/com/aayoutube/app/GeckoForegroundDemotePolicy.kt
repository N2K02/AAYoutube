package com.aayoutube.app

import android.os.SystemClock

/**
 * Phased foreground service demotion for [GeckoPlaybackService].
 *
 * After playback pauses, the service stays foreground for a grace period before
 * demoting. User-initiated stops demote faster; system interruptions (audio focus
 * loss, noisy) get more time to recover.
 *
 * Same-to-same port of the WebView module's [ForegroundDemotePolicy].
 */
internal class GeckoForegroundDemotePolicy(
    private val elapsedRealtime: () -> Long = SystemClock::elapsedRealtime,
) {
    enum class Phase { PLAYING, GRACE, DEMOTED }

    private var phase = Phase.DEMOTED
    private var pausedAt = -1L

    /** Call when playback starts. */
    fun onPlay() {
        phase = Phase.PLAYING
        pausedAt = -1L
    }

    /** Call when playback pauses or stops. [userInitiated]: true if the user pressed pause/stop. */
    fun onPause(userInitiated: Boolean) {
        if (phase == Phase.PLAYING) {
            phase = Phase.GRACE
            pausedAt = elapsedRealtime()
        }
    }

    /** Call when playback finishes completely. */
    fun onFinish() {
        phase = Phase.DEMOTED
        pausedAt = -1L
    }

    /** Whether the service should still be foreground right now. */
    fun shouldBeForeground(playing: Boolean, carAttached: Boolean): Boolean {
        if (playing) return true
        if (carAttached) return true // Car keeps it foreground while connected
        return when (phase) {
            Phase.PLAYING -> true
            Phase.GRACE -> {
                val elapsed = elapsedRealtime() - pausedAt
                if (elapsed < GRACE_MS) true
                else { phase = Phase.DEMOTED; false }
            }
            Phase.DEMOTED -> false
        }
    }

    /** Remaining grace time in ms, or 0 if already demoted. */
    fun remainingGraceMs(): Long {
        if (phase != Phase.GRACE || pausedAt < 0) return 0L
        return (GRACE_MS - (elapsedRealtime() - pausedAt)).coerceAtLeast(0L)
    }

    companion object {
        /** 8 seconds of grace after pause before demoting from foreground. */
        const val GRACE_MS = 8_000L
    }
}
