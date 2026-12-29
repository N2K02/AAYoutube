package com.aayoutube.app

import java.io.File
import org.junit.Assert.*
import org.junit.Test

/**
 * AABrowser parity is unconditional. No projection/PiP/background setting
 * branch is permitted in the primary WebView's automatic lifecycle path.
 */
class WebPlaybackPolicyTest {
    private fun read(file: String): String =
        sequenceOf(File("app/src/main/java/com/aayoutube/app/$file"),
            File("../app/src/main/java/com/aayoutube/app/$file"))
            .first { it.isFile }.readText()

    @Test fun primaryWebViewIgnoresEveryAutomaticPause() {
        val src = read("BackgroundWebView.kt")
        val method = src.substringAfter("override fun onPause() {").substringBefore("\n    }")
        assertFalse(method.contains("super.onPause()"))
        assertFalse(method.contains("Features.current"))
        assertFalse(method.contains("WebHost."))
        assertFalse(method.contains("if ("))
        assertTrue(src.contains("fun pauseForIdle() = super.onPause()"))
    }

    @Test fun primaryWebViewAlwaysReportsVisibleEvenWhenAndroidHidesIt() {
        val src = read("BackgroundWebView.kt")
        val method = src.substringAfter("override fun onWindowVisibilityChanged(visibility: Int) {")
            .substringBefore("\n    }")
        assertTrue(method.contains("super.onWindowVisibilityChanged(if (unseen) View.INVISIBLE else View.VISIBLE)"))
        // Hidden only on purpose, by the one class that proves the sound goes on.
        assertTrue(method.contains("if (visibility == View.VISIBLE) unseen = false"))
        assertTrue(src.contains("var unseen = false"))
        assertFalse(read("WebHost.kt").contains(".unseen = "))
        val hide = read("UnseenVideo.kt")
        assertEquals(1, Regex("\\.unseen = true").findAll(hide).count())
        assertTrue(hide.substringAfter(".unseen = true").contains("else if (works != \"new stream\") fail(w, works)"))
        // A stream that starts on the hidden page gets its picture back before it is hidden again.
        assertTrue(read("WebHost.kt").contains("unseenVideo.onNewStream()"))
        assertTrue(hide.substringAfter("fun onNewStream()").substringBefore("fun onSilence").contains("w.unseen = false"))
        assertFalse(method.contains("super.onWindowVisibilityChanged(visibility)"))
        assertFalse(method.contains("if (visibility != View.VISIBLE"))
        assertFalse(method.contains("Features.current"))
        assertFalse(method.contains("WebHost."))
    }

    @Test fun deliberateIdleShutdownAndExplicitVideoPauseRemainAvailable() {
        val web = read("WebHost.kt")
        assertTrue(web.contains("(w as? BackgroundWebView)?.pauseForIdle()"))
        assertTrue(web.contains("w.pauseTimers()"))
        assertTrue(web.contains("if (!shown && !snapshot.value.playing && !keepRecovering()) freeze()"))
        assertTrue(web.contains("if (keepRecovering()) {\n            AppLog.add(\"POWER\", \"Idle freeze skipped while playback recovery is requested\")\n            return"))
        assertTrue(web.contains("if (name == \"pause\") {"))
        assertTrue(web.contains("userPausedAt = SystemClock.elapsedRealtime()"))
        assertTrue(web.contains("unexpectedPauseRecoveryUntil = 0L"))
        assertTrue(web.contains("cmd(\"pause\")"))
        assertTrue(web.contains("w?.destroy()"))
    }
}
