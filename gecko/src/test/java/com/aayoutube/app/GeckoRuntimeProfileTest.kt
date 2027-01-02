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
}
