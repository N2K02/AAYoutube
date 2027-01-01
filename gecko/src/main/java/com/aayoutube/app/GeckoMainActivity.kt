package com.aayoutube.app
import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import org.mozilla.geckoview.GeckoView

class GeckoMainActivity : ComponentActivity() {
    private var view: GeckoView?=null
    private var started=false
    private var settings by mutableStateOf(false)
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val browser=GeckoView(this).also { it.setSession(GeckoHost.ensure(this)) }
        view=browser; handle(intent)
        setContent { AAYoutubeTheme {
            BackHandler { if(settings) changeSettings(false) else GeckoHost.back() }
            Surface(Modifier.fillMaxSize()) {
                Column(Modifier.fillMaxSize().safeDrawingPadding()) {
                    Row(Modifier.fillMaxWidth().padding(12.dp),horizontalArrangement=Arrangement.SpaceBetween) {
                        Text(if(settings) "Settings" else "Home",style=MaterialTheme.typography.titleLarge)
                        Text("AAYouTube",style=MaterialTheme.typography.titleLarge)
                    }
                    Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceEvenly) {
                        TextButton(onClick={changeSettings(false);GeckoHost.home()}) { Text("Home") }
                        TextButton(onClick={changeSettings(!settings)}) { Text("Settings") }
                        TextButton(onClick={GeckoHost.quit();finishAndRemoveTask()}) { Text("Quit") }
                    }
                    if(settings) Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),verticalArrangement=Arrangement.spacedBy(8.dp)) {
                        Text("Gecko engine",style=MaterialTheme.typography.titleMedium)
                        Text(GeckoHost.status); Text("ARM64 · Background video suspension requested")
                        Text("Decoder evidence: ${GeckoHost.evidence}")
                        Text("Logs",style=MaterialTheme.typography.titleMedium);Text(GeckoHost.logs,style=MaterialTheme.typography.bodySmall)
                    } else AndroidView(factory={browser},modifier=Modifier.fillMaxSize())
                }
            }
        } }
    }
    private fun changeSettings(open:Boolean) {settings=open;GeckoHost.visibility(started,!open)}
    private fun handle(intent:Intent?) {
        val url=when(intent?.action) {Intent.ACTION_VIEW->intent.dataString;Intent.ACTION_SEND->intent.getStringExtra(Intent.EXTRA_TEXT);else->null}
        if(url!=null) GeckoHost.open(url.trim())
    }
    override fun onNewIntent(intent:Intent) {super.onNewIntent(intent);setIntent(intent);handle(intent)}
    override fun onStart(){super.onStart();started=true;GeckoHost.visibility(true,!settings)}
    override fun onStop(){started=false;GeckoHost.visibility(false,false);super.onStop()}
    override fun onDestroy(){view?.releaseSession();view=null;super.onDestroy()}
}
