package com.aayoutube.app

/**
 * Stateful controller that uses [SmartSongPolicy] to decide when to enter/exit
 * "song mode" (the same video and sound, with minimal video bandwidth).
 *
 * Lives in the web process alongside [WebHost]. Receives signal changes and
 * schedules delayed transitions.
 *
 * Song mode is layered on top of the existing audioMode system:
 * - It tells JS to set quality to 'tiny' (144p) so video bandwidth drops to near zero. The page carries
 *   the sound over the new stream (cover.js), or waits for the next video if it can't
 * - It cooperates with [UnseenVideo] and bgSaver, not replacing them
 *
 * Thread safety: all public methods must be called on the main thread.
 */
internal class SmartSongController(
    private val later: (Runnable, Long) -> Unit,
    private val cancel: (Runnable) -> Unit,
    private val now: () -> Long,
    private val features: () -> FeatureFlags,
    private val hot: () -> Boolean,
    private val onSongMode: (Boolean) -> Unit,
) {
    /** Whether song mode is currently active. */
    var active: Boolean = false
        private set

    /** EMA of how quickly the user returns after leaving. */
    private var returnAvgMs: Long = 0L

    /** When the user last left (screen off or backgrounded), for return-time learning. */
    private var leftAt: Long = 0L

    /** When a scheduled entry is due; 0 without one. */
    private var dueAt: Long = 0L

    /** Current playback metadata for content detection. */
    private var currentTitle: String? = null
    private var currentChannel: String? = null
    private var currentDurationMs: Long = 0L

    private val enterRunnable = Runnable { enterSongMode() }

    /**
     * Called whenever a signal that the policy cares about changes:
     * screen on/off, app visibility, PiP, car mode, and often without any change.
     */
    fun onSignalsChanged(
        screenOn: Boolean,
        appVisible: Boolean,
        inPip: Boolean,
        inCar: Boolean,
        carMusic: Boolean,
    ) {
        val f = features()
        val decision = SmartSongPolicy.evaluate(SmartSongPolicy.Signals(
            screenOn = screenOn,
            appVisible = appVisible,
            inPip = inPip,
            inCar = inCar,
            backgroundPlayEnabled = f.backgroundPlay,
            smartSongModeEnabled = f.smartSongMode,
            isMusicContent = SmartSongPolicy.isMusicContent(currentTitle, currentChannel, currentDurationMs),
            thermalElevated = hot(),
            averageReturnMs = returnAvgMs,
            carMusic = carMusic,
        ))
        if (!decision.shouldEnterSongMode) {
            cancelEntry()
            // Also a return before song mode began: those are the quick ones.
            if (leftAt > 0L) returnAvgMs = SmartSongPolicy.updateReturnAverage(returnAvgMs, now() - leftAt)
            leftAt = 0L
            exitSongMode()
            return
        }
        if (leftAt == 0L) leftAt = now()
        if (active) return
        // The wait goes on from when it began. It only gets shorter, for example when the screen goes off too.
        val due = now() + decision.delayMs
        if (dueAt in 1L..due) return
        cancelEntry()
        dueAt = due
        later(enterRunnable, decision.delayMs)
    }

    /** Update content metadata (from playback state). */
    fun onContentChanged(title: String?, channel: String?, durationMs: Long) {
        currentTitle = title
        currentChannel = channel
        currentDurationMs = durationMs
    }

    private fun cancelEntry() {
        if (dueAt > 0L) cancel(enterRunnable)
        dueAt = 0L
    }

    private fun enterSongMode() {
        dueAt = 0L
        if (active) return
        active = true
        AppLog.add("SONG", "Smart Song Mode: entering")
        onSongMode(true)
    }

    private fun exitSongMode() {
        if (!active) return
        active = false
        AppLog.add("SONG", "Smart Song Mode: exiting")
        onSongMode(false)
    }

    /** Cancel all pending transitions and exit song mode. Call on playback stop, renderer
     *  destroy, or when Smart Song Mode is disabled. */
    fun destroy() {
        cancelEntry()
        exitSongMode()
        leftAt = 0L
        currentTitle = null
        currentChannel = null
        currentDurationMs = 0L
    }
}
