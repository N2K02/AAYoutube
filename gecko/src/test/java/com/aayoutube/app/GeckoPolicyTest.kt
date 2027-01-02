package com.aayoutube.app
import org.junit.Assert.*
import org.junit.Test
class GeckoPolicyTest {
    @Test fun visibility(){assertTrue(GeckoPolicy.visible(true,false));assertFalse(GeckoPolicy.visible(false,false));assertFalse(GeckoPolicy.visible(true,true))}
    @Test fun mediaPositionAndSeekBounds(){
        assertEquals(1250L,GeckoPolicy.milliseconds(1.25))
        assertEquals(-1L,GeckoPolicy.milliseconds(Double.POSITIVE_INFINITY))
        assertEquals(-1L,GeckoPolicy.milliseconds(-1.0))
        assertEquals(500L,GeckoPolicy.position(1.0,500))
        assertEquals(1000L,GeckoPolicy.position(1.0,-1))
        assertEquals(2f,GeckoPolicy.rate(2.0),0f)
        assertEquals(1f,GeckoPolicy.rate(Double.NaN),0f)
        assertNull(GeckoPolicy.seek(-1,1000))
        assertEquals(1000L,GeckoPolicy.seek(2000,1000)!!)
        assertEquals(2000L,GeckoPolicy.seek(2000,-1)!!)
    }
    @Test fun recoveryFlagsDoNotConflateUserPauseOrVisibility(){
        assertEquals(31,GeckoPolicy.recoveryFlags(true,true,true,true,true))
        assertEquals(23,GeckoPolicy.recoveryFlags(true,true,true,false,true))
        assertEquals(29,GeckoPolicy.recoveryFlags(true,false,true,true,true))
        assertFalse(GeckoPolicy.recover(true,true,true,true,true,4,30000))
        assertFalse(GeckoPolicy.recover(true,true,true,true,true,2,-1))
    }
    @Test fun sessionPriorityAndBackgroundOptOut(){
        for(started in listOf(false,true)) for(playing in listOf(false,true)) for(background in listOf(false,true)){
            assertEquals(started||playing,GeckoPolicy.highPriority(started,playing))
            assertEquals(!started&&playing&&!background,GeckoPolicy.pauseForVisibility(background,started,playing))
        }
    }
    @Test fun pipEligibility(){
        assertTrue(GeckoPolicy.canEnterPip(true,true,false,false,true))
        assertFalse(GeckoPolicy.canEnterPip(false,true,false,false,true))
        assertFalse(GeckoPolicy.canEnterPip(true,false,false,false,true))
        assertFalse(GeckoPolicy.canEnterPip(true,true,true,false,true))
        assertFalse(GeckoPolicy.canEnterPip(true,true,false,true,true))
        assertFalse(GeckoPolicy.canEnterPip(true,true,false,false,false))
    }
    @Test fun navigationAndPausedControls(){
        assertTrue(GeckoPolicy.allowedNavigation("https://music.youtube.com/watch?v=12345678901"))
        assertTrue(GeckoPolicy.allowedNavigation("https://accounts.google.com/"))
        for(url in listOf("http://youtube.com","https://youtube.com.evil.test","https://youtube.com@evil.test","https://youtube.com:444","https://youtube.com:443","https://user@youtube.com","javascript:alert(1)","https://youtube.com%2f.evil.test"))
            assertFalse(url,GeckoPolicy.allowedNavigation(url))
        assertEquals(300100L,GeckoPolicy.pausedDeadline(false,-1L,100L))
        assertEquals(300100L,GeckoPolicy.pausedDeadline(false,300100L,300101L))
        assertEquals(-1L,GeckoPolicy.pausedDeadline(true,300100L,300101L))
    }
    @Test fun railTimeoutAndDrag(){
        assertEquals(0L,GeckoPolicy.menuTimeoutMs(0));assertEquals(3000L,GeckoPolicy.menuTimeoutMs(99))
        assertEquals(5000L,GeckoPolicy.menuTimeoutMs(5))
        assertEquals(.5f,GeckoPolicy.railPosition(Float.NaN),0f)
        assertEquals(1f,GeckoPolicy.dragRail(.5f,100f,100f),0f)
        assertEquals(0f,GeckoPolicy.dragRail(.5f,-100f,100f),0f)
        assertEquals(.5f,GeckoPolicy.dragRail(.5f,10f,0f),0f)
        assertTrue(GeckoPolicy.transportReady(true,true,false))
        assertFalse(GeckoPolicy.transportReady(true,false,false))
        assertFalse(GeckoPolicy.transportReady(true,true,true))
    }
    @Test fun songDoesNotReduceVisibleOrUnverifiedVideo(){
        assertFalse(GeckoPolicy.songReduction(true,true,true,false,true,9000))
        assertFalse(GeckoPolicy.songReduction(true,true,true,true,false,9000))
        assertFalse(GeckoPolicy.songReduction(true,true,true,true,true,7999))
        assertFalse(GeckoPolicy.songReduction(false,true,true,true,true,9000))
    }
    @Test fun floatingMenuOnEveryBrowserPage(){
        // Home, search, accounts and videos all use the same browser tab.
        // No video id, media session or extension message is needed.
        for(started in listOf(false,true)) for(settings in listOf(false,true)) for(pip in listOf(false,true)){
            assertEquals(started&&!settings&&!pip,GeckoPolicy.floatingMenuAllowed(started,settings,pip))
        }
        assertTrue(GeckoPolicy.floatingMenuAllowed(true,false,false))
        assertFalse(GeckoPolicy.floatingMenuAllowed(true,true,false))
        assertFalse(GeckoPolicy.floatingMenuAllowed(true,false,true))
    }
    @Test fun pageLoadStallRequiresNoProgress(){
        assertFalse(GeckoPolicy.loadStalled(false,60000));assertFalse(GeckoPolicy.loadStalled(true,19999));assertFalse(GeckoPolicy.loadStalled(true,-1));assertTrue(GeckoPolicy.loadStalled(true,20000))
    }
    @Test fun youtubeAndAuthenticationAreSeparate(){
        assertTrue(GeckoPolicy.youtubePage("https://m.youtube.com/watch?v=12345678901"))
        assertTrue(GeckoPolicy.authenticationPage("https://accounts.google.com/ServiceLogin"))
        assertTrue(GeckoPolicy.authenticationPage("https://accounts.youtube.com/"))
        assertTrue(GeckoPolicy.allowedPopup("https://accounts.google.com/","https://m.youtube.com/",true,false))
        assertTrue(GeckoPolicy.allowedPopup("https://consent.google.com/","https://accounts.google.com/",false,true))
        assertFalse(GeckoPolicy.allowedPopup("https://accounts.google.com/","https://evil.example/",true,false))
        assertFalse(GeckoPolicy.allowedPopup("https://accounts.google.com/","https://m.youtube.com/",false,false))
        assertFalse(GeckoPolicy.allowedPopup("https://example.com/video","https://m.youtube.com/",true,false))
        assertFalse(GeckoPolicy.youtubePage("https://accounts.google.com/"))
        assertFalse(GeckoPolicy.allowedExtension("https://accounts.google.com/",true))
        assertFalse(GeckoPolicy.allowedExtension("https://m.youtube.com/",false))
        assertFalse(GeckoPolicy.allowedExtension("https://youtube.com.evil.example/",true))
        assertTrue(GeckoPolicy.allowedExtension("https://www.youtube.com/",true))
    }
    @Test fun accountRoutesNeverBecomePlaybackOrExternalEntryPoints(){
        for(url in listOf("https://accounts.google.com/","https://consent.youtube.com/","https://www.youtube.com/signin?next=%2F","https://m.youtube.com/logout/")){
            assertTrue(GeckoPolicy.allowedNavigation(url))
            assertTrue(GeckoPolicy.authenticationPage(url))
            assertFalse(GeckoPolicy.playbackPage(url))
            assertFalse(GeckoPolicy.allowedExternalIntent(url))
            assertFalse(GeckoPolicy.allowedExtension(url,true))
        }
        assertTrue(GeckoPolicy.allowedExternalIntent("https://www.youtube.com/watch?v=12345678901"))
        assertFalse(GeckoPolicy.allowedExternalIntent("https://example.org/"))
        assertTrue(GeckoPolicy.allowPlayback(true,false))
        assertFalse(GeckoPolicy.allowPlayback(false,false))
        assertFalse(GeckoPolicy.allowPlayback(true,true))
        assertFalse(GeckoPolicy.allowPlayback(false,true))
    }
    @Test fun proof(){
        assertEquals("zero-browser-frames-unverified",GeckoPolicy.evidence(30000,30000,0,1.0,true,false))
        assertEquals("zero-frames-observed",GeckoPolicy.evidence(30000,30000,0,1.0,true))
        assertEquals("frames-observed",GeckoPolicy.evidence(30000,30000,900,1.0,true))
        assertEquals("clock-stalled",GeckoPolicy.evidence(30000,0,0,1.0,true))
        assertEquals("unknown",GeckoPolicy.evidence(30000,30000,-1,1.0,true))
        assertEquals("unknown",GeckoPolicy.evidence(30000,30000,0,1.0,false))
    }
    @Test fun audioOnlySuspendPolicy(){
        // Suspend video when car is shown but phone is not visible
        assertTrue(GeckoPolicy.audioOnlySuspend(carShown=true,phoneVisible=false,playing=true))
        // Don't suspend when phone is also visible (user might be watching)
        assertFalse(GeckoPolicy.audioOnlySuspend(carShown=true,phoneVisible=true,playing=true))
        // Don't suspend when not playing
        assertFalse(GeckoPolicy.audioOnlySuspend(carShown=true,phoneVisible=false,playing=false))
        // Don't suspend when car is not shown
        assertFalse(GeckoPolicy.audioOnlySuspend(carShown=false,phoneVisible=false,playing=true))
    }
}
