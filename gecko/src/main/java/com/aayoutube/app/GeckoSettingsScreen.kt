package com.aayoutube.app

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.clickable
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.n2k02.theme.*
import dev.n2k02.updater.N2K02AppIcon
import dev.n2k02.updater.N2K02UpdateBadge

internal enum class GeckoSettingsPage(val key:String,val title:String,val section:String,val detail:String){
    ROOT("","Settings","",""),
    FEATURES("Features","Features","Playback","Playback, video and display preferences"),
    LIBRARY("Library","Library","Playback","Recent videos, favourites and resume"),
    TIMER("Sleep timer","Sleep timer","Playback","Stop playback after a chosen duration"),
    AUTO("Android Auto","Android Auto","Tools","Car media controls and compatibility"),
    LYRICS("Lyrics","Lyrics","Tools","Overlay and lyrics provider preferences"),
    BROWSER_DATA("Browser data","Browser data","App","Cache, cookies and YouTube sign-out"),
    INFO("Info","Info","App","Version, playback health and live decoder evidence"),
    UPDATES("About & updates","About & updates","App","Version, release channel and updates");
    companion object {
        fun fromKey(key:String)=if(key=="YouTube account")BROWSER_DATA else entries.firstOrNull{it.key==key}?:ROOT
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
    GeckoSettingsPage.BROWSER_DATA->Icons.Filled.Storage
    GeckoSettingsPage.UPDATES->Icons.Filled.SystemUpdate
}

@Composable
internal fun GeckoSettingsScreen(page:GeckoSettingsPage,onSelect:(GeckoSettingsPage)->Unit,onHome:()->Unit,onBrowserData:(GeckoBrowserDataAction)->Unit,onQuit:()->Unit,pipSupported:Boolean,autoPip:Boolean,onAutoPip:(Boolean)->Unit,openSaved:(String,Long)->Unit){
    val holder=rememberSaveableStateHolder()
    Column(Modifier.fillMaxSize()){
        Surface(color=MaterialTheme.colorScheme.surface){
            Row(Modifier.fillMaxWidth().heightIn(min=56.dp).padding(horizontal=20.dp,vertical=10.dp),verticalAlignment=Alignment.CenterVertically){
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
                Column(Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal=12.dp,vertical=8.dp),verticalArrangement=Arrangement.spacedBy(if(page==GeckoSettingsPage.ROOT)4.dp else 12.dp)){
                    when(page){
                        GeckoSettingsPage.ROOT->GeckoSettingsMenu(onSelect)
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
                        GeckoSettingsPage.BROWSER_DATA->GeckoBrowserDataPanel(onBrowserData)
                        GeckoSettingsPage.UPDATES->Unit
                    }
                }
            }
        }
        // Persistent navigation across Settings and its subpages; the browser retains its rail.
        HorizontalDivider(color=MaterialTheme.colorScheme.outlineVariant.copy(alpha=.45f))
        NavigationBar(containerColor=MaterialTheme.colorScheme.surface,tonalElevation=0.dp,windowInsets=WindowInsets(0,0,0,0)){
            NavigationBarItem(selected=false,onClick=onHome,icon={Icon(Icons.Filled.Home,null)},label={Text("Home")})
            NavigationBarItem(selected=true,onClick={onSelect(GeckoSettingsPage.ROOT)},icon={Icon(Icons.Filled.Settings,null)},label={Text("Settings")})
            NavigationBarItem(selected=false,onClick=onQuit,icon={Icon(Icons.Filled.Close,null)},label={Text("Quit")})
        }
    }
}

@Composable
private fun GeckoSettingsMenu(onSelect:(GeckoSettingsPage)->Unit){
    val updateStatus=GeckoUpdater.current?.status?.collectAsState()?.value
    for((index,section) in GeckoSettingsPage.sections.entries.withIndex()){
        if(index>0)HorizontalDivider(Modifier.padding(horizontal=8.dp,vertical=4.dp))
        Text(section.key,Modifier.padding(start=16.dp,top=8.dp,bottom=2.dp),style=MaterialTheme.typography.labelMedium,color=MaterialTheme.colorScheme.primary)
        section.value.forEach{destination->
            ListItem(
                headlineContent={Text(destination.title)},
                supportingContent={Text(destination.detail)},
                leadingContent={Icon(destination.icon,null,tint=MaterialTheme.colorScheme.primary)},
                trailingContent={
                    if(destination==GeckoSettingsPage.UPDATES&&updateStatus!=null)N2K02UpdateBadge(updateStatus)
                    else Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight,null,tint=MaterialTheme.colorScheme.onSurfaceVariant)
                },
                modifier=Modifier.fillMaxWidth().clickable{onSelect(destination)},
                colors=ListItemDefaults.colors(containerColor=MaterialTheme.colorScheme.background)
            )
        }
    }
}
@Composable
private fun GeckoBrowserDataPanel(onBrowserData:(GeckoBrowserDataAction)->Unit){
    var confirmation by remember { mutableStateOf<GeckoBrowserDataAction?>(null) }
    val enabled=!GeckoHost.browserDataBusy&&!GeckoHost.carShown
    N2K02SettingsGroup("Storage"){
        N2K02SettingsRow(title="Clear cache",icon=Icons.Filled.DeleteSweep,subtitle="Remove temporary images and web files. Keep your sign-in.",onClick={if(enabled)confirmation=GeckoBrowserDataAction.CACHE})
        N2K02SettingsDivider()
        N2K02SettingsRow(title="Clear cookies",icon=Icons.Filled.Cookie,subtitle="Remove website cookies. You may need to sign in again.",onClick={if(enabled)confirmation=GeckoBrowserDataAction.COOKIES})
    }
    N2K02SettingsGroup("Account"){
        N2K02SettingsRow(title="Sign out of YouTube",icon=Icons.Filled.Logout,subtitle="Remove the saved browser login and website session data.",onClick={if(enabled)confirmation=GeckoBrowserDataAction.SIGN_OUT})
    }
    if(GeckoHost.carShown)Text("Disconnect Android Auto before clearing browser data.",Modifier.padding(horizontal=16.dp),color=MaterialTheme.colorScheme.onSurfaceVariant)
    if(GeckoHost.browserDataMessage.isNotEmpty())Text(GeckoHost.browserDataMessage,Modifier.padding(horizontal=16.dp),color=MaterialTheme.colorScheme.onSurfaceVariant)
    confirmation?.let{action->
        AlertDialog(onDismissRequest={confirmation=null},title={Text(action.title+"?")},text={Text(action.confirmation)},confirmButton={
            TextButton(onClick={confirmation=null;if(enabled)onBrowserData(action)}){Text(action.title)}
        },dismissButton={TextButton(onClick={confirmation=null}){Text("Cancel")}})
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
    N2K02SettingsGroup("Playback"){
        GeckoDetail("Playback state",if(GeckoHost.playing)"Playing" else if(GeckoHost.hasMedia)"Paused / not playing" else "No active media session")
        N2K02SettingsDivider()
        GeckoDetail("Background audio",if(GeckoHost.backgroundAudio)"Enabled" else "Disabled")
        N2K02SettingsDivider()
        GeckoDetail("Presentation",GeckoHost.diagnosticPresentation)
        N2K02SettingsDivider()
        GeckoDetail("Last media callback",GeckoHost.diagnosticLastMediaEvent)
        N2K02SettingsDivider()
        GeckoDetail("Last pause",GeckoHost.diagnosticLastPause)
        N2K02SettingsDivider()
        GeckoDetail("Pauses without app request", "${GeckoHost.diagnosticUnexpectedPauses} since process start · may include website controls")
        N2K02SettingsDivider()
        GeckoDetail("Latest page event",GeckoHost.diagnosticPageEvent)
        N2K02SettingsDivider()
        GeckoDetail("Playback speed","${GeckoHost.speed}×")
    }
    N2K02SettingsGroup("Runtime"){
        GeckoDetail("Engine status",GeckoHost.status)
        N2K02SettingsDivider()
        GeckoDetail("Session visibility",GeckoHost.diagnosticSession)
        N2K02SettingsDivider()
        GeckoDetail("Browser bridge",GeckoHost.diagnosticExtension)
        N2K02SettingsDivider()
        GeckoDetail("Media service",GeckoHost.diagnosticService)
        N2K02SettingsDivider()
        GeckoDetail("Thermal policy level","${GeckoHost.thermalLevel} / 3 (app policy)")
    }
    N2K02SettingsGroup("Decoder & playback clock"){
        GeckoDetail("Hardware decoding","Requested · active hardware codec not verified")
        N2K02SettingsDivider()
        GeckoDetail("Decoder evidence",GeckoHost.evidence)
        val sample=GeckoHost.decoderSample
        N2K02SettingsDivider()
        GeckoDetail("Counter source",when(sample?.kind){"gecko-decoded"->"Gecko decoded frames";"browser-total"->"Browser total frames (not decoder proof)";else->"No valid sample"})
        if(sample!=null){
            var now by remember(sample){mutableLongStateOf(android.os.SystemClock.elapsedRealtime())}
            LaunchedEffect(sample){while(true){now=android.os.SystemClock.elapsedRealtime();kotlinx.coroutines.delay(2000)}}
            val age=(now-sample.atMs).coerceAtLeast(0L)/1000
            N2K02SettingsDivider()
            GeckoDetail("Last measurement","${age}s ago · "+(if(sample.hidden)"document hidden" else "document visible")+(if(age>30)" · stale" else ""))
            N2K02SettingsDivider()
            GeckoDetail("Playback clock","${sample.advanceMs} ms advanced in ${sample.elapsedMs} ms")
            N2K02SettingsDivider()
            GeckoDetail("Frame counter delta","${sample.frames} frames during that sample")
        }
    }
}
@Composable
private fun GeckoDetail(title:String,detail:String){
    Column(Modifier.fillMaxWidth().padding(horizontal=16.dp,vertical=12.dp),verticalArrangement=Arrangement.spacedBy(4.dp)){
        Text(title,style=MaterialTheme.typography.bodyLarge)
        Text(detail,style=MaterialTheme.typography.bodySmall,color=MaterialTheme.colorScheme.onSurfaceVariant)
    }
}
