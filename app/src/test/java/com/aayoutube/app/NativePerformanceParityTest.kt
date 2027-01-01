package com.aayoutube.app

import kotlin.random.Random
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class NativePerformanceParityTest {
    @Test fun nativeAndReferenceTimelineAgree() {
        if (System.getProperty("aay.requireNativeTimedText")!="true") return
        assertTrue(NativePerformance.verified())
        val r=Random(123)
        repeat(20) {
            val native=AdaptivePerformanceGovernor()
            val reference=AdaptivePerformanceGovernor(useNative=false)
            var now=1L
            repeat(400) {
                now += r.nextLong(1,60000)
                val s=PerfSignals(r.nextInt(0,5), listOf(Int.MIN_VALUE,385,400,415,430,460).random(r),
                    r.nextBoolean(),MemoryLevel.entries.random(r),r.nextBoolean(),PerfLevel.entries.random(r),
                    r.nextLong(0,16000))
                assertEquals(reference.update(s,now), native.update(s,now))
                assertEquals(reference.level,native.level)
                assertEquals(reference.reason,native.reason)
                assertEquals(reference.transitions,native.transitions)
            }
        }
    }
}
