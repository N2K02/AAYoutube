package com.aayoutube.app

import org.junit.Assert.*
import org.junit.Test

class MapCardPolicyTest {
    private val p = MapCardPolicy

    @Test fun wantedOnlyForAVideoOnTheCarsOwnScreen() {
        assertTrue(p.wanted(on = true, activeHost = true, fullPlayer = true, watchPage = true, playing = true))
        assertFalse(p.wanted(on = false, activeHost = true, fullPlayer = true, watchPage = true, playing = true))
        assertFalse(p.wanted(on = true, activeHost = false, fullPlayer = true, watchPage = true, playing = true))
        assertFalse(p.wanted(on = true, activeHost = true, fullPlayer = false, watchPage = true, playing = true))
        assertFalse(p.wanted(on = true, activeHost = true, fullPlayer = true, watchPage = false, playing = true))
        assertFalse(p.wanted(on = true, activeHost = true, fullPlayer = true, watchPage = true, playing = false))
    }

    @Test fun noEmptyCard() {
        assertTrue(p.shown(wanted = true, sharing = true, visible = true, closed = false))
        assertFalse(p.shown(wanted = true, sharing = false, visible = true, closed = false))
        assertFalse(p.shown(wanted = true, sharing = true, visible = false, closed = false))
        assertFalse(p.shown(wanted = true, sharing = true, visible = true, closed = true))
        assertFalse(p.shown(wanted = false, sharing = true, visible = true, closed = false))
    }

    @Test fun asksOnlyWhenAMapIsMissing() {
        assertTrue(p.asks(wanted = true, sharing = false, closed = false, answered = false, supported = true))
        assertFalse(p.asks(wanted = true, sharing = true, closed = false, answered = false, supported = true))
        assertFalse(p.asks(wanted = false, sharing = false, closed = false, answered = false, supported = true))
        assertFalse(p.asks(wanted = true, sharing = false, closed = true, answered = false, supported = true))
        assertFalse(p.asks(wanted = true, sharing = false, closed = false, answered = false, supported = false))
    }

    @Test fun anAnswerIsTakenOnce() {
        assertFalse(p.asks(wanted = true, sharing = false, closed = false, answered = true, supported = true))
        // Stopped by the user, or the map app was closed on a phone in use: not asked again.
        assertTrue(p.answeredAfterEnd(byUser = true, byAndroid = false, phoneInUse = false))
        assertTrue(p.answeredAfterEnd(byUser = false, byAndroid = true, phoneInUse = true))
        // The phone locked, or no video for long: nobody said no.
        assertFalse(p.answeredAfterEnd(byUser = false, byAndroid = true, phoneInUse = false))
        assertFalse(p.answeredAfterEnd(byUser = false, byAndroid = false, phoneInUse = true))
    }

    @Test fun noVideoInTheCarOpensNoMap() {
        assertTrue(p.mayOpenQuestion(on = true, carVideo = true, supported = true))
        assertFalse(p.mayOpenQuestion(on = true, carVideo = false, supported = true))
        assertFalse(p.mayOpenQuestion(on = false, carVideo = true, supported = true))
        assertFalse(p.mayOpenQuestion(on = true, carVideo = true, supported = false))
    }

    @Test fun onlyTheScreenThatShowsTheVideoTakesItBack() {
        val car = CarVideoOnScreen()
        assertNull(car.owner.value)
        car.set("old", true)
        car.set("new", true)
        car.set("old", false)
        assertEquals("new", car.owner.value)
        car.set("new", false)
        assertNull(car.owner.value)
    }

    @Test fun theCardNeverTakesMoreThanHalfOfTheVideo() {
        for (aspect in listOf(0.6f, 1f, 1.8f)) for (size in listOf(0f, 0.35f, 0.55f, 0.85f, 3f))
            for ((w, h) in listOf(1280f to 720f, 800f to 480f, 1920f to 720f, 720f to 1280f)) {
                val (cw, ch) = p.card(w, h, aspect, size)
                assertTrue("$w x $h", cw <= w / 2 + 0.01f && ch <= h * 0.86f && cw > 0 && ch > 0)
                assertEquals(aspect, cw / ch, 0.01f)
            }
    }

    @Test fun theShapeFollowsThePhone() {
        assertEquals(0.6f, p.aspect(1344, 2992), 0.001f) // upright: a part of it
        assertEquals(1.8f, p.aspect(2992, 1344), 0.001f)
        assertEquals(1f, p.aspect(1000, 1000), 0.001f)
        assertEquals(0.6f, p.aspect(0, 0), 0.001f)
    }

    @Test fun thePictureFillsTheCardInTheWindowsOwnShape() {
        val upright = p.crop(1344, 2992, 240, 400)
        assertEquals(240, upright.width)
        assertEquals(1344f / 2992, upright.width.toFloat() / upright.height, 0.01f)
        assertTrue(upright.up > 0 && upright.height - upright.up >= 400)
        // From the next turn at the top down to three quarters: the car is in there.
        assertTrue((upright.up + 400f) / upright.height in 0.72f..0.85f && upright.up < upright.height * 0.05f)
        val wide = p.crop(2992, 1344, 500, 278)
        assertTrue(wide.width >= 500 && wide.height >= 278)
        assertEquals(0, wide.up)
        assertEquals(2992f / 1344, wide.width.toFloat() / wide.height, 0.02f)
        assertEquals(MapCardCrop(280, 388, 0), p.crop(0, 0, 280, 388))
        for (n in listOf(upright, wide)) assertEquals(0, n.width % 2 + n.height % 2)
    }

    @Test fun aDragMovesItAndKeepsItOnTheScreen() {
        val middle = MapCardPlace(0.5f, 0.5f)
        val right = p.moved(middle, 100f, 0f, 1000f, 400f)
        assertEquals(0.6f, right.x, 0.001f)
        assertEquals(0.5f, right.y, 0.001f)
        assertEquals(MapCardPlace(1f, 0f), p.moved(middle, 9000f, -9000f, 1000f, 400f))
        assertEquals(1f, p.moved(middle, 5f, 5f, 0f, 0f).x, 0f) // no room beside it: no division by nothing
    }

    @Test fun theCornerResizesAndTheOtherCornerStays() {
        val start = MapCardPlace(0.5f, 0.5f, 0.5f)
        assertEquals(0.6f, p.resized(start, 0f, 72f, 720f, 0.72f).size, 0.001f)
        assertEquals(0.4f, p.resized(start, 0f, -72f, 720f, 0.72f).size, 0.001f)
        assertEquals(p.MAX_SIZE, p.resized(start, 0f, 9000f, 720f, 0.72f).size, 0f)
        assertEquals(p.MIN_SIZE, p.resized(start, -9000f, 0f, 720f, 0.72f).size, 0f)
        val kept = p.keepCorner(300f, 100f, 600f, 200f, start)
        assertEquals(0.5f, kept.x, 0.001f)
        assertEquals(0.5f, kept.y, 0.001f)
        assertEquals(0f, p.keepCorner(300f, 100f, 0f, 200f, start).x, 0f)
    }

    @Test fun tapsAloneReachEveryCornerAndSize() {
        var at = MapCardPlace(0f, 1f, 0.55f)
        val corners = (1..4).map { at = p.nextCorner(at); at.x to at.y }.toSet()
        assertEquals(setOf(0f to 0f, 1f to 0f, 1f to 1f, 0f to 1f), corners)
        assertEquals(MapCardPlace(0f, 1f, 0.55f), at)
        val sizes = (1..3).map { at = p.nextSize(at); at.size }
        assertEquals(3, sizes.toSet().size)
        assertEquals(0.55f, sizes.last(), 0.001f)
    }

    @Test fun savedNonsenseIsPutRight() {
        assertEquals(MapCardPlace(), p.normalize(MapCardPlace(Float.NaN, Float.NaN, Float.POSITIVE_INFINITY)))
        assertEquals(MapCardPlace(1f, 0f, p.MAX_SIZE), p.normalize(MapCardPlace(7f, -7f, 7f)))
    }

    @Test fun picturesASecondAreReportedSoonAndThenSeldom() {
        val rate = MapPictureRate(firstMs = 1_000, everyMs = 10_000)
        rate.start(0)
        val reports = (1..600).mapNotNull { rate.picture(it * 50L)?.let { r -> it * 50L to r } }
        assertEquals(listOf(1_000L, 11_000L, 21_000L), reports.map { it.first })
        assertTrue(reports.all { it.second in 19.5f..20.5f })
    }
}
