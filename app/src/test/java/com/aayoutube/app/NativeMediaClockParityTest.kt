package com.aayoutube.app

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class NativeMediaClockParityTest {
    @Test fun nativeClockAndArtworkMatchManagedRules() {
        if (System.getProperty("aay.requireNativeTimedText") != "true") return
        assertTrue(NativeMediaPolicy.verified())
        val positions = listOf(Long.MIN_VALUE, -1L, 0L, 1501L, 60000L, Long.MAX_VALUE)
        val times = listOf(Long.MIN_VALUE, -1L, 0L, 20000L, 60000L, Long.MAX_VALUE)
        val rates = listOf(-1f, -0f, 0f, 0.75f, 1f, 1.25f, 2f, Float.NaN,
            Float.POSITIVE_INFINITY, Float.NEGATIVE_INFINITY)
        for (a in positions) for (b in positions) for (c in times) for (d in times) for (rate in rates) {
            assertEquals(PositionClock.extrapolateKotlin(a,b,c,d,rate), NativeMediaPolicy.clock(0,a,b,c,d,rate))
            assertEquals(if (MediaUpdateGate.clockChangedKotlin(a,b,c,d,rate)) 1L else 0L,
                NativeMediaPolicy.clock(1,a,b,c,d,rate))
        }
        for (width in listOf(Int.MIN_VALUE,-1,0,1,127,128,255,256,511,512,Int.MAX_VALUE))
            for (wanted in listOf(Int.MIN_VALUE,-1,0,1,128,512,Int.MAX_VALUE))
                assertEquals(MediaArtworkLoader.sampleKotlin(width,wanted),MediaArtworkLoader.sampleFor(width,wanted))
        for (level in listOf(Int.MIN_VALUE,0,19,20,21,80,Int.MAX_VALUE))
            for (inUse in listOf(false,true))
                assertEquals(!inUse && level >= 20,MemoryTrimPolicy.releaseBrowse(level,inUse))
    }
}
