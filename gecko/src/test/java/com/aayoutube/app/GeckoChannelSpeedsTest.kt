package com.aayoutube.app
import org.junit.Assert.*
import org.junit.Test
class GeckoChannelSpeedsTest {
    @Test fun oldPreferencesRoundTrip(){
        val s=GeckoChannelSpeeds.decode("1.5 Example Channel\n0.75 Music\nNaN Bad\n1.0 example channel")
        assertEquals(1.5f,s.of(" EXAMPLE   Channel ")!!,0f)
        assertEquals(.75f,s.of("music")!!,0f)
        assertNull(s.of("Bad"))
        assertEquals(s,GeckoChannelSpeeds.decode(s.encode()))
        assertNull(s.learned("example channel",1f,1f).of("example channel"))
    }
    @Test fun boundedHistory(){
        var s=GeckoChannelSpeeds()
        repeat(310){s=s.learned("channel $it",1.5f,1f)}
        assertNull(s.of("channel 0"))
        assertEquals(1.5f,s.of("channel 309")!!,0f)
        assertEquals(300,s.encode().lines().size)
    }
}
