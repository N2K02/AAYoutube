package com.aayoutube.app

import com.aayoutube.app.CarStartPolicy.Page
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Dec 30, 2026, on a drive: the car's new page was seen loading, at 144p, 360p and 720p, with a jump to its place. */
class CarStartPolicyTest {
    private val plays = Page(ready = 4, paused = false, seeking = false, ad = false, height = 720, wanted = 720, frames = 100)
    private fun lifts(since: Long = 5_000, handover: Boolean = false, heard: Long = 300, userPaused: Boolean = false, page: Page? = plays, frames: Int = 90) =
        CarStartPolicy.lifts(since, handover, heard, userPaused, page, frames)

    @Test fun onlyANewPageWithAVideoThatPlays() {
        assertTrue(CarStartPolicy.covers(newPage = true, watchPage = true, id = "a", plays = true))
        assertFalse("its own cover does that", CarStartPolicy.covers(false, true, "a", true))
        assertFalse(CarStartPolicy.covers(true, watchPage = false, id = "a", plays = true))
        assertFalse(CarStartPolicy.covers(true, true, "", true))
        assertFalse("paused: YouTube's own buttons are needed", CarStartPolicy.covers(true, true, "a", plays = false))
    }

    @Test fun nothingOfTheLoadingIsSeen() {
        assertNull("the old page is still heard: this one jumps to its place", lifts(handover = true))
        assertNull("no video yet", lifts(page = null))
        assertNull("the first look has nothing to compare with", lifts(frames = -1))
        assertNull("no new picture since", lifts(frames = 100))
        assertNull(lifts(page = plays.copy(ready = 2)))
        assertNull(lifts(page = plays.copy(seeking = true)))
        assertNull("144p, and 720p is asked for", lifts(page = plays.copy(height = 144)))
        assertEquals("the video plays", lifts())
        assertEquals("a video that has no more", "the video plays", lifts(page = plays.copy(height = 480, wanted = 480)))
        assertEquals("Auto wants nothing by name", "the video plays", lifts(page = plays.copy(height = 360, wanted = 0)))
    }

    @Test fun itNeverStays() {
        assertNotNull(lifts(page = plays.copy(height = 144), heard = CarStartPolicy.SHARP_MS))
        assertNotNull(lifts(since = CarStartPolicy.LIMIT_MS, handover = true, page = null))
        assertNotNull("nobody is heard: what the page has to say is shown", lifts(since = CarStartPolicy.ALONE_MS, heard = CarStartPolicy.ALONE_MS, page = null))
        assertNotNull("an advertisement has its own buttons", lifts(page = plays.copy(ad = true, height = 0)))
        assertNotNull(lifts(userPaused = true, page = plays.copy(paused = true)))
        assertTrue(CarStartPolicy.LIMIT_MS > HandoverPolicy.MAX_MS)
    }

    @Test fun thePagesAnswerIsRead() {
        assertEquals(plays, CarStartPolicy.parse("[4,0,0,0,720,720,100]"))
        assertNull(CarStartPolicy.parse("null"))
        assertNull(CarStartPolicy.parse(null))
    }

    @Test fun itStandsBeforeThePageAndGoesWithTheWindow() {
        val web = File("src/main/java/com/aayoutube/app/WebHost.kt").readText()
        val bind = web.substringAfter("fun attachToCarWindow(").substringBefore("private var forcedCarRecreate")
        assertTrue(bind.contains("if (covers) carStart.show(frame, snapshot.value.id)"))
        assertTrue(web.contains("if (carShown) carAudioRetained.value = false else carStart.remove()"))
        val start = File("src/main/java/com/aayoutube/app/CarStart.kt").readText()
        assertTrue("no view: the page gets every touch", start.contains("over.overlay.add(it)"))
    }
}
