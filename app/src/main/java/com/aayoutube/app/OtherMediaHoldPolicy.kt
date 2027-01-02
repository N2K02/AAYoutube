package com.aayoutube.app

/**
 * Another app took the audio (music/video app, call, ringtone) and Chromium paused us.
 * Never grab focus back while it plays; resume where we were once it has been quiet
 * for a moment. A hold is bounded so music never starts hours later.
 */
internal object OtherMediaHoldPolicy {
    /** Chromium pauses on focus loss before the other app's output starts. */
    const val SETTLE_MS = 1_500L
    const val QUIET_MS = 2_000L
    // A platform callback and a quiet AudioManager sample give a stronger
    // signal than a periodic sample alone. Still debounce rapid app switches.
    const val CALLBACK_QUIET_MS = 750L
    /** Allow playback state to settle before judging other media. */
    const val SELF_SILENCE_MS = 400L
    /** Give a possible transient focus loss time to return normally. */
    const val FOCUS_GRACE_MS = 3_500L
    const val DEFER_POLL_MS = 500L
    enum class AudioDecision { CLEAR, DEFER, HOLD }

    /** Possible residual output is not proof that another app is playing,
     * nor permission to request focus. A call or unknown/new/concurrent
     * output always keeps the existing hold. Only actual quiet permits
     * ordinary eligible recovery, except the existing deliberate handoff. */
    fun recoveryAudio(musicActive: Boolean, audioMode: Int, ownStop: Boolean,
                      ownHandoffTail: Boolean, possibleTail: Boolean, quietGrace: Boolean): AudioDecision =
        NativeMediaPolicy.call(16, NativeMediaPolicy.flags(musicActive, ownStop, ownHandoffTail, possibleTail, quietGrace),
            audioMode.toLong())?.toInt()?.let { AudioDecision.entries.getOrNull(it) }
            ?: recoveryAudioKotlin(musicActive, audioMode, ownStop, ownHandoffTail, possibleTail, quietGrace)

    internal fun recoveryAudioKotlin(musicActive: Boolean, audioMode: Int, ownStop: Boolean,
                      ownHandoffTail: Boolean, possibleTail: Boolean, quietGrace: Boolean): AudioDecision = when {
        audioMode > 0 -> AudioDecision.HOLD
        musicActive && ownStop && ownHandoffTail -> AudioDecision.CLEAR
        musicActive && possibleTail -> AudioDecision.DEFER
        musicActive -> AudioDecision.HOLD
        !ownStop && quietGrace -> AudioDecision.DEFER
        else -> AudioDecision.CLEAR
    }
    const val QUALITY_RELOAD_MAX_MS = 12_000L
    /** Delay only a known source reload. Never infer ownership from global isMusicActive. */
    fun qualityReloadDelay(deadline: Long, now: Long): Long =
        NativeMediaPolicy.call(17, 0, deadline, now) ?: (deadline - now).coerceIn(0L, QUALITY_RELOAD_MAX_MS)
    /** Timed wake lock per playback/mode callback: enough for the quiet check. */
    const val WAKE_CHECK_MS = 5_000L
    const val MAX_HOLD_MS = 30 * 60_000L

    enum class Step { KEEP_HOLDING, RESUME, GIVE_UP }

    /** AudioManager.MODE_NORMAL = 0; ringtone, call, communication and screening are > 0. */
    fun othersActive(musicActive: Boolean, audioMode: Int): Boolean = musicActive || audioMode > 0

    fun step(othersActive: Boolean, heldSince: Long, quietSince: Long, now: Long, quietFromCallback: Boolean = false): Step =
        NativeMediaPolicy.clock(2, heldSince, quietSince, now,
            NativeMediaPolicy.flags(othersActive, quietFromCallback).toLong(), 0f)
            ?.toInt()?.let { Step.entries.getOrNull(it) }
            ?: stepKotlin(othersActive, heldSince, quietSince, now, quietFromCallback)

    internal fun stepKotlin(othersActive: Boolean, heldSince: Long, quietSince: Long, now: Long, quietFromCallback: Boolean): Step = when {
        now - heldSince >= MAX_HOLD_MS -> Step.GIVE_UP
        othersActive || quietSince <= 0L -> Step.KEEP_HOLDING
        now - quietSince >= quietPeriod(quietFromCallback) -> Step.RESUME
        else -> Step.KEEP_HOLDING
    }

    /** Next quiet-since value for a poll: reset whenever something else is audible. */
    fun quietSince(previous: Long, othersActive: Boolean, now: Long): Long =
        NativeMediaPolicy.call(18, NativeMediaPolicy.flags(othersActive), previous, now)
            ?: if (othersActive) 0L else if (previous <= 0L) now else previous
    /** Callbacks wake the poll immediately; use slower fallback while external audio is active. */
    fun pollDelay(active: Boolean, quietSince: Long, now: Long, quietFromCallback: Boolean = false): Long =
        NativeMediaPolicy.call(19, NativeMediaPolicy.flags(active, quietFromCallback), quietSince, now)
            ?: if (active) 2_000L else if (quietSince <= 0L) 1_000L
        else (quietPeriod(quietFromCallback) - (now - quietSince)).coerceIn(100L, 1_000L)

    /** Existing About diagnostics exercise the exact minified decision path
     * with synthetic observations only; no live audio or identity access. */
    fun verifySynthetic(): Boolean {
        val sound = OwnSound()
        val sole = setOf("11")
        sound.playing(sole, 1_000L)
        sound.playing(sole, 4_000L)
        sound.stopped(4_100L)
        fun decide(outputs: Set<String>, music: Boolean, mode: Int, now: Long) =
            recoveryAudio(music, mode, false, false, sound.possibleTail(outputs, now), sound.quietGrace(now))
        return decide(sole, true, 0, 6_000L) == AudioDecision.DEFER &&
            decide(sole, true, 0, 12_000L) == AudioDecision.DEFER &&
            decide(sole + "?", true, 0, 6_000L) == AudioDecision.HOLD &&
            decide(sole + "22", true, 0, 6_000L) == AudioDecision.HOLD &&
            decide(sole, true, 2, 6_000L) == AudioDecision.HOLD &&
            decide(emptySet(), false, 0, 6_000L) == AudioDecision.DEFER &&
            decide(emptySet(), false, 0, 8_000L) == AudioDecision.CLEAR &&
            decide(sole, true, 0, 4_100L + OwnSound.TAIL_MS + 1) == AudioDecision.HOLD
    }

    private fun quietPeriod(quietFromCallback: Boolean): Long =
        if (quietFromCallback) CALLBACK_QUIET_MS else QUIET_MS
}
