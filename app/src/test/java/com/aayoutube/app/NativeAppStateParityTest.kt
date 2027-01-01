package com.aayoutube.app

import org.junit.Assert.*
import org.junit.Test
import kotlin.random.Random

class NativeAppStateParityTest {
    @Test fun queueAndPreferencesMatchExistingRules() {
        if (System.getProperty("aay.requireNativeTimedText") != "true") return
        assertTrue(NativeMediaPolicy.verified())
        for (size in 0..50) for (index in -1 until size)
            for (forward in listOf(false,true)) for (transport in listOf(false,true))
                for (nonBlank in listOf(false,true))
                    assertEquals(MusicQueueNavigation.indexKotlin(index,size,forward,transport,nonBlank).toLong(),
                        NativeMediaPolicy.call(9,NativeMediaPolicy.flags(forward,transport,nonBlank),index.toLong(),size.toLong()))
        val random=Random(17)
        repeat(500) {
            val items=List(random.nextInt(0,200)) { i ->
                QItem(listOf("", " ", "\u2003", "a", "b", "v${random.nextInt(60)}")[random.nextInt(6)],"T$i","")
            }
            assertEquals(QueueUpdateGate().normalizedKotlin(items),NativeMediaPolicy.uniqueQueue(items))
        }
        for (raw in listOf(0,1,Int.MIN_VALUE,Int.MAX_VALUE,0x7f800000,0xff800000.toInt()) +
            List(10000) { random.nextInt() }) {
            val value=Float.fromBits(raw)
            assertEquals(PlayerPrefsPolicy.normalizeSpeedKotlin(value),PlayerPrefsPolicy.normalizeSpeed(value),0f)
        }
        for (value in -100..100)
            assertEquals(if (value in PlayerPrefsPolicy.seekSeconds) value else 10,PlayerPrefsPolicy.normalizeSeek(value))
    }
    @Test fun resetTransitionsRejectStaleCallbacksAndUnsafeCancellation() {
        if (System.getProperty("aay.requireNativeTimedText") != "true") return
        val gate=SessionResetGate()
        val first=gate.begin()!!
        assertNull(gate.begin())
        assertFalse(gate.cancelIfSafe())
        assertFalse(gate.cookiesFinished(first+1))
        assertTrue(gate.cookiesFinished(first))
        assertTrue(gate.homePending)
        assertTrue(gate.cancelIfSafe())
        val second=gate.begin()!!
        assertTrue(second>first)
        assertFalse(gate.cookiesFinished(first))
        assertTrue(gate.cookiesFinished(second))
        assertTrue(gate.finish())
        assertFalse(gate.clearing)
    }
}
