package com.aayoutube.app
import android.content.Context
import android.os.SystemClock
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONArray
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

internal data class GeckoLyricTrack(val id:String,val title:String,val artist:String,val durMs:Long,val live:Boolean=false,val ad:Boolean=false)
internal data class GeckoLyricClock(val id:String="",val posMs:Long=0,val playing:Boolean=false,val rate:Float=1f,val at:Long=0){
    fun position(now:Long,offset:Long):Long {
        val age=(now-at).coerceIn(0L,2000L)
        return (posMs+(if(playing)(age*rate).toLong() else 0L)+offset).coerceAtLeast(0L)
    }
}
internal object LyricsPrefs {
    var enabled by mutableStateOf(true);private set
    var shown by mutableStateOf(true);private set
    var revision by mutableIntStateOf(0);private set
    var openedVideo by mutableStateOf("");private set
    fun toggleVideo(context:Context,id:String){
        if(!enabled||!GeckoLibrary.validId(id))return
        val opening=openedVideo!=id||!shown
        openedVideo=if(opening)id else "";set(context,"show",opening)
    }
    fun closeVideo(){openedVideo=""}
    fun init(context:Context){val p=context.getSharedPreferences("lyrics",0);enabled=p.getBoolean("enabled",true);shown=p.getBoolean("show",true)}
    fun set(context:Context,key:String,value:Boolean){
        context.getSharedPreferences("lyrics",0).edit().putBoolean(key,value).apply()
        if(key=="enabled")enabled=value else if(key=="show")shown=value
    }
    fun providersChanged(){revision++}
}

internal object LyricsLookup {
    suspend fun fetch(snap: GeckoLyricTrack): Pair<List<LyricLine>, String?> = withContext(Dispatchers.IO) {
        if (snap.title.isBlank() || snap.live || snap.ad) return@withContext emptyList<LyricLine>() to null
        try {
            val query = URLEncoder.encode((snap.title + " " + snap.artist).trim(), "UTF-8")
            val conn = (URL("https://lrclib.net/api/search?q=$query").openConnection() as HttpURLConnection)
            conn.connectTimeout = 7000
            conn.readTimeout = 7000
            conn.setRequestProperty("User-Agent", "AAYoutube/lyrics (https://github.com/N2K02/AAYoutube)")
            try {
                if (conn.responseCode !in 200..299) return@withContext emptyList<LyricLine>() to null
                val arr = JSONArray(conn.inputStream.bufferedReader().use { reader ->
                    val out=StringBuilder();val chunk=CharArray(4096)
                    while(out.length<=512000){val n=reader.read(chunk);if(n<0)break;out.append(chunk,0,n)}
                    if(out.length>512000)return@withContext emptyList<LyricLine>() to null
                    out.toString()
                })
                val normalized = snap.title.lowercase().trim()
                var plainFallback: String? = null
                for (i in 0 until arr.length().coerceAtMost(20)) {
                    val item = arr.getJSONObject(i)
                    val name = item.optString("trackName").lowercase().trim()
                    if (name != normalized) continue
                    val candidateDuration = item.optDouble("duration", 0.0)
                    if (snap.durMs > 0L && candidateDuration > 0 &&
                        kotlin.math.abs(candidateDuration * 1000.0 - snap.durMs) > 12_000) continue
                    val candidateArtist = item.optString("artistName").trim()
                    if (snap.artist.isNotBlank() && candidateArtist.isNotBlank() &&
                        !candidateArtist.contains(snap.artist, true) &&
                        !snap.artist.contains(candidateArtist, true)) continue
                    val synced = item.optString("syncedLyrics")
                    if (synced.isNotBlank() && synced != "null") {
                        val lines = LyricsParser.parse(synced)
                        if (lines.isNotEmpty()) return@withContext lines to null
                    }
                    val plain = item.optString("plainLyrics")
                    if (plain.isNotBlank() && plain != "null" && plainFallback == null) plainFallback = plain
                }
                emptyList<LyricLine>() to plainFallback
            } finally { conn.disconnect() }
        } catch (cancelled:kotlinx.coroutines.CancellationException) { throw cancelled } catch (_: Exception) { emptyList<LyricLine>() to null }
    }
}

@Composable
internal fun GeckoLyricsPanel(){
    val context=LocalContext.current
    val prefs=context.getSharedPreferences("lyrics",0)
    dev.n2k02.theme.N2K02SettingsGroup("Lyrics overlay"){
        dev.n2k02.theme.N2K02SettingsToggleRow(title="Enable lyrics",subtitle="Query enabled providers for the current track.",checked=LyricsPrefs.enabled,onCheckedChange={LyricsPrefs.set(context,"enabled",it)})
        dev.n2k02.theme.N2K02SettingsDivider()
        dev.n2k02.theme.N2K02SettingsToggleRow(title="Show lyrics overlay",subtitle="Display lyrics over the video when opened from the floating menu.",checked=LyricsPrefs.shown,enabled=LyricsPrefs.enabled,onCheckedChange={LyricsPrefs.set(context,"show",it)})
    }
    val order=remember(LyricsPrefs.revision){prefs.getString("providers",LyricsProviders.ORDER).orEmpty().split(",").mapNotNull{id->LyricsProvider.entries.firstOrNull{it.name==id}}.distinct()}
    dev.n2k02.theme.N2K02SettingsGroup("Providers · priority order"){
        for((index,provider) in order.withIndex()){
            if(index>0)dev.n2k02.theme.N2K02SettingsDivider()
            Row(Modifier.fillMaxWidth().padding(horizontal=12.dp,vertical=4.dp),verticalAlignment=Alignment.CenterVertically){
                Text(provider.title,modifier=Modifier.weight(1f),style=MaterialTheme.typography.bodyLarge)
                IconButton(enabled=index>0,onClick={LyricsProviders.reorder(context,provider,-1)}){Icon(Icons.Filled.KeyboardArrowUp,"Move ${provider.title} up")}
                IconButton(enabled=index<order.lastIndex,onClick={LyricsProviders.reorder(context,provider,1)}){Icon(Icons.Filled.KeyboardArrowDown,"Move ${provider.title} down")}
                val checked=remember(provider,LyricsPrefs.revision){prefs.getBoolean("provider_"+provider.name,provider!=LyricsProvider.NETEASE)}
                Switch(checked,onCheckedChange={prefs.edit().putBoolean("provider_"+provider.name,it).apply();LyricsPrefs.providersChanged()},enabled=LyricsPrefs.enabled)
            }
        }
    }
}

@Composable
internal fun GeckoLyricsOverlay(modifier:Modifier=Modifier){
    if(!LyricsPrefs.enabled||!LyricsPrefs.shown)return
    val id=GeckoHost.videoId
    val track=GeckoHost.lyricTrack
    if(id.isEmpty()||LyricsPrefs.openedVideo!=id||track==null||track.id!=id||track.ad||track.live)return
    val context=LocalContext.current
    var result by remember(track,LyricsPrefs.revision){mutableStateOf<Pair<List<LyricLine>,String?>>(emptyList<LyricLine>() to null)}
    LaunchedEffect(track,LyricsPrefs.revision){
        result=withTimeoutOrNull(40000){LyricsProviders.fetch(context,track)}?: (emptyList<LyricLine>() to null)
    }
    val lines=result.first
    val plain=result.second
    if(lines.isEmpty()&&plain.isNullOrBlank())return
    val prefs=context.getSharedPreferences("lyrics",0)
    var offset by remember {mutableLongStateOf(prefs.getFloat("sync_offset_ms",0f).toLong().coerceIn(-30000L,30000L))}
    var active by remember(lines){mutableIntStateOf(-1)}
    LaunchedEffect(id,lines,offset){
        while(lines.isNotEmpty()){
            val clock=GeckoHost.lyricClock
            active=if(clock.id==id)LyricsParser.current(lines,clock.position(SystemClock.elapsedRealtime(),offset)) else -1
            delay(200)
        }
    }
    var expanded by remember{mutableStateOf(false)}
    Surface(modifier=modifier.fillMaxWidth().padding(8.dp),shape=MaterialTheme.shapes.medium,color=MaterialTheme.colorScheme.surface.copy(alpha=.88f)){
        Column(Modifier.padding(8.dp)){
            Row(verticalAlignment=Alignment.CenterVertically){
                Text(if(lines.isNotEmpty())"Lyrics" else "Plain lyrics",modifier=Modifier.weight(1f),style=MaterialTheme.typography.labelMedium)
                TextButton(onClick={expanded=!expanded}){Text(if(expanded)"Less" else "More")}
                TextButton(onClick={LyricsPrefs.closeVideo();LyricsPrefs.set(context,"show",false)}){Text("Hide")}
            }
            if(lines.isNotEmpty())Text(lines.getOrNull(active)?.text.orEmpty(),style=MaterialTheme.typography.bodyLarge)
            else Text(plain.orEmpty().lineSequence().firstOrNull().orEmpty())
            if(expanded){
                if(lines.isNotEmpty())Row{
                    TextButton(onClick={offset=(offset-500).coerceAtLeast(-30000);prefs.edit().putFloat("sync_offset_ms",offset.toFloat()).apply()}){Text("−0.5s")}
                    Text("${offset/1000.0}s",modifier=Modifier.align(Alignment.CenterVertically))
                    TextButton(onClick={offset=(offset+500).coerceAtMost(30000);prefs.edit().putFloat("sync_offset_ms",offset.toFloat()).apply()}){Text("+0.5s")}
                }
                Text(if(lines.isNotEmpty())lines.joinToString("\n"){it.text} else plain.orEmpty(),modifier=Modifier.heightIn(max=180.dp).verticalScroll(rememberScrollState()))
            }
        }
    }
}
