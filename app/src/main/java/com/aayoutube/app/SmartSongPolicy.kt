package com.aayoutube.app

/**
 * Decides when to drop video quality to minimum (144p), with the same sound,
 * to save bandwidth, and when to restore full video when the user returns.
 *
 * The policy uses a weighted signal approach: each signal (screen off, app backgrounded,
 * content type) contributes a weight, and the sum decides the action. This is the "smart"
 * part — a music video backgrounded with screen off switches faster than a tutorial
 * backgrounded with the screen still on.
 *
 * All methods are pure functions of their inputs — no singletons, no side effects.
 */
internal object SmartSongPolicy {

    /** How long to wait (ms) before switching to song mode after signals suggest it. */
    const val SCREEN_OFF_DELAY_MS = 3_000L
    const val BACKGROUND_DELAY_MS = 8_000L
    /** Music seen recently on a phone should not reload in both directions during a brief app switch. */
    const val PHONE_MUSIC_GRACE_MS = 4_000L
    private const val CAR_BACKGROUND_DELAY_MS = 8_000L
    const val MUSIC_CONTENT_ACCELERATION = 0.5  // multiply delay by this for music content

    /** Back within this time on average: a quick returner. */
    const val QUICK_RETURN_MS = 15_000L
    /** One long absence, like a night, must not outweigh all the short ones. */
    const val LONGEST_RETURN_MS = 60_000L

    /** Minimum delay regardless of signals. */
    const val MIN_DELAY_MS = 1_500L

    /** Signal weights for the decision engine. */
    private const val W_SCREEN_OFF = 0.6
    private const val W_BACKGROUND = 0.5
    private const val W_MUSIC_CONTENT = 0.3
    private const val W_THERMAL_ELEVATED = 0.2

    /** Threshold: if total weight >= this, suggest switching to song mode. */
    const val SONG_MODE_THRESHOLD = 0.5

    /**
     * Result of the smart song mode evaluation.
     * @param shouldEnterSongMode true when the policy recommends audio-only
     * @param delayMs how long to wait before acting (allows the user to come back)
     * @param reason human-readable reason for debugging/logging
     */
    data class Decision(
        val shouldEnterSongMode: Boolean,
        val delayMs: Long,
        val reason: String,
    )

    /**
     * Snapshot of all signals the policy considers.
     */
    data class Signals(
        val screenOn: Boolean,
        val appVisible: Boolean,
        val inPip: Boolean,
        val inCar: Boolean,
        val backgroundPlayEnabled: Boolean,
        val smartSongModeEnabled: Boolean,
        val isMusicContent: Boolean = false,
        val thermalElevated: Boolean = false,
        val averageReturnMs: Long = 0L,
        /** Music mode on Android Auto: the sound goes on in the car, and no screen shows the video. */
        val carMusic: Boolean = false,
    )

    /**
     * Evaluate whether to enter or stay in song mode.
     * Pure function: same inputs always produce the same output.
     */
    fun evaluate(signals: Signals): Decision {
        // Preserve cold visible playback without loading a native mapping.
        if (signals.screenOn && signals.appVisible && !signals.carMusic) return evaluateKotlin(signals)
        return NativeSmartSong.evaluate(signals) ?: evaluateKotlin(signals)
    }

    internal fun evaluateKotlin(signals: Signals): Decision {
        // Feature must be enabled
        if (!signals.smartSongModeEnabled) {
            return Decision(false, 0, "smart song mode disabled")
        }
        // Background play must be on (otherwise audio stops anyway)
        if (!signals.backgroundPlayEnabled) {
            return Decision(false, 0, "background play disabled")
        }
        // Never while the car's screen shows the video or in PiP (user is watching)
        if (signals.inCar) {
            return Decision(false, 0, "car mode active")
        }
        // The phone shows a preview of its own meanwhile, whatever its screen does.
        if (signals.carMusic) {
            return Decision(true, calculateDelay(signals.copy(screenOn = true, appVisible = false)), "music mode in the car")
        }
        if (signals.inPip) {
            return Decision(false, 0, "picture-in-picture active")
        }
        // Screen on + app visible = user is watching
        if (signals.screenOn && signals.appVisible) {
            return Decision(false, 0, "user is watching")
        }

        // Calculate signal weight
        val weight = signalWeight(signals)

        if (weight < SONG_MODE_THRESHOLD) {
            return Decision(false, 0, "weight=${"%.2f".format(weight)} below threshold")
        }

        // Calculate delay based on signals
        val delay = calculateDelay(signals)

        return Decision(
            shouldEnterSongMode = true,
            delayMs = delay,
            reason = "weight=${"%.2f".format(weight)} delay=${delay}ms" +
                if (signals.isMusicContent) " (music)" else "",
        )
    }

    /**
     * Calculate the total signal weight. Exposed for testing.
     */
    internal fun signalWeight(signals: Signals): Double {
        var weight = 0.0
        if (!signals.screenOn) weight += W_SCREEN_OFF
        if (!signals.appVisible) weight += W_BACKGROUND
        // Mini player (app visible but video small) is a weaker signal
        // — handled implicitly: appVisible=true but user may not be watching video
        if (signals.isMusicContent) weight += W_MUSIC_CONTENT
        if (signals.thermalElevated) weight += W_THERMAL_ELEVATED
        return weight
    }

    /**
     * Calculate the delay before entering song mode.
     * Screen off is fastest; backgrounded is slower (user might switch back).
     * Music content halves the delay. User return patterns stretch it.
     */
    internal fun calculateDelay(signals: Signals): Long {
        val baseDelay = when {
            !signals.screenOn -> SCREEN_OFF_DELAY_MS
            signals.carMusic -> CAR_BACKGROUND_DELAY_MS
            !signals.appVisible -> BACKGROUND_DELAY_MS
            else -> BACKGROUND_DELAY_MS
        }

        var delay = baseDelay.toDouble()

        // Music content: switch faster
        if (signals.isMusicContent) {
            delay *= MUSIC_CONTENT_ACCELERATION
        }

        // Adaptive: if user typically returns quickly, wait a bit longer
        val phoneBackground = signals.screenOn && !signals.appVisible && !signals.carMusic
        if (phoneBackground && signals.averageReturnMs in 1..QUICK_RETURN_MS) {
            // Somebody who is back that soon is spared the change; for longer absences waiting saves nothing
            val adaptiveDelay = signals.averageReturnMs * 1.5
            if (adaptiveDelay > delay) {
                delay = adaptiveDelay.coerceAtMost(BACKGROUND_DELAY_MS * 2.0)
            }
        }

        // A long learned delay must not postpone the background audio handover for tens of seconds.
        return if (phoneBackground) delay.toLong().coerceIn(PHONE_MUSIC_GRACE_MS, BACKGROUND_DELAY_MS)
        else delay.toLong().coerceAtLeast(MIN_DELAY_MS)
    }

    // ---------------------------------------------------------------- content detection

    /** Strong explicit metadata, not a general word such as "sound" or "official". */
    private val STRONG_MUSIC_TITLES = listOf(
        "official music video", "music video", "lyric video", "official audio",
    )
    private val MUSIC_MARKERS = Regex("""(?i)\b(?:lyrics|remix|acoustic|live performance|visuali[sz]er|feat\.|ft\.|prod\.)""")
    private val STRONG_MUSIC_CHANNELS = listOf("vevo", "records", "music")

    /** Conservative acceleration only; uncertain content still follows ordinary
     * background behavior. No access to the actual media is needed. */
    fun isMusicContent(title: String?, channel: String?, durationMs: Long): Boolean {
        if (title.isNullOrBlank() || durationMs in 1..29_999 || durationMs < 0) return false
        val t = title.lowercase()
        val c = channel?.lowercase().orEmpty()
        val explicitTitle = STRONG_MUSIC_TITLES.any { t.contains(it) }
        if (explicitTitle) return true
        // Unknown duration is insufficient for generic metadata.
        if (durationMs == 0L) return false
        val strongChannel = STRONG_MUSIC_CHANNELS.any { c.contains(it) }
        val typicalDuration = durationMs in 120_000..480_000
        if (MUSIC_MARKERS.containsMatchIn(t) && (typicalDuration || strongChannel)) return true
        // Preserve known music channels for normal length songs, not documentaries.
        return strongChannel && durationMs in 30_000..900_000
    }

    // ---------------------------------------------------------------- return-time learning

    /**
     * Exponential moving average of how quickly the user returns to watching
     * after leaving. Used to adapt the delay before switching to song mode.
     *
     * @param currentAvg the current EMA value (0 if no data)
     * @param newReturnMs how long the user was away this time
     * @param alpha smoothing factor (0.3 = recent values weighted more)
     * @return updated EMA
     */
    fun updateReturnAverage(currentAvg: Long, newReturnMs: Long, alpha: Double = 0.3): Long =
        NativeSmartSong.average(currentAvg,newReturnMs,alpha) ?: updateReturnAverageKotlin(currentAvg,newReturnMs,alpha)

    internal fun updateReturnAverageKotlin(currentAvg: Long, newReturnMs: Long, alpha: Double): Long {
        if (newReturnMs <= 0) return currentAvg
        val away = newReturnMs.coerceAtMost(LONGEST_RETURN_MS)
        if (currentAvg <= 0) return away
        return (alpha * away + (1 - alpha) * currentAvg).toLong().coerceAtLeast(0)
    }
}
