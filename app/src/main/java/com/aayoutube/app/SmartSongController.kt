package com.aayoutube.app

import android.os.Handler
import android.os.SystemClock

/**
 * Stateful controller that uses [SmartSongPolicy] to decide when to enter/exit
 * "song mode" (audio-only with minimal video bandwidth).
 *
 * Lives in the web process alongside [WebHost]. Receives signal changes and
 * schedules delayed transitions via a [Handler].
 *
 * Song mode is layered on top of the existing audioMode system:
 * - It tells JS to set quality to 'tiny' (144p) so video bandwidth drops to near zero
 * - It cooperates with [UnseenVideo] and bgSaver, not replacing them
 *
 * Thread safety: all public methods must be called on the main thread.
 */
internal class SmartSongController(
    private val handler: Handler,
    private val onSongMode: (Boolean) -> Unit,
) {
    /** Whether song mode is currently active. */
    var active: Boolean = false
        private set

    /** EMA of how quickly the user returns after leaving. */
    private var returnAvgMs: Long = 0L

    /** When the user last left (screen off or backgrounded), for return-time learning. */
    private var leftAt: Long = 0L

    /** Current playback metadata for content detection. */
    private var currentTitle: String? = null
    private var currentChannel: String? = null
    private var currentDurationMs: Long = 0L

    private val enterRunnable = Runnable { enterSongMode() }

    /**
     * Called whenever a signal that the policy cares about changes:
     * screen on/off, app visibility, PiP, car mode.
     */
    fun onSignalsChanged(
        screenOn: Boolean,
        appVisible: Boolean,
        inPip: Boolean,
        inCar: Boolean,
    ) {
        val f = Features.current
        val isMusicContent = SmartSongPolicy.isMusicContent(currentTitle, currentChannel, currentDurationMs)

        val signals = SmartSongPolicy.Signals(
            screenOn = screenOn,
            appVisible = appVisible,
            inPip = inPip,
            inCar = inCar,
            backgroundPlayEnabled = f.backgroundPlay,
            smartSongModeEnabled = f.smartSongMode,
            isMusicContent = isMusicContent,
            thermalElevated = PerformanceMonitor.level.value.ordinal >= 1,
            averageReturnMs = returnAvgMs,
        )

        val decision = SmartSongPolicy.evaluate(signals)

        if (!decision.shouldEnterSongMode) {
            // Cancel any pending entry
            handler.removeCallbacks(enterRunnable)
            if (active) {
                exitSongMode()
                // Learn return time
                if (leftAt > 0) {
                    val elapsed = SystemClock.elapsedRealtime() - leftAt
                    returnAvgMs = SmartSongPolicy.updateReturnAverage(returnAvgMs, elapsed)
                    leftAt = 0
                }
            }
            return
        }

        // Should enter: schedule if not already active
        if (!active) {
            handler.removeCallbacks(enterRunnable)
            if (leftAt == 0L) leftAt = SystemClock.elapsedRealtime()
            if (decision.delayMs <= 0) {
                enterSongMode()
            } else {
                handler.postDelayed(enterRunnable, decision.delayMs)
            }
        }
    }

    /** Update content metadata (from playback state). */
    fun onContentChanged(title: String?, channel: String?, durationMs: Long) {
        currentTitle = title
        currentChannel = channel
        currentDurationMs = durationMs
    }

    /** Cancel everything — called when WebHost is cleaning up. */
    fun destroy() {
        handler.removeCallbacks(enterRunnable)
        active = false
    }

    private fun enterSongMode() {
        if (active) return
        active = true
        AppLog.add("SONG", "Smart Song Mode: entering (title=$currentTitle)")
        onSongMode(true)
    }

    private fun exitSongMode() {
        if (!active) return
        active = false
        AppLog.add("SONG", "Smart Song Mode: exiting")
        onSongMode(false)
    }
}
