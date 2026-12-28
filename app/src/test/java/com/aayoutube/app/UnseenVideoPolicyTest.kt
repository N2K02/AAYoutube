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
}
