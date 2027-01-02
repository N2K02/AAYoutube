package com.aayoutube.app

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.clickable
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import dev.n2k02.theme.N2K02SettingsGroup
import dev.n2k02.theme.N2K02SettingsDivider
import dev.n2k02.theme.N2K02SettingsToggleRow

@Composable
internal fun GeckoPreferencesPanel(){
    N2K02SettingsGroup("Video quality"){
        PreferenceChoice("Preferred quality",GeckoPreferences.qualities,GeckoPreferences.quality,::qualityLabel,GeckoPreferences::selectQuality)
        N2K02SettingsDivider()
        PreferenceChoice("Mobile data quality",listOf("")+GeckoPreferences.qualities,GeckoPreferences.mobileQuality,::qualityLabel,GeckoPreferences::selectMobileQuality)
        N2K02SettingsDivider()
        N2K02SettingsToggleRow(title="Smart Song Mode",subtitle="Prefer Gecko video suspension; request 144p if hidden video decoding continues.",checked=GeckoPreferences.smartSong,enabled=GeckoHost.backgroundAudio,onCheckedChange=GeckoPreferences::changeSmartSong)
    }
    N2K02SettingsGroup("Playback speed & seeking"){
        PreferenceChoice("Playback speed",GeckoPreferences.speeds,GeckoPreferences.speed,{"${it}x"},GeckoPreferences::selectSpeed)
        N2K02SettingsDivider()
        N2K02SettingsToggleRow(title="Remember playback speed",subtitle="Save speed changes made in the player.",checked=GeckoPreferences.rememberSpeed,onCheckedChange=GeckoPreferences::changeRememberSpeed)
        N2K02SettingsDivider()
        N2K02SettingsToggleRow(title="Speed per channel",subtitle="Use remembered channel preferences.",checked=GeckoPreferences.speedPerChannel,enabled=GeckoPreferences.rememberSpeed,onCheckedChange=GeckoPreferences::changeSpeedPerChannel)
        N2K02SettingsDivider()
        var confirm by remember{mutableStateOf(false)}
        TextButton(onClick={confirm=true},modifier=Modifier.padding(horizontal=12.dp)){Text("Forget learned channel speeds")}
        if(confirm)AlertDialog(onDismissRequest={confirm=false},title={Text("Forget channel speeds?")},text={Text("Your global playback speed will be kept.")},confirmButton={TextButton(onClick={GeckoPreferences.forgetChannelSpeeds();confirm=false}){Text("Forget")}},dismissButton={TextButton(onClick={confirm=false}){Text("Cancel")}})
        N2K02SettingsDivider()
        N2K02SettingsToggleRow(title="Skip buttons seek",subtitle="Seek instead of changing tracks.",checked=GeckoPreferences.skipSeeks,onCheckedChange=GeckoPreferences::changeSkipSeeks)
        N2K02SettingsDivider()
        PreferenceChoice("Seek duration",GeckoPreferences.seekChoices,GeckoPreferences.seekSeconds,{"$it s"},GeckoPreferences::selectSeek)
    }
    N2K02SettingsGroup("Floating controls"){
        PreferenceChoice("Menu auto-hide",listOf(0,1,2,3,5,10,15),GeckoPreferences.menuTimeout,{if(it==0)"Never" else "$it s"},GeckoPreferences::selectMenuTimeout)
        N2K02SettingsDivider()
        PreferenceChoice("Controls side",listOf(false,true),GeckoPreferences.controlsLeft,{if(it)"Left" else "Right"},GeckoPreferences::changeControlsSide)
        Text("Tap the browser to reveal controls. Drag to reposition.",Modifier.padding(horizontal=16.dp,vertical=8.dp),style=MaterialTheme.typography.bodySmall,color=MaterialTheme.colorScheme.onSurfaceVariant)
    }
    N2K02SettingsGroup("Display"){
        N2K02SettingsToggleRow(title="Desktop site",subtitle="Use desktop layout on subsequent navigation.",checked=GeckoPreferences.desktop,onCheckedChange=GeckoPreferences::changeDesktop)
        N2K02SettingsDivider()
        PreferenceChoice("Video fit",GeckoPreferences.fits,GeckoPreferences.fit,{it.replaceFirstChar{c->c.uppercase()}},GeckoPreferences::selectFit)
        N2K02SettingsDivider()
        PreferenceChoice("Captions",GeckoPreferences.captionModes,GeckoPreferences.captions,{it.replaceFirstChar{c->c.uppercase()}},GeckoPreferences::selectCaptions)
        N2K02SettingsDivider()
        PreferenceChoice("Page text size",listOf(50,75,100,125,150,175,200),GeckoPreferences.zoom,{"$it%"},GeckoPreferences::selectZoom)
    }
    val labels=linkedMapOf("hideShorts" to "Hide Shorts","hidePromos" to "Hide promotions","hideComments" to "Hide comments","hideEndCards" to "Hide end cards",
        "loopVideo" to "Loop video","autoContinue" to "Continue watching prompts","sponsorBlock" to "SponsorBlock",
        "sponsorExtra" to "Skip intros and outros","returnDislike" to "Return YouTube Dislike","blockAds" to "Skip available video ads")
    N2K02SettingsGroup("Page options"){
        labels.entries.forEachIndexed{index,(key,label)->
            if(index>0)N2K02SettingsDivider()
            val subtitle=when(key){"sponsorBlock"->"Community segments, using a hashed video-ID prefix."
                "returnDislike"->"Requests the video ID from the community dislike API."
                "blockAds"->"Clicks available skip buttons; not full network-level blocking."
                else->"Applied to the current YouTube page when supported."}
            N2K02SettingsToggleRow(title=label,subtitle=subtitle,checked=GeckoPreferences.flags[key]==true,enabled=key!="sponsorExtra"||GeckoPreferences.flags["sponsorBlock"]==true,onCheckedChange={GeckoPreferences.toggle(key,it)})
        }
    }
}
private fun qualityLabel(value:String)=when(value){""->"Same as Wi-Fi";"auto"->"Auto";"tiny"->"144p";"small"->"240p";"medium"->"360p";"large"->"480p";"highres"->"4320p";else->value.removePrefix("hd")+"p"}

@Composable
private fun <T> PreferenceChoice(label:String,choices:List<T>,selected:T,display:(T)->String,select:(T)->Unit){
    var expanded by remember{mutableStateOf(false)}
    Row(Modifier.fillMaxWidth().heightIn(min=56.dp).clickable{expanded=true}.padding(horizontal=16.dp,vertical=8.dp),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(8.dp)){
        Text(label,Modifier.weight(1f),style=MaterialTheme.typography.bodyLarge)
        Box{
            Row(verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(4.dp)){
                Text(display(selected),color=MaterialTheme.colorScheme.primary,style=MaterialTheme.typography.labelLarge)
                Icon(Icons.Filled.ExpandMore,null,Modifier.size(18.dp))
            }
            DropdownMenu(expanded=expanded,onDismissRequest={expanded=false}){
                choices.forEach{value->DropdownMenuItem(text={Text(display(value))},onClick={select(value);expanded=false})}
            }
        }
    }
}
