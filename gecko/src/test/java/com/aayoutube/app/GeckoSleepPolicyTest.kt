package com.aayoutube.app
import org.junit.Assert.*
import org.junit.Test
class GeckoSleepPolicyTest{
    @Test fun durationAndTicks(){
        assertEquals(3600000L,GeckoSleep.durationFor(1,true)!!)
        assertEquals(86400000L,GeckoSleep.durationFor(24,true)!!)
        assertEquals(900000L,GeckoSleep.durationFor(15,false)!!)
        assertNull(GeckoSleep.durationFor(25,true))
        assertNull(GeckoSleep.durationFor(Long.MAX_VALUE,false))
        assertEquals(1000L,GeckoSleep.tickDelay(90000,true))
        assertEquals(30000L,GeckoSleep.tickDelay(90000,false))
        assertEquals(10L,GeckoSleep.tickDelay(10,true))
    }
}
