package com.aayoutube.app
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext

@Composable
internal fun GeckoLibraryPanel(open:(String,Long)->Unit){
    val context=LocalContext.current
    val prefs=remember(context){context.getSharedPreferences("aay_features",android.content.Context.MODE_PRIVATE)}
    var resume by remember {mutableStateOf(prefs.getBoolean("resumeLastPage",false))}
    Text("Library",style=MaterialTheme.typography.titleMedium)
    dev.n2k02.theme.N2K02SettingsToggleRow(title="Resume last video",subtitle="Open the last saved playback position at startup.",checked=resume,onCheckedChange={resume=it;prefs.edit().putBoolean("resumeLastPage",it).apply()})
    if(GeckoLibrary.lastId.isNotEmpty())TextButton(onClick={open(GeckoLibrary.lastId,GeckoLibrary.lastSeconds)}){Text("Resume last video")}
    var expanded by remember {mutableStateOf("")}
    for((key,label,items) in listOf(Triple("recent","Recently played",GeckoLibrary.recents),Triple("favs","Favourites",GeckoLibrary.favourites))){
        TextButton(onClick={expanded=if(expanded==key)"" else key}){Text("$label (${items.size})")}
        if(expanded==key)items.forEach{item->TextButton(onClick={open(item.id,0)},modifier=Modifier.fillMaxWidth()){Text(item.title.ifBlank{"YouTube video"})}}
    }
}

@Composable
internal fun GeckoSleepPanel(){
    val context=LocalContext.current
    val prefs=remember(context){context.getSharedPreferences("sleep_timer_settings",android.content.Context.MODE_PRIVATE)}
    var minutes by remember {mutableStateOf(if(prefs.getBoolean("duration_hours",false))(prefs.getLong("duration_amount",1)*60).coerceIn(1,1440).toString() else prefs.getLong("duration_amount",15).coerceIn(1,1440).toString())}
    Text("Sleep timer",style=MaterialTheme.typography.titleMedium)
    OutlinedTextField(minutes,{if(it.length<=4&&it.all(Char::isDigit))minutes=it},label={Text("Minutes (1–1440)")},singleLine=true,modifier=Modifier.fillMaxWidth())
    if(GeckoSleep.minutesLeft>0)Text("Stops in ${GeckoSleep.minutesLeft} min")
    Row {
        Button(enabled=minutes.toLongOrNull()?.let{it in 1..1440}==true,onClick={minutes.toLongOrNull()?.let{prefs.edit().putLong("duration_amount",it).putBoolean("duration_hours",false).apply();GeckoSleep.start(it)}}){Text("Start")}
        TextButton(onClick={GeckoSleep.cancel()},enabled=GeckoSleep.minutesLeft>0){Text("Cancel")}
    }
}
