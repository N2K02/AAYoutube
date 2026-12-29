package com.aayoutube.app

import android.os.Handler
import android.os.SystemClock

internal object UnseenVideoPolicy {
    /** Longer than any change between phone, picture in picture and car takes. */
    const val SETTLE_MS = 3_000L
    /** A new stream (next video, other quality) is hidden again as soon as it plays. */
    const val RELOAD_POLL_MS = 400L
    const val RELOAD_POLLS = 40
    const val TAP_MS = 150L
    const val PROOF_MS = 2_500L
    /** Chromium stops the decoder 10 s after the page was hidden. */
    const val DECODER_STOP_MS = 14_000L
    const val DECODER_WATCH_MS = 4_000L
    /** A new stream needs a moment, and a call or another app's sound is recognised within four seconds. */
    const val SILENCE_MS = 6_000L
    /** Something may start the decoder again without a word, so look now and then. */
    const val LOOK_AGAIN_MS = 60_000L
    /** Hiding it once more costs a few hundredths of a second of sound: not for ever. */
    const val MAX_AGAIN = 3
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

    /** Decoded pictures counted twice, [DECODER_WATCH_MS] apart. A smaller count is a new stream. */
    fun stillDecoding(before: Long, after: Long): Boolean = before >= 0L && after - before > 8L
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
 * The same happens when Chromium itself plays on after another app's sound or a call: it decodes again,
 * for good. So the decoded pictures are counted after every pause, and once a minute.
 *
 * Every step is logged as "Unseen video: ...", and the PERF lines carry [state].
 */
internal class UnseenVideo(
    private val main: Handler,
    private val view: () -> BackgroundWebView?,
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
    private var again = 0
    private var lookedAt = 0L
    private val look = Runnable { watch() }
    private val start = Runnable { begin() }

    /** Call on every change of screen, window or car, and on every report that the video plays. */
    fun refresh() {
        played++
        val w = view() ?: return
        if (!allowed()) {
            cancel()
            w.unseen = false
            again = 0
            state = "seen"
        } else if (UnseenVideoPolicy.mayStart(w.unseen, busySince, SystemClock.elapsedRealtime()) && mayTry(w)) {
            cancel()
            schedule(UnseenVideoPolicy.SETTLE_MS, 0)
        } else if (w.unseen && lookedAt != 0L && SystemClock.elapsedRealtime() - lookedAt >= UnseenVideoPolicy.LOOK_AGAIN_MS) {
            watch()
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

    /** It plays after a pause. */
    fun onPlaysAgain() {
        if (view()?.unseen != true || lookedAt == 0L) return // hiding it ends with a look anyway
        main.removeCallbacks(look)
        main.postDelayed(look, UnseenVideoPolicy.DECODER_STOP_MS)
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
        lookedAt = 0L
        main.removeCallbacks(start)
        main.removeCallbacks(look)
    }

    private fun schedule(delayMs: Long, retries: Int) {
        polls = retries
        busySince = SystemClock.elapsedRealtime()
        main.postDelayed(start, delayMs)
    }

    private fun begin() {
        val w = view() ?: return
        step++
        ask("unseenReady") { ready ->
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
                                failures = 0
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

    private fun ask(call: String, then: (String) -> Unit) {
        val w = view() ?: return
        val mine = step
        w.evaluateJavascript("String(window.__aay&&window.__aay.$call?window.__aay.$call():'no page')") {
            if (mine == step && view() === w && allowed()) then(it.orEmpty().trim('"'))
        }
    }

    /** Is the hidden picture still decoded? Then hide it once more. */
    private fun watch() {
        val w = view() ?: return
        if (!w.unseen) return
        main.removeCallbacks(look)
        lookedAt = SystemClock.elapsedRealtime()
        ask("unseenFrames") { before ->
            later(UnseenVideoPolicy.DECODER_WATCH_MS) {
                ask("unseenFrames") { after ->
                    if (!UnseenVideoPolicy.stillDecoding(before.toLongOrNull() ?: -1L, after.toLongOrNull() ?: -1L)) {
                        again = 0
                        state = "hidden, decoding stopped"
                    } else if (again < UnseenVideoPolicy.MAX_AGAIN) {
                        again++
                        cancel()
                        w.unseen = false
                        state = "decoding again ($again)"
                        schedule(UnseenVideoPolicy.RELOAD_POLL_MS, UnseenVideoPolicy.RELOAD_POLLS)
                    } else state = "hidden, still decoding"
                }
            }
        }
    }

    private fun fail(w: BackgroundWebView, reason: String) {
        cancel()
        failures++
        failedFor = w
        failedAt = SystemClock.elapsedRealtime()
        w.unseen = false
        state = "given up ($failures): $reason"
        w.evaluateJavascript("window.__aay&&window.__aay.unseenFailed&&window.__aay.unseenFailed()", null)
    }
}
