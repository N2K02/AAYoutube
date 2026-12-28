package com.aayoutube.app

import android.os.Handler

internal object UnseenVideoPolicy {
    /** Longer than any change between phone, picture in picture and car takes. */
    const val SETTLE_MS = 3_000L
    const val TAP_MS = 150L
    const val PROOF_MS = 2_500L

    fun mayHide(shown: Boolean, inPip: Boolean, car: Boolean, backgroundPlay: Boolean): Boolean =
        !shown && !inPip && !car && backgroundPlay
}

/**
 * Playing with the screen off or behind other apps costs most of its battery on decoding a video
 * nobody sees. Chromium stops decoding it by itself once it knows the page is hidden, but it also
 * pauses the video at that moment and lets only a user's play go on. So, in this order: the page
 * says it is really playing, a tap on its hidden content counts as that user, Chromium is told, and
 * the page plays on at once. If the sound does not go on, the picture is given back and this is
 * not tried again with this player.
 */
internal class UnseenVideo(
    private val main: Handler,
    private val view: () -> BackgroundWebView?,
    private val allowed: () -> Boolean,
) {
    private var failedFor: BackgroundWebView? = null
    private var step = 0
    private var waiting = false
    private val start = Runnable { waiting = false; begin() }

    /** Call on every change of screen, window or car, and now and then while playing. */
    fun refresh() {
        val w = view() ?: return
        if (!allowed()) {
            step++
            waiting = false
            main.removeCallbacks(start)
            w.unseen = false
        } else if (!w.unseen && failedFor !== w && !waiting) {
            waiting = true
            main.postDelayed(start, UnseenVideoPolicy.SETTLE_MS)
        }
    }

    private fun begin() {
        val w = view() ?: return
        val mine = ++step
        fun still() = mine == step && view() === w && allowed()
        fun ask(call: String, then: (Boolean) -> Unit) =
            w.evaluateJavascript("!!(window.__aay&&window.__aay.$call&&window.__aay.$call())") {
                if (still()) then(it == "true")
            }
        ask("unseenReady") { ready ->
            if (!ready) return@ask
            w.tapUnseenPage()
            main.postDelayed({
                if (still()) ask("unseenGo") { go ->
                    if (!go) return@ask
                    w.unseen = true
                    main.postDelayed({
                        if (still()) ask("unseenWorks") { works ->
                            AppLog.add("POWER", "Unseen video not decoded: works=$works")
                            if (!works) giveBack(w)
                        }
                    }, UnseenVideoPolicy.PROOF_MS)
                }
            }, UnseenVideoPolicy.TAP_MS)
        }
    }

    /** Wanted, but not playing: whatever the reason, rule this one out. */
    fun giveBack(w: BackgroundWebView? = view()) {
        if (w == null || !w.unseen) return
        failedFor = w
        w.unseen = false
        w.evaluateJavascript("window.__aay&&window.__aay.unseenFailed&&window.__aay.unseenFailed()", null)
    }
}
