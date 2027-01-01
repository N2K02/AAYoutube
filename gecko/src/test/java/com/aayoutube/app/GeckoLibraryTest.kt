package com.aayoutube.app
import org.junit.Assert.*
import org.junit.Test
class GeckoLibraryTest {
    @Test fun validSavedLinksAndDeduplication(){
        val a=GeckoLibrary.Item("abcdefghijk","A","");val b=GeckoLibrary.Item("12345678901","B","")
        assertEquals(listOf(a,b),GeckoLibrary.prepend(listOf(b,a),a,2))
        assertEquals(listOf(a),GeckoLibrary.prepend(listOf(b,a),a,1))
        assertEquals("https://m.youtube.com/watch?v=abcdefghijk&t=45s",GeckoLibrary.url(a.id,45))
        assertNull(GeckoLibrary.url("bad&id=x"))
        assertNull(GeckoSleep.duration(0));assertNull(GeckoSleep.duration(1441));assertEquals(86400000L,GeckoSleep.duration(1440))
        assertEquals("https://youtu.be/abcdefghijk",YouTubeSharedLink.find("Song: https://youtu.be/abcdefghijk"))
    }
}
