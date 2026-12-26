package com.aayoutube.app

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PlaybackHabitsTest {
    @Test fun aChannelKeepsTheSpeedPickedThere() {
        val speeds = ChannelSpeeds().learned("Some Podcast", 1.5f, usual = 1f)
        assertEquals(1.5f, speeds.of(" some  podcast "))
        assertNull(speeds.of("Another channel"))
        assertEquals("the last pick wins", 2f, speeds.learned("Some Podcast", 2f, 1f).of("Some Podcast"))
        assertEquals("back to normal is forgotten", 0, speeds.learned("Some Podcast", 1f, 1f).size)
        assertEquals("no channel, nothing to learn", speeds, speeds.learned("  ", 2f, 1f))
    }

    @Test fun onlyTheMostRecentChannelsAreKept() {
        var speeds = ChannelSpeeds()
        repeat(ChannelSpeeds.LIMIT + 5) { speeds = speeds.learned("channel $it", 1.25f, 1f) }
        assertEquals(ChannelSpeeds.LIMIT, speeds.size)
        assertNull(speeds.of("channel 0"))
        assertEquals(1.25f, speeds.of("channel ${ChannelSpeeds.LIMIT + 4}"))
    }

    @Test fun savingRoundTripsAndDamageIsIgnored() {
        val speeds = ChannelSpeeds().learned("Été Musique", 0.75f, 1f).learned("B", 2f, 1f)
        assertEquals(speeds, ChannelSpeeds.decode(speeds.encode()))
        assertEquals(0, ChannelSpeeds.decode("fast channel\n99 b\n1.5\n\n").size)
        assertEquals(0, ChannelSpeeds.decode(null).size)
    }

    @Test fun switchesDecideWhetherTheLearnedSpeedIsUsed() {
        val speeds = ChannelSpeeds().learned("Talks", 1.5f, 1f)
        val on = FeatureFlags(playbackSpeed = 1.25f)
        assertEquals(1.5f, PlaybackHabitsPolicy.speed(on, speeds, "Talks"))
        assertEquals(1.25f, PlaybackHabitsPolicy.speed(on, speeds, "Music"))
        assertEquals(1.25f, PlaybackHabitsPolicy.speed(on.copy(speedPerChannel = false), speeds, "Talks"))
        assertEquals(1.25f, PlaybackHabitsPolicy.speed(on.copy(rememberSpeed = false), speeds, "Talks"))
    }

    @Test fun mobileDataOnlyDiffersOnceSomethingWasPickedThere() {
        val f = FeatureFlags(preferredQuality = "hd1080")
        assertEquals("hd1080", PlaybackHabitsPolicy.quality(f, metered = true))
        val saving = f.copy(mobileQuality = "large")
        assertEquals("large", PlaybackHabitsPolicy.quality(saving, metered = true))
        assertEquals("hd1080", PlaybackHabitsPolicy.quality(saving, metered = false))
    }

    @Test fun qualityNamesAreReadable() {
        assertEquals("", VideoQualityPolicy.optional("evil"))
        assertEquals("large", VideoQualityPolicy.optional("large"))
        assertEquals(listOf("Auto", "360p", "480p", "720p", "1080p", "1440p", "2160p"),
            VideoQualityPolicy.choices.map(VideoQualityPolicy::label))
        assertTrue(VideoQualityPolicy.choices.all(VideoQualityPolicy::isSupported))
        assertEquals("Same as Wi-Fi", VideoQualityPolicy.label(""))
    }

    @Test fun thePageGetsTheAdaptedSettings() {
        val host = listOf(File("app/src/main/java/com/aayoutube/app/WebHost.kt"), File("src/main/java/com/aayoutube/app/WebHost.kt"))
            .first { it.isFile }.readText()
        assertTrue(host.contains("PlaybackHabits.adapt(cfg, Features.current)"))
        assertTrue(host.contains("PlaybackHabits.adapt(f.toJson(), f)"))
        assertTrue("an advertiser is not a channel", host.contains("if (it.ad || it.live) \"\" else it.artist"))
    }
}
