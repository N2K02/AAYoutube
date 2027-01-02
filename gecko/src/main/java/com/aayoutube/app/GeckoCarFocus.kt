package com.aayoutube.app

import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.os.Handler
import android.util.Log

/**
 * Between two videos in the car, nobody else has the sound.
 *
 * GeckoView's media session gives Android's audio focus up at the end of every video and asks
 * for it again as the next one is heard already. Android Auto asks the car for its speakers then:
 * a burst of the song, a cut, and the song. So the app has the focus in between, as every music
 * app does. The engine takes it over without the car noticing.
 *
 * Same-to-same port of the WebView module's [CarFocus].
 */
internal class GeckoCarFocus(
    private val main: Handler,
    private val audio: () -> AudioManager?,
) {
    private var request: AudioFocusRequest? = null
    @Volatile private var waiting = false

    /** Another app wanted the sound after the pause. */
    @Volatile var taken = false
        private set
    private val take = Runnable { ask() }
    private val limit = Runnable { release("no next video") }

    /** Until it plays again, another app wants the sound, or the car goes away. */
    fun keep() {
        waiting = true
        taken = false
        main.removeCallbacks(limit)
        if (request != null) return
        main.removeCallbacks(take)
        main.postDelayed(take, AFTER_MS)
    }

    fun bridge() {
        waiting = false
        if (request != null) return
        main.removeCallbacks(take)
        main.postDelayed(take, AFTER_MS)
    }

    private fun ask() {
        if (GeckoHost.playing) return // The next one was faster, and has the focus.
        val manager = audio() ?: return
        val mine = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN)
            .setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_MEDIA)
                    .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                    .build()
            )
            .setOnAudioFocusChangeListener({ change ->
                taken = !GeckoHost.playing && isTaken(change)
                if (change == AudioManager.AUDIOFOCUS_LOSS) release("handed over")
            }, main)
            .build()
        val granted = runCatching { manager.requestAudioFocus(mine) }
            .getOrDefault(AudioManager.AUDIOFOCUS_REQUEST_FAILED)
        if (granted != AudioManager.AUDIOFOCUS_REQUEST_GRANTED) {
            Log.i(TAG, "${name()}: the focus was refused")
            waiting = false
            return
        }
        request = mine
        if (!waiting) main.postDelayed(limit, LIMIT_MS)
        Log.i(TAG, "${name()}: the car's sound is kept")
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
        Log.i(TAG, "$name: $why")
    }

    companion object {
        private const val TAG = "GeckoCarFocus"
        /** Chromium/Gecko gives the focus up as the video ends. Taken before that, it would pause the engine. */
        const val AFTER_MS = 60L
        /** No next video by then: other apps may have the sound. */
        const val LIMIT_MS = 15_000L

        fun isTaken(change: Int): Boolean =
            change == AudioManager.AUDIOFOCUS_LOSS || change == AudioManager.AUDIOFOCUS_LOSS_TRANSIENT
    }
}
