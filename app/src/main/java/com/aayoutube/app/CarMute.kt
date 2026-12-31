package com.aayoutube.app

/**
 * Many cars have no signal for "sound off". Their mute button sends the music app a Pause, and as the sound is turned on
 * again it sends the same Pause once more: it expects a player that goes on. Pocket Casts found the same (its PR 5867).
 *
 * Only a pause that came the same way is taken back. A person's own pause stays: the phone's and the notification's, and
 * also the Pause on Android Auto's screen, which is a command and not a key, when the button's is a key.
 *
 * Other cars send Play at sound on (seen on a drive, Dec 30, 2026). There a second Pause is a Pause: [sendsPlay].
 */
internal class CarMute(private var sendsPlay: Boolean = false, private val learned: () -> Unit = {}) {
    enum class Press { PAUSE, PLAY, SAME }

    private var byCar = false
    private var byKey = false
    private var last = NEVER
    private var keyAt = NEVER

    /** A Pause key arrived. Android calls the player's Pause right after it. */
    fun key(now: Long) { keyAt = now }

    /** The car sent a Pause. [free]: no call, and no other app's music. */
    fun pressed(paused: Boolean, free: Boolean, now: Long): Press {
        val key = now - keyAt < SAME_PRESS_MS
        // One press can arrive twice, as a key and as a command.
        if (now - last < SAME_PRESS_MS) return Press.SAME
        last = now
        if (!paused) {
            byCar = true
            byKey = key
        } else if (byCar && byKey == key && free && !sendsPlay) {
            byCar = false
            return Press.PLAY
        }
        return Press.PAUSE
    }

    /** Play was asked for. The pause is over at once, not only when it is heard: a quick third press is a Pause again. */
    fun played() { byCar = false }

    /** Android Auto passed a Play key on: this car has a signal of its own for "sound on". */
    fun playKey() {
        byCar = false
        if (sendsPlay) return
        sendsPlay = true
        learned()
    }

    /** It plays again, or somebody else decided. A state from just before the pause doesn't count. */
    fun over(now: Long = Long.MAX_VALUE) {
        if (now - last > LATE_STATE_MS) byCar = false
    }

    /** The second press reaches only an app that Android has not put to sleep. */
    fun waits(now: Long): Boolean = byCar && now - last < WAIT_MS

    companion object {
        private const val NEVER = Long.MIN_VALUE / 2
        const val SAME_PRESS_MS = 300L
        const val LATE_STATE_MS = 2_000L
        const val WAIT_MS = 1_800_000L

        /** Not our own buttons, the notification, or Bluetooth, which sends a Pause as the car goes away. */
        fun fromCar(inCar: Boolean, caller: String): Boolean =
            inCar && caller !in setOf("the app", "the notification", "Bluetooth", "unknown")
    }
}
