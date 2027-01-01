package com.aayoutube.app

import org.junit.Assert.*
import org.junit.Test
import kotlin.random.Random

class NativeRemainingPolicyParityTest {
    @Test fun nativeRulesRetainBehavior() {
        if (System.getProperty("aay.requireNativeTimedText") != "true") return
        assertTrue(NativeMediaPolicy.verified())
        for (bits in 0..63) {
            fun b(n: Int) = bits and (1 shl n) != 0
            for (mode in -1..5) assertEquals(
                OtherMediaHoldPolicy.recoveryAudioKotlin(b(0),mode,b(1),b(2),b(3),b(4)),
                OtherMediaHoldPolicy.recoveryAudio(b(0),mode,b(1),b(2),b(3),b(4)))
            assertEquals(PlayerNavigationPolicy.homeKotlin(b(0),b(1),b(2),b(3)),
                PlayerNavigationPolicy.home(b(0),b(1),b(2),b(3)))
            assertEquals(PlayerNavigationPolicy.backKotlin(b(0),b(1),b(2),b(3),b(4),b(5)),
                PlayerNavigationPolicy.back(b(0),b(1),b(2),b(3),b(4),b(5)))
            val s=Snap(id=if(b(5)) "v" else "",playing=b(0),advancing=b(2),userPaused=b(3),ended=b(4),held=b(3))
            assertEquals(!s.playing && !b(1) && !s.betweenVideos && !s.userPaused && !s.ended && s.id.isNotBlank(),
                ForegroundDemotePolicy.isInterrupted(s,b(1)))
            // The Kotlin guard rejects stale playing snapshots during explicit Pause / focus hold.
            assertEquals(!s.held && !s.userPaused && (s.playing || b(1) || s.betweenVideos),ForegroundDemotePolicy.wantsWakeLock(s,b(1)))
        }
        val times=listOf(Long.MIN_VALUE,-1L,0L,1L,750L,2000L,1800000L,Long.MAX_VALUE)
        for (held in times) for (quiet in times) for (now in times)
            for(active in listOf(false,true)) for(callback in listOf(false,true))
                assertEquals(OtherMediaHoldPolicy.stepKotlin(active,held,quiet,now,callback),
                    OtherMediaHoldPolicy.step(active,held,quiet,now,callback))
        val rng=Random(71)
        repeat(300) {
            val items=List(rng.nextInt(0,300)) { Library.Item("v${rng.nextInt(10)}","t$it","") }
            val id="v${rng.nextInt(10)}";val cap=if(it%2==0) 29 else Int.MAX_VALUE
            assertEquals(items.filterNot { it.id==id }.take(cap),Library.withoutId(items,id,cap))
        }
        for (maker in listOf(false,true)) for (major in listOf(0,112,113,114,119,120,145))
            for (days in listOf(-1L,0L,45L,46L)) for (feature in listOf(false,true)) {
                val status=when {
                    major<=0 -> WebViewHealthPolicy.Status.UNKNOWN
                    major < (if(maker) 113 else 120) -> WebViewHealthPolicy.Status.TOO_OLD
                    !feature -> WebViewHealthPolicy.Status.MISSING_FEATURE
                    !maker && days>45 -> WebViewHealthPolicy.Status.STALE
                    else -> WebViewHealthPolicy.Status.OK
                }
                val input=WebViewHealthPolicy.Input(if(maker) "maker.webview" else "com.google.android.webview",
                    major.toString(),if(days<0) null else 1L,1L+days.coerceAtLeast(0)*86400000L,feature)
                assertEquals(status,WebViewHealthPolicy.evaluate(input).status)
            }
    }
}
