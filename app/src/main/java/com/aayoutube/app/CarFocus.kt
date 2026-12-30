package com.aayoutube.app

import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.os.Handler

internal object CarFocusPolicy {
    /** Chromium gives the focus up as the video ends or its page goes. Taken before that, it would pause Chromium.
     *  Lowered from 60 ms to 30 ms to reduce the total gap below 500 ms (was 544 ms). */
    const val AFTER_MS = 30L
    /** No next video by then: other apps may have the sound. */
    const val LIMIT_MS = 15_000L

    fun bridges(inCar: Boolean, userPaused: Boolean, held: Boolean): Boolean = inCar && !userPaused && !held
}

/**
 * Between two videos in the car, nobody else has the sound.
 *
 * Chromium gives Android's audio focus up at the end of every video and asks for it again as the next one is
 * heard already. Android Auto asks the car for its speakers then: a burst of the song, a cut, and the song. So
 * the app has the focus in between, as every music app does. Chromium takes it over without the car noticing.
 */
internal class CarFocus(
    private val main: Handler,
    private val audio: () -> AudioManager?,
    private val plays: () -> Boolean,
) {
    private var request: AudioFocusRequest? = null
    private val take = Runnable { ask() }
    private val limit = Runnable { release("no next video") }

    fun bridge() {
        if (request != null) return
        main.removeCallbacks(take)
        main.postDelayed(take, CarFocusPolicy.AFTER_MS)
    }

    /** Take focus immediately when we know the video is about to end, before Chromium releases it.
     *  This eliminates the gap entirely for autoplay transitions. */
    fun preempt() {
        if (request != null) return
        main.removeCallbacks(take)
        ask()
    }

    private fun ask() {
        if (plays()) return // The next one was faster, and has the focus.
        val manager = audio() ?: return
        val mine = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN)
            .setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA)
                .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC).build())
            .setOnAudioFocusChangeListener({ change ->
                // For good: the next video has it, or another app.
                if (change == AudioManager.AUDIOFOCUS_LOSS) release("handed over")
            }, main)
            .build()
        val granted = runCatching { manager.requestAudioFocus(mine) }.getOrDefault(AudioManager.AUDIOFOCUS_REQUEST_FAILED)
        if (granted != AudioManager.AUDIOFOCUS_REQUEST_GRANTED) {
            AppLog.add("FOCUS", "Between videos: the focus was refused")
            return
        }
        request = mine
        main.postDelayed(limit, CarFocusPolicy.LIMIT_MS)
        AppLog.add("FOCUS", "Between videos: the car's sound is kept")
    }

    fun release(why: String) {
        main.removeCallbacks(take)
        main.removeCallbacks(limit)
        val mine = request ?: return
        request = null
        runCatching { audio()?.abandonAudioFocusRequest(mine) }
        AppLog.add("FOCUS", "Between videos: $why")
    }
}
