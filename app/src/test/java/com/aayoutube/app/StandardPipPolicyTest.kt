package com.aayoutube.app

import org.junit.Assert.*
import org.junit.Test

class StandardPipPolicyTest {
    @Test fun regularVideoTransitionRectIsAccepted() {
        assertTrue(StandardPipPolicy.isValidSource(1080, 608, 3f))
        assertTrue(StandardPipPolicy.isValidSource(720, 405, 3f))
    }

    /** Dec 30, 2026: the phone's small window beside the car's video was a silent copy that had to load and follow the car. */
    @Test fun noSmallWindowWhileAndroidAutoPlays() {
        fun opens(wanted: Boolean = true, tab: Boolean = true, playing: Boolean = true, watch: Boolean = true, phone: Boolean = true, car: Boolean = false) =
            StandardPipPolicy.opens(wanted, tab, playing, watch, phone, car)
        assertTrue("as before without a car", opens())
        assertFalse(opens(car = true))
        for (no in listOf(opens(wanted = false), opens(tab = false), opens(playing = false), opens(watch = false), opens(phone = false))) assertFalse(no)
        val activity = java.io.File("src/main/java/com/aayoutube/app/MainActivity.kt").readText()
        assertTrue("both kinds of the car's playback, video and music", activity.contains("WebHost.isOnWatchPage(), onPhoneScreen(), WebHost.phonePreviewOnly)"))
        assertTrue("Android 12 and newer", activity.contains("opensSmallWindow() && !isInPictureInPictureMode"))
        assertTrue("older ones", activity.contains("Build.VERSION.SDK_INT in 26..30 && opensSmallWindow()"))
    }

    @Test fun anOpenWindowClosesOnceTheCarHasThePage() {
        val long = 60_000L
        assertFalse("the player is still in it", StandardPipPolicy.closes(true, carPlays = true, pageInCar = false, openMs = long, waitedMs = 500))
        assertTrue(StandardPipPolicy.closes(true, true, pageInCar = true, openMs = long, waitedMs = 0))
        assertTrue("it doesn't stay for good", StandardPipPolicy.closes(true, true, false, long, StandardPipPolicy.CLOSE_LIMIT_MS))
        assertFalse("the car went again", StandardPipPolicy.closes(true, carPlays = false, pageInCar = true, openMs = long, waitedMs = 0))
        assertFalse(StandardPipPolicy.closes(false, true, true, long, 0))
        assertFalse("it is still opening: Android hung", StandardPipPolicy.closes(true, true, true, openMs = 600, waitedMs = 0))
        assertEquals("Android has not reported this window yet, the time is the last one's", 0L, StandardPipPolicy.openMs(false, 1_000, 90_000))
        assertEquals(5_000L, StandardPipPolicy.openMs(true, 85_000, 90_000))
        val activity = java.io.File("src/main/java/com/aayoutube/app/MainActivity.kt").readText()
        // The car can take the page while the window opens, and while it is open.
        assertTrue(activity.substringAfter("override fun onPictureInPictureModeChanged(").substringBefore("return").contains("closeForCar()"))
        assertTrue(activity.substringAfter("fun carCameOrWent() {").substringBefore("previewPip").contains("closeForCar()"))
        assertTrue("the app stays open", activity.contains("moveTaskToBack(true)"))
    }

    @Test fun tinyMiniAndAlreadyShrunkenPipRectsAreRejected() {
        assertFalse(StandardPipPolicy.isValidSource(224, 126, 1f))
        assertFalse(StandardPipPolicy.isValidSource(440, 248, 2f))
        assertFalse(StandardPipPolicy.isValidSource(1, 1, 3f))
        assertFalse(StandardPipPolicy.isValidSource(720, 200, 3f))
    }

    @Test fun invalidMetricsNeverReachAndroidPipHint() {
        assertFalse(StandardPipPolicy.isValidSource(1080, 608, 0f))
        assertFalse(StandardPipPolicy.isValidSource(1080, 608, Float.NaN))
        assertFalse(StandardPipPolicy.isValidSource(1080, 608, Float.POSITIVE_INFINITY))
        assertFalse(StandardPipPolicy.isValidSource(-100, 500, 2f))
    }

    // A phone of 1344 x 2992 px with three pixels to a CSS pixel; YouTube's page starts under the status bar.
    private val place = StandardPipPolicy.VideoPlace(0.0, 48.0, 448.0, 252.0, 448.0, 947.0)
    private fun full(p: StandardPipPolicy.VideoPlace, width: Int = 1344, height: Int = 2841) =
        StandardPipPolicy.fullHint(p, 0, 151, width, height, 3f)

    private fun assertAndroidTakesIt(hint: StandardPipPolicy.Hint?) {
        assertNotNull(hint)
        hint!!
        // What Android's window code asks for: not smaller than the floating window, and its shape within 1 %.
        assertTrue("$hint", hint.width >= 720 && hint.height >= 405)
        assertEquals("$hint", 16.0 / 9, hint.width.toDouble() / hint.height, 0.01)
    }

    /** Never a line of the page beside the picture, and hardly anything of the picture lost. */
    private fun assertInside(hint: StandardPipPolicy.Hint, left: Int, top: Int, width: Int, height: Int) {
        for (edge in listOf(hint.left - left, hint.top - top, left + width - hint.left - hint.width, top + height - hint.top - hint.height))
            assertTrue("$hint", edge in 0..4)
    }

    @Test fun theHintIsTheVideoAndNotThePage() {
        val hint = full(place)
        assertAndroidTakesIt(hint)
        assertInside(hint!!, 0, 151 + 144, 1344, 756)
    }

    @Test fun aWiderVideoKeepsItsBars() {
        // 1280 x 616: YouTube makes the element 448 x 215.6 in a player of 448 x 252.
        val hint = full(place.copy(top = 66.2, height = 215.6))
        assertAndroidTakesIt(hint)
        assertInside(hint!!, 0, 295, 1344, 756)
    }

    @Test fun anUprightVideoIsCutToTheWindowsShape() {
        val hint = full(place.copy(left = 74.0, width = 300.0, height = 533.0))
        assertAndroidTakesIt(hint)
        assertTrue(hint!!.left >= 0 && hint.left + hint.width <= 1344)
    }

    @Test fun aVideoThatFillsASidewaysScreen() {
        val hint = StandardPipPolicy.fullHint(
            StandardPipPolicy.VideoPlace(0.0, 0.0, 997.3, 448.0, 997.3, 448.0), 0, 0, 2992, 1344, 3f)
        assertAndroidTakesIt(hint)
        assertEquals(1344, hint!!.height, 4)
        assertEquals(2992 / 2, hint.left + hint.width / 2, 2)
    }

    @Test fun theSizeOfTheFloatingWindowIsNeverAHint() {
        // On the way back the page still has the floating window's size: the last good hint has to stay.
        assertNull(full(place, width = 720, height = 405))
        assertNull(full(place, width = 2992, height = 1344)) // turned, and the page hasn't said its new place yet
    }

    @Test fun aVideoOutOfSightOrBrokenNumbersAreNoHint() {
        assertNull(full(place.copy(top = -300.0)))
        assertNull(full(place.copy(width = Double.NaN)))
        assertNull(full(place.copy(pageWidth = 0.0)))
        assertNull(full(place.copy(width = 0.0)))
    }

    @Test fun theSmallPlayerIsJustBigEnough() {
        // 224 dp wide: smaller than the floating window, which Android would refuse.
        val hint = StandardPipPolicy.miniHint(1344 - 672 - 36, 2300, 672, 378, 1344, 2992, 3f)
        assertAndroidTakesIt(hint)
        assertTrue(hint!!.left + hint.width <= 1344 && hint.top + hint.height <= 2992)
        assertNull(StandardPipPolicy.miniHint(0, 0, 0, 0, 1344, 2992, 3f))
    }

    private fun assertEquals(expected: Int, actual: Int, off: Int) =
        assertTrue("$expected and $actual", kotlin.math.abs(expected - actual) <= off)
}
