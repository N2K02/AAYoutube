package com.aayoutube.app

import org.junit.Assert.*
import org.junit.Test
import kotlin.random.Random

class NativeAppEngineParityTest {
    @Test fun nativeAndManagedStateTransitionsMatch() {
        if (System.getProperty("aay.requireNativeTimedText") != "true") return
        assertTrue(NativeAppState.verified())
        val groups = listOf(
            listOf(10,11,12), listOf(20,21,22,23),
            listOf(30,31,2), listOf(40,41,2))
        for (group in groups) {
            val native = NativeAppState()
            val managed = NativeAppState(forceManaged = true)
            assertTrue(native.isNative())
            assertFalse(managed.isNative())
            val rng = Random(981)
            repeat(2000) {
                val op = group[rng.nextInt(group.size)]
                val a = when (op) {
                    10,11 -> rng.nextInt(1,14).toLong()
                    30 -> it * 101L
                    2 -> if (group.contains(30)) 3L else 1L
                    else -> rng.nextInt(0,25).toLong()
                }
                val b = rng.nextInt(0,25).toLong()
                assertEquals(managed.dispatch(op,a,b), native.dispatch(op,a,b))
                for (slot in 0..3) assertEquals(managed.get(slot), native.get(slot))
            }
        }
    }
    @Test fun managedFallbackKeepsIndependentInstances() {
        val a=NativeAppState(forceManaged=true)
        val b=NativeAppState(forceManaged=true)
        assertEquals(1L,a.dispatch(20))
        assertEquals(1L,b.dispatch(20))
        assertEquals(1L,a.dispatch(21,1))
        assertEquals(1L,b.get(0))
        assertEquals(2L,a.get(0))
        assertEquals(0L,b.dispatch(23))
    }
}
