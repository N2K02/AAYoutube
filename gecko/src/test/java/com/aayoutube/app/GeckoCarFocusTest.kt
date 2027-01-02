package com.aayoutube.app

import android.media.AudioManager
import android.os.Handler
import android.os.Looper
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.LooperMode
import org.robolectric.Shadows.shadowOf
import java.time.Duration
import kotlin.test.assertFalse
import kotlin.test.assertTrue

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], manifest = Config.NONE)
@LooperMode(LooperMode.Mode.PAUSED)
class GeckoCarFocusTest {
    private fun createFocus() = GeckoCarFocus(
        main = Handler(Looper.getMainLooper()),
        audio = { null },
    )

    @Test
    fun `initial state is not taken`() {
        assertFalse(createFocus().taken)
    }

    @Test
    fun `release cancels a scheduled focus request`() {
        val f = createFocus()
        f.keep()
        f.release("test release")
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(GeckoCarFocus.AFTER_MS))
        assertFalse(f.taken)
    }

    @Test
    fun `multiple releases are safe`() {
        val f = createFocus()
        f.release("first")
        f.release("second")
        f.release("third")
        assertFalse(f.taken)
    }

    @Test
    fun `only full or transient loss counts as taken`() {
        assertTrue(GeckoCarFocus.isTaken(AudioManager.AUDIOFOCUS_LOSS))
        assertTrue(GeckoCarFocus.isTaken(AudioManager.AUDIOFOCUS_LOSS_TRANSIENT))
        assertFalse(GeckoCarFocus.isTaken(AudioManager.AUDIOFOCUS_LOSS_TRANSIENT_CAN_DUCK))
        assertFalse(GeckoCarFocus.isTaken(AudioManager.AUDIOFOCUS_GAIN))
    }
}
