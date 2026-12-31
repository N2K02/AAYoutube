package com.aayoutube.app

import org.junit.Assert.*
import org.junit.Test

class SmartSongControllerTest {
    private var clock = 1_000L
    private var flags = FeatureFlags()
    private val waiting = mutableListOf<Pair<Runnable, Long>>()
    private val told = mutableListOf<Boolean>()
    private val song = SmartSongController(
        later = { run, ms -> waiting += run to clock + ms }, cancel = { run -> waiting.removeAll { it.first === run } },
        now = { clock }, features = { flags }, hot = { false }) { told += it }

    private fun pass(ms: Long) {
        val end = clock + ms
        while (true) {
            val next = waiting.filter { it.second <= end }.minByOrNull { it.second } ?: break
            waiting.remove(next)
            clock = maxOf(clock, next.second)
            next.first.run()
        }
        clock = end
    }

    private fun signals(screenOn: Boolean = true, seen: Boolean = true, pip: Boolean = false, car: Boolean = false, music: Boolean = false) =
        song.onSignalsChanged(screenOn, seen, pip, car, music)

    @Test fun itBeginsAfterTheWaitAndEndsAtOnce() {
        signals(seen = false)
        pass(SmartSongPolicy.BACKGROUND_DELAY_MS - 1)
        assertEquals(emptyList<Boolean>(), told)
        pass(1)
        assertEquals(listOf(true), told)
        signals()
        assertEquals(listOf(true, false), told)
        assertFalse(song.active)
    }

    @Test fun repeatedReportsDoNotStartTheWaitAnew() {
        signals(seen = false)
        repeat((SmartSongPolicy.BACKGROUND_DELAY_MS / 1_000).toInt() - 1) { pass(1_000); signals(seen = false) }
        pass(1_000)
        assertEquals(listOf(true), told)
        signals(seen = false)
        assertEquals("nor is it told twice", listOf(true), told)
    }

    @Test fun theScreenGoingOffShortensTheWait() {
        signals(seen = false)
        pass(1_000)
        signals(screenOn = false, seen = false)
        pass(SmartSongPolicy.SCREEN_OFF_DELAY_MS)
        assertEquals(listOf(true), told)
    }

    @Test fun aReturnBeforeThatChangesNothingAndIsLearned() {
        repeat(4) {
            signals(seen = false); pass(14_000); signals(); pass(60_000)
        }
        assertEquals(emptyList<Boolean>(), told)
        signals(seen = false)
        pass(SmartSongPolicy.BACKGROUND_DELAY_MS + 4_000)
        assertEquals("somebody who is always back after 14 s gets more time", emptyList<Boolean>(), told)
        pass(2_000)
        assertEquals(listOf(true), told)
    }

    @Test fun oneLongNightDoesNotMakeItWait() {
        signals(screenOn = false, seen = false); pass(8 * 3_600_000L); signals()
        told.clear()
        signals(screenOn = false, seen = false)
        pass(SmartSongPolicy.SCREEN_OFF_DELAY_MS)
        assertEquals(listOf(true), told)
    }

    @Test fun musicInTheCarIsUnseenWhateverThePhoneShows() {
        signals(car = true)
        pass(60_000)
        assertEquals("the car's screen shows the video", emptyList<Boolean>(), told)
        signals(music = true)
        pass(SmartSongPolicy.BACKGROUND_DELAY_MS)
        assertEquals(listOf(true), told)
        signals(car = true)
        assertEquals("back to the picture", listOf(true, false), told)
    }

    @Test fun switchingItOffOrTheSmallWindowEndsIt() {
        for (end in listOf({ flags = flags.copy(smartSongMode = false); signals(seen = false) }, { signals(seen = false, pip = true) })) {
            flags = FeatureFlags(); told.clear()
            signals(seen = false); pass(20_000)
            assertEquals(listOf(true), told)
            end()
            assertEquals(listOf(true, false), told)
        }
    }

    @Test fun musicBeginsSooner() {
        song.onContentChanged("Artist - Song (Official Music Video)", "ArtistVEVO", 240_000)
        signals(seen = false)
        pass(SmartSongPolicy.PHONE_MUSIC_GRACE_MS)
        assertEquals(listOf(true), told)
    }

    @Test fun quickMusicReturnRetainsTheExistingStream() {
        song.onContentChanged("Synthetic Music Video", "Example", 240_000)
        signals(seen = false)
        pass(SmartSongPolicy.PHONE_MUSIC_GRACE_MS - 1)
        assertEquals(emptyList<Boolean>(), told)
        signals()
        pass(60_000)
        assertEquals(emptyList<Boolean>(), told)
        signals(seen = false)
        pass(30_000)
        assertEquals(listOf(true), told)
        signals()
        assertEquals(listOf(true, false), told)
    }

    @Test fun destroyCancelsPendingAndExits() {
        signals(seen = false)
        pass(SmartSongPolicy.BACKGROUND_DELAY_MS)
        assertEquals(listOf(true), told)
        song.destroy()
        assertEquals(listOf(true, false), told)
        assertFalse(song.active)
        // Pending transitions are cleared — no further callbacks fire.
        pass(60_000)
        assertEquals(listOf(true, false), told)
    }

    @Test fun destroyBeforeEntryPreventsIt() {
        signals(seen = false)
        pass(1_000) // timer pending but not yet fired
        song.destroy()
        pass(60_000)
        assertEquals("timer was cancelled", emptyList<Boolean>(), told)
    }

    @Test fun contentClearedOnDestroy() {
        song.onContentChanged("Music Video", "VEVO", 240_000)
        song.destroy()
        // After destroy, content metadata is reset — music detection won't trigger faster delay.
        signals(seen = false)
        pass(SmartSongPolicy.BACKGROUND_DELAY_MS / 2)
        assertEquals("music content cleared, needs full delay", emptyList<Boolean>(), told)
        pass(SmartSongPolicy.BACKGROUND_DELAY_MS)
        assertEquals(listOf(true), told)
    }
}
