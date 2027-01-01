package com.aayoutube.app

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class NativeSmartSongParityTest {
    @Test fun exactDecisionsAndLearning() {
        if (System.getProperty("aay.requireNativeTimedText")!="true") return
        assertTrue(NativeSmartSong.verified())
        fun flags(bits:Int, mask:Int)=bits and mask!=0
        for (bits in 0..511) for (avg in listOf(Long.MIN_VALUE,0L,1L,2667L,5001L,15000L,15001L,Long.MAX_VALUE)) {
            val s=SmartSongPolicy.Signals(flags(bits,1),flags(bits,2),flags(bits,4),
                flags(bits,8),flags(bits,16),flags(bits,32),flags(bits,64),flags(bits,128),avg,flags(bits,256))
            assertEquals(SmartSongPolicy.evaluateKotlin(s),NativeSmartSong.evaluate(s))
            assertEquals(SmartSongPolicy.evaluateKotlin(s),SmartSongPolicy.evaluate(s))
        }
        for (current in listOf(Long.MIN_VALUE,-1L,0L,1L,9999L,Long.MAX_VALUE))
            for (latest in listOf(Long.MIN_VALUE,0L,1L,33333L,Long.MAX_VALUE))
                for (alpha in listOf(-1.0,0.0,0.3,0.5,1.0,2.0,Double.NaN,Double.POSITIVE_INFINITY)) {
                    assertEquals(SmartSongPolicy.updateReturnAverageKotlin(current,latest,alpha),
                        NativeSmartSong.average(current,latest,alpha))
                }
    }
}
