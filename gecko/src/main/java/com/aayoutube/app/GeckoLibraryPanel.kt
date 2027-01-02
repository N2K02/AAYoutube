package com.aayoutube.app

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import dev.n2k02.theme.*

@Composable
internal fun GeckoLibraryPanel(open:(String,Long)->Unit){
    val context=LocalContext.current
    val prefs=remember(context){context.getSharedPreferences("aay_features",android.content.Context.MODE_PRIVATE)}
    var resume by remember {mutableStateOf(prefs.getBoolean("resumeLastPage",false))}
    N2K02SettingsGroup("Resume"){
        N2K02SettingsToggleRow(title="Resume last video",subtitle="Open the last saved playback position at startup.",checked=resume,onCheckedChange={resume=it;prefs.edit().putBoolean("resumeLastPage",it).apply()})
        if(GeckoLibrary.lastId.isNotEmpty()){
            N2K02SettingsDivider()
            N2K02SettingsRow(title="Continue last video",icon=Icons.Filled.PlayArrow,subtitle="Saved playback position",onClick={open(GeckoLibrary.lastId,GeckoLibrary.lastSeconds)})
        }
    }
    var expanded by rememberSaveable {mutableStateOf("")}
    var visibleCount by rememberSaveable {mutableIntStateOf(30)}
    for((key,label,items) in listOf(Triple("recent","Recently played",GeckoLibrary.recents),Triple("favs","Favourites",GeckoLibrary.favourites))){
        N2K02SettingsGroup(label){
            N2K02SettingsRow(title="$label (${items.size})",icon=if(key=="recent")Icons.Filled.History else Icons.Filled.Favorite,subtitle=if(items.isEmpty())"No saved videos yet" else if(expanded==key)"Tap to collapse" else "Tap to browse",onClick={expanded=if(expanded==key)"" else key;visibleCount=30})
            if(expanded==key)items.take(visibleCount).forEach{item->
                N2K02SettingsDivider()
                N2K02SettingsRow(title=item.title.ifBlank{"YouTube video"},icon=Icons.Filled.PlayArrow,subtitle=item.artist.ifBlank{"YouTube"},onClick={open(item.id,0)})
            }
            if(expanded==key&&items.size>visibleCount){
                N2K02SettingsDivider()
                TextButton(onClick={visibleCount=(visibleCount+30).coerceAtMost(items.size)},modifier=Modifier.fillMaxWidth()){Text("Show more (${items.size-visibleCount} remaining)")}
            }
        }
    }
}

@Composable
internal fun GeckoSleepPanel(){
    val context=LocalContext.current
    val prefs=remember(context){context.getSharedPreferences("sleep_timer_settings",android.content.Context.MODE_PRIVATE)}
    var hours by rememberSaveable {mutableStateOf(prefs.getBoolean("duration_hours",false))}
    var amount by rememberSaveable {mutableStateOf(prefs.getLong("duration_amount",if(hours)1L else 15L).coerceIn(1L,if(hours)24L else 1440L).toString())}
    DisposableEffect(Unit){GeckoSleep.setWatched(true);onDispose{GeckoSleep.setWatched(false)}}
    N2K02SettingsGroup("Timer status"){
        val seconds=GeckoSleep.secondsLeft
        Column(Modifier.fillMaxWidth().padding(16.dp),verticalArrangement=Arrangement.spacedBy(8.dp)){
            Row(verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(8.dp)){
                Icon(Icons.Filled.Timer,null,tint=MaterialTheme.colorScheme.primary)
                Text(if(seconds>0)"%02d:%02d:%02d".format(java.util.Locale.ROOT,seconds/3600,seconds/60%60,seconds%60) else "Not running",style=MaterialTheme.typography.headlineSmall)
            }
            Text(if(seconds>0)"Playback will pause when the timer finishes." else "Choose how long playback should continue.",style=MaterialTheme.typography.bodySmall,color=MaterialTheme.colorScheme.onSurfaceVariant)
            if(seconds>0)OutlinedButton(onClick=GeckoSleep::cancel,modifier=Modifier.fillMaxWidth()){Text("Cancel timer")}
        }
    }
    N2K02SettingsGroup("Duration"){
        Column(Modifier.fillMaxWidth().padding(16.dp),verticalArrangement=Arrangement.spacedBy(12.dp)){
            Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(8.dp)){
                FilterChip(selected=!hours,onClick={hours=false;amount=(amount.toLongOrNull()?:15L).coerceIn(1,1440).toString()},label={Text("Minutes")},modifier=Modifier.weight(1f))
                FilterChip(selected=hours,onClick={hours=true;amount=(amount.toLongOrNull()?:1L).coerceIn(1,24).toString()},label={Text("Hours")},modifier=Modifier.weight(1f))
            }
            OutlinedTextField(amount,{if(it.length<=4&&it.all(Char::isDigit))amount=it},label={Text(if(hours)"Hours (1–24)" else "Minutes (1–1440)")},singleLine=true,modifier=Modifier.fillMaxWidth(),keyboardOptions=KeyboardOptions(keyboardType=KeyboardType.Number))
            Button(enabled=amount.toLongOrNull()?.let{GeckoSleep.durationFor(it,hours)!=null}==true,modifier=Modifier.fillMaxWidth(),onClick={amount.toLongOrNull()?.let{prefs.edit().putLong("duration_amount",it).putBoolean("duration_hours",hours).apply();GeckoSleep.startAmount(it,hours)}}){Text(if(GeckoSleep.secondsLeft>0)"Restart timer" else "Start timer")}
        }
    }
}
