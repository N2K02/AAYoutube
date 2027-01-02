package com.aayoutube.app

import org.json.JSONObject

internal data class DecodedStateReport(val report: Snap, val qualityReloadMs: Long)

/** Canonical larger WebView metadata reports use a single bounded Rust scan.
 * This never changes renderer ownership, navigation, commands or media access.
 * All other forms retain Android JSONObject parsing/coercion exactly. */
internal object StateReportParser {
    fun decode(json: String): DecodedStateReport? =
        (if (json.length >= 512) native(json) else null) ?: managed(json)

    fun native(json: String): DecodedStateReport? {
        if(json.length !in 1..65_536 || !NativeTimedText.available()) return null
        val fields=try {NativeTimedTextBridge.playerState(json)}
            catch(_:LinkageError){null}catch(_:SecurityException){null}?:return null
        return unpack(json,fields)
    }

    internal fun unpack(json:String, fields:LongArray): DecodedStateReport? {
        if(fields.size !in 11..131||fields[5] !in 0L..511L||fields[10] !in 0L..40L||
            fields.size!=11+3*fields[10].toInt())return null
        fun validSpan(x:Long):Boolean{
            if(x==-1L)return true
            val a=x ushr 32;val b=x and 0xffffffffL
            return a<=b&&b<=json.length
        }
        for(i in fields.indices)if(i!=5&&i!=10&&!validSpan(fields[i]))return null
        fun text(i:Int):String{
            val x=fields[i];return if(x==-1L)"" else json.substring((x ushr 32).toInt(),x.toInt())
        }
        fun number(i:Int,default:Double):Double? =
            if(fields[i]==-1L)default else text(i).toDoubleOrNull()?.takeIf{it.isFinite()}
        val pos=number(6,0.0)?:return null
        val dur=number(7,0.0)?:return null
        val rate=number(8,1.0)?:return null
        val quality = if(fields[9]==-1L)0L else {
            val value=text(9)
            value.toLongOrNull() ?:return null
        }
        val queue=ArrayList<QItem>(fields[10].toInt())
        for(i in 11 until fields.size step 3){
            val id=text(i)
            if(id.isNotEmpty())queue.add(QItem(id,text(i+1),text(i+2)))
        }
        fun flag(i:Int)=fields[5] and (1L shl i)!=0L
        return DecodedStateReport(Snap(
            id=text(0),title=text(1),artist=text(2),art=text(3),follow=text(4),
            playing=flag(0),userPaused=flag(1),buffering=flag(2),stuck=flag(3),ended=flag(4),
            live=flag(5),ad=flag(6),canNext=flag(7),canPrev=flag(8),
            posMs=(pos*1000).toLong(),durMs=(dur*1000).toLong(),rate=rate.toFloat(),queue=queue
        ),quality.coerceIn(0L,OtherMediaHoldPolicy.QUALITY_RELOAD_MAX_MS))
    }

    fun managed(json: String): DecodedStateReport? = runCatching {
        val o=JSONObject(json)
        DecodedStateReport(Snap(
            id=o.optString("id"),title=o.optString("title"),artist=o.optString("artist"),art=o.optString("art"),
            playing=o.optBoolean("playing"),userPaused=o.optBoolean("userPaused"),buffering=o.optBoolean("buffering"),
            stuck=o.optBoolean("stuck"),ended=o.optBoolean("ended"),follow=o.optString("follow"),
            live=o.optBoolean("live"),ad=o.optBoolean("ad"),posMs=(o.optDouble("pos",0.0)*1000).toLong(),
            durMs=(o.optDouble("dur",0.0)*1000).toLong(),rate=o.optDouble("rate",1.0).toFloat(),
            canNext=o.optBoolean("next"),canPrev=o.optBoolean("prev"),
            queue=o.optJSONArray("queue")?.let { a ->
                (0 until minOf(a.length(),40)).mapNotNull { i ->
                    a.optJSONObject(i)?.let { q -> QItem(q.optString("id"),q.optString("t"),q.optString("a")) }
                }.filter{it.id.isNotEmpty()}
            }.orEmpty()
        ),o.optLong("qualityReloadMs").coerceIn(0L,OtherMediaHoldPolicy.QUALITY_RELOAD_MAX_MS))
    }.getOrNull()

    fun verified():Boolean {
        val fixture="""{"id":"synthetic","title":"Café 🧪","playing":true,"buffering":false,"pos":12.25,"dur":60,"rate":1.25,"qualityReloadMs":500,"queue":["""+
            (0..45).joinToString(","){"""{"id":"fixture-$it","t":"Example $it","a":"Synthetic"}"""}+"]}"
        val native=native(fixture)?:return false
        return native==managed(fixture)&&native==decode(fixture)&&native.report.queue.size==40
    }
}
