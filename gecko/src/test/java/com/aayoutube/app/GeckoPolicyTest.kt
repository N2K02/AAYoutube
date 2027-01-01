package com.aayoutube.app
import org.junit.Assert.*
import org.junit.Test
class GeckoPolicyTest {
    @Test fun visibility(){assertTrue(GeckoPolicy.visible(true,false));assertFalse(GeckoPolicy.visible(false,false));assertFalse(GeckoPolicy.visible(true,true))}
    @Test fun proof(){
        assertEquals("zero-frames-observed",GeckoPolicy.evidence(30000,30000,0,1.0,true))
        assertEquals("frames-observed",GeckoPolicy.evidence(30000,30000,900,1.0,true))
        assertEquals("clock-stalled",GeckoPolicy.evidence(30000,0,0,1.0,true))
        assertEquals("unknown",GeckoPolicy.evidence(30000,30000,-1,1.0,true))
        assertEquals("unknown",GeckoPolicy.evidence(30000,30000,0,1.0,false))
    }
}
