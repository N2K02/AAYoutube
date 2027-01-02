package com.aayoutube.app
import org.junit.Assert.*
import org.junit.Test
class GeckoSettingsPageTest{
    @Test fun everyDestinationIsUniqueAndReachable(){
        val all=GeckoSettingsPage.sections.values.flatten()
        assertEquals(8,all.size)
        assertEquals(all.size,all.map{it.key}.distinct().size)
        assertEquals(GeckoSettingsPage.entries.filter{it!=GeckoSettingsPage.ROOT}.toSet(),all.toSet())
        all.forEach{assertEquals(it,GeckoSettingsPage.fromKey(it.key))}
        assertEquals(GeckoSettingsPage.ROOT,GeckoSettingsPage.fromKey("unknown"))
        assertEquals(GeckoSettingsPage.ROOT,GeckoSettingsPage.fromKey("Logs"))
        assertEquals(GeckoSettingsPage.BROWSER_DATA,GeckoSettingsPage.fromKey("YouTube account"))
        assertEquals("Browser data",GeckoSettingsPage.BROWSER_DATA.title)
        assertEquals(GeckoSettingsPage.ROOT,GeckoSettingsPage.fromKey(""))
        assertEquals(listOf("Playback","Tools","App"),GeckoSettingsPage.sections.keys.toList())
        assertEquals(listOf(GeckoSettingsPage.BROWSER_DATA,GeckoSettingsPage.INFO,GeckoSettingsPage.UPDATES),GeckoSettingsPage.sections["App"])
    }
}
