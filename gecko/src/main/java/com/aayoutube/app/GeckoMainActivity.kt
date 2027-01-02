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
    private fun eligiblePip() = !GeckoHost.authenticationActive && !GeckoHost.carShown && GeckoPolicy.canEnterPip(pipSupported, started, settings, pip, GeckoHost.playing)
    private fun pipParams(auto: Boolean): PictureInPictureParams {
        val builder = PictureInPictureParams.Builder().setAspectRatio(Rational(16,9))
        if (Build.VERSION.SDK_INT >= 31) builder.setAutoEnterEnabled(auto).setSeamlessResizeEnabled(false)
        return builder.build()
    }
    private fun updatePip() {
        if (pipSupported && !pip && Build.VERSION.SDK_INT >= 31)
            runCatching { setPictureInPictureParams(pipParams(autoPip && eligiblePip() && GeckoHost.thermalLevel<3)) }
    }
    private fun enterPip() {
        if (eligiblePip()) {
            GeckoHost.phonePipLayout(true)
            if(!runCatching { enterPictureInPictureMode(pipParams(false)) }.getOrDefault(false))GeckoHost.phonePipLayout(false)
        }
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
        subpage=GeckoSettingsPage.fromKey(savedInstanceState?.getString("subpage").orEmpty()).key
        val browser=GeckoView(this).also { it.setSession(GeckoHost.ensure(this)) }
        GeckoHost.uiEvent("view attached")
        view=browser; if(savedInstanceState==null) handle(intent)
        setContent { AAYoutubeTheme {
            LaunchedEffect(started,settings,pip,autoPip,GeckoHost.playing,GeckoHost.thermalLevel,GeckoHost.authenticationActive) { updatePip() }
            LaunchedEffect(GeckoHost.status){if(GeckoHost.status=="Stopped")finishAndRemoveTask()}
            LaunchedEffect(GeckoHost.fullscreen,pip,settings){
                val bars=WindowCompat.getInsetsController(window,window.decorView)
                bars.systemBarsBehavior=WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
                if(GeckoHost.fullscreen&&!settings&&!pip)bars.hide(WindowInsetsCompat.Type.systemBars()) else bars.show(WindowInsetsCompat.Type.systemBars())
            }
            BackHandler(enabled=!pip) { if(settings&&subpage.isNotEmpty())subpage="" else if(settings)changeSettings(false) else GeckoHost.back() }
            // Legacy Tab.Watch is the entire browser (home/search/watch/account), not
            // a detected video. The menu must work even if the extension is unavailable.
            val railAllowed=GeckoPolicy.floatingMenuAllowed(started,settings,pip)&&!GeckoHost.authenticationActive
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
                        Column(Modifier.fillMaxSize()){
                            if(!settings&&!pip&&GeckoHost.authenticationActive)Surface(color=MaterialTheme.colorScheme.surface){
                                Row(Modifier.fillMaxWidth().padding(horizontal=12.dp),verticalAlignment=Alignment.CenterVertically){
                                    Text("Google account",Modifier.weight(1f),style=MaterialTheme.typography.titleMedium)
                                    TextButton(onClick=GeckoHost::home){Text("Return to YouTube")}
                                }
                            }
                            AndroidView(factory={browser},modifier=Modifier.weight(1f).fillMaxWidth(),update={v->
                            v.importantForAccessibility=if(settings)View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS else View.IMPORTANT_FOR_ACCESSIBILITY_AUTO
                            if(settings&&v.hasFocus())v.clearFocus()
                            })
                        }
                        if(!settings&&started&&!pip){
                            if(!GeckoHost.authenticationActive)GeckoLyricsOverlay(Modifier.align(Alignment.BottomCenter))
                            if(GeckoHost.pageLoading&&GeckoHost.pageProblem.isEmpty())LinearProgressIndicator(progress={GeckoHost.pageProgress/100f},modifier=Modifier.align(Alignment.TopCenter).fillMaxWidth())
                            if(GeckoHost.pageProblem.isNotEmpty()&&!GeckoHost.playing&&!GeckoHost.authenticationActive){
                                Surface(Modifier.align(Alignment.BottomCenter).padding(12.dp),shape=MaterialTheme.shapes.medium){
                                    Row(Modifier.padding(8.dp),verticalAlignment=Alignment.CenterVertically){Text(GeckoHost.pageProblem,Modifier.weight(1f));TextButton(onClick=GeckoHost::reloadPage){Text("Retry")}}
                                }
                            }
                            if(railAllowed&&railVisible)GeckoFloatingRail(maxWidth,maxHeight,onActivity=::revealRail,
                                onSettings={changeSettings(true)},onQuit={GeckoHost.quit();finishAndRemoveTask()},onPip=if(pipSupported) ::enterPip else null)
                        }
                    }
                    if(settings&&!pip) Surface(Modifier.fillMaxSize().zIndex(30f),color=MaterialTheme.colorScheme.background){
                        GeckoSettingsScreen(page=GeckoSettingsPage.fromKey(subpage),
                            onSelect={subpage=it.key},
                            onHome={changeSettings(false)},
                            onAccount={changeSettings(false);GeckoHost.openAccount()},
                            onQuit={GeckoHost.quit();finishAndRemoveTask()},
                            pipSupported=pipSupported,autoPip=autoPip,
                            onAutoPip={autoPip=it;prefs.edit().putBoolean("auto_pip",it).apply();getSharedPreferences("aay_features",MODE_PRIVATE).edit().putBoolean("autoPip",it).apply();updatePip()},
                            openSaved={id,seconds->changeSettings(false);GeckoHost.openSaved(id,seconds)})
                    }
                }
            }
        } }
    }
    private fun changeSettings(open:Boolean) {if(open)GeckoHost.exitFullscreen();settings=open;subpage="";GeckoHost.uiEvent(if(open)"settings opened" else "browser shown");if(!open)revealRail();syncVisibility()}
    private fun syncVisibility(){GeckoHost.visibility(started,pip||!settings);updatePip()}
    private fun handle(intent:Intent?) {
        val url=when(intent?.action) {Intent.ACTION_VIEW->intent.dataString;Intent.ACTION_SEND->intent.getStringExtra(Intent.EXTRA_TEXT);else->null}
        if(url!=null){
            val link=YouTubeSharedLink.find(url)?.replaceFirst("http://","https://")?:url.trim().takeIf{intent?.action==Intent.ACTION_VIEW}
            if(link!=null&&GeckoPolicy.allowedExternalIntent(link)){changeSettings(false);GeckoHost.open(link)}
        }
    }
    override fun onNewIntent(intent:Intent) {super.onNewIntent(intent);setIntent(intent);handle(intent)}
    override fun onResume(){super.onResume();if(!isInPictureInPictureMode)GeckoHost.phonePipLayout(false);GeckoUpdater.resume(this)}
    override fun onStart(){super.onStart();started=true;pip=isInPictureInPictureMode;syncVisibility()}
    override fun onStop(){started=false;if(!isInPictureInPictureMode)GeckoHost.phonePipLayout(false);GeckoHost.visibility(false,false);super.onStop()}
    override fun onUserLeaveHint(){super.onUserLeaveHint();if(Build.VERSION.SDK_INT<31 && autoPip && GeckoHost.thermalLevel<3) enterPip()}
    override fun onPictureInPictureUiStateChanged(pipState:android.app.PictureInPictureUiState){
        super.onPictureInPictureUiStateChanged(pipState)
        if(Build.VERSION.SDK_INT>=35&&pipState.isTransitioningToPip&&!GeckoHost.carShown)GeckoHost.phonePipLayout(true)
    }
    override fun onPictureInPictureModeChanged(isInPictureInPictureMode:Boolean,newConfig:Configuration){
        super.onPictureInPictureModeChanged(isInPictureInPictureMode,newConfig)
        pip=isInPictureInPictureMode
        if(pip) {settings=false;subpage=""}
        GeckoHost.phonePipLayout(pip&&!GeckoHost.carShown)
        syncVisibility()
    }
    override fun onSaveInstanceState(outState:Bundle){outState.putBoolean("settings",settings);outState.putString("subpage",subpage);super.onSaveInstanceState(outState)}
    override fun onDestroy(){GeckoHost.uiEvent("view released");view?.releaseSession();view=null;super.onDestroy()}
}
