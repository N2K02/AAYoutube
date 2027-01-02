package com.aayoutube.app

import android.os.Handler
import android.os.SystemClock

internal object UnseenVideoPolicy {
    /** Longer than any change between phone, picture in picture and car takes. */
    const val SETTLE_MS = 3_000L
    /** Behind another app: whoever only looks something up is back by then. */
    const val SETTLE_SCREEN_ON_MS = 10_000L
    /** A pause reported while the video was just hidden may be the browser's own. */
    const val PAUSED_MS = 500L
    /** A new stream (next video, other quality) is hidden again as soon as it plays. */
    const val RELOAD_POLL_MS = 400L
    const val RELOAD_POLLS = 40
    /** The page plays a copy of the sound first (cover.js), so that nobody hears the video being hidden. */
    const val COVERING = "covering"
    const val COVER_POLL_MS = 150L
    const val COVER_POLLS = 65
    const val TAP_MS = 150L
    const val PROOF_MS = 2_500L
    /** Chromium stops the decoder 10 s after the page was hidden. */
    const val DECODER_STOP_MS = 14_000L
    const val DECODER_WATCH_MS = 4_000L
    /** A new stream needs a moment, and a call or another app's sound is recognised within four seconds. */
    const val SILENCE_MS = 6_000L
    private const val STUCK_MS = 30_000L
    private const val MAX_FAILURES = 3
    private const val RETRY_MS = 5 * 60_000L

    fun mayHide(shown: Boolean, inPip: Boolean, car: Boolean, backgroundPlay: Boolean): Boolean =
        !shown && !inPip && !car && backgroundPlay

    /** One failure can be a coincidence (another app's sound, a lost connection), three are not. */
    fun mayTry(failures: Int, sinceLastFailureMs: Long): Boolean =
        failures == 0 || (failures < MAX_FAILURES && sinceLastFailureMs >= RETRY_MS)

    /** One attempt at a time. One that never came to an end (a page that went away) blocks nothing for long. */
    fun mayStart(unseen: Boolean, busySinceMs: Long, nowMs: Long): Boolean =
        !unseen && (busySinceMs == 0L || nowMs - busySinceMs > STUCK_MS)

    /**
     * Hiding costs about a tenth of a second of sound, unless the page plays a copy over it. With the screen off,
     * hours of decoding are worth that once. Somebody who uses other apps hears every gap, so the page
     * is told that the screen is on, and then only a covered hiding is made.
     */
    fun settleMs(screenOn: Boolean): Long = if (screenOn) SETTLE_SCREEN_ON_MS else SETTLE_MS

    /** Decoded pictures counted twice, [DECODER_WATCH_MS] apart. A smaller count is a new stream. */
    fun comparableFrames(before: Long, after: Long): Boolean = before >= 0L && after >= before
    fun stillDecoding(before: Long, after: Long): Boolean = comparableFrames(before, after) && after - before > 8L
}

/**
 * Playing with the screen off or behind other apps costs most of its battery on decoding a video
 * nobody sees. Chromium stops decoding it by itself once it knows the page is hidden, but it also
 * pauses the video at that moment and lets only a user's play go on. So, in this order: the page
 * says it is really playing, a tap on its hidden content counts as that user, Chromium is told, and
 * the page plays on at once.
 *
 * Chromium decides this when the page is hidden. A stream that starts later, on a page that is
 * hidden already (the next video, a stream YouTube loads again), is decoded for good. The page reports it, the
 * picture is given back while it loads, and the same steps follow when it plays.
 *
 * The same happens when Chromium itself plays on after another app's sound or a call. So every pause gives
 * the picture back, silently, and the steps follow once it has played on for a while.
 *
 * Every hiding is a short gap in the sound, unless the page can cover it, and the sound comes first. So it happens only with the screen
 * off or under cover, once for each time the video plays unseen, never as another try, and not again for a video that
 * Chromium decodes anyway. What is hidden stays hidden when the screen goes on, until the app is seen.
 *
 * Every step is logged as "Unseen video: ...", and the PERF lines carry [state].
 */
internal class UnseenVideo(
    private val main: Handler,
    private val view: () -> BackgroundWebView?,
    private val screenOn: () -> Boolean,
    private val allowed: () -> Boolean,
) {
    var state = "seen"
        private set(value) {
            if (field == value) return
            field = value
            AppLog.add("POWER", "Unseen video: $value")
        }
    private var failures = 0
    private var failedAt = 0L
    private var failedFor: BackgroundWebView? = null
    private var step = 0
    private var busySince = 0L
    private var polls = 0
    private var played = 0
    private var covering = 0
    private val start = Runnable { begin() }

    /** Call on every change of screen, window or car, and on every report that the video plays. */
    fun refresh() {
        played++
        val w = view() ?: return
        if (!allowed()) {
            cancel()
            w.unseen = false
            state = "seen"
        } else if (mayTry(w) &&
            UnseenVideoPolicy.mayStart(w.unseen, busySince, SystemClock.elapsedRealtime())) {
            cancel()
            schedule(UnseenVideoPolicy.settleMs(screenOn()), 0)
        }
    }

    /**
     * Chromium stops every play on a hidden page that no user asked for there: Play on the lock screen, or
     * ours once another app is done, stayed silent. So the page is shown to it first, and hidden again once it plays.
     */
    fun beforePlay() {
        val w = view() ?: return
        if (!w.unseen) return
        cancel()
        w.unseen = false
        state = "shown to play on"
        schedule(UnseenVideoPolicy.RELOAD_POLL_MS, UnseenVideoPolicy.RELOAD_POLLS)
    }

    /** It is paused, by the user or by another app's sound. Nobody hears the picture come back now. */
    fun onPaused(stillPaused: () -> Boolean) {
        val before = played
        main.postDelayed({
            val w = view()
            if (w != null && before == played && stillPaused() && allowed()) {
                cancel()
                if (w.unseen) state = "paused"
                w.unseen = false
            }
        }, UnseenVideoPolicy.PAUSED_MS)
    }

    /** The page loads another stream while it is hidden. */
    fun onNewStream() {
        val w = view() ?: return
        if (!w.unseen || !allowed()) return
        cancel()
        w.unseen = false
        state = "new stream"
        schedule(UnseenVideoPolicy.RELOAD_POLL_MS, UnseenVideoPolicy.RELOAD_POLLS)
    }

    /**
     * Sound is wanted, but none is reported. Only one long silence counts: short videos in another app
     * stop the sound for a second or two each, and are no reason to decode the picture again.
     */
    fun onSilence(stillSilent: () -> Boolean) {
        val w = view() ?: return
        if (!w.unseen) return
        val mine = step
        val before = played
        main.postDelayed({
            if (mine == step && before == played && view() === w && w.unseen && stillSilent()) fail(w, "silence")
        }, UnseenVideoPolicy.SILENCE_MS)
    }

    private fun mayTry(w: BackgroundWebView): Boolean {
        if (failedFor !== w) failures = 0
        return UnseenVideoPolicy.mayTry(failures, SystemClock.elapsedRealtime() - failedAt)
    }

    private fun cancel() {
        step++
        busySince = 0L
        covering = 0
        main.removeCallbacks(start)
    }

    private fun schedule(delayMs: Long, retries: Int) {
        polls = retries
        busySince = SystemClock.elapsedRealtime()
        main.postDelayed(start, delayMs)
    }

    private fun begin() {
        val w = view() ?: return
        step++
        if (!mayTry(w)) {
            state = "not hidden: no use"
            busySince = 0L
            return
        }
        ask("unseenReady", if (screenOn()) "true" else "") { ready ->
            if (ready == UnseenVideoPolicy.COVERING && covering++ < UnseenVideoPolicy.COVER_POLLS) {
                main.postDelayed(start, UnseenVideoPolicy.COVER_POLL_MS)
                return@ask
            }
            covering = 0
            if (ready != "ok") {
                state = "not hidden: $ready"
                busySince = 0L // the next report that it plays starts over
                if (polls > 0) schedule(UnseenVideoPolicy.RELOAD_POLL_MS, polls - 1)
                return@ask
            }
            w.tapUnseenPage()
            later(UnseenVideoPolicy.TAP_MS) {
                ask("unseenGo") { go ->
                    if (go == "not playing") { state = "not hidden: $go"; busySince = 0L; return@ask }
                    if (go != "ok") { fail(w, go); return@ask }
                    w.unseen = true
                    busySince = 0L
                    later(UnseenVideoPolicy.PROOF_MS) {
                        ask("unseenWorks") { works ->
                            if (works == "ok") {
                                state = "hidden, sound goes on"
                                later(UnseenVideoPolicy.DECODER_STOP_MS) { watch() }
                            } else if (works != "new stream") fail(w, works)
                        }
                    }
                }
            }
        }
    }

    /** For the steps of one attempt: nothing runs once it was cancelled or the page is seen. */
    private fun later(ms: Long, then: () -> Unit) {
        val w = view()
        val mine = step
        main.postDelayed({ if (mine == step && view() === w && allowed()) then() }, ms)
    }

    private fun ask(call: String, with: String = "", then: (String) -> Unit) {
        val w = view() ?: return
        val mine = step
        w.evaluateJavascript("String(window.__aay&&window.__aay.$call?window.__aay.$call($with):'no page')") {
            if (mine == step && view() === w && allowed()) then(it.orEmpty().trim('"'))
        }
    }

    /** Is the hidden picture still decoded? Then it stays so, and this video is not hidden again. */
    private fun watch() {
        val w = view() ?: return
        if (!w.unseen) return
        ask("unseenProbeStart") { before ->
            later(UnseenVideoPolicy.DECODER_WATCH_MS) {
                ask("unseenProbeFinish") { after ->
                    val first = before.toLongOrNull() ?: -1L
                    val last = after.toLongOrNull() ?: -1L
                    if (!UnseenVideoPolicy.comparableFrames(first, last)) {
                        // Unavailable or reset counters are not proof that rendering stopped.
                        state = "hidden, decoder state unknown"
                    } else if (UnseenVideoPolicy.stillDecoding(first, last)) {
                        state = "hidden, still decoding"
                        failed(w)
                        ask("unseenUseless") {}
                    } else {
                        state = if (last == first) "hidden, zero frames observed" else "hidden, residual frames observed"
                        failures = 0
                    }
                }
            }
        }
    }

    private fun failed(w: BackgroundWebView) {
        if (failedFor !== w) failures = 0
        failures++
        failedFor = w
        failedAt = SystemClock.elapsedRealtime()
    }

    private fun fail(w: BackgroundWebView, reason: String) {
        cancel()
        failed(w)
        w.unseen = false
        state = "given up ($failures): $reason"
        w.evaluateJavascript("window.__aay&&window.__aay.unseenFailed&&window.__aay.unseenFailed()", null)
    }
}
