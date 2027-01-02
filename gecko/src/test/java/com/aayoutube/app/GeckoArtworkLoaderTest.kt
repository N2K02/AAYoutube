package com.aayoutube.app

import org.junit.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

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
        assertTrue(GeckoArtworkLoader.allowedUrl("https://i.ytimg.com/vi/abc/hqdefault.jpg"))
    }

    @Test
    fun `allowedUrl accepts ggpht`() {
        assertTrue(GeckoArtworkLoader.allowedUrl("https://lh3.ggpht.com/abc/photo.jpg"))
    }

    @Test
    fun `allowedUrl accepts googleusercontent`() {
        assertTrue(GeckoArtworkLoader.allowedUrl("https://lh3.googleusercontent.com/abc"))
    }

    @Test
    fun `allowedUrl rejects unknown hosts`() {
        assertFalse(GeckoArtworkLoader.allowedUrl("https://evil.com/image.jpg"))
        assertFalse(GeckoArtworkLoader.allowedUrl("https://notytimg.com/vi/abc/hq.jpg"))
    }

    @Test
    fun `allowedUrl rejects non-https`() {
        assertFalse(GeckoArtworkLoader.allowedUrl("http://i.ytimg.com/vi/abc/hqdefault.jpg"))
    }

    @Test
    fun `allowedUrl handles null and blank`() {
        assertFalse(GeckoArtworkLoader.allowedUrl(""))
        assertFalse(GeckoArtworkLoader.allowedUrl("   "))
    }

    @Test
    fun `bitmapFor returns null for unknown url`() {
        val loader = GeckoArtworkLoader(width = 320) {}
        assertEquals(null, loader.bitmapFor("https://i.ytimg.com/vi/unknown/hq.jpg"))
        loader.shutdown()
    }
}
