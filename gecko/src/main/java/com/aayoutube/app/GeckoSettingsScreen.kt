package com.aayoutube.app

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.n2k02.theme.*
import dev.n2k02.updater.N2K02AppIcon

internal enum class GeckoSettingsPage(val key:String,val title:String,val section:String,val detail:String){
    ROOT("","Settings","",""),
    FEATURES("Features","Features","Playback","Playback, video and display preferences"),
    LIBRARY("Library","Library","Playback","Recent videos, favourites and resume"),
    TIMER("Sleep timer","Sleep timer","Playback","Stop playback after a chosen duration"),
    AUTO("Android Auto","Android Auto","Tools","Car media controls and compatibility"),
    LYRICS("Lyrics","Lyrics","Tools","Overlay and lyrics provider preferences"),
    INFO("Info","Info","App","App version and embedded engine"),
    LOGS("Logs","Logs","App","Playback and decoder diagnostics"),
    UPDATES("About & updates","About & updates","App","Version, release channel and updates");
    companion object {
        fun fromKey(key:String)=entries.firstOrNull{it.key==key}?:ROOT
        val sections get()=entries.filter{it!=ROOT}.groupBy{it.section}
    }
}
private val GeckoSettingsPage.icon:ImageVector get()=when(this){
    GeckoSettingsPage.ROOT->Icons.Filled.Settings
    GeckoSettingsPage.FEATURES->Icons.Filled.Tune
    GeckoSettingsPage.LIBRARY->Icons.Filled.VideoLibrary
    GeckoSettingsPage.TIMER->Icons.Filled.Timer
    GeckoSettingsPage.AUTO->Icons.Filled.DirectionsCar
    GeckoSettingsPage.LYRICS->Icons.Filled.MusicNote
    GeckoSettingsPage.INFO->Icons.Filled.Info
    GeckoSettingsPage.LOGS->Icons.Filled.Article
    GeckoSettingsPage.UPDATES->Icons.Filled.SystemUpdate
}

@Composable
internal fun GeckoSettingsScreen(page:GeckoSettingsPage,onSelect:(GeckoSettingsPage)->Unit,onBack:()->Unit,onQuit:()->Unit,pipSupported:Boolean,autoPip:Boolean,onAutoPip:(Boolean)->Unit,openSaved:(String,Long)->Unit){
    val holder=rememberSaveableStateHolder()
    Column(Modifier.fillMaxSize()){
        Surface(color=MaterialTheme.colorScheme.surface){
            Row(Modifier.fillMaxWidth().padding(end=16.dp,top=8.dp,bottom=8.dp),verticalAlignment=Alignment.CenterVertically){
                IconButton(onClick=onBack){Icon(Icons.AutoMirrored.Filled.ArrowBack,if(page==GeckoSettingsPage.ROOT)"Return to player" else "Back to settings")}
                Row(Modifier.weight(1f),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(8.dp)){
                    Icon(page.icon,null,tint=MaterialTheme.colorScheme.primary,modifier=Modifier.size(24.dp))
                    Text(page.title,style=MaterialTheme.typography.titleLarge,fontWeight=FontWeight.SemiBold,maxLines=1,overflow=TextOverflow.Ellipsis)
                }
                Row(verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(6.dp)){
                    N2K02AppIcon(Modifier.size(28.dp))
                    Text("AAYouTube",style=MaterialTheme.typography.titleMedium,fontWeight=FontWeight.SemiBold,maxLines=1)
                }
            }
        }
        holder.SaveableStateProvider(page.key){
            if(page==GeckoSettingsPage.UPDATES){
                Box(Modifier.weight(1f).fillMaxWidth()){GeckoUpdaterPanel()}
            }else{
                Column(Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal=12.dp,vertical=8.dp),verticalArrangement=Arrangement.spacedBy(12.dp)){
                    when(page){
                        GeckoSettingsPage.ROOT->{
                            for((section,pages) in GeckoSettingsPage.sections){
                                N2K02SettingsGroup(section){
                                    pages.forEachIndexed{index,destination->
                                        if(index>0)N2K02SettingsDivider()
                                        N2K02SettingsRow(title=destination.title,icon=destination.icon,subtitle=destination.detail,onClick={onSelect(destination)})
                                    }
                                }
                            }
                            N2K02SettingsGroup("Session"){
                                N2K02SettingsRow(title="Return to player",icon=Icons.Filled.Home,subtitle="Keep your current YouTube page",onClick=onBack)
                                N2K02SettingsDivider()
                                N2K02SettingsRow(title="Quit",icon=Icons.Filled.Close,subtitle="Stop playback and close AAYouTube",onClick=onQuit)
                            }
                        }
                        GeckoSettingsPage.FEATURES->{
                            N2K02SettingsGroup("Playback"){
                                N2K02SettingsToggleRow(title="Background audio",subtitle="Continue sound when the app is hidden.",checked=GeckoHost.backgroundAudio,onCheckedChange=GeckoHost::changeBackgroundAudio)
                                N2K02SettingsDivider()
                                if(pipSupported){
                                    N2K02SettingsToggleRow(title="Automatic picture-in-picture",subtitle="Keep a small player visible when leaving the app.",checked=autoPip,onCheckedChange=onAutoPip)
                                    N2K02SettingsDivider()
                                }
                                N2K02SettingsToggleRow(title="Recover stalled playback",subtitle="One bounded resume attempt; respects explicit Pause.",checked=GeckoHost.recoveryEnabled,onCheckedChange=GeckoHost::changeRecoveryEnabled)
                            }
                            GeckoPreferencesPanel()
                        }
                        GeckoSettingsPage.LIBRARY->GeckoLibraryPanel(openSaved)
                        GeckoSettingsPage.TIMER->GeckoSleepPanel()
                        GeckoSettingsPage.LYRICS->GeckoLyricsPanel()
                        GeckoSettingsPage.AUTO->{
                            N2K02SettingsGroup("Media integration"){
                                GeckoDetail("Available","Media controls, recent videos and favourites in supported Android Auto hosts.")
                                N2K02SettingsDivider()
                                GeckoDetail("Not yet available","Parked video projection and map overlays have not been restored.")
                            }
                        }
                        GeckoSettingsPage.INFO->GeckoInfoPanel()
                        GeckoSettingsPage.LOGS->GeckoLogsPanel()
                        GeckoSettingsPage.UPDATES->Unit
                    }
                }
            }
        }
    }
}
@Composable
private fun GeckoInfoPanel(){
    N2K02SettingsGroup("Application"){
        GeckoDetail("AAYouTube Gecko",BuildConfig.VERSION_NAME)
        N2K02SettingsDivider()
        GeckoDetail("Embedded engine","GeckoView ${BuildConfig.GECKO_VERSION} · ARM64")
        N2K02SettingsDivider()
        GeckoDetail("Browser architecture","Single Gecko engine; no Chromium fallback.")
    }
    N2K02SettingsGroup("Runtime"){
        GeckoDetail("Engine status",GeckoHost.status)
        N2K02SettingsDivider()
        GeckoDetail("Thermal level",GeckoHost.thermalLevel.toString())
        N2K02SettingsDivider()
        GeckoDetail("Decoder evidence",GeckoHost.evidence)
    }
}
@Composable
private fun GeckoLogsPanel(){
    val clipboard=LocalClipboardManager.current
    var frozen by remember{mutableStateOf<String?>(null)}
    val logs=frozen?:GeckoHost.logs
    N2K02SettingsGroup("Diagnostics"){
        GeckoDetail(if(frozen==null)"Live logs" else "Paused display","Pausing the display does not stop logging.")
        Row(Modifier.fillMaxWidth().padding(horizontal=8.dp),horizontalArrangement=Arrangement.spacedBy(8.dp)){
            TextButton(onClick={frozen=if(frozen==null)GeckoHost.logs else null}){Text(if(frozen==null)"Pause display" else "Resume display")}
            TextButton(enabled=logs.isNotBlank(),onClick={clipboard.setText(AnnotatedString(logs))}){Text("Copy logs")}
        }
    }
    N2K02SettingsGroup("Events"){
        Text(logs.ifBlank{"No events recorded yet."},Modifier.fillMaxWidth().padding(16.dp),style=MaterialTheme.typography.bodySmall,fontFamily=androidx.compose.ui.text.font.FontFamily.Monospace)
    }
}
@Composable
private fun GeckoDetail(title:String,detail:String){
    Column(Modifier.fillMaxWidth().padding(horizontal=16.dp,vertical=12.dp),verticalArrangement=Arrangement.spacedBy(4.dp)){
        Text(title,style=MaterialTheme.typography.bodyLarge)
        Text(detail,style=MaterialTheme.typography.bodySmall,color=MaterialTheme.colorScheme.onSurfaceVariant)
    }
}
