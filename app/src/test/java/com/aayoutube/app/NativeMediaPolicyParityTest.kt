package com.aayoutube.app

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class NativeMediaPolicyParityTest {
    @Test fun allDecisionsMatchManagedPolicy() {
        if (System.getProperty("aay.requireNativeTimedText") != "true") return
        assertTrue(NativeMediaPolicy.verified())
        for (attempt in listOf(Int.MIN_VALUE, -1, 0, 1, 2, 3, 4, 5, 6, Int.MAX_VALUE)) {
            assertEquals(MediaRetryPolicy.delayKotlin(attempt), MediaRetryPolicy.delayMs(attempt))
            for (active in listOf(false, true))
                assertEquals(MediaRetryPolicy.retryKotlin(attempt, active), MediaRetryPolicy.shouldRetry(attempt, active))
        }
        for (bits in 0..511) {
            fun bit(n: Int) = bits and (1 shl n) != 0
            val s = Snap(id = if (bit(8)) "video" else "", playing = bit(0), stuck = bit(1),
                held = bit(2), yielding = bit(3), buffering = bit(4), recovering = bit(5),
                advancing = bit(6), ended = bit(7))
            assertEquals(MediaStatePolicy.stateKotlin(s), MediaStatePolicy.stateOf(s))
            for (paused in listOf(false, true)) {
                val current = s.copy(userPaused = paused)
                assertEquals(NativeMediaPolicy.captureKotlin(current), NativeMediaPolicy.capture(current))
                for (id in listOf("video", "other", ""))
                    assertEquals(NativeMediaPolicy.existingKotlin(current, id), NativeMediaPolicy.existing(current, id))
                for (wanted in listOf(false, true)) for (held in listOf(false, true))
                    assertEquals(NetworkRecoveryPolicy.shouldResumeKotlin(current, wanted, held),
                        NetworkRecoveryPolicy.shouldResume(current, wanted, held))
            }
        }
        for (current in listOf(Long.MIN_VALUE, -1L, 0L, 1L, Long.MAX_VALUE))
            for (saved in listOf(Long.MIN_VALUE, 0L, 95000L, Long.MAX_VALUE))
                for (id in listOf("video", "other")) {
                    val s = Snap(id = "video", posMs = current)
                    assertEquals(NetworkRecoveryPolicy.resumePositionKotlin(s, id, saved),
                        NetworkRecoveryPolicy.resumePositionMs(s, id, saved))
                }
    }

    @Test fun singleStreamQualityTransitionNativeParity() {
        if (System.getProperty("aay.requireNativeTimedText") != "true") return
        for (op in 25..26) for (flags in 0..15)
            for (buffer in listOf(0L, 249L, 250L, 749L, 750L, 5000L))
                for (elapsed in listOf(0L, 119L, 120L, 649L, 650L, 899L, 900L, 12000L, 12001L))
                    assertEquals(NativeMediaPolicy.qualityTransitionKotlin(op, flags, buffer, elapsed).toLong(),
                        NativeMediaPolicy.call(op, flags, buffer, elapsed))
    }

    @Test fun singleStreamReducerParity() {
        val requireNative = System.getProperty("aay.requireNativeTimedText") == "true"
        fun compare(op: Int, flags: Int, a: Long, b: Long) {
            val expected = NativeMediaPolicy.qualityTransitionKotlin(op,flags,a,b)
            assertEquals(expected, NativeMediaPolicy.qualityTransition(op,flags,a,b))
            if (requireNative) assertEquals(expected.toLong(), NativeMediaPolicy.call(op,flags,a,b))
        }
        for (flags in 0..127) for (ahead in listOf(0L,749L,750L,5000L))
            for (age in listOf(0L,649L,650L)) compare(27,flags,ahead,age)
        val rng = kotlin.random.Random(74)
        repeat(4096) {
            val flags = rng.nextInt(131072)
            val a = (listOf(0L,249L,250L,5000L).random(rng) shl 28) or
                (listOf(0L,144L,720L,1080L).random(rng) shl 14) or 720L
            val b = (listOf(0L,119L,120L,899L,900L,11999L,12000L).random(rng) shl 21) or
                listOf(0L,50L,51L,100L).random(rng)
            compare(28,flags,a,b)
        }
        for (flags in 0..1) for (age in listOf(-1L,0L,2999L,3000L,11999L,12000L))
            for (other in listOf(-1L,0L,11999L,12000L)) compare(29,flags,age,other)
        for (flags in 0..255) for (remaining in listOf(0L,1L,12000L,60000L)) compare(30,flags,remaining,0)
        for (flags in 0..127) compare(31,flags,0,0)
        for (progress in listOf(0L,499L,500L,1000L,4000L)) for (frames in listOf(-1L,0L,1L,2L,3L,120L)) compare(32,0,progress,frames)
    }
}
