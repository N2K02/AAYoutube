package com.aayoutube.app

import android.os.Bundle
import android.os.SystemClock

/**
 * Messenger messages between the media service and the WebView host (same app process).
 *
 * - PlaybackService owns Android Auto, notification and media session.
 * - WebHostService and MainActivity own the WebView and screens.
 *
 * Everything crossing the boundary is a small Bundle, sent without waiting for an answer, so
 * neither side can ever block on the other.
 */
object Msg {
    // media process -> web process
    const val REGISTER = 1   // replyTo = the media process's inbox
    const val OPEN = 2       // id, sec
    const val SEARCH = 3     // q
    const val PLAY = 4
    const val PAUSE = 5
    const val SEEK = 6       // ms
    const val NEXT = 7
    const val PREV = 8
    const val RATE = 9       // rate
    const val STOP = 10
    const val FREEZE = 11
    const val QUIT = 12      // Exit pressed: close the screen too
    const val SYNC = 13      // Ask whether the page survived an IPC reconnect

    // web process -> media process
    const val STATE = 101
    const val QUIT_ACK = 102  // web process confirms quit command received
    const val REGISTER_ACK = 103  // web process confirms the session message channel is ready
    const val PLAYER_MISSING = 104  // the shared WebView is absent
    const val RENDERER_GONE = 105  // previous playback intent before renderer replacement
    const val TRANSPORT_ACK = 106  // acknowledges the exact PAUSE/STOP command applied by WebHost
}

/** Custom commands on the media session (app -> service, and notification buttons). */
object Commands {
    const val HELLO = "com.aayoutube.app.HELLO"
    const val FAVOURITE = "com.aayoutube.app.FAVOURITE"
    const val EXIT = "com.aayoutube.app.EXIT"
}

/** One entry of the queue shown in Android Auto (playlist, Mix, or Up next). */
data class QItem(val id: String, val title: String, val artist: String)

/** What the YouTube page is doing right now, as reported by the injected script. */
data class Snap(
    val id: String = "",
    val title: String = "",
    val artist: String = "",
    val art: String = "",
    val playing: Boolean = false,
    /** True only for a deliberate user Pause, never for a spontaneous playback loss. */
    val userPaused: Boolean = false,
    val recovering: Boolean = false,
    /** Paused because another app plays media: keep foreground, but no CPU wake lock. */
    val held: Boolean = false,
    /** Paused, and another app is heard already: shown like [held], while the app still makes sure of it. */
    val yielding: Boolean = false,
    val buffering: Boolean = false,
    /** Meant to play, and nothing has been loaded for seconds: the page loads the stream again. */
    val stuck: Boolean = false,
    val ended: Boolean = false,
    /** What the page expects after an end, see [NextVideoPolicy]. Only the player's own process needs it. */
    val follow: String = "",
    /** Ended, and the next video is on its way: neither the phone nor the player may go to sleep. */
    val advancing: Boolean = false,
    val live: Boolean = false,
    val ad: Boolean = false,
    val posMs: Long = 0L,
    val durMs: Long = 0L,
    val rate: Float = 1f,
    val canNext: Boolean = false,
    val canPrev: Boolean = false,
    /** Playlist / Mix / Up next, including the current video. Empty: only the current video. */
    val queue: List<QItem> = emptyList(),
) {
    /** The next video is on its way, and nobody has pressed Pause since. */
    val betweenVideos: Boolean get() = advancing && !userPaused

    /** Same state without the moving position: for UI that must not recompose on every report. */
    fun withoutPosition(): Snap = if (posMs == 0L) this else copy(posMs = 0L)

    fun toBundle(): Bundle = Bundle().apply {
        putString("id", id)
        putString("title", title)
        putString("artist", artist)
        putString("art", art)
        putBoolean("playing", playing)
        putBoolean("userPaused", userPaused)
        putBoolean("recovering", recovering)
        putBoolean("held", held)
        putBoolean("yielding", yielding)
        putBoolean("buffering", buffering)
        putBoolean("stuck", stuck)
        putBoolean("ended", ended)
        putBoolean("advancing", advancing)
        putBoolean("live", live)
        putBoolean("ad", ad)
        putLong("pos", posMs)
        putLong("dur", durMs)
        putFloat("rate", rate)
        putBoolean("next", canNext)
        putBoolean("prev", canPrev)
        putStringArrayList("qid", ArrayList(queue.map { it.id }))
        putStringArrayList("qt", ArrayList(queue.map { it.title }))
        putStringArrayList("qa", ArrayList(queue.map { it.artist }))
        // Both processes share the device clock, so the receiver can add the travel time.
        putLong("stamp", SystemClock.elapsedRealtime())
    }

    companion object {
        fun from(b: Bundle): Snap {
            val playing = b.getBoolean("playing")
            val rate = b.getFloat("rate", 1f)
            val age = (SystemClock.elapsedRealtime() - b.getLong("stamp")).coerceAtLeast(0L)
            val pos = b.getLong("pos") + if (playing && !b.getBoolean("stuck")) (age * rate).toLong() else 0L
            return Snap(
                id = b.getString("id").orEmpty(),
                title = b.getString("title").orEmpty(),
                artist = b.getString("artist").orEmpty(),
                art = b.getString("art").orEmpty(),
                playing = playing,
                userPaused = b.getBoolean("userPaused"),
                recovering = b.getBoolean("recovering"),
                held = b.getBoolean("held"),
                yielding = b.getBoolean("yielding"),
                buffering = b.getBoolean("buffering"),
                stuck = b.getBoolean("stuck"),
                ended = b.getBoolean("ended"),
                advancing = b.getBoolean("advancing"),
                live = b.getBoolean("live"),
                ad = b.getBoolean("ad"),
                posMs = pos,
                durMs = b.getLong("dur"),
                rate = rate,
                canNext = b.getBoolean("next"),
                canPrev = b.getBoolean("prev"),
                queue = run {
                    val ids = b.getStringArrayList("qid").orEmpty()
                    val ts = b.getStringArrayList("qt").orEmpty()
                    val ars = b.getStringArrayList("qa").orEmpty()
                    ids.indices.take(40).map { i ->
                        QItem(ids[i], ts.getOrElse(i) { "" }, ars.getOrElse(i) { "" })
                    }
                },
            )
        }
    }
}
