package com.aayoutube.app

import org.junit.Assert.*
import org.junit.Test

class NativeTimedTextFallbackTest {
    @Test fun legacyFallbackAndBounds() {
        val sample = "[00:02]sample\r[0:01.004][00:99]text\t🧪"
        assertEquals(LyricsParser.parseKotlin(sample), LyricsParser.parseWith(sample) { null })
        assertEquals(emptyList<LyricLine>(), LyricsParser.parseWith("x".repeat(NativeTimedText.MAX_UNITS+1)) {
            fail("Oversized input must not enter JNI")
            null
        })
    }

    @Test fun unicodeDigitRuntimeUsesLegacyParser() {
        assertTrue(NativeTimedText.supportsDigits("[00:01]स नमूना", true))
        assertFalse(NativeTimedText.supportsDigits("[٠١:٠٢]X", true))
        assertFalse(NativeTimedText.supportsDigits("[𝟏:𝟎𝟐]X", true))
        assertTrue(NativeTimedText.supportsDigits("[٠١:٠٢]X", false))
    }

    @Test fun malformedPackedValuesRejected() {
        assertEquals(emptyList<LyricLine>(), NativeTimedText.unpack(intArrayOf(1,0,0), 0))
        assertNull(NativeTimedText.unpack(intArrayOf(2,0,0), 0))
        assertNull(NativeTimedText.unpack(intArrayOf(1,1,4,1,2), 4))
        assertNull(NativeTimedText.unpack(intArrayOf(1,1,1,0,1,1000,9), 10))
        assertNull(NativeTimedText.unpack(intArrayOf(1,1,1,65536,1,1000,0), 10))
        assertNull(NativeTimedText.unpack(intArrayOf(1,1,1,65,2,1001,0,1000,0), 10))
        assertNull(NativeTimedText.unpack(intArrayOf(1,0,-1), 2))
    }
}
