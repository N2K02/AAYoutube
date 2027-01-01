package com.aayoutube.app

import org.junit.Assert.*
import org.junit.Test

class OptionalPressureSignalTest {
    @Test fun sustainedModerateCpuOnlyRaisesOptionalTier() {
        val p=ProcessPressurePolicy()
        p.update(85,1_000);assertFalse(p.optionalActive(1_000))
        p.update(92,121_000);assertTrue(p.optionalActive(121_000));assertFalse(p.active(121_000))
        p.update(67,151_000);assertTrue(p.optionalActive(151_000))
        p.update(50,181_000);assertTrue(p.optionalActive(181_000))
        p.update(51,211_000);assertFalse(p.optionalActive(211_000))
    }
    @Test fun duplicateUnknownStaleAndClockReversalDoNotPromote(){
        val p=OptionalPressureSignal(80,55,150_000)
        p.update(99,1000); p.update(99,1000); assertFalse(p.active(1000))
        p.update(-1,31000);p.update(99,61000);assertFalse(p.active(61000))
        p.update(99,91000);assertTrue(p.active(91000));assertFalse(p.active(250000))
        p.update(99,10);assertFalse(p.active(10))
        p.reset();assertFalse(p.active(10))
    }
    @Test fun availableRamWarnsEarlyWithHysteresisAndTrim(){
        val p=OptionalPressureSignal(900,880,35000)
        assertEquals(-1,OptionalMemoryPressure.usedPermille(1,0))
        assertEquals(-1,OptionalMemoryPressure.usedPermille(-1,1000))
        assertEquals(900,OptionalMemoryPressure.usedPermille(100,1000))
        assertEquals(880,OptionalMemoryPressure.usedPermille(120,1000))
        p.update(901,1000);assertFalse(p.active(1000))
        p.update(902,11000);assertTrue(p.active(11000))
        p.update(890,21000);assertTrue(p.active(21000))
        p.update(880,31000);assertTrue(p.active(31000))
        p.update(880,41000);assertFalse(p.active(41000))
        p.update(-1,42000,urgent=true);assertTrue(p.active(42000))
        p.update(-1,52000);assertTrue(p.active(52000));assertFalse(p.active(80000))
    }
    @Test fun optionalPressureDoesNotFeedPrimaryQualityCap(){
        assertEquals(0,AdaptivePerformancePolicy.primaryCapHeight(PerfLevel.NORMAL))
        assertEquals(0,AdaptivePerformancePolicy.primaryCapHeight(PerfLevel.ELEVATED))
    }
}
