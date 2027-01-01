package com.aayoutube.app
import org.junit.Assert.*
import org.junit.Test
class GeckoPolicyTest {
    @Test fun visibility(){assertTrue(GeckoPolicy.visible(true,false));assertFalse(GeckoPolicy.visible(false,false));assertFalse(GeckoPolicy.visible(true,true))}
    @Test fun mediaPositionAndSeekBounds(){
        assertEquals(1250L,GeckoPolicy.milliseconds(1.25))
        assertEquals(-1L,GeckoPolicy.milliseconds(Double.POSITIVE_INFINITY))
        assertEquals(-1L,GeckoPolicy.milliseconds(-1.0))
        assertEquals(500L,GeckoPolicy.position(1.0,500))
        assertEquals(1000L,GeckoPolicy.position(1.0,-1))
        assertEquals(2f,GeckoPolicy.rate(2.0),0f)
        assertEquals(1f,GeckoPolicy.rate(Double.NaN),0f)
        assertNull(GeckoPolicy.seek(-1,1000))
        assertEquals(1000L,GeckoPolicy.seek(2000,1000)!!)
        assertEquals(2000L,GeckoPolicy.seek(2000,-1)!!)
    }
    @Test fun proof(){
        assertEquals("zero-frames-observed",GeckoPolicy.evidence(30000,30000,0,1.0,true))
        assertEquals("frames-observed",GeckoPolicy.evidence(30000,30000,900,1.0,true))
        assertEquals("clock-stalled",GeckoPolicy.evidence(30000,0,0,1.0,true))
        assertEquals("unknown",GeckoPolicy.evidence(30000,30000,-1,1.0,true))
        assertEquals("unknown",GeckoPolicy.evidence(30000,30000,0,1.0,false))
    }
}
