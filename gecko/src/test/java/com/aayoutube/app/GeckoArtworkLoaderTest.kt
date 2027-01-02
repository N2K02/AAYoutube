package com.aayoutube.app

import org.junit.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

class GeckoArtworkLoaderTest {

    @Test
    fun `urlFor produces ytimg URL`() {
        val url = GeckoArtworkLoader.urlFor("dQw4w9WgXcQ")
        assertEquals("https://i.ytimg.com/vi/dQw4w9WgXcQ/hqdefault.jpg", url)
    }

    @Test
    fun `urlFor returns empty for blank id`() {
        assertEquals("", GeckoArtworkLoader.urlFor(""))
        assertEquals("", GeckoArtworkLoader.urlFor("  "))
    }

    @Test
    fun `allowedUrl accepts ytimg`() {
        assertEquals("https://i.ytimg.com/vi/abc/hqdefault.jpg", GeckoArtworkLoader.allowedUrl("https://i.ytimg.com/vi/abc/hqdefault.jpg"))
    }

    @Test
    fun `allowedUrl accepts ggpht`() {
        assertEquals("https://lh3.ggpht.com/abc/photo.jpg", GeckoArtworkLoader.allowedUrl("https://lh3.ggpht.com/abc/photo.jpg"))
    }

    @Test
    fun `allowedUrl accepts googleusercontent`() {
        assertEquals("https://lh3.googleusercontent.com/abc", GeckoArtworkLoader.allowedUrl("https://lh3.googleusercontent.com/abc"))
    }

    @Test
    fun `allowedUrl rejects unknown hosts`() {
        assertEquals("", GeckoArtworkLoader.allowedUrl("https://evil.com/image.jpg"))
        assertEquals("", GeckoArtworkLoader.allowedUrl("https://notytimg.com/vi/abc/hq.jpg"))
    }

    @Test
    fun `allowedUrl rejects non-https`() {
        assertEquals("", GeckoArtworkLoader.allowedUrl("http://i.ytimg.com/vi/abc/hqdefault.jpg"))
    }

    @Test
    fun `allowedUrl handles empty and blank`() {
        assertEquals("", GeckoArtworkLoader.allowedUrl(""))
        assertEquals("", GeckoArtworkLoader.allowedUrl("   "))
    }

    @Test
    fun `allowedUrl rejects credentials alternate ports fragments and suffix lookalikes`() {
        for (url in listOf(
            "https://user@i.ytimg.com/a",
            "https://i.ytimg.com:8443/a",
            "https://i.ytimg.com/a#fragment",
            "https://i.ytimg.com.evil.example/a",
            "https://evil-ytimg.com/a",
        )) assertEquals("", GeckoArtworkLoader.allowedUrl(url))
    }

    @Test
    fun `urlFor rejects malformed ids`() {
        for (id in listOf("short", "abcdefghij/", "abcdefghijkl"))
            assertEquals("", GeckoArtworkLoader.urlFor(id))
    }
}

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], manifest = Config.NONE)
class GeckoArtworkLoaderLifecycleTest {
    @Test
    fun `bitmapFor returns null for unknown url`() {
        val loader = GeckoArtworkLoader(width = 320) {}
        try {
            assertNull(loader.bitmapFor("https://i.ytimg.com/vi/unknown/hq.jpg"))
        } finally {
            loader.shutdown()
        }
    }
}
