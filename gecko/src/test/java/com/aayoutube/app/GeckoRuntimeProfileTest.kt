package com.aayoutube.app
import org.junit.Assert.*
import org.junit.Test
class GeckoRuntimeProfileTest {
    @Test fun hardwareDecodeAndBackgroundSuspensionAreExplicit() {
        assertTrue(GeckoRuntimeProfile.YAML.contains("media.hardware-video-decoding.enabled: true"))
        assertTrue(GeckoRuntimeProfile.YAML.contains("media.suspend-background-video.enabled: true"))
        assertFalse(GeckoRuntimeProfile.YAML.contains("force-enabled"))
    }
    @Test fun phoneOrCarKeepsOneSessionActive() {
        assertTrue(GeckoPolicy.sessionActive(true,false))
        assertTrue(GeckoPolicy.sessionActive(false,true))
        assertTrue(GeckoPolicy.sessionActive(true,true))
        assertFalse(GeckoPolicy.sessionActive(false,false))
    }
    @Test fun pendingAndActualPipStayVisible(){
        assertTrue(GeckoPolicy.phoneVisible(false,true,false))
        assertTrue(GeckoPolicy.phoneVisible(false,false,true))
        assertFalse(GeckoPolicy.phoneVisible(false,false,false))
    }
    @Test fun notificationSkipRoutesPreferRealTracksAndBoundedSeekFallback(){
        assertEquals(1,GeckoPolicy.skipRoute(false,true,true,true,true))
        assertEquals(2,GeckoPolicy.skipRoute(true,true,true,true,true))
        assertEquals(3,GeckoPolicy.skipRoute(false,false,false,true,true))
        assertEquals(4,GeckoPolicy.skipRoute(false,false,false,false,true))
        assertEquals(0,GeckoPolicy.skipRoute(false,false,false,false,false))
        assertTrue(GeckoPolicy.skipAvailable(false,false,false,true))
        assertFalse(GeckoPolicy.skipAvailable(false,false,false,false))
    }
    @Test fun foregroundPlaybackStartRequiresVisiblePhoneOrCar(){
        assertTrue(GeckoPolicy.canStartPlaybackService(true,false))
        assertTrue(GeckoPolicy.canStartPlaybackService(false,true))
        assertFalse(GeckoPolicy.canStartPlaybackService(false,false))
    }
}
