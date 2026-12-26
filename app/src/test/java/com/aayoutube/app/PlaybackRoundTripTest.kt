package com.aayoutube.app

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PlaybackRoundTripTest {
    private class Engine(override val id: EngineId, private val events: MutableList<String>) : PreparableEngine {
        var pos = 0L
        var prepareReply: ((Boolean) -> Unit)? = null
        var silenceReply: ((Boolean) -> Unit)? = null
        override fun prepareReturn(videoId: String, positionMs: Long, ready: (Boolean) -> Unit) {
            events += "warm:$videoId:$positionMs"
            prepareReply = ready
        }
        override fun cancelReturnPreparation() { events += "cancel" }
        override fun prepare(stream: AudioStream, positionMs: Long, offload: OffloadDecision) { pos = positionMs }
        override fun silenceConfirmed(videoId: String, confirmed: (Boolean) -> Unit) { silenceReply = confirmed }
        override fun silence() { events += "silence:$id" }
        override fun start(videoId: String, positionMs: Long, resume: Boolean) { events += "start:$id:$videoId:$positionMs:$resume" }
        override fun pause() { events += "pause:$id" }
        override fun play() { events += "play:$id" }
        override fun seek(positionMs: Long) { pos = positionMs }
        override fun positionMs() = pos
        override fun release() { events += "release:$id" }
    }

    private class TestSession {
        val events = mutableListOf<String>()
        val web = Engine(EngineId.WEB, events)
        val native = Engine(EngineId.NATIVE, events)
        var now = 100L
        val c = PlaybackEngineCoordinator(web, native, { now })
        val state = HandoffState("first", 22_000, now, playing = true, userPaused = false, durationMs = 200_000)
        init {
            c.prepareNative(state, AudioStream("https://example.invalid/track", "audio/mp4", "mp4a.40.2", 128_000, 48_000),
                OffloadDecision(false, "test"))
            c.onNativeReady(state)
        }
        fun confirmNative() { web.silenceReply!!(true); events.clear() }
    }

    @Test fun webKeepsOwnershipUntilItsPauseIsConfirmed() {
        val s = TestSession()
        assertEquals(EngineId.WEB, s.c.owner)
        assertFalse(s.events.any { it.startsWith("start:NATIVE") })
        s.web.silenceReply!!(true)
        assertEquals(listOf("start:NATIVE:first:22000:true"), s.events)
    }

    @Test fun warmReturnUsesFreshPositionAndSilencesNativeBeforeStartingWeb() {
        val s = TestSession()
        s.confirmNative()
        s.c.prepareWebReturn("visible")
        assertEquals(EngineId.NATIVE, s.c.owner)
        assertEquals(listOf("warm:first:22000"), s.events)
        s.native.pos = 22_550
        s.web.prepareReply!!(true)
        assertEquals(listOf("warm:first:22000", "cancel", "silence:NATIVE", "release:NATIVE",
            "start:WEB:first:22550:true"), s.events)
    }

    @Test fun timeoutAndPauseDuringWarmupReturnWithoutResuming() {
        val s = TestSession()
        s.confirmNative()
        s.c.prepareWebReturn("visible")
        assertTrue(s.c.command("pause"))
        s.web.prepareReply!!(false)
        assertEquals("start:WEB:first:22000:false", s.events.last())
    }

    @Test fun unexpectedWebPlaybackDoesNotUndoExplicitNativePause() {
        val s = TestSession()
        s.confirmNative()
        s.c.command("pause")
        assertTrue(s.c.onWebReport("first", true))
        assertEquals("start:WEB:first:22000:false", s.events.last())
    }

    @Test fun rapidBackgroundThenNewSelectionInvalidatesOldWarmup() {
        val s = TestSession()
        s.confirmNative()
        s.c.prepareWebReturn("visible")
        val old = s.web.prepareReply!!
        s.c.cancelWebReturn()
        old(true)
        assertEquals(EngineId.NATIVE, s.c.owner)
        s.c.prepareWebReturn("visible-again")
        val replaced = s.web.prepareReply!!
        assertFalse(s.c.onWebReport("second", true))
        assertEquals("start:WEB:first:-1:false", s.events.last())
        val terminal = s.events.toList()
        replaced(true)
        assertEquals(terminal, s.events)
    }
}
