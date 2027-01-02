package com.aayoutube.app

import dev.n2k02.updater.GitHubReleaseSource
import dev.n2k02.updater.UpdateConfig
import dev.n2k02.updater.UpdateRelease
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL

/** Strict Gecko-only offer adapter for the pinned shared updater. */
internal class GeckoReleaseSource:GitHubReleaseSource(){
    override fun latest(config:UpdateConfig):UpdateRelease? {
        require(config.repository=="N2K02/AAYoutube")
        val connection=URL("https://api.github.com/repos/N2K02/AAYoutube/releases?per_page=100").openConnection() as HttpURLConnection
        try {
            connection.connectTimeout=10000
            connection.readTimeout=15000
            connection.setRequestProperty("Accept","application/vnd.github+json")
            connection.setRequestProperty("User-Agent","AAYouTube-Gecko")
            if(connection.responseCode==404) return null
            if(connection.responseCode!=200) throw IOException("Gecko release check HTTP "+connection.responseCode)
            val bytes=connection.inputStream.use{input->
                val out=java.io.ByteArrayOutputStream()
                val chunk=ByteArray(8192)
                while(true){
                    val count=input.read(chunk)
                    if(count<0) break
                    if(out.size()+count>2_000_000) throw IOException("Gecko release feed too large")
                    out.write(chunk,0,count)
                }
                out.toByteArray()
            }
            return parse(String(bytes,Charsets.UTF_8),config)
        } finally {connection.disconnect()}
    }
    companion object {
        private val stable=Regex("^gecko-v[0-9]+[.][0-9]+$")
        private val experiment=Regex("^experimental-gecko-pr-[0-9]+-run-[0-9]+$")
        private val digest=Regex("^sha256:[a-fA-F0-9]{64}$")
        private val code=Regex("(?im)^[ \\t]*Version code:[ \\t]*(\\d+)[ \\t]*$")
        internal fun parse(json:String,config:UpdateConfig):UpdateRelease? {
            require(config.repository=="N2K02/AAYoutube")
            val feed=JSONArray(json)
            if(feed.length()>100) throw IOException("too many Gecko releases")
            val offers=mutableListOf<UpdateRelease>()
            for(i in 0 until feed.length()){
                val item=feed.optJSONObject(i)?:continue
                if(item.opt("draft")!=false) continue
                val tag=item.optString("tag_name")
                val pre=item.opt("prerelease") as? Boolean?:continue
                if(pre && (!config.experimentalEnabled || !experiment.matches(tag)) || !pre && !stable.matches(tag)) continue
                val version=code.findAll(item.optString("body")).singleOrNull()?.groupValues?.get(1)?.toLongOrNull()?:continue
                if(version<=config.installedVersionCode || version<=0) continue
                val assets=item.optJSONArray("assets")?:continue
                val matching=(0 until assets.length()).mapNotNull{assets.optJSONObject(it)}.filter{
                    val name=it.optString("name")
                    (if(pre) Regex("^AAYoutube-gecko-[0-9]+[.][0-9]+-experimental[.][0-9]+[.]apk$").matches(name) else name=="AAYoutube-gecko-"+tag.removePrefix("gecko-v")+".apk") &&
                        GitHubReleaseSource.belongsToTrack(tag,name,"gecko") &&
                        it.optString("browser_download_url")=="https://github.com/N2K02/AAYoutube/releases/download/$tag/$name" &&
                        digest.matches(it.optString("digest")) && it.optLong("size")>0
                }
                val asset=matching.singleOrNull()?:continue
                val clean=JSONObject(item.toString()).put("assets",JSONArray().put(asset))
                val offer=if(pre) GitHubReleaseSource.parseExperimentalReleases(JSONArray().put(clean).toString(),config.installedVersionCode)
                    else GitHubReleaseSource.parseRelease(clean.toString(),config.installedVersionCode,repository=config.repository)
                if(offer!=null && offer.versionCode==version && offer.sha256!=null) offers.add(offer)
            }
            return offers.maxByOrNull{it.versionCode}
        }
    }
}
