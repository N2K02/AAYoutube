package com.aayoutube.app

/**
 * Many cars have no signal for "sound off". Their mute button sends the music app a Pause, and as the sound is turned on
 * again it sends the same Pause once more: it expects a player that goes on. Pocket Casts found the same (its PR 5867).
 *
 * Only a pause that came from the car is taken back that way. A person's own pause, on the phone or on the car's screen,
 * stays, whatever the button sends.
 */
internal class CarMute {
    enum class Press { PAUSE, PLAY, SAME }

    private var byCar = false
    private var last = Long.MIN_VALUE / 2

    /** The car sent a Pause. [free]: no call, and no other app's music. */
    fun pressed(paused: Boolean, free: Boolean, now: Long): Press {
        // One press can arrive twice, as a key and as a command.
        if (now - last < SAME_PRESS_MS) return Press.SAME
        last = now
        if (!paused) byCar = true
        else if (byCar && free) {
            byCar = false
            return Press.PLAY
        }
        return Press.PAUSE
    }

    /** It plays again, or somebody else decided. A state from just before the pause doesn't count. */
    fun over(now: Long = Long.MAX_VALUE) {
        if (now - last > LATE_STATE_MS) byCar = false
    }

    /** The second press reaches only an app that Android has not put to sleep. */
    fun waits(now: Long): Boolean = byCar && now - last < WAIT_MS

    companion object {
        const val SAME_PRESS_MS = 300L
        const val LATE_STATE_MS = 2_000L
        const val WAIT_MS = 1_800_000L

        /** Not our own buttons, the notification, or Bluetooth, which sends a Pause as the car goes away. */
        fun fromCar(inCar: Boolean, caller: String): Boolean =
            inCar && caller !in setOf("the app", "the notification", "Bluetooth", "unknown")
    }
}
