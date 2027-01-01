package com.aayoutube.app

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import com.aayoutube.app.OtherMediaHoldPolicy.Step

class OtherMediaHoldPolicyTest {
    @Test fun knownQualityReloadDeferralIsBounded() {
        assertEquals(0L, OtherMediaHoldPolicy.qualityReloadDelay(0L, 500L))
        assertEquals(7_000L, OtherMediaHoldPolicy.qualityReloadDelay(12_000L, 5_000L))
        assertEquals(0L, OtherMediaHoldPolicy.qualityReloadDelay(12_000L, 12_001L))
        assertEquals(12_000L, OtherMediaHoldPolicy.qualityReloadDelay(30_000L, 1L))
    }

    @Test fun musicOrCallCountsAsOtherMedia() {
        assertTrue(OtherMediaHoldPolicy.othersActive(true, 0))
        assertTrue(OtherMediaHoldPolicy.othersActive(false, 2)) // in call
        assertTrue(OtherMediaHoldPolicy.othersActive(false, 1)) // ringtone
        assertFalse(OtherMediaHoldPolicy.othersActive(false, 0))
    }

    @Test fun holdsWhileOtherMediaPlaysAndResumesAfterQuiet() {
        assertEquals(Step.KEEP_HOLDING, OtherMediaHoldPolicy.step(true, 0L, 0L, 10_000L))
        assertEquals(Step.KEEP_HOLDING, OtherMediaHoldPolicy.step(false, 0L, 9_000L, 10_000L))
        assertEquals(Step.RESUME, OtherMediaHoldPolicy.step(false, 0L, 8_000L, 10_000L))
    }

    @Test fun confirmedQuietCallbackShortensOnlyTheQuietDebounce() {
        assertEquals(Step.KEEP_HOLDING, OtherMediaHoldPolicy.step(false, 1_000L, 2_000L, 2_749L, true))
        assertEquals(Step.RESUME, OtherMediaHoldPolicy.step(false, 1_000L, 2_000L, 2_750L, true))
        assertEquals(Step.KEEP_HOLDING, OtherMediaHoldPolicy.step(false, 1_000L, 2_000L, 2_750L))
        assertEquals(Step.KEEP_HOLDING, OtherMediaHoldPolicy.step(true, 1_000L, 2_000L, 4_000L, true))
        assertEquals(750L, OtherMediaHoldPolicy.pollDelay(false, 2_000L, 2_000L, true))
        assertEquals(1_000L, OtherMediaHoldPolicy.pollDelay(false, 2_000L, 2_000L))
    }

    @Test fun quietTimerResetsWheneverOtherMediaIsAudible() {
        assertEquals(500L, OtherMediaHoldPolicy.quietSince(0L, false, 500L))
        assertEquals(500L, OtherMediaHoldPolicy.quietSince(500L, false, 900L))
        assertEquals(0L, OtherMediaHoldPolicy.quietSince(500L, true, 1_000L))
    }

    @Test fun holdIsBounded() {
        val max = OtherMediaHoldPolicy.MAX_HOLD_MS
        assertEquals(Step.GIVE_UP, OtherMediaHoldPolicy.step(true, 1_000L, 0L, 1_000L + max))
        assertEquals(Step.GIVE_UP, OtherMediaHoldPolicy.step(false, 1_000L, 1_000L, 1_000L + max))
    }

    @Test fun possibleTailDefersRatherThanTakingFocusOrDeclaringAnotherApp() {
        assertTrue(OtherMediaHoldPolicy.verifySynthetic())
        val hold = OtherMediaHoldPolicy.AudioDecision.HOLD
        val clear = OtherMediaHoldPolicy.AudioDecision.CLEAR
        val defer = OtherMediaHoldPolicy.AudioDecision.DEFER
        assertEquals(hold, OtherMediaHoldPolicy.recoveryAudio(true, 0, false, false, false, true))
        assertEquals(hold, OtherMediaHoldPolicy.recoveryAudio(true, 2, true, true, true, true))
        assertEquals(defer, OtherMediaHoldPolicy.recoveryAudio(true, 0, false, false, true, false))
        assertEquals(clear, OtherMediaHoldPolicy.recoveryAudio(false, 0, false, false, false, false))
        assertEquals(clear, OtherMediaHoldPolicy.recoveryAudio(true, 0, true, true, true, false))
    }
    @Test fun nativeAndPageNeverResumeOverAnotherApp() {
        fun read(p: String) = listOf(File(p), File("../$p")).first { it.isFile }.readText()
        val web = read("app/src/main/java/com/aayoutube/app/WebHost.kt")
        assertTrue(web.contains("main.postDelayed(droppedResume, OtherMediaHoldPolicy.SETTLE_MS)"))
        val judge = web.substringAfter("private val droppedResumeJudge: Runnable = Runnable {").substringBefore("\n    }")
        assertTrue(judge.contains("val decision = recoveryAudioDecision()"))
        assertTrue(judge.contains("AudioDecision.HOLD -> startOtherMediaHold(\"native resume\")"))
        assertTrue(judge.contains("AudioDecision.DEFER -> deferRecoveryJudge()"))
        assertTrue(web.contains("main.postDelayed(droppedResumeJudge, OtherMediaHoldPolicy.DEFER_POLL_MS)"))
        assertTrue(judge.contains("AudioDecision.CLEAR -> if (mayResumeAgain()) autoPlay(recovery = true)"))
        assertTrue(judge.indexOf("val decision = recoveryAudioDecision()") < judge.indexOf("AudioDecision.HOLD -> startOtherMediaHold"))
        assertTrue(web.contains("fun otherMediaRecoveryState(token: String?): Int"))
        assertTrue(web.contains("fun otherMediaHold(token: String?): Boolean"))
        val js = read("app/src/main/assets/aay.js")
        assertTrue(js.contains("N.otherMediaHold(BRIDGE_TOKEN)"))
        assertTrue(js.contains("N.otherMediaRecoveryState(BRIDGE_TOKEN)"))
        assertTrue(js.contains("if (state === 1) return true;"))
        assertTrue(js.contains("arg === 'recovery' && (PAUSED || bgWatch.explicitPause || bgWatch.held || recoveryAudioBlocked())"))
        assertTrue(js.contains("if (bgWatch.held) return;"))
        assertTrue(js.contains("A.mediaHold = function (on, giveUp)"))
    }
}
