package com.aayoutube.app

/**
 * Whose sound does Android mean by "music is active"? Chromium keeps its output running, silently, for ten seconds after
 * our player has stopped. That was taken for another app: a change from Video to Music in the car stood still until the
 * user pressed Play, and the next video was not asked for after an end (both on Dec 30, 2026).
 *
 * Android gives every output a number of its own, but doesn't say whose it is. So the numbers that go along with our
 * playing are kept. Another app's output comes as our player stops, so what has just begun is not ours yet.
 */
internal class OwnSound {
    private val since = HashMap<String, Long>()
    private var playedAt = 0L

    /** [outputs]: what sounds now, looked at while our own player plays, every second or so. */
    fun playing(outputs: Set<String>, nowMs: Long) {
        playedAt = nowMs
        since.keys.retainAll(outputs)
        outputs.forEach { since.putIfAbsent(it, nowMs) }
    }

    /** Our player has just stopped. The last look at it can be a while ago: a page behind others reports seldom. */
    fun stopped(nowMs: Long) { if (since.isNotEmpty()) playedAt = nowMs }

    /** Only our own output is left, and soon it stops too. False when in doubt: then another app has the sound. */
    fun onlyOurs(outputs: Set<String>, nowMs: Long): Boolean =
        outputs.isNotEmpty() && playedAt != 0L && nowMs - playedAt <= TAIL_MS &&
            outputs.all { since[it]?.let { from -> playedAt - from >= SETTLED_MS } == true }

    companion object {
        /** Chromium's ten seconds, and some time for the report of the stop. */
        const val TAIL_MS = 13_000L
        /** Another app that takes the sound stops our player much sooner than this. */
        const val SETTLED_MS = 2_500L

        /** Android's number of an output. [text] is its description, as the number has no call of its own. */
        fun key(text: String): String? = Regex("piid:(\\d+)").find(text)?.groupValues?.get(1)
    }
}
