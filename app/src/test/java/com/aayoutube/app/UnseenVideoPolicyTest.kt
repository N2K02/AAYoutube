package com.aayoutube.app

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
        assertTrue(publish.contains("else if (unexpectedlySilent()) unseenVideo.onSilence { unexpectedlySilent() && !otherMediaActive() }"))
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

    @Test fun aDecoderThatStartsAgainIsNoticedAndStopped() {
        fun read(name: String) = listOf("src/main", "app/src/main").map { java.io.File(it, "java/com/aayoutube/app/$name") }
            .first { it.isFile }.readText()
        assertTrue("Chromium decodes again when it plays on after another app's sound",
            read("WebHost.kt").contains("if (s.playing && !previous.playing) unseenVideo.onPlaysAgain()"))
        val saver = read("UnseenVideo.kt")
        assertTrue(saver.substringAfter("fun refresh() {").substringBefore("fun onPlaysAgain").contains("LOOK_AGAIN_MS"))
        val watch = saver.substringAfter("private fun watch() {").substringBefore("private fun fail")
        assertTrue(watch.indexOf("w.unseen = false") in 0 until watch.indexOf("schedule("))
        assertTrue("not for ever", watch.contains("again < UnseenVideoPolicy.MAX_AGAIN"))
        assertTrue(UnseenVideoPolicy.MAX_AGAIN in 1..5)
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
    }

    @Test fun aNewStreamHasTimeToLoadAndTheDecoderTimeToStop() {
        assertTrue(UnseenVideoPolicy.RELOAD_POLL_MS * UnseenVideoPolicy.RELOAD_POLLS >= 15_000L)
        assertTrue(UnseenVideoPolicy.PROOF_MS + UnseenVideoPolicy.DECODER_STOP_MS > 10_000L)
    }
}
