package com.aayoutube.app

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class UnseenVideoPolicyTest {
    @Test fun theVideoIsKeptWhereverItCanBeSeen() {
        assertTrue(UnseenVideoPolicy.mayHide(shown = false, inPip = false, car = false, backgroundPlay = true))
        assertFalse(UnseenVideoPolicy.mayHide(shown = true, inPip = false, car = false, backgroundPlay = true))
        assertFalse(UnseenVideoPolicy.mayHide(shown = false, inPip = true, car = false, backgroundPlay = true))
        assertFalse(UnseenVideoPolicy.mayHide(shown = false, inPip = false, car = true, backgroundPlay = true))
        // Without background play the video pauses anyway.
        assertFalse(UnseenVideoPolicy.mayHide(shown = false, inPip = false, car = false, backgroundPlay = false))
    }

    @Test fun oneFailureIsNotTheEndButThreeAre() {
        assertTrue(UnseenVideoPolicy.mayTry(0, 0))
        assertFalse(UnseenVideoPolicy.mayTry(1, 15_000)) // not at every check
        assertTrue(UnseenVideoPolicy.mayTry(1, 5 * 60_000))
        assertTrue(UnseenVideoPolicy.mayTry(2, 5 * 60_000))
        assertFalse(UnseenVideoPolicy.mayTry(3, 60 * 60_000))
    }

    @Test fun oneAttemptAtATimeAndAnUnfinishedOneBlocksNothingForLong() {
        assertTrue(UnseenVideoPolicy.mayStart(unseen = false, busySinceMs = 0, nowMs = 100_000))
        assertFalse(UnseenVideoPolicy.mayStart(unseen = false, busySinceMs = 97_000, nowMs = 100_000))
        assertTrue(UnseenVideoPolicy.mayStart(unseen = false, busySinceMs = 60_000, nowMs = 100_000))
        assertFalse(UnseenVideoPolicy.mayStart(unseen = true, busySinceMs = 0, nowMs = 100_000))
        assertTrue("its own polling ends first", UnseenVideoPolicy.RELOAD_POLL_MS * UnseenVideoPolicy.RELOAD_POLLS < 30_000L)
    }

    @Test fun aVideoThatWasPausedOrLoadingIsTriedAgainWhenItPlays() {
        val host = listOf("src/main", "app/src/main").map { java.io.File(it, "java/com/aayoutube/app/WebHost.kt") }
            .first { it.isFile }.readText()
        val publish = host.substringAfter("private fun publish(incoming: Snap) {").substringBefore("\n    }\n")
        assertTrue(publish.contains("if (s.playing) unseenVideo.refresh()"))
        assertTrue(publish.contains("else if (unexpectedlySilent()) unseenVideo.onSilence {") &&
            publish.contains("unexpectedlySilent() && recoveryAudioDecision() == OtherMediaHoldPolicy.AudioDecision.CLEAR"))
        // Each report used to restart the 15 s probe, so with a report every 10 s it never ran.
        assertTrue(host.contains("if (needed == probing) return"))
    }

    @Test fun shortVideosOfAnotherAppAreNoReasonToGiveUp() {
        val saver = listOf("src/main", "app/src/main").map { java.io.File(it, "java/com/aayoutube/app/UnseenVideo.kt") }
            .first { it.isFile }.readText()
        assertTrue("a report that it plays ends the silence",
            saver.substringAfter("fun refresh() {").trimStart().startsWith("played++"))
        val silence = saver.substringAfter("fun onSilence(").substringBefore("\n    }\n")
        assertTrue(silence.contains("val before = played"))
        assertTrue(silence.contains("before == played"))
    }

    @Test fun theSoundComesFirst() {
        // Version 12 of the 10.2 test builds hid the video again and again, with a gap in the sound each time.
        assertTrue("a quick look elsewhere hides nothing", UnseenVideoPolicy.settleMs(screenOn = true) >= 3 * UnseenVideoPolicy.settleMs(screenOn = false))
        fun read(name: String) = listOf("src/main", "app/src/main").map { java.io.File(it, "java/com/aayoutube/app/$name") }
            .first { it.isFile }.readText()
        val saver = read("UnseenVideo.kt")
        val watch = saver.substringAfter("private fun watch() {").substringBefore("\n    }\n")
        assertTrue(watch.contains("stillDecoding("))
        assertFalse("still decoded: it stays so", watch.contains("unseen = false") || watch.contains("schedule("))
        assertTrue("and that video is left alone", watch.contains("ask(\"unseenUseless\")"))
        assertEquals("the one place that hides it", 1, Regex("w\\.unseen = true").findAll(saver).count())
        val begin = saver.substringAfter("private fun begin() {").substringBefore("w.unseen = true")
        assertTrue("somebody uses another app: the page hides only what it can cover",
            begin.contains("ask(\"unseenReady\", if (screenOn()) \"true\" else \"\")"))
        assertTrue(begin.indexOf("mayTry(w)") in 0 until begin.indexOf("ask("))
    }

    @Test fun aPauseGivesThePictureBackWhileNobodyHearsIt() {
        fun read(name: String) = listOf("src/main", "app/src/main").map { java.io.File(it, "java/com/aayoutube/app/$name") }
            .first { it.isFile }.readText()
        assertTrue(read("WebHost.kt").contains("if (!s.playing && !s.buffering && previous.playing) unseenVideo.onPaused {"))
        val paused = read("UnseenVideo.kt").substringAfter("fun onPaused(").substringBefore("\n    }\n")
        assertTrue("not if it plays again already", paused.contains("before == played && stillPaused()"))
        assertTrue(paused.contains("w.unseen = false"))
    }

    @Test fun aHiddenPageIsShownBeforeAnythingPlaysOnIt() {
        fun read(name: String) = listOf("src/main", "app/src/main").map { java.io.File(it, "java/com/aayoutube/app/$name") }
            .first { it.isFile }.readText()
        val host = read("WebHost.kt")
        val cmd = host.substringAfter("    fun cmd(name: String) {").substringBefore("\n    }\n")
        val shown = cmd.indexOf("if (name == \"play\" && !snapshot.value.playing) unseenVideo.beforePlay()")
        assertTrue(shown in 0 until cmd.indexOf("__aay.cmd('play','user')"))
        val network = host.substringAfter("private fun recoverAfterNetwork(").substringBefore("\n    }\n")
        assertTrue(network.indexOf("unseenVideo.beforePlay()") in 0 until network.indexOf("recoverNetwork("))
        val before = read("UnseenVideo.kt").substringAfter("fun beforePlay() {").substringBefore("\n    }\n")
        assertTrue(before.contains("w.unseen = false"))
        assertTrue("and hidden again once it plays", before.contains("schedule("))
    }

    @Test fun decodedPicturesTellWhetherTheDecoderStopped() {
        assertFalse(UnseenVideoPolicy.stillDecoding(539, 539))
        assertFalse(UnseenVideoPolicy.stillDecoding(539, 541)) // the last ones on their way
        assertTrue(UnseenVideoPolicy.stillDecoding(539, 639))
        assertFalse(UnseenVideoPolicy.stillDecoding(539, 12)) // a new stream counts from zero
        assertFalse(UnseenVideoPolicy.stillDecoding(-1, 639))
        assertFalse(UnseenVideoPolicy.comparableFrames(-1, 639))
        assertFalse(UnseenVideoPolicy.comparableFrames(539, -1))
        assertFalse(UnseenVideoPolicy.comparableFrames(539, 12))
        assertTrue(UnseenVideoPolicy.comparableFrames(539, 539))
    }

    @Test fun aNewStreamHasTimeToLoadAndTheDecoderTimeToStop() {
        assertTrue(UnseenVideoPolicy.RELOAD_POLL_MS * UnseenVideoPolicy.RELOAD_POLLS >= 15_000L)
        assertTrue("the copy of the sound has nine seconds to be ready", UnseenVideoPolicy.COVER_POLL_MS * UnseenVideoPolicy.COVER_POLLS > 9_000L)
        assertTrue(UnseenVideoPolicy.PROOF_MS + UnseenVideoPolicy.DECODER_STOP_MS > 10_000L)
    }
}
