package com.aayoutube.app

import android.os.Handler
import android.os.SystemClock
import android.view.ViewGroup
import android.webkit.WebView

internal object HandoverPolicy {
    /** Only the old one is heard for that long. After 10 s the new page had not caught up yet on a car's mobile
     *  network, which cost a second of silence and three of the song (seen Dec 30, 2026). */
    const val MAX_MS = 18_000L
    /** Also when the screen changes again meanwhile. */
    const val LONGEST_MS = 30_000L
    /** A page needs about this long to play on another screen; the old one goes on meanwhile. */
    const val AHEAD_MS = 4_000L
    private const val LEAST_LEFT_MS = 20_000L

    /** Only for a change of screen, and only while a video is really heard. */
    fun overlaps(reason: String, s: Snap): Boolean = reason == "display" && s.id.isNotBlank() && s.playing &&
        !s.buffering && !s.userPaused && !s.ended && !s.ad && !s.live && s.durMs - s.posMs >= LEAST_LEFT_MS

    fun startMs(s: Snap, overlap: Boolean): Long = if (overlap) s.posMs + (AHEAD_MS * s.rate).toLong() else s.posMs

    /** How long the old player may go on for yet another new page. */
    fun leftMs(sinceBegunMs: Long): Long = (LONGEST_MS - sinceBegunMs).coerceIn(0L, MAX_MS)

    fun arrived(s: Snap): Boolean = s.playing && !s.buffering && !s.ad

    /** The old one was stopped before the new one was there: how far to go on from, or null if it is near enough. */
    fun catchUpMs(s: Snap, leftId: String, leftAtMs: Long): Long? =
        leftAtMs.takeIf { it > 0 && leftId.isNotBlank() && s.id == leftId && it - s.posMs > 1_000L }
}

/**
 * A WebView cannot move to another screen: Android Auto and the phone each need their own, which loads the
 * page again, with about five seconds of silence. So the old one plays on in the parking window until
 * the new one is heard. Android gives the sound to one page at a time, so the new one starts silent
 * (`loud` in aay.js) and does not ask for it before. The old one's reports are ignored already: they belong
 * to an older generation.
 *
 * How long the new page needs is only a guess, so it is never exactly where the old one is, and changing over at
 * once would skip or repeat seconds. It meets the old one first (`meet` in aay.js): ahead of it, it stands
 * still until the old one comes; behind it, it jumps.
 */
internal class RendererHandover(private val main: Handler, private val parking: ParkingWindow,
    private val loud: () -> Unit) {
    private var outgoing: WebView? = null
    private val timeout = Runnable { giveUp() }
    /** The new page that is on its way to the old one's place. */
    private var meeting: WebView? = null
    private var begunAt = 0L
    private val heard = PositionClock()
    private var heardState = Snap()

    /** Where the old one was when it had to stop before the new one was there. */
    var leftAtMs = 0L
    var leftId = ""
        private set
    val active: Boolean get() = outgoing != null

    /** The new page is silent until then, in the page's own clock; 0 without a handover. */
    var until = 0L
        private set

    /** Where the video is that is heard, not the new page, which can be seconds ahead; null without a handover. */
    fun heardMs(): Long? = if (active) heard.positionMs(heardState, SystemClock.elapsedRealtime()) else null

    private fun hears(s: Snap) {
        heardState = s
        heard.note(s, SystemClock.elapsedRealtime())
    }

    /** [state] is what the old one plays, with its position now. */
    fun begin(old: WebView, state: Snap) {
        end("superseded")
        outgoing = old
        leftId = state.id
        leftAtMs = 0L
        begunAt = SystemClock.elapsedRealtime()
        hears(state)
        // YouTube pauses when its window changes; this page has to go on for a few seconds only.
        old.evaluateJavascript("window.__aay&&(window.__aay.loud(),window.__aay.setHold(true),window.__aay.transit(${HandoverPolicy.LONGEST_MS}))", null)
        parking.take(old)
        limit(HandoverPolicy.MAX_MS)
        AppLog.add("PLAY", "Handover: the old player goes on until the new one plays")
    }

    /** The screen changed again before the new page was heard: the old player goes on for the next one. */
    fun goOnFor(id: String): Boolean {
        if (!active || id != leftId) return false
        val left = HandoverPolicy.leftMs(SystemClock.elapsedRealtime() - begunAt)
        if (left <= 0L) return false
        meeting = null
        limit(left)
        AppLog.add("PLAY", "Handover: another new player, the old one still goes on")
        return true
    }

    private fun limit(ms: Long) {
        // The page's own limit is only for the case that the app is gone: two players never sound together.
        until = System.currentTimeMillis() + ms + 1_000L
        main.removeCallbacks(timeout)
        main.postDelayed(timeout, ms)
    }

    /** The new page plays, silently: bring it to where the old one is, then change over. */
    fun meet(new: WebView) {
        if (outgoing == null || meeting === new) return
        meeting = new
        ask(new)
    }

    private fun ask(new: WebView) {
        val old = outgoing ?: return
        if (meeting !== new) return
        old.evaluateJavascript(WHERE) { where ->
            if (old === outgoing && meeting === new) {
                note(where)
                new.evaluateJavascript("window.__aay&&window.__aay.meet?window.__aay.meet($where):0") { answer ->
                    if (old === outgoing && meeting === new) {
                        val wait = answer?.toDoubleOrNull()?.toLong() ?: 0L
                        if (wait > 0L) main.postDelayed({ ask(new) }, wait) else end("the new one plays at the same place")
                    }
                }
            }
        }
    }

    private fun note(where: String?) {
        runCatching {
            val at = org.json.JSONArray(where)
            hears(heardState.copy(posMs = (at.getDouble(0) * 1000).toLong(), rate = at.getDouble(2).toFloat(), playing = at.getInt(3) == 1))
        }
    }

    private fun giveUp() {
        val old = outgoing ?: return
        val stop = {
            leftAtMs = heardMs() ?: 0L
            end("timeout")
        }
        main.postDelayed({ if (old === outgoing) stop() }, 300L)
        old.evaluateJavascript(WHERE) { where ->
            if (old === outgoing) {
                note(where)
                stop()
            }
        }
    }

    fun end(why: String) {
        val old = outgoing ?: return
        outgoing = null
        meeting = null
        until = 0L
        // First the new page asks Android for the sound, then the old one is gone.
        loud()
        main.removeCallbacks(timeout)
        (old.parent as? ViewGroup)?.removeView(old)
        old.stopLoading()
        old.destroy()
        AppLog.add("PLAY", "Handover ended: $why")
    }

    private companion object {
        const val WHERE = "window.__aay&&window.__aay.where?window.__aay.where():null"
    }
}
