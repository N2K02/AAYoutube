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
import androidx.compose.material.icons.filled.Fullscreen
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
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
import android.graphics.Rect

class GeckoMainActivity : ComponentActivity() {
    private var view: GeckoView?=null
    private var started by mutableStateOf(false)
    private var pip by mutableStateOf(false)
    private var autoPip by mutableStateOf(false)
    private var mini by mutableStateOf(false)
    private var pipPending by mutableStateOf(false)
    private var lastAutoPip:Pair<Boolean,Boolean>?=null
    private val pipHandler=android.os.Handler(android.os.Looper.getMainLooper())
    private val cancelPendingPip=Runnable{if(!isInPictureInPictureMode){pipPending=false;lastAutoPip=null;GeckoHost.phonePipLayout(false);syncVisibility()}}
    private fun preparePip(){
        if(pipPending||pip)return
        pipPending=true;GeckoHost.uiEvent("pip preparing");GeckoHost.phonePipLayout(true);syncVisibility()
        pipHandler.removeCallbacks(cancelPendingPip);pipHandler.postDelayed(cancelPendingPip,2500L)
    }
    private val prefs by lazy { getSharedPreferences("gecko_settings", MODE_PRIVATE) }
    private val pipSupported get() = packageManager.hasSystemFeature(PackageManager.FEATURE_PICTURE_IN_PICTURE)
    private fun eligiblePip() = !GeckoHost.authenticationActive && !GeckoHost.carShown && GeckoPolicy.canEnterPip(pipSupported, started, settings, pip, GeckoHost.playing)
    private fun pipParams(auto: Boolean): PictureInPictureParams {
        val builder = PictureInPictureParams.Builder().setAspectRatio(Rational(16,9))
        if(mini&&!pip){val rect=Rect();if(view?.getGlobalVisibleRect(rect)==true&&!rect.isEmpty)builder.setSourceRectHint(rect)}
        if (Build.VERSION.SDK_INT >= 31) builder.setAutoEnterEnabled(auto).setSeamlessResizeEnabled(false)
        return builder.build()
    }
    private fun updatePip() {
        if (!pipSupported||pip||pipPending||Build.VERSION.SDK_INT<31)return
        val enable=autoPip&&eligiblePip()&&GeckoHost.thermalLevel<3
        val key=enable to mini
        if(lastAutoPip==key)return
        if(runCatching{setPictureInPictureParams(pipParams(enable))}.isSuccess)lastAutoPip=key
    }
    private fun enterPip() {
        if (eligiblePip()) {
            preparePip()
            if(!runCatching { enterPictureInPictureMode(pipParams(false)) }.getOrDefault(false)){
                pipHandler.removeCallbacks(cancelPendingPip);pipPending=false;lastAutoPip=null;GeckoHost.phonePipLayout(false);syncVisibility()
            }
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
        val browser=GeckoView(this).also { player->
            // Use Gecko's default SurfaceView; establish stacking once before attaching.
            // The browse SurfaceView stays below the original player, both below Compose controls.
            for(i in 0 until player.childCount)(player.getChildAt(i) as? android.view.SurfaceView)?.setZOrderMediaOverlay(true)
            if(!GeckoHost.browserDataBusy)player.setSession(GeckoHost.ensure(this))
        }
        GeckoHost.uiEvent("view attached")
        view=browser
        mini=savedInstanceState?.getBoolean("mini")==true&&GeckoHost.canUseAppMini
        GeckoHost.phoneMiniLayout(mini)
        if(savedInstanceState==null&&!GeckoHost.browserDataBusy) handle(intent)
        setContent { AAYoutubeTheme {
            LaunchedEffect(started,settings,pip,autoPip,mini,GeckoHost.playing,GeckoHost.thermalLevel,GeckoHost.authenticationActive,GeckoHost.carShown) { updatePip() }
            LaunchedEffect(GeckoHost.carShown,GeckoHost.authenticationActive){if(GeckoHost.carShown||GeckoHost.authenticationActive)changeMini(false)}
            LaunchedEffect(GeckoHost.status){if(GeckoHost.status=="Stopped")finishAndRemoveTask()}
            LaunchedEffect(GeckoHost.browserDataBusy){
                if(!GeckoHost.browserDataBusy&&GeckoHost.status!="Stopped"&&browser.session==null){browser.setSession(GeckoHost.ensure(this@GeckoMainActivity));syncVisibility()}
            }
            if(GeckoHost.browserDataBusy)AlertDialog(onDismissRequest={},title={Text("Clearing browser data")},text={Row(verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(16.dp)){CircularProgressIndicator(Modifier.size(24.dp));Text("Please keep the app open.")}},confirmButton={})
            LaunchedEffect(GeckoHost.fullscreen,pip,settings){
                val bars=WindowCompat.getInsetsController(window,window.decorView)
                bars.systemBarsBehavior=WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
                if(GeckoHost.fullscreen&&!settings&&!pip)bars.hide(WindowInsetsCompat.Type.systemBars()) else bars.show(WindowInsetsCompat.Type.systemBars())
            }
            BackHandler(enabled=!pip) { if(settings&&subpage.isNotEmpty())subpage="" else if(settings)changeSettings(false) else if(mini){if(!GeckoHost.browseBack())changeMini(false)} else GeckoHost.back() }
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
                val compact=pip||pipPending
                Box(if(compact||immersive) Modifier.fillMaxSize() else Modifier.fillMaxSize().safeDrawingPadding()) {
                    // Keep one AndroidView at one composition position for the entire Activity.
                    BoxWithConstraints(Modifier.fillMaxSize()){
                        val small=mini&&!compact&&!GeckoHost.carShown
                        val miniWidth=minOf(224.dp,(maxWidth-24.dp).coerceAtLeast(120.dp))
                        if(small&&started&&!settings){
                            GeckoBrowsePane(onVideo={url->changeMini(false);GeckoHost.open(url)})
                        }
                        // Same player view and session: resize only; never detach or reload for Home.
                        Column(if(small)Modifier.align(Alignment.BottomEnd).padding(end=12.dp,bottom=76.dp).size(miniWidth,miniWidth*9f/16f+36.dp).zIndex(3f) else Modifier.fillMaxSize()){
                            if(!settings&&!compact&&GeckoHost.authenticationActive)Surface(color=MaterialTheme.colorScheme.surface){
                                Row(Modifier.fillMaxWidth().padding(horizontal=12.dp),verticalAlignment=Alignment.CenterVertically){
                                    Text("Google account",Modifier.weight(1f),style=MaterialTheme.typography.titleMedium)
                                    TextButton(onClick=GeckoHost::home){Text("Return to YouTube")}
                                }
                            }
                            AndroidView(factory={browser},modifier=Modifier.weight(1f).fillMaxWidth(),update={v->
                            v.importantForAccessibility=if(settings)View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS else View.IMPORTANT_FOR_ACCESSIBILITY_AUTO
                            if(settings&&v.hasFocus())v.clearFocus()
                            })
                            if(small)Surface(color=MaterialTheme.colorScheme.surfaceContainerHigh){
                                Row(Modifier.fillMaxWidth().height(36.dp),verticalAlignment=Alignment.CenterVertically){
                                    IconButton(onClick={if(GeckoHost.playing)GeckoHost.pause() else GeckoHost.play()},modifier=Modifier.size(36.dp)){Icon(if(GeckoHost.playing)Icons.Filled.Pause else Icons.Filled.PlayArrow,if(GeckoHost.playing)"Pause mini player" else "Play mini player")}
                                    Text(GeckoHost.title,Modifier.weight(1f),maxLines=1,overflow=androidx.compose.ui.text.style.TextOverflow.Ellipsis,style=MaterialTheme.typography.labelMedium)
                                    IconButton(onClick={changeMini(false)},modifier=Modifier.size(36.dp)){Icon(Icons.Filled.Fullscreen,"Expand mini player")}
                                    IconButton(onClick={GeckoHost.pause();changeMini(false);GeckoHost.home()},modifier=Modifier.size(36.dp)){Icon(Icons.Filled.Close,"Close mini player")}
                                }
                            }
                        }
                        if(!settings&&started&&!compact){
                            if(!GeckoHost.authenticationActive&&!small)GeckoLyricsOverlay(Modifier.align(Alignment.BottomCenter))
                            if(GeckoHost.pageLoading&&GeckoHost.pageProblem.isEmpty())LinearProgressIndicator(progress={GeckoHost.pageProgress/100f},modifier=Modifier.align(Alignment.TopCenter).fillMaxWidth())
                            if(GeckoHost.pageProblem.isNotEmpty()&&!GeckoHost.playing&&!GeckoHost.authenticationActive){
                                Surface(Modifier.align(Alignment.BottomCenter).padding(12.dp),shape=MaterialTheme.shapes.medium){
                                    Row(Modifier.padding(8.dp),verticalAlignment=Alignment.CenterVertically){Text(GeckoHost.pageProblem,Modifier.weight(1f));TextButton(onClick=GeckoHost::reloadPage){Text("Retry")}}
                                }
                            }
                            if(railAllowed&&railVisible)GeckoFloatingRail(maxWidth,maxHeight,onActivity=::revealRail,
                                onHome=::floatingHome,onSettings={changeSettings(true)},onQuit={GeckoHost.quit();finishAndRemoveTask()},onPip=if(pipSupported) ::enterPip else null)
                        }
                    }
                    if(settings&&!compact) Surface(Modifier.fillMaxSize().zIndex(30f),color=MaterialTheme.colorScheme.background){
                        GeckoSettingsScreen(page=GeckoSettingsPage.fromKey(subpage),
                            onSelect={subpage=it.key},
                            onHome={changeSettings(false)},
                            onBrowserData={action->changeMini(false);GeckoHost.clearBrowserData(action){view?.releaseSession()}},
                            onQuit={GeckoHost.quit();finishAndRemoveTask()},
                            pipSupported=pipSupported,autoPip=autoPip,
                            onAutoPip={autoPip=it;prefs.edit().putBoolean("auto_pip",it).apply();getSharedPreferences("aay_features",MODE_PRIVATE).edit().putBoolean("autoPip",it).apply();updatePip()},
                            openSaved={id,seconds->changeMini(false);changeSettings(false);GeckoHost.openSaved(id,seconds)})
                    }
                }
            }
        } }
    }
    private fun changeMini(value:Boolean){if(mini==value)return;if(value)GeckoHost.exitFullscreen();GeckoHost.phoneMiniLayout(value);mini=value;updatePip()}
    private fun floatingHome(){
        if(mini){GeckoHost.browseHome();return}
        if(GeckoHost.canUseAppMini)changeMini(true) else GeckoHost.homeFromRail()
    }
    private fun changeSettings(open:Boolean) {if(open)GeckoHost.exitFullscreen();settings=open;subpage="";GeckoHost.uiEvent(if(open)"settings opened" else "browser shown");if(!open)revealRail();syncVisibility()}
    private fun syncVisibility(){val visible=GeckoPolicy.phoneVisible(started,pip,pipPending);GeckoHost.visibility(visible,pip||pipPending||!settings);updatePip()}
    private fun handle(intent:Intent?) {
        if(GeckoHost.browserDataBusy)return
        if(intent?.action=="android.media.action.MEDIA_PLAY_FROM_SEARCH"){
            val query=intent.getStringExtra(android.app.SearchManager.QUERY).orEmpty().trim().take(250)
            if(query.isNotEmpty()){changeMini(false);changeSettings(false);GeckoHost.search(query)}
            else if(GeckoHost.hasMedia)GeckoHost.play()
            return
        }
        val url=when(intent?.action) {Intent.ACTION_VIEW->intent.dataString;Intent.ACTION_SEND->intent.getStringExtra(Intent.EXTRA_TEXT);else->null}
        if(url!=null){
            val link=YouTubeSharedLink.find(url)?.replaceFirst("http://","https://")?:url.trim().takeIf{intent?.action==Intent.ACTION_VIEW}
            if(link!=null&&GeckoPolicy.allowedExternalIntent(link)){changeMini(false);changeSettings(false);GeckoHost.open(link)}
        }
    }
    override fun onNewIntent(intent:Intent) {super.onNewIntent(intent);setIntent(intent);handle(intent)}
    override fun onResume(){super.onResume();GeckoHost.uiEvent("resume pip=$pip pending=$pipPending");if(!isInPictureInPictureMode&&!pipPending)GeckoHost.phonePipLayout(false);GeckoUpdater.resume(this)}
    override fun onPause(){GeckoHost.uiEvent("pause pip=$pip pending=$pipPending");super.onPause()}
    override fun onStart(){super.onStart();started=true;pip=isInPictureInPictureMode;syncVisibility()}
    override fun onStop(){started=false;pip=isInPictureInPictureMode;GeckoHost.uiEvent("stop pip=$pip pending=$pipPending");if(!pip&&!pipPending)GeckoHost.phonePipLayout(false);syncVisibility();super.onStop()}
    override fun onUserLeaveHint(){super.onUserLeaveHint();if(Build.VERSION.SDK_INT<31 && autoPip && GeckoHost.thermalLevel<3) enterPip()}
    override fun onPictureInPictureUiStateChanged(pipState:android.app.PictureInPictureUiState){
        super.onPictureInPictureUiStateChanged(pipState)
        if(Build.VERSION.SDK_INT>=35&&pipState.isTransitioningToPip&&!GeckoHost.carShown)preparePip()
    }
    override fun onPictureInPictureModeChanged(isInPictureInPictureMode:Boolean,newConfig:Configuration){
        super.onPictureInPictureModeChanged(isInPictureInPictureMode,newConfig)
        pip=isInPictureInPictureMode;pipPending=false;lastAutoPip=null
        pipHandler.removeCallbacks(cancelPendingPip)
        if(pip) {settings=false;subpage=""}
        GeckoHost.uiEvent("pip mode=$pip started=$started")
        GeckoHost.phonePipLayout(pip&&!GeckoHost.carShown)
        syncVisibility();if(pip)GeckoHost.reassertVisibleSession()
    }
    override fun onSaveInstanceState(outState:Bundle){outState.putBoolean("settings",settings);outState.putString("subpage",subpage);outState.putBoolean("mini",mini);super.onSaveInstanceState(outState)}
    override fun onDestroy(){pipHandler.removeCallbacks(cancelPendingPip);if(!isChangingConfigurations){GeckoHost.phonePipLayout(false);GeckoHost.phoneMiniLayout(false);GeckoHost.visibility(false,false)};GeckoHost.uiEvent("view released");view?.releaseSession();view=null;super.onDestroy()}
}
