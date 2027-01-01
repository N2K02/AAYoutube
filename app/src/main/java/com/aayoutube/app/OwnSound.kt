package com.aayoutube.app

/** Android can retain a silent output after Chromium pauses. The public
 * playback configurations are device-wide and their caller identity may be
 * anonymized. Track short-lived observations, not a claim of UID ownership.
 * Main-thread reports and Javascript bridge queries can arrive concurrently. */
internal class OwnSound {
    private val since = HashMap<String, Long>()
    private var playedAt = 0L
    private var observedAt = 0L
    private var stoppedAt = 0L
    private var single: String? = null
    private var singleSince = 0L
    private var samples = 0

    /** The stricter spontaneous-pause evidence requires one continuously
     * observed, numbered output, never concurrent or anonymous players. */
    @Synchronized fun playing(outputs: Set<String>, nowMs: Long) {
        playedAt = nowMs
        observedAt = nowMs
        stoppedAt = 0L
        val valid = outputs.size in 1..MAX_OUTPUTS && outputs.all(::numbered)
        if (!valid) since.clear()
        else {
            since.keys.retainAll(outputs)
            outputs.forEach { since.putIfAbsent(it, nowMs) }
        }
        val next = if (valid) outputs.singleOrNull() else null
        if (next == null || next != single || nowMs < singleSince) {
            single = next
            singleSince = nowMs
            samples = if (next == null) 0 else 1
        } else samples = (samples + 1).coerceAtMost(3)
    }

    /** A repeated paused report is not a fresh stop or a fresh observation. */
    @Synchronized fun stopped(nowMs: Long) {
        if (stoppedAt == 0L && since.isNotEmpty()) {
            stoppedAt = nowMs
            playedAt = nowMs // deliberate handoff/end can have sparse reports
        }
    }

    @Synchronized fun clear() {
        since.clear()
        playedAt = 0L; observedAt = 0L; stoppedAt = 0L
        single = null; singleSince = 0L; samples = 0
    }

    /** Existing deliberate handoff/end path, with anonymous outputs rejected. */
    @Synchronized fun onlyOurs(outputs: Set<String>, nowMs: Long): Boolean =
        outputs.isNotEmpty() && outputs.all(::numbered) && playedAt != 0L &&
            nowMs - playedAt in 0..TAIL_MS &&
            outputs.all { since[it]?.let { from -> playedAt - from >= SETTLED_MS } == true }

    private fun settled(nowMs: Long): Boolean =
        single != null && samples >= 2 && observedAt - singleSince >= SETTLED_MS &&
            stoppedAt != 0L && stoppedAt - observedAt in 0..MAX_OBSERVATION_AGE_MS &&
            nowMs - stoppedAt in 0..TAIL_MS

    /** A possible tail is evidence to WAIT for normal focus return, not
     * permission to acquire focus or a verified identity. */
    @Synchronized fun possibleTail(outputs: Set<String>, nowMs: Long): Boolean =
        settled(nowMs) && outputs.singleOrNull() == single

    /** Quiet after a well-observed stop still gets a bounded transient-focus
     * grace; calling this never resets the stop time. */
    @Synchronized fun quietGrace(nowMs: Long): Boolean =
        settled(nowMs) && nowMs - stoppedAt < OtherMediaHoldPolicy.FOCUS_GRACE_MS

    companion object {
        const val TAIL_MS = 13_000L
        const val SETTLED_MS = 2_500L
        private const val MAX_OUTPUTS = 16
        private const val MAX_OBSERVATION_AGE_MS = 15_000L
        private val idPattern = Regex("piid:(\\d+)")
        private fun numbered(s: String): Boolean = s.toIntOrNull()?.let { it > 0 } == true

        /** Best-effort platform diagnostic identifier, unavailable on some
         * versions. Never accept a missing, negative or duplicate value. */
        fun key(text: String): String? = idPattern.find(text)?.groupValues?.get(1)?.takeIf(::numbered)
    }
}
