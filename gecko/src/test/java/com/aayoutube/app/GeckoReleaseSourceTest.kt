package com.aayoutube.app
import dev.n2k02.updater.UpdateConfig
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
class GeckoReleaseSourceTest {
    private fun config(experimental:Boolean=true)=UpdateConfig("N2K02/AAYoutube","com.aayoutube.app",100,experimental)
    private fun item(tag:String="experimental-gecko-pr-74-run-1",name:String="AAYoutube-gecko-10.5-experimental.1.apk",pre:Boolean=true,hash:String="sha256:"+"a".repeat(64),url:String="https://github.com/N2K02/AAYoutube/releases/download/$tag/$name",version:String="101")=
        JSONObject().put("tag_name",tag).put("draft",false).put("prerelease",pre).put("body","Version code: $version")
            .put("assets",JSONArray().put(JSONObject().put("name",name).put("digest",hash).put("size",10).put("browser_download_url",url)))
    private fun feed(vararg items:JSONObject)=JSONArray(items.toList()).toString()
    @Test fun onlyExactGeckoOffers(){
        assertEquals(101L,GeckoReleaseSource.parse(feed(item()),config())?.versionCode)
        assertNull(GeckoReleaseSource.parse(feed(item()),config(false)))
        assertNull(GeckoReleaseSource.parse(feed(item(tag="experimental-pr-74-run-1")),config()))
        assertNull(GeckoReleaseSource.parse(feed(item(name="AAYoutube-10.5-experimental.1.apk")),config()))
        assertNull(GeckoReleaseSource.parse(feed(item(hash="")),config()))
        assertNull(GeckoReleaseSource.parse(feed(item(name="AAYoutube-gecko-wrong.apk")),config()))
        assertNull(GeckoReleaseSource.parse(feed(item(tag="gecko-v10.5",name="AAYoutube-gecko-10.6.apk",pre=false)),config()))
        assertNull(GeckoReleaseSource.parse(feed(item(url="https://example.com/test.apk")),config()))
        assertNull(GeckoReleaseSource.parse(feed(item(version="100")),config()))
        assertNull(GeckoReleaseSource.parse(feed(item(version="101\nVersion code: 102")),config()))
        assertEquals(101L,GeckoReleaseSource.parse(feed(item(tag="gecko-v10.5",name="AAYoutube-gecko-10.5.apk",pre=false)),config(false))?.versionCode)
    }
}
