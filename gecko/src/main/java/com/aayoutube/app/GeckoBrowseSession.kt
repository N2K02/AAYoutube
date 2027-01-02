package com.aayoutube.app

import android.os.Handler
import android.os.Looper
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.viewinterop.AndroidView
import org.json.JSONObject
import org.mozilla.geckoview.*

/** A temporary, silent browsing tab. Only the original player owns playback. */
internal class GeckoBrowseSession(runtime:GeckoRuntime,extension:WebExtension,private val onVideo:(String)->Unit){
    private val handler=Handler(Looper.getMainLooper())
    private var closed=false
    private var selected=false
    private var canBack=false
    private var port:WebExtension.Port?=null
    val session=GeckoSession(GeckoSessionSettings.Builder().usePrivateMode(false).suspendMediaWhenInactive(true)
        .userAgentMode(if(GeckoPreferences.desktop)GeckoSessionSettings.USER_AGENT_MODE_DESKTOP else GeckoSessionSettings.USER_AGENT_MODE_MOBILE)
        .viewportMode(if(GeckoPreferences.desktop)GeckoSessionSettings.VIEWPORT_MODE_DESKTOP else GeckoSessionSettings.VIEWPORT_MODE_MOBILE).build())

    private fun select(url:String){
        if(closed||selected||!GeckoPolicy.browseVideo(url))return
        selected=true
        handler.post{if(!closed)onVideo(url)}
    }
    init{
        session.navigationDelegate=object:GeckoSession.NavigationDelegate{
            override fun onCanGoBack(session:GeckoSession,canGoBack:Boolean){canBack=canGoBack}
            override fun onLoadRequest(session:GeckoSession,request:GeckoSession.NavigationDelegate.LoadRequest):GeckoResult<AllowOrDeny>{
                if(closed||!GeckoPolicy.playbackPage(request.uri))return GeckoResult.deny()
                if(GeckoPolicy.browseVideo(request.uri)){
                    if(request.hasUserGesture)select(request.uri)
                    return GeckoResult.deny()
                }
                if(request.target==GeckoSession.NavigationDelegate.TARGET_WINDOW_NEW)return GeckoResult.deny()
                return GeckoResult.allow()
            }
            override fun onLocationChange(session:GeckoSession,url:String?,perms:List<GeckoSession.PermissionDelegate.ContentPermission>,hasUserGesture:Boolean){
                if(!closed&&url!=null&&GeckoPolicy.browseVideo(url)){
                    session.stop()
                    if(hasUserGesture)select(url) else if(!selected)home()
                }
            }
        }
        session.permissionDelegate=object:GeckoSession.PermissionDelegate{
            override fun onContentPermissionRequest(session:GeckoSession,perm:GeckoSession.PermissionDelegate.ContentPermission):GeckoResult<Int> =
                GeckoResult.fromValue(GeckoSession.PermissionDelegate.ContentPermission.VALUE_DENY)
        }
        session.mediaSessionDelegate=object:MediaSession.Delegate{
            override fun onActivated(session:GeckoSession,mediaSession:MediaSession){mediaSession.muteAudio(true);mediaSession.pause()}
            override fun onPlay(session:GeckoSession,mediaSession:MediaSession){mediaSession.muteAudio(true);mediaSession.pause()}
        }
        session.open(runtime)
        session.webExtensionController.setMessageDelegate(extension,object:WebExtension.MessageDelegate{
            override fun onConnect(connection:WebExtension.Port){
                if(closed||connection.sender.session!==session||!GeckoPolicy.allowedExtension(connection.sender.url,connection.sender.isTopLevel)){
                    connection.disconnect();return
                }
                port?.disconnect();port=connection
                connection.setDelegate(object:WebExtension.PortDelegate{
                    override fun onPortMessage(message:Any,port:WebExtension.Port){
                        if(closed||this@GeckoBrowseSession.port!==port)return
                        val data=message as? JSONObject?:return
                        when(data.optString("kind")){
                            "ready"->port.postMessage(JSONObject().put("kind","browse").put("enabled",true))
                            "browseVideo"->select(data.optString("url"))
                        }
                    }
                    override fun onDisconnect(port:WebExtension.Port){if(this@GeckoBrowseSession.port===port)this@GeckoBrowseSession.port=null}
                })
            }
        },"decoderLab")
        home()
    }
    fun home(){if(!closed&&!selected)session.loadUri("https://m.youtube.com/")}
    fun back():Boolean{if(closed||selected||!canBack)return false;session.goBack();return true}
    fun close(){if(closed)return;closed=true;handler.removeCallbacksAndMessages(null);port?.disconnect();port=null;session.close()}
}

@Composable
internal fun GeckoBrowsePane(onVideo:(String)->Unit){
    val latest by rememberUpdatedState(onVideo)
    val browse=remember{GeckoHost.newBrowseSession{latest(it)}}
    if(browse==null){Text("Browsing is temporarily unavailable.");return}
    AndroidView(factory={context->GeckoView(context).apply{
        // Gecko's TextureView backend creates a new Surface on every texture update.
        // The default SurfaceView avoids that churn; the player is a media overlay above it.
        setSession(browse.session)
    }},modifier=Modifier.fillMaxSize(),onRelease={view->view.releaseSession();GeckoHost.releaseBrowse(browse)})
}
