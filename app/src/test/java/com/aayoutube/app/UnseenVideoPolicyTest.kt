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
