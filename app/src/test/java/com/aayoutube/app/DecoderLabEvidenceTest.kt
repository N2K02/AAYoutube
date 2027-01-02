package com.aayoutube.app
import org.junit.Assert.assertEquals
import org.junit.Test
class DecoderLabEvidenceTest {
    @Test fun zeroFramesRequireAdvancingSameStreamClock() {
        assertEquals("zero-video-frames", DecoderLabEvidence.classify(30000,30000,0,1.0,true))
        assertEquals("video-frames-observed", DecoderLabEvidence.classify(30000,30000,900,1.0,true))
        assertEquals("clock-stalled", DecoderLabEvidence.classify(30000,0,0,1.0,true))
        assertEquals("unknown", DecoderLabEvidence.classify(30000,30000,-1,1.0,true))
        assertEquals("unknown", DecoderLabEvidence.classify(30000,30000,0,1.0,false))
        assertEquals("unknown", DecoderLabEvidence.classify(1000,1000,0,1.0,true))
        assertEquals("unknown", DecoderLabEvidence.classify(30000,30000,0,Double.NaN,true))
        assertEquals("zero-video-frames", DecoderLabEvidence.classify(30000,15000,0,0.5,true))
    }
}
