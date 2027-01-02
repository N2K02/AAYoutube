package com.aayoutube.app
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*

@Composable
internal fun GeckoPreferencesPanel(){
    Text("Floating video controls",style=MaterialTheme.typography.titleMedium)
    PreferenceChoice("Menu auto-hide",listOf(0,1,2,3,5,10,15),GeckoPreferences.menuTimeout,{if(it==0)"Never" else "$it s"},GeckoPreferences::selectMenuTimeout)
    PreferenceChoice("Controls side",listOf(false,true),GeckoPreferences.controlsLeft,{if(it)"Left" else "Right"},GeckoPreferences::changeControlsSide)
    Text("Tap the video to reveal controls; drag the rail along its edge.",style=MaterialTheme.typography.bodySmall)
    Text("Playback preferences",style=MaterialTheme.typography.titleMedium)
    PreferenceChoice("Playback speed",GeckoPreferences.speeds,GeckoPreferences.speed,{ "${it}x" },GeckoPreferences::selectSpeed)
    dev.n2k02.theme.N2K02SettingsToggleRow(title="Remember playback speed",subtitle="Remember speed changes made in the YouTube player.",checked=GeckoPreferences.rememberSpeed,onCheckedChange=GeckoPreferences::changeRememberSpeed)
    dev.n2k02.theme.N2K02SettingsToggleRow(title="Speed per channel",subtitle="Retain the original saved channel preferences.",checked=GeckoPreferences.speedPerChannel,onCheckedChange=GeckoPreferences::changeSpeedPerChannel)
    TextButton(onClick=GeckoPreferences::forgetChannelSpeeds){Text("Forget learned channel speeds")}
    PreferenceChoice("Preferred video quality",GeckoPreferences.qualities,GeckoPreferences.quality,{when(it){"auto"->"Auto";"tiny"->"144p";"small"->"240p";"medium"->"360p";"large"->"480p";"highres"->"4320p";else->it.removePrefix("hd")+"p"}},GeckoPreferences::selectQuality)
    PreferenceChoice("Quality on mobile data",listOf("")+GeckoPreferences.qualities,GeckoPreferences.mobileQuality,{when(it){""->"Same as Wi-Fi";"auto"->"Auto";"tiny"->"144p";"small"->"240p";"medium"->"360p";"large"->"480p";"highres"->"4320p";else->it.removePrefix("hd")+"p"}},GeckoPreferences::selectMobileQuality)
    Text("Quality is a request to the YouTube player, not a guaranteed resolution.",style=MaterialTheme.typography.bodySmall)
    dev.n2k02.theme.N2K02SettingsToggleRow(title="Smart Song Mode",subtitle="Prefer Gecko video suspension. If decoded video continues while hidden, request 144p once; restore your chosen quality when visible.",checked=GeckoPreferences.smartSong,onCheckedChange=GeckoPreferences::changeSmartSong)
    dev.n2k02.theme.N2K02SettingsToggleRow(title="Desktop site",subtitle="Change user agent and viewport for subsequent page navigation.",checked=GeckoPreferences.desktop,onCheckedChange=GeckoPreferences::changeDesktop)
    PreferenceChoice("Video fit",GeckoPreferences.fits,GeckoPreferences.fit,{it},GeckoPreferences::selectFit)
    PreferenceChoice("Captions",GeckoPreferences.captionModes,GeckoPreferences.captions,{it},GeckoPreferences::selectCaptions)
    dev.n2k02.theme.N2K02SettingsToggleRow(title="Skip buttons seek",subtitle="Use seek instead of changing tracks.",checked=GeckoPreferences.skipSeeks,onCheckedChange=GeckoPreferences::changeSkipSeeks)
    PreferenceChoice("Seek duration",GeckoPreferences.seekChoices,GeckoPreferences.seekSeconds,{"$it s"},GeckoPreferences::selectSeek)
    PreferenceChoice("Page text size",listOf(50,75,100,125,150,175,200),GeckoPreferences.zoom,{"$it%"},GeckoPreferences::selectZoom)
    val labels=mapOf("hideShorts" to "Hide Shorts","hidePromos" to "Hide promotions","hideComments" to "Hide comments","hideEndCards" to "Hide end cards",
        "loopVideo" to "Loop video","autoContinue" to "Continue watching prompts","sponsorBlock" to "SponsorBlock",
        "sponsorExtra" to "Skip intros and outros","returnDislike" to "Return YouTube Dislike","blockAds" to "Skip available video ads")
    for((key,label) in labels){
        val subtitle=when(key){"sponsorBlock"->"Community segments, requested using a hashed video-ID prefix."
            "returnDislike"->"Requests the video ID from the community dislike API."
            "blockAds"->"Clicks available skip buttons; not full network-level blocking."
            else->"Applied to the current YouTube page when supported."}
        dev.n2k02.theme.N2K02SettingsToggleRow(title=label,subtitle=subtitle,checked=GeckoPreferences.flags[key]==true,onCheckedChange={GeckoPreferences.toggle(key,it)})
    }
}
@Composable
private fun <T> PreferenceChoice(label:String,choices:List<T>,selected:T,display:(T)->String,select:(T)->Unit){
    var expanded by remember{mutableStateOf(false)}
    Row(horizontalArrangement=Arrangement.SpaceBetween){
        Text(label)
        Box{
            TextButton(onClick={expanded=true}){Text(display(selected))}
            DropdownMenu(expanded=expanded,onDismissRequest={expanded=false}){
                choices.forEach{value->DropdownMenuItem(text={Text(display(value))},onClick={select(value);expanded=false})}
            }
        }
    }
}
