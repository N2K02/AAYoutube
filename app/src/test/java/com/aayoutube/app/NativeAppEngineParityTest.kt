package com.aayoutube.app

import org.junit.Assert.*
import org.junit.Test

class NativeAppEngineParityTest {
    @Test fun terminalCommandsRejectOldAcknowledgementsAndRemainInstanceLocal(){
        val first=TerminalTransportIntent()
        val other=TerminalTransportIntent()
        val a=first.onCommand(Msg.PAUSE)!!
        val b=first.onCommand(Msg.PAUSE)!!
        assertTrue(b>a)
        first.acknowledge(Msg.PAUSE,a)
        assertEquals(b,first.pendingId)
        assertEquals(Msg.PAUSE,first.pendingCommand)
        assertNotNull(other.onCommand(Msg.STOP))
        first.acknowledge(Msg.PAUSE,b)
        assertNull(first.pendingId)
        assertEquals(Msg.STOP,other.pendingCommand)
        first.onCommand(Msg.STOP)
        first.onCommand(Msg.PLAY)
        assertNull(first.pendingCommand)
    }
    @Test fun resetInstancesRejectCrossInstanceStateAndStaleCallbacks(){
        val a=SessionResetGate();val b=SessionResetGate()
        val id=a.begin()!!
        assertNotNull(b.begin())
        assertTrue(a.cookiesFinished(id))
        assertTrue(b.cookiePending)
        assertTrue(a.homePending)
        assertFalse(b.cancelIfSafe())
        assertTrue(a.cancelIfSafe())
        assertNotNull(a.begin())
        assertFalse(a.cookiesFinished(id))
    }
    @Test fun retryBudgetPreservesTwoAttemptsPerMinuteAndIndependentReset(){
        val a=PlaybackResumeBudget()
        val b=PlaybackResumeBudget()
        assertEquals(1L,a.attempt(1))
        assertEquals(2L,a.attempt(60_000))
        assertEquals(0L,a.attempt(60_000))
        assertEquals(1L,a.attempt(60_001))
        assertEquals(1L,b.attempt(1))
        a.reset()
        assertEquals(1L,a.attempt(60_002))
    }
}
