package com.aayoutube.app

import org.junit.Assert.*
import org.junit.Test

class SmartSongPolicyTest {

    private fun signals(
        screenOn: Boolean = true,
        appVisible: Boolean = true,
        inPip: Boolean = false,
        inCar: Boolean = false,
        backgroundPlay: Boolean = true,
        smartSongMode: Boolean = true,
        isMusicContent: Boolean = false,
        thermalElevated: Boolean = false,
        averageReturnMs: Long = 0L,
    ) = SmartSongPolicy.Signals(
        screenOn = screenOn,
        appVisible = appVisible,
        inPip = inPip,
        inCar = inCar,
        backgroundPlayEnabled = backgroundPlay,
        smartSongModeEnabled = smartSongMode,
        isMusicContent = isMusicContent,
        thermalElevated = thermalElevated,
        averageReturnMs = averageReturnMs,
    )

    // ---------------------------------------------------------------- evaluate: basic gates

    @Test fun disabledFeatureNeverEnters() {
        val d = SmartSongPolicy.evaluate(signals(screenOn = false, smartSongMode = false))
        assertFalse(d.shouldEnterSongMode)
        assertEquals("smart song mode disabled", d.reason)
    }

    @Test fun backgroundPlayOffNeverEnters() {
        val d = SmartSongPolicy.evaluate(signals(screenOn = false, backgroundPlay = false))
        assertFalse(d.shouldEnterSongMode)
        assertEquals("background play disabled", d.reason)
    }

    @Test fun carModeNeverEnters() {
        val d = SmartSongPolicy.evaluate(signals(screenOn = false, inCar = true))
        assertFalse(d.shouldEnterSongMode)
        assertEquals("car mode active", d.reason)
    }

    @Test fun pipNeverEnters() {
        val d = SmartSongPolicy.evaluate(signals(screenOn = false, inPip = true))
        assertFalse(d.shouldEnterSongMode)
        assertEquals("picture-in-picture active", d.reason)
    }

    @Test fun userWatchingNeverEnters() {
        val d = SmartSongPolicy.evaluate(signals(screenOn = true, appVisible = true))
        assertFalse(d.shouldEnterSongMode)
        assertEquals("user is watching", d.reason)
    }

    // ---------------------------------------------------------------- evaluate: should enter

    @Test fun screenOffEntersSongMode() {
        val d = SmartSongPolicy.evaluate(signals(screenOn = false))
        assertTrue(d.shouldEnterSongMode)
        assertTrue(d.delayMs > 0)
    }

    @Test fun appBackgroundedEntersSongMode() {
        val d = SmartSongPolicy.evaluate(signals(appVisible = false))
        assertTrue(d.shouldEnterSongMode)
        assertTrue(d.delayMs > 0)
    }

    @Test fun screenOffAndBackgroundedEnters() {
        val d = SmartSongPolicy.evaluate(signals(screenOn = false, appVisible = false))
        assertTrue(d.shouldEnterSongMode)
    }

    // ---------------------------------------------------------------- delay calculation

    @Test fun screenOffHasShorterDelayThanBackground() {
        val screenOff = SmartSongPolicy.evaluate(signals(screenOn = false))
        val bg = SmartSongPolicy.evaluate(signals(appVisible = false))
        assertTrue("Screen off delay (${screenOff.delayMs}) should be <= background delay (${bg.delayMs})",
            screenOff.delayMs <= bg.delayMs)
    }

    @Test fun musicContentReducesDelay() {
        val normal = SmartSongPolicy.evaluate(signals(screenOn = false, isMusicContent = false))
        val music = SmartSongPolicy.evaluate(signals(screenOn = false, isMusicContent = true))
        assertTrue("Music delay (${music.delayMs}) should be < normal delay (${normal.delayMs})",
            music.delayMs < normal.delayMs)
    }

    @Test fun brieflyBackgroundedMusicKeepsVideoForAtLeastTheGracePeriod() {
        val phone = SmartSongPolicy.evaluate(signals(appVisible = false, isMusicContent = true))
        val screenOff = SmartSongPolicy.evaluate(signals(screenOn = false, isMusicContent = true))
        val car = SmartSongPolicy.evaluate(signals(isMusicContent = true).copy(carMusic = true))
        assertEquals(SmartSongPolicy.PHONE_MUSIC_GRACE_MS, phone.delayMs)
        assertTrue(screenOff.delayMs < phone.delayMs)
        assertTrue(car.delayMs <= phone.delayMs)
    }

    @Test fun backgroundMusicGraceIsBoundedEvenForQuickReturners() {
        val d = SmartSongPolicy.evaluate(signals(appVisible = false, isMusicContent = true, averageReturnMs = 14_000))
        assertTrue(d.delayMs <= SmartSongPolicy.BACKGROUND_DELAY_MS)
        assertTrue(d.delayMs >= SmartSongPolicy.PHONE_MUSIC_GRACE_MS)
    }

    @Test fun delayNeverBelowMinimum() {
        val d = SmartSongPolicy.evaluate(signals(screenOn = false, isMusicContent = true))
        assertTrue(d.delayMs >= SmartSongPolicy.MIN_DELAY_MS)
    }

    @Test fun adaptiveDelayStretchesForQuickReturners() {
        val quick = SmartSongPolicy.evaluate(signals(screenOn = false, averageReturnMs = 10_000))
        val slow = SmartSongPolicy.evaluate(signals(screenOn = false, averageReturnMs = 1_000))
        assertTrue("Quick returner delay (${quick.delayMs}) should be >= slow returner delay (${slow.delayMs})",
            quick.delayMs >= slow.delayMs)
    }

    @Test fun adaptiveDelayHasCeiling() {
        val extreme = SmartSongPolicy.evaluate(signals(screenOn = false, averageReturnMs = 600_000))
        assertTrue(extreme.delayMs <= SmartSongPolicy.BACKGROUND_DELAY_MS * 2)
    }

    @Test fun longAbsencesDoNotStretchTheDelay() {
        val never = SmartSongPolicy.evaluate(signals(screenOn = false))
        val long = SmartSongPolicy.evaluate(signals(screenOn = false, averageReturnMs = 60_000))
        assertEquals(never.delayMs, long.delayMs)
        assertEquals(SmartSongPolicy.LONGEST_RETURN_MS, SmartSongPolicy.updateReturnAverage(0, 8 * 3_600_000L))
    }

    @Test fun carMusicModeEntersAlsoWhileThePhoneIsUsed() {
        val d = SmartSongPolicy.evaluate(signals(screenOn = true, appVisible = true).copy(carMusic = true))
        assertTrue(d.shouldEnterSongMode)
        assertEquals("music mode in the car", d.reason)
        assertFalse("not while the car's screen shows the video",
            SmartSongPolicy.evaluate(signals(inCar = true).copy(carMusic = true)).shouldEnterSongMode)
    }

    // ---------------------------------------------------------------- signal weight

    @Test fun screenOffWeighsMore() {
        val offWeight = SmartSongPolicy.signalWeight(signals(screenOn = false))
        val bgWeight = SmartSongPolicy.signalWeight(signals(appVisible = false))
        assertTrue("Screen off weight ($offWeight) should be > background weight ($bgWeight)",
            offWeight > bgWeight)
    }

    @Test fun combinedSignalsAccumulate() {
        val singleWeight = SmartSongPolicy.signalWeight(signals(screenOn = false))
        val combinedWeight = SmartSongPolicy.signalWeight(signals(screenOn = false, isMusicContent = true))
        assertTrue(combinedWeight > singleWeight)
    }

    @Test fun allSignalsOnMeansZeroWeight() {
        val weight = SmartSongPolicy.signalWeight(signals(screenOn = true, appVisible = true))
        assertEquals(0.0, weight, 0.001)
    }

    // ---------------------------------------------------------------- content detection

    @Test fun detectsMusicVideoTitle() {
        assertTrue(SmartSongPolicy.isMusicContent("Artist - Song (Official Music Video)", "ArtistVEVO", 240_000))
        assertTrue(SmartSongPolicy.isMusicContent("Song Title (Lyric Video)", "SomeChannel", 200_000))
        assertTrue(SmartSongPolicy.isMusicContent("Artist ft. Other - Track (Official Audio)", "Records", 180_000))
    }

    @Test fun detectsMusicChannel() {
        assertTrue(SmartSongPolicy.isMusicContent("Some Title", "UniversalMusicVEVO", 240_000))
        assertTrue(SmartSongPolicy.isMusicContent("Some Title", "Atlantic Records", 200_000))
    }

    @Test fun rejectsTooShortContent() {
        assertFalse(SmartSongPolicy.isMusicContent("Short Clip", "MusicVEVO", 15_000))
    }

    @Test fun rejectsBlankTitle() {
        assertFalse(SmartSongPolicy.isMusicContent("", "MusicChannel", 240_000))
        assertFalse(SmartSongPolicy.isMusicContent(null, "MusicChannel", 240_000))
    }

    @Test fun detectsTypicalSongDuration() {
        // Music channel + typical song duration (2-8 min)
        assertTrue(SmartSongPolicy.isMusicContent("Some Song", "MusicChannel", 240_000))
        // Music channel + non-long content
        assertTrue(SmartSongPolicy.isMusicContent("Some Song", "MusicChannel", 600_000))
    }

    @Test fun nonMusicContentWithNormalTitle() {
        assertFalse(SmartSongPolicy.isMusicContent("How to Build a PC", "TechChannel", 1_200_000))
        assertFalse(SmartSongPolicy.isMusicContent("Tutorial Part 1", "CodingGuide", 900_000))
    }

    @Test fun longMusicChannelContentStillDetected() {
        // Long content (> 15 min) on a music channel without title keywords
        assertFalse(SmartSongPolicy.isMusicContent("Mix 2024", "MusicChannel", 3_600_000))
        // But with title keywords it still matches
        assertTrue(SmartSongPolicy.isMusicContent("Official Audio Mix", "SomeChannel", 3_600_000))
    }

    // ---------------------------------------------------------------- return-time learning

    @Test fun firstReturnBecomesAverage() {
        assertEquals(5000L, SmartSongPolicy.updateReturnAverage(0, 5000))
    }

    @Test fun subsequentReturnsBlend() {
        val avg = SmartSongPolicy.updateReturnAverage(10_000, 4_000, 0.3)
        // 0.3 * 4000 + 0.7 * 10000 = 1200 + 7000 = 8200
        assertEquals(8200L, avg)
    }

    @Test fun negativeReturnIgnored() {
        assertEquals(5000L, SmartSongPolicy.updateReturnAverage(5000, -1))
    }

    @Test fun zeroReturnIgnored() {
        assertEquals(5000L, SmartSongPolicy.updateReturnAverage(5000, 0))
    }

    @Test fun averageNeverNegative() {
        assertTrue(SmartSongPolicy.updateReturnAverage(1, 1, 0.3) >= 0)
    }

    // ---------------------------------------------------------------- edge cases

    @Test fun screenOnButAppNotVisibleMiniPlayerStillEnters() {
        // Screen is on but app is in background — should enter
        val d = SmartSongPolicy.evaluate(signals(screenOn = true, appVisible = false))
        assertTrue(d.shouldEnterSongMode)
    }

    @Test fun thermalElevatedAddsWeight() {
        val normal = SmartSongPolicy.signalWeight(signals(screenOn = false))
        val hot = SmartSongPolicy.signalWeight(signals(screenOn = false, thermalElevated = true))
        assertTrue(hot > normal)
    }
    @Test fun learnedPhoneReturnDoesNotDelayScreenOffOrCarMusic() {
        val screenOff=signals(screenOn=false,isMusicContent=true)
        val car=signals(isMusicContent=true).copy(carMusic=true)
        for (base in listOf(screenOff,car)) {
            assertEquals(SmartSongPolicy.evaluate(base).delayMs,
                SmartSongPolicy.evaluate(base.copy(averageReturnMs=14_000)).delayMs)
        }
    }

    @Test fun unknownDurationAndGenericMetadataAreNotMusicConfidence() {
        assertFalse(SmartSongPolicy.isMusicContent("Official video of a meeting","Official",0))
        assertFalse(SmartSongPolicy.isMusicContent("Sound test","Sound Central",180_000))
        assertFalse(SmartSongPolicy.isMusicContent("Unknown","Music Channel",0))
        assertFalse(SmartSongPolicy.isMusicContent("Audio equipment review","Entertainment",240_000))
        assertTrue(SmartSongPolicy.isMusicContent("Track (Official Music Video)","Artist",0))
    }

}
