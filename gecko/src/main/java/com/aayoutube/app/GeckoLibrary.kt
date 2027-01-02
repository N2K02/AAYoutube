package com.aayoutube.app

import android.content.Context
import android.content.SharedPreferences
import androidx.compose.runtime.*
import org.json.JSONArray
import org.json.JSONObject

/** Retains the previous application's library and resume position. */
internal object GeckoLibrary {
    data class Item(val id:String,val title:String,val artist:String)
    private lateinit var prefs:SharedPreferences
    private val valid=Regex("[A-Za-z0-9_-]{11}")
    fun validId(id:String)=valid.matches(id)
    var recents by mutableStateOf(emptyList<Item>())
        private set
    var favourites by mutableStateOf(emptyList<Item>())
        private set
    var lastId by mutableStateOf("")
        private set
    var lastSeconds by mutableLongStateOf(0L)
        private set
    fun init(context:Context){
        if(::prefs.isInitialized)return
        prefs=context.applicationContext.getSharedPreferences("aay_library",Context.MODE_PRIVATE)
        recents=read("recents",30);favourites=read("favs",4096)
        lastId=prefs.getString("lastId","").orEmpty().takeIf(::validId).orEmpty()
        lastSeconds=prefs.getLong("lastPos",0L).coerceAtLeast(0L)
    }
    private fun read(key:String,limit:Int)=runCatching {
        val a=JSONArray(prefs.getString(key,"[]"))
        (0 until minOf(a.length(),4096)).mapNotNull { i ->
            val o=a.optJSONObject(i)?:return@mapNotNull null
            val id=o.optString("id")
            if(!validId(id)) null else Item(id,o.optString("title").take(200),o.optString("artist").take(200))
        }.distinctBy{it.id}.take(limit)
    }.getOrDefault(emptyList())
    private fun save(key:String,items:List<Item>){
        val a=JSONArray();items.forEach{a.put(JSONObject().put("id",it.id).put("title",it.title).put("artist",it.artist))}
        prefs.edit().putString(key,a.toString()).apply()
    }
    internal fun prepend(items:List<Item>,item:Item,limit:Int):List<Item>{
        if(!validId(item.id)||limit<=0)return items
        val flags=IntArray(items.size){if(items[it].id==item.id)1 else 0}
        val kept=runCatching{System.loadLibrary("aay_timed_text");NativeTimedTextBridge.libraryKeep(flags,limit-1)}
            .getOrNull()?.takeIf{indices->indices.all{it in items.indices && flags[it]==0} && indices.size<=limit-1 && indices.asList().zipWithNext().all{(a,b)->a<b}}
        return listOf(item)+(kept?.map{items[it]}?:items.filterNot{it.id==item.id}.take(limit-1))
    }
    fun record(id:String,title:String,artist:String,seconds:Long){
        if(!::prefs.isInitialized||!validId(id)||seconds !in 0L..604800L)return
        val item=Item(id,title.ifBlank{"YouTube video"}.take(200),artist.take(200))
        val next=prepend(recents,item,30)
        if(next!=recents){recents=next;save("recents",next);GeckoPlaybackService.instance?.libraryChanged()}
        if(lastId!=id||kotlin.math.abs(lastSeconds-seconds)>=5){
            lastId=id;lastSeconds=seconds
            prefs.edit().putString("lastId",id).putLong("lastPos",seconds).putString("lastTitle",item.title).putString("lastArtist",item.artist).apply()
        }
    }
    fun toggle(id:String,title:String,artist:String){
        if(!::prefs.isInitialized||!validId(id))return
        favourites=if(favourites.any{it.id==id})favourites.filterNot{it.id==id}
            else prepend(favourites,Item(id,title.take(200),artist.take(200)),4096)
        save("favs",favourites);GeckoPlaybackService.instance?.libraryChanged()
    }
    fun url(id:String,seconds:Long=0):String?=if(validId(id)) "https://m.youtube.com/watch?v=$id"+(if(seconds in 1L..604800L)"&t=${seconds}s" else "") else null
}
