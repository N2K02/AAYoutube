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
    var hours by remember {mutableStateOf(prefs.getBoolean("duration_hours",false))}
    var amount by remember {mutableStateOf(prefs.getLong("duration_amount",if(hours)1L else 15L).coerceIn(1L,if(hours)24L else 1440L).toString())}
    DisposableEffect(Unit){GeckoSleep.setWatched(true);onDispose{GeckoSleep.setWatched(false)}}
    Row {TextButton(onClick={hours=false;amount=(amount.toLongOrNull()?:15L).coerceIn(1,1440).toString()}){Text(if(!hours)"Minutes ✓" else "Minutes")}
        TextButton(onClick={hours=true;amount=(amount.toLongOrNull()?:1L).coerceIn(1,24).toString()}){Text(if(hours)"Hours ✓" else "Hours")}}
    OutlinedTextField(amount,{if(it.length<=4&&it.all(Char::isDigit))amount=it},label={Text(if(hours)"Hours (1–24)" else "Minutes (1–1440)")},singleLine=true,modifier=Modifier.fillMaxWidth())
    if(GeckoSleep.secondsLeft>0){val seconds=GeckoSleep.secondsLeft;Text("Stops in %02d:%02d:%02d".format(java.util.Locale.ROOT,seconds/3600,seconds/60%60,seconds%60))}
    Row {
        Button(enabled=amount.toLongOrNull()?.let{GeckoSleep.durationFor(it,hours)!=null}==true,onClick={amount.toLongOrNull()?.let{prefs.edit().putLong("duration_amount",it).putBoolean("duration_hours",hours).apply();GeckoSleep.startAmount(it,hours)}}){Text("Start")}
        TextButton(onClick={GeckoSleep.cancel()},enabled=GeckoSleep.minutesLeft>0){Text("Cancel")}
    }
}
