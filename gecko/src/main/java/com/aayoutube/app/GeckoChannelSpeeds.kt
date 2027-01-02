package com.aayoutube.app

/** Original playback_habits/channelSpeeds format; bounded and deduplicated. */
internal data class GeckoChannelSpeeds(private val entries:List<Pair<String,Float>> = emptyList()){
    fun of(channel:String):Float?=key(channel)?.let{k->entries.firstOrNull{it.first==k}?.second}
    fun learned(channel:String,speed:Float,usual:Float):GeckoChannelSpeeds{
        val k=key(channel)?:return this
        if(!speed.isFinite()||speed !in .25f..2f)return this
        val others=entries.filter{it.first!=k}
        return GeckoChannelSpeeds((if(speed==usual)others else listOf(k to speed)+others).take(300))
    }
    fun encode()=entries.joinToString("\n"){"${it.second} ${it.first}"}
    companion object {
        private fun key(channel:String)=channel.lowercase(java.util.Locale.ROOT).replace(Regex("\\s+")," ").trim().take(100).takeIf{it.isNotEmpty()}
        fun decode(value:String?):GeckoChannelSpeeds=GeckoChannelSpeeds(value.orEmpty().take(100000).lineSequence().mapNotNull{line->
            val speed=line.substringBefore(' ').toFloatOrNull()?.takeIf{it.isFinite()&&it in .25f..2f}
            val k=key(line.substringAfter(' ',""))
            if(k==null||speed==null)null else k to speed
        }.distinctBy{it.first}.take(300).toList())
    }
}
