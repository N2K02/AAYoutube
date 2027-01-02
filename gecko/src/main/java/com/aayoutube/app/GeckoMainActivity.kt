package com.aayoutube.app
import android.content.Intent
import android.app.PictureInPictureParams
import android.content.pm.PackageManager
import android.content.res.Configuration
import android.os.Build
import android.util.Rational
import android.os.Bundle
import android.view.MotionEvent
import android.view.View
import androidx.compose.ui.zIndex
import kotlinx.coroutines.delay
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.Alignment
import androidx.compose.ui.res.painterResource
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import org.mozilla.geckoview.GeckoView

class GeckoMainActivity : ComponentActivity() {
    private var view: GeckoView?=null
    private var started by mutableStateOf(false)
    private var pip by mutableStateOf(false)
    private var autoPip by mutableStateOf(false)
    private val prefs by lazy { getSharedPreferences("gecko_settings", MODE_PRIVATE) }
    private val pipSupported get() = packageManager.hasSystemFeature(PackageManager.FEATURE_PICTURE_IN_PICTURE)
    private fun eligiblePip() = GeckoPolicy.canEnterPip(pipSupported, started, settings, pip, GeckoHost.playing)
    private fun pipParams(auto: Boolean): PictureInPictureParams {
        val builder = PictureInPictureParams.Builder().setAspectRatio(Rational(16,9))
        if (Build.VERSION.SDK_INT >= 31) builder.setAutoEnterEnabled(auto)
        return builder.build()
    }
    private fun updatePip() {
        if (pipSupported && Build.VERSION.SDK_INT >= 31)
            runCatching { setPictureInPictureParams(pipParams(autoPip && eligiblePip() && GeckoHost.thermalLevel<3)) }
    }
    private fun enterPip() {
        if (eligiblePip()) runCatching { enterPictureInPictureMode(pipParams(false)) }
    }
    private var settings by mutableStateOf(false)
    private var subpage by mutableStateOf("")
    private var railVisible by mutableStateOf(true)
    private var railEpoch by mutableIntStateOf(0)
    private fun revealRail(){railVisible=true;railEpoch++}
    override fun dispatchTouchEvent(event:MotionEvent):Boolean {
        if((event.actionMasked==MotionEvent.ACTION_DOWN||event.actionMasked==MotionEvent.ACTION_UP) && GeckoPolicy.floatingMenuAllowed(started,settings,pip)) revealRail()
        return super.dispatchTouchEvent(event)
    }
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        GeckoUpdater.init(this)
        autoPip=prefs.getBoolean("auto_pip",getSharedPreferences("aay_features",MODE_PRIVATE).getBoolean("autoPip",true))
        pip=isInPictureInPictureMode
        settings=savedInstanceState?.getBoolean("settings")==true && !pip
        subpage=savedInstanceState?.getString("subpage").orEmpty()
        val browser=GeckoView(this).also { it.setSession(GeckoHost.ensure(this)) }
        GeckoHost.uiEvent("view attached")
        view=browser; if(savedInstanceState==null) handle(intent)
        setContent { AAYoutubeTheme {
            LaunchedEffect(started,settings,pip,autoPip,GeckoHost.playing,GeckoHost.thermalLevel) { updatePip() }
            LaunchedEffect(GeckoHost.status){if(GeckoHost.status=="Stopped")finishAndRemoveTask()}
            LaunchedEffect(GeckoHost.fullscreen,pip,settings){
                val bars=WindowCompat.getInsetsController(window,window.decorView)
                bars.systemBarsBehavior=WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
                if(GeckoHost.fullscreen&&!settings&&!pip)bars.hide(WindowInsetsCompat.Type.systemBars()) else bars.show(WindowInsetsCompat.Type.systemBars())
            }
            BackHandler(enabled=!pip) { if(settings&&subpage.isNotEmpty())subpage="" else if(settings)changeSettings(false) else GeckoHost.back() }
            // Legacy Tab.Watch is the entire browser (home/search/watch/account), not
            // a detected video. The menu must work even if the extension is unavailable.
            val railAllowed=GeckoPolicy.floatingMenuAllowed(started,settings,pip)
            LaunchedEffect(railAllowed){if(railAllowed)revealRail()}
            LaunchedEffect(railAllowed,railEpoch,railVisible,GeckoPreferences.menuTimeout){
                val timeout=GeckoPolicy.menuTimeoutMs(GeckoPreferences.menuTimeout)
                if(railAllowed&&railVisible&&timeout>0L){delay(timeout);railVisible=false}
            }
            Surface(Modifier.fillMaxSize()) {
                val immersive=GeckoHost.fullscreen&&!settings
                Box(if(pip||immersive) Modifier.fillMaxSize() else Modifier.fillMaxSize().safeDrawingPadding()) {
                    // Keep one AndroidView at one composition position for the entire Activity.
                    BoxWithConstraints(Modifier.fillMaxSize()){
                        AndroidView(factory={browser},modifier=Modifier.fillMaxSize(),update={v->
                            v.importantForAccessibility=if(settings)View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS else View.IMPORTANT_FOR_ACCESSIBILITY_AUTO
                            if(settings&&v.hasFocus())v.clearFocus()
                        })
                        if(!settings&&started&&!pip){
                            GeckoLyricsOverlay(Modifier.align(Alignment.BottomCenter))
                            if(GeckoHost.pageLoading&&GeckoHost.pageProblem.isEmpty())LinearProgressIndicator(progress={GeckoHost.pageProgress/100f},modifier=Modifier.align(Alignment.TopCenter).fillMaxWidth())
                            if(GeckoHost.pageProblem.isNotEmpty()&&!GeckoHost.playing){
                                Surface(Modifier.align(Alignment.BottomCenter).padding(12.dp),shape=MaterialTheme.shapes.medium){
                                    Row(Modifier.padding(8.dp),verticalAlignment=Alignment.CenterVertically){Text(GeckoHost.pageProblem,Modifier.weight(1f));TextButton(onClick=GeckoHost::reloadPage){Text("Retry")}}
                                }
                            }
                            if(railAllowed&&railVisible)GeckoFloatingRail(maxWidth,maxHeight,onActivity=::revealRail,
                                onSettings={changeSettings(true)},onQuit={GeckoHost.quit();finishAndRemoveTask()},onPip=if(pipSupported) ::enterPip else null)
                        }
                    }
                    if(settings&&!pip) Surface(Modifier.fillMaxSize().zIndex(30f),color=MaterialTheme.colorScheme.surface){
                    Column(Modifier.fillMaxSize()) {
                    Row(Modifier.fillMaxWidth().padding(12.dp),horizontalArrangement=Arrangement.SpaceBetween,verticalAlignment=Alignment.CenterVertically) {
                        Row(verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(8.dp)){
                            if(settings&&subpage.isNotEmpty())IconButton(onClick={subpage=""}){Icon(Icons.AutoMirrored.Filled.ArrowBack,"Back")}
                            else Icon(if(settings)Icons.Filled.Settings else Icons.Filled.Home,contentDescription=null,modifier=Modifier.size(24.dp))
                            Text(if(settings)subpage.ifBlank{"Settings"} else "Home",style=MaterialTheme.typography.titleLarge)
                        }
                        Row(verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(6.dp)){
                            Icon(painterResource(R.drawable.ic_stat_app),contentDescription=null,modifier=Modifier.size(24.dp))
                            Text("AAYouTube",style=MaterialTheme.typography.titleMedium)
                        }
                    }
                    Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceEvenly) {
                        TextButton(onClick={changeSettings(false)}) { Icon(Icons.Filled.Home,null,Modifier.size(18.dp));Spacer(Modifier.width(4.dp));Text("Home") }
                        TextButton(onClick={changeSettings(!settings)}) { Icon(Icons.Filled.Settings,null,Modifier.size(18.dp));Spacer(Modifier.width(4.dp));Text("Settings") }
                        if(pipSupported && !settings) TextButton(onClick={enterPip()},enabled=eligiblePip()) { Text("PiP") }
                        IconButton(onClick={GeckoHost.quit();finishAndRemoveTask()}) { Icon(Icons.Filled.Close,"Quit") }
                    }
                    Column(Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState()).padding(16.dp),verticalArrangement=Arrangement.spacedBy(8.dp)) {
                        when(subpage){
                        "" -> {
                            for((section,pages) in listOf("Playback" to listOf("Features","Library","Sleep timer"),"Tools" to listOf("Android Auto","Lyrics","Logs"),"App" to listOf("Info","About & updates"))){
                                dev.n2k02.theme.N2K02SettingsGroup(section){pages.forEachIndexed{index,page->
                                    if(index>0)dev.n2k02.theme.N2K02SettingsDivider()
                                    TextButton(onClick={subpage=page},modifier=Modifier.fillMaxWidth()){Text(page)}
                                }}
                            }
                        }
                        "Features" -> {
                        Text("Gecko engine",style=MaterialTheme.typography.titleMedium)
                        Text(GeckoHost.status); Text("ARM64 · Background video suspension requested")
                        if(pipSupported) Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceBetween) {
                            Column(Modifier.weight(1f)) {
                                Text("Automatic picture-in-picture")
                                Text("Off keeps hidden playback eligible for audio-only mode.",style=MaterialTheme.typography.bodySmall)
                            }
                            Switch(checked=autoPip,onCheckedChange={autoPip=it;prefs.edit().putBoolean("auto_pip",it).apply();getSharedPreferences("aay_features",MODE_PRIVATE).edit().putBoolean("autoPip",it).apply();updatePip()})
                        }
                        dev.n2k02.theme.N2K02SettingsToggleRow(title="Background audio",subtitle="Continue sound when the app is hidden.",checked=GeckoHost.backgroundAudio,onCheckedChange={GeckoHost.changeBackgroundAudio(it)})
                        dev.n2k02.theme.N2K02SettingsToggleRow(title="Recover stalled playback",subtitle="One bounded resume attempt; never restart a user-paused video.",checked=GeckoHost.recoveryEnabled,onCheckedChange={GeckoHost.changeRecoveryEnabled(it)})
                        GeckoPreferencesPanel()
                        }
                        "Library" -> GeckoLibraryPanel { id,seconds -> changeSettings(false);GeckoHost.openSaved(id,seconds) }
                        "Sleep timer" -> GeckoSleepPanel()
                        "Lyrics" -> GeckoLyricsPanel()
                        "About & updates" -> GeckoUpdaterPanel()
                        "Android Auto" -> Text("Media controls and saved-video folders are available for a connected Android Auto host. Parked video projection has not been restored yet.")
                        "Info" -> {Text(GeckoHost.status);Text("ARM64 · Embedded Gecko · No WebView fallback");Text("Thermal policy level: ${GeckoHost.thermalLevel}");Text("Decoder evidence: ${GeckoHost.evidence}")}
                        "Logs" -> Text(GeckoHost.logs,style=MaterialTheme.typography.bodySmall)
                        }
                    }
                    }
                    }
                }
            }
        } }
    }
    private fun changeSettings(open:Boolean) {if(open)GeckoHost.exitFullscreen();settings=open;subpage="";GeckoHost.uiEvent(if(open)"settings opened" else "browser shown");if(!open)revealRail();syncVisibility()}
    private fun syncVisibility(){GeckoHost.visibility(started,pip||!settings);updatePip()}
    private fun handle(intent:Intent?) {
        val url=when(intent?.action) {Intent.ACTION_VIEW->intent.dataString;Intent.ACTION_SEND->intent.getStringExtra(Intent.EXTRA_TEXT);else->null}
        if(url!=null) { changeSettings(false); val link=YouTubeSharedLink.find(url)?.replaceFirst("http://","https://");if(link!=null)GeckoHost.open(link) else if(intent?.action==Intent.ACTION_VIEW)GeckoHost.open(url.trim()) }
    }
    override fun onNewIntent(intent:Intent) {super.onNewIntent(intent);setIntent(intent);handle(intent)}
    override fun onResume(){super.onResume();GeckoUpdater.resume(this)}
    override fun onStart(){super.onStart();started=true;pip=isInPictureInPictureMode;syncVisibility()}
    override fun onStop(){started=false;GeckoHost.visibility(false,false);super.onStop()}
    override fun onUserLeaveHint(){super.onUserLeaveHint();if(Build.VERSION.SDK_INT<31 && autoPip && GeckoHost.thermalLevel<3) enterPip()}
    override fun onPictureInPictureModeChanged(isInPictureInPictureMode:Boolean,newConfig:Configuration){
        super.onPictureInPictureModeChanged(isInPictureInPictureMode,newConfig)
        pip=isInPictureInPictureMode
        if(pip) {settings=false;subpage=""}
        syncVisibility()
    }
    override fun onSaveInstanceState(outState:Bundle){outState.putBoolean("settings",settings);outState.putString("subpage",subpage);super.onSaveInstanceState(outState)}
    override fun onDestroy(){GeckoHost.uiEvent("view released");view?.releaseSession();view=null;super.onDestroy()}
}
