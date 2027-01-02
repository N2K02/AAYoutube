package com.aayoutube.app
import org.junit.Assert.*
import org.junit.Test
class GeckoBrowseSessionTest {
    @Test fun videoRoutesAreKeptOutOfTheBrowseSession(){
        listOf("https://m.youtube.com/watch?v=abcdefghijk","https://www.youtube.com/shorts/abcdefghijk","https://youtu.be/abcdefghijk","https://www.youtube.com/live/abcdefghijk","https://www.youtube.com/embed/abcdefghijk").forEach{assertTrue(it,GeckoPolicy.browseVideo(it))}
    }
    @Test fun normalBrowsingAndUntrustedOriginsDoNotReplacePlayback(){
        listOf("https://m.youtube.com/","https://m.youtube.com/results?search_query=test","https://m.youtube.com/playlist?list=example","https://accounts.google.com/watch","https://www.youtube.com.evil.example/watch","http://m.youtube.com/watch","https://m.youtube.com/signin").forEach{assertFalse(it,GeckoPolicy.browseVideo(it))}
        assertFalse(GeckoPolicy.browseVideo(null))
    }
}
