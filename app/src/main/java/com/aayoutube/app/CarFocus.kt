package com.aayoutube.app

import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.os.Handler

internal object CarFocusPolicy {
    /** Chromium gives the focus up as the video ends or its page goes. Taken before that, it would pause Chromium. */
    const val AFTER_MS = 60L
    /** No next video by then: other apps may have the sound. */
    const val LIMIT_MS = 15_000L

    /** The next video has the focus only once it is heard. While it loads it "plays" too, and nobody has the focus. */
    fun heard(playing: Boolean, buffering: Boolean): Boolean = playing && !buffering

    /**
     * Paused in the car: like every music app, this one keeps the sound until another app wants it. Android Auto closes
     * the car's channel a few seconds after nobody has it, and the car's buttons (sound on again) reach no app any more.
     */
    fun waits(inCar: Boolean, before: Snap, held: Boolean): Boolean =
        inCar && (before.playing || before.betweenVideos) && !before.userPaused && !held

    /** Lowered for a moment, as for a direction, is not taken. */
    fun taken(change: Int): Boolean = change == AudioManager.AUDIOFOCUS_LOSS || change == AudioManager.AUDIOFOCUS_LOSS_TRANSIENT

    fun bridges(inCar: Boolean, userPaused: Boolean, held: Boolean): Boolean = inCar && !userPaused && !held
}

/**
 * Between two videos in the car, nobody else has the sound.
 *
 * Chromium gives Android's audio focus up at the end of every video and asks for it again as the next one is
 * heard already. Android Auto asks the car for its speakers then: a burst of the song, a cut, and the song. So
 * the app has the focus in between, as every music app does. Chromium takes it over without the car noticing.
 * The same while a video is paused in the car.
 */
internal class CarFocus(
    private val main: Handler,
    private val audio: () -> AudioManager?,
    private val heard: () -> Boolean,
    private val paused: () -> Boolean,
) {
    private var request: AudioFocusRequest? = null
    private val focusState = NativeAppState()
    private var waiting: Boolean
        get() = focusState.bool(0)
        set(value) { focusState.setBool(0, value) }

    /** Another app wanted the sound after the pause. Android's isMusicActive counts our own player for ten seconds more. */
    var taken: Boolean
        get() = focusState.bool(1)
        private set(value) { focusState.setBool(1, value) }
    private val take = Runnable { ask() }
    private val limit = Runnable { release("no next video") }

    /** Until it plays again, another app wants the sound, or the car goes away. */
    fun keep() {
        focusState.dispatch(40)
        main.removeCallbacks(limit)
        if (request != null) return
        main.removeCallbacks(take)
        main.postDelayed(take, CarFocusPolicy.AFTER_MS)
    }

    fun bridge() {
        focusState.dispatch(41)
        if (request != null) return
        main.removeCallbacks(take)
        main.postDelayed(take, CarFocusPolicy.AFTER_MS)
    }

    private fun ask() {
        if (heard()) return // The next one was faster, and has the focus.
        val manager = audio() ?: return
        val mine = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN)
            .setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA)
                .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC).build())
            .setOnAudioFocusChangeListener({ change ->
                taken = paused() && CarFocusPolicy.taken(change) // Not when our own video plays on.
                // For good: the next video has it, or another app.
                if (change == AudioManager.AUDIOFOCUS_LOSS) release("handed over")
            }, main)
            .build()
        val granted = runCatching { manager.requestAudioFocus(mine) }.getOrDefault(AudioManager.AUDIOFOCUS_REQUEST_FAILED)
        if (granted != AudioManager.AUDIOFOCUS_REQUEST_GRANTED) {
            AppLog.add("FOCUS", "${name()}: the focus was refused")
            waiting = false
            return
        }
        request = mine
        if (!waiting) main.postDelayed(limit, CarFocusPolicy.LIMIT_MS)
        AppLog.add("FOCUS", "${name()}: the car's sound is kept")
    }

    private fun name() = if (waiting) "Paused in the car" else "Between videos"

    fun release(why: String, unlessWaiting: Boolean = false) {
        if (unlessWaiting && waiting) return
        val name = name()
        waiting = false
        main.removeCallbacks(take)
        main.removeCallbacks(limit)
        val mine = request ?: return
        request = null
        runCatching { audio()?.abandonAudioFocusRequest(mine) }
        AppLog.add("FOCUS", "$name: $why")
    }
}
