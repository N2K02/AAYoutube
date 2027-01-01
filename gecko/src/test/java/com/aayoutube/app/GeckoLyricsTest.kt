package com.aayoutube.app
import org.junit.Assert.*
import org.junit.Test
class GeckoLyricsTest{
    @Test fun timedParserAndClock(){
        val lines=LyricsParser.parse("[00:01.50]First\n[00:02.000]Second")
        assertEquals(listOf(LyricLine(1500,"First"),LyricLine(2000,"Second")),lines)
        assertEquals(1,LyricsParser.current(lines,2000))
        assertEquals(2000L,GeckoLyricClock("id",1000,true,1f,10).position(1010,0))
        assertEquals(1000L,GeckoLyricClock("id",1000,false,1f,10).position(1010,0))
        assertEquals(3000L,GeckoLyricClock("id",1000,true,1f,10).position(100000,0))
    }
}
