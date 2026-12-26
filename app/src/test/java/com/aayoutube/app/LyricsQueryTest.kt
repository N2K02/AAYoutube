package com.aayoutube.app

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class LyricsQueryTest {
    @Test fun stripsVideoDecorationsWithoutChangingSong() {
        assertEquals("Song", LyricsQuery.title("Artist - Song (Official Music Video)", "Artist"))
        assertEquals("Song", LyricsQuery.title("Song [Official Audio]", "Artist"))
        assertEquals("Song", LyricsQuery.title("Song (Lyrics)", "Artist"))
        assertEquals("Song", LyricsQuery.title("Song", "Artist"))
    }

    @Test fun channelNamesBecomeArtistNames() {
        assertEquals("Queen", LyricsQuery.artist("Queen - Topic"))
        assertEquals("Queen", LyricsQuery.artist("Queen Official"))
        assertEquals("Taylor Swift", LyricsQuery.artist("TaylorSwiftVEVO"))
        assertEquals("Kaya", LyricsQuery.artist("Kaya"))
        assertEquals("VEVO", LyricsQuery.artist("VEVO"))
        assertEquals("Song", LyricsQuery.title("Queen - Song", "Queen Official"))
    }

    @Test fun commonDecorationsAreRemoved() {
        for (extra in listOf("(Official Video HD)", "[4K Remaster]", "(Official Lyric Video)", "(feat. Somebody)", "(Remastered 2011)"))
            assertEquals(extra, "Song", LyricsQuery.title("Song $extra", "Artist"))
        assertEquals("Song (Acoustic)", LyricsQuery.title("Song (Acoustic)", "Artist"))
    }

    @Test fun uploadsByOthersAreReadFromTheTitle() {
        val other = LyricsQuery.fromTitle(Snap(id = "x", title = "Kaya - Ras Kouyon (Official Audio)", artist = "Island Label"))!!
        assertEquals("Kaya", other.artist)
        assertEquals("Ras Kouyon", other.title)
        assertNull(LyricsQuery.fromTitle(Snap(title = "Just a song", artist = "Someone")))
        assertNull("the channel already is the artist", LyricsQuery.fromTitle(Snap(title = "Kaya - Song", artist = "Kaya - Topic")))
    }

    @Test fun doesNotStripUnrelatedLabelsOrArtists() {
        assertEquals("Live at Wembley", LyricsQuery.title("Live at Wembley", "Artist"))
        assertEquals("Other - Song", LyricsQuery.title("Other - Song", "Artist"))
    }
}
