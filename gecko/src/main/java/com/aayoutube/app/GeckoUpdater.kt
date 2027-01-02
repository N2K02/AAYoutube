package com.aayoutube.app
import android.app.Activity
import android.content.Context
import android.os.Build
import android.util.Log
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.window.Dialog
import dev.n2k02.updater.*

internal object GeckoUpdater {
    private var app:Context?=null
    private var controller by mutableStateOf<UpdaterController?>(null)
    val current get()=controller
    private val experimentalDefault get()=BuildConfig.VERSION_NAME.contains("-experimental.")
    var experimental by mutableStateOf(experimentalDefault)
        private set
    val guard=UpdateInstallGuard { !GeckoHost.playing }
    fun init(context:Context){
        if(controller!=null) return
        app=context.applicationContext
        experimental=prefs(context).getBoolean("experimentalEnabled",experimentalDefault)
        controller=create(context,experimental)
    }
    private fun prefs(context:Context)=context.getSharedPreferences("gecko_tracked_updater_v1",Context.MODE_PRIVATE)
    @Suppress("DEPRECATION")
    private fun create(context:Context,enabled:Boolean):UpdaterController?=try{
        val info=context.packageManager.getPackageInfo(context.packageName,0)
        val code=if(Build.VERSION.SDK_INT>=28) info.longVersionCode else info.versionCode.toLong()
        UpdaterController(context.applicationContext,UpdateConfig(repository="N2K02/AAYoutube",packageName=context.packageName,
            installedVersionCode=code,experimentalEnabled=enabled),releaseSource=GeckoReleaseSource(),offerPreferences=prefs(context))
    }catch(e:Exception){Log.w("AAYouTube-Gecko","Updater initialization failed: "+e.javaClass.simpleName);null}
    fun select(enabled:Boolean){
        if(enabled==experimental) return
        val context=app?:return
        val replacement=create(context,enabled)?:return
        controller?.cancel()
        prefs(context).edit().putBoolean("experimentalEnabled",enabled).apply()
        experimental=enabled;controller=replacement;replacement.check(manual=true)
    }
    fun resume(activity:Activity){controller?.onHostResume(activity,guard)}
}
@Composable
internal fun GeckoUpdaterPanel(){
    val context=LocalContext.current
    Text("Updates",style=MaterialTheme.typography.titleMedium)
    Text("Gecko-only updates. Pause playback before manual installation; legacy releases are excluded.")
    val controller=GeckoUpdater.current
    if(controller==null){Button(onClick={GeckoUpdater.init(context)}){Text("Retry updater")}}
    else {
        var open by remember {mutableStateOf(false)}
        Button(onClick={open=true}){Text("About & updates")}
        if(open) Dialog(onDismissRequest={open=false}){
            Surface(Modifier.fillMaxSize()){
                Column {
                    TextButton(onClick={open=false}){Text("Close")}
                    N2K02UpdatePage(controller=controller,installGuard=GeckoUpdater.guard,
                        modifier=Modifier.fillMaxWidth().weight(1f),experimentalEnabled=GeckoUpdater.experimental,
                        onExperimentalEnabledChange=GeckoUpdater::select)
                }
            }
        }
    }
}
