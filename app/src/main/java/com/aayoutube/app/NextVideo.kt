package com.aayoutube.app

import android.os.Handler

/** What the page says at the end of a video: "next" (it should go on), "wait" (YouTube may go on), or nothing. */
internal object NextVideoPolicy {
    /** YouTube needs 2 to 3 s for the next video, and shows a countdown on a page that is seen. */
    const val UNSEEN_MS = 8_000L
    const val SEEN_MS = 12_000L
    /** Nothing keeps the phone awake for longer than this after an end. */
    const val MAX_MS = 40_000L
    /** YouTube alone decides, for example at the last video of a playlist that may start over. */
    const val WAIT_MS = 15_000L

    fun begins(old: Snap, new: Snap, allowed: Boolean): Boolean = new.ended && !new.userPaused && allowed &&
        (new.follow == NEXT || new.follow == WAIT) && !(old.ended && old.id == new.id)

    fun helpMs(seen: Boolean): Long = if (seen) SEEN_MS else UNSEEN_MS
    fun limitMs(follow: String): Long = if (follow == NEXT) MAX_MS else WAIT_MS

    const val NEXT = "next"
    const val WAIT = "wait"
}

/**
 * Between the end of a video and the start of the next one nothing plays. With the screen off the phone
 * could sleep then, before YouTube's page has loaded anything. So playback counts as wanted for a short
 * time, and the page is asked to go on if YouTube has not done so itself.
 */
internal class NextVideo(
    private val main: Handler,
    private val seen: () -> Boolean,
    private val otherSound: () -> Boolean,
    private val goOn: () -> Unit,
    private val over: () -> Unit,
) {
    var active = false
        private set
    private val help = Runnable {
        if (otherSound()) giveUp("another app plays") else {
            AppLog.add("PLAY", "Next video: YouTube has not started it, asking the page")
            goOn()
        }
    }
    private val limit = Runnable { giveUp("none came") }

    fun begin(follow: String) {
        cancel()
        active = true
        if (follow == NextVideoPolicy.NEXT) main.postDelayed(help, NextVideoPolicy.helpMs(seen()))
        main.postDelayed(limit, NextVideoPolicy.limitMs(follow))
        AppLog.add("PLAY", "Next video: awake for it ($follow)")
    }

    /** The user took over: only the waiting goes on. */
    fun leaveItToUser() = main.removeCallbacks(help)

    fun end(why: String) {
        if (!active) return
        cancel()
        AppLog.add("PLAY", "Next video: $why")
    }

    private fun giveUp(why: String) {
        end(why)
        over()
    }

    private fun cancel() {
        active = false
        main.removeCallbacks(help)
        main.removeCallbacks(limit)
    }
}
