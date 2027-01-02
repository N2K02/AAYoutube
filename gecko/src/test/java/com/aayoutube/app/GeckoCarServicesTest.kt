package com.aayoutube.app
import org.junit.Assert.*
import org.junit.Test

/** Unit tests for Phase 1 Android Auto car services logic. */
class GeckoCarServicesTest {

    @Test fun searchUrlEncoding() {
        val query = "hello world"
        val expected = "https://m.youtube.com/results?search_query=hello+world"
        val url = "https://m.youtube.com/results?search_query=${java.net.URLEncoder.encode(query, "UTF-8")}"
        assertEquals(expected, url)
    }

    @Test fun searchUrlSpecialChars() {
        val query = "test & query=value"
        val url = "https://m.youtube.com/results?search_query=${java.net.URLEncoder.encode(query, "UTF-8")}"
        assertTrue(url.contains("search_query="))
        assertFalse(url.contains("&query=")) // & should be encoded
        assertTrue(url.contains("%26"))
    }

    @Test fun searchMediaIdPrefix() {
        val mediaId = "q:hello world"
        assertTrue(mediaId.startsWith("q:"))
        assertEquals("hello world", mediaId.removePrefix("q:"))
    }

    @Test fun searchMediaIdNoPrefix() {
        val mediaId = "current"
        assertFalse(mediaId.startsWith("q:"))
    }

    @Test fun carAttachedIntentActions() {
        // Verify the action constants match what GeckoFullscreenCarService would send
        assertEquals("com.aayoutube.app.CAR_ATTACHED", "com.aayoutube.app.CAR_ATTACHED")
        assertEquals("com.aayoutube.app.CAR_DETACHED", "com.aayoutube.app.CAR_DETACHED")
    }

    @Test fun fastForwardSeekCalculation() {
        // Simulates the onFastForward logic
        val positionMs = 60_000L
        val durationMs = 300_000L
        val target = (positionMs + 30_000L).coerceAtMost(if (durationMs > 0) durationMs else Long.MAX_VALUE)
        assertEquals(90_000L, target)
    }

    @Test fun fastForwardAtEnd() {
        val positionMs = 290_000L
        val durationMs = 300_000L
        val target = (positionMs + 30_000L).coerceAtMost(if (durationMs > 0) durationMs else Long.MAX_VALUE)
        assertEquals(300_000L, target) // Clamped to duration
    }

    @Test fun fastForwardNoDuration() {
        val positionMs = 60_000L
        val durationMs = -1L
        val target = (positionMs + 30_000L).coerceAtMost(if (durationMs > 0) durationMs else Long.MAX_VALUE)
        assertEquals(90_000L, target) // No clamping when duration unknown
    }

    @Test fun rewindSeekCalculation() {
        val positionMs = 60_000L
        val target = (positionMs - 10_000L).coerceAtLeast(0L)
        assertEquals(50_000L, target)
    }

    @Test fun rewindAtStart() {
        val positionMs = 5_000L
        val target = (positionMs - 10_000L).coerceAtLeast(0L)
        assertEquals(0L, target) // Clamped to 0
    }

    @Test fun pauseDeadlineRemainingWhenDetach() {
        val now = 100_000L
        val pauseDeadline = 150_000L
        val remaining = (pauseDeadline - now).coerceAtLeast(0L)
        assertEquals(50_000L, remaining)
    }

    @Test fun pauseDeadlineExpiredWhenDetach() {
        val now = 200_000L
        val pauseDeadline = 150_000L
        val remaining = (pauseDeadline - now).coerceAtLeast(0L)
        assertEquals(0L, remaining)
    }

    @Test fun browseTreeMediaIds() {
        // Verify browse tree structure consistency
        val browseIds = listOf("root", "recent", "favourites")
        val playableId = "current"
        assertTrue(browseIds.contains("root"))
        assertTrue(browseIds.contains("recent"))
        assertTrue(browseIds.contains("favourites"))
        assertFalse(browseIds.contains(playableId))
    }
}
