package com.aayoutube.app

import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.BiasAlignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import kotlinx.coroutines.delay
import org.mozilla.geckoview.MediaSession

/** One overlay, no change to Gecko's display geometry. Portrait rail / landscape pill. */
@Composable
internal fun BoxScope.GeckoFloatingRail(width:Dp,height:Dp,onActivity:()->Unit,onSettings:()->Unit,onQuit:()->Unit,onPip:(()->Unit)?=null){
    val landscape=width>height
    val context=LocalContext.current
    val left=GeckoPreferences.controlsLeft
    val saved=if(landscape)GeckoPreferences.landscapePosition else GeckoPreferences.portraitPosition
    var pos by remember(landscape){mutableFloatStateOf(saved)}
    var railPx by remember(landscape){mutableFloatStateOf(0f)}
    val containerPx=with(LocalDensity.current){(if(landscape)width else height).toPx()}
    val travel by rememberUpdatedState((containerPx-railPx-16f).coerceAtLeast(0f))
    val activity by rememberUpdatedState(onActivity)
    val bias=GeckoPolicy.railPosition(pos)*2f-1f
    val alignment=if(landscape)BiasAlignment(bias,-1f) else BiasAlignment(if(left)-1f else 1f,bias)
    val drag=Modifier.onSizeChanged{railPx=(if(landscape)it.width else it.height).toFloat()}
        .pointerInput(landscape){
            val save={GeckoPreferences.saveRailPosition(landscape,pos)}
            detectDragGestures(onDragEnd=save,onDragCancel=save){change,amount->
                change.consume();pos=GeckoPolicy.dragRail(pos,if(landscape)amount.x else amount.y,travel);activity()
            }
        }
    val has=GeckoHost.hasMedia
    val playing=GeckoHost.playing
    val videoId=GeckoHost.videoId
    var pending by remember{mutableStateOf("")}
    var sourceId by remember{mutableStateOf("")}
    LaunchedEffect(pending,playing,videoId){
        if(pending=="play"&&playing || pending=="pause"&&!playing || pending in listOf("next","prev")&&videoId.isNotEmpty()&&videoId!=sourceId)pending=""
    }
    LaunchedEffect(pending){if(pending.isNotEmpty()){delay(5000);pending=""}}
    val canSeek=GeckoHost.supports(MediaSession.Feature.SEEK_TO)&&GeckoHost.positionMs>=0
    val canNext=GeckoHost.supports(MediaSession.Feature.NEXT_TRACK)||GeckoPreferences.skipSeeks&&canSeek
    val canPrev=GeckoHost.supports(MediaSession.Feature.PREVIOUS_TRACK)||GeckoPreferences.skipSeeks&&canSeek
    val fitVisible=landscape||GeckoHost.fullscreen
    val count=(if(fitVisible)10 else 9)+(if(onPip!=null)1 else 0)
    val button=if(landscape)((width-24.dp-2.dp*(count-1))/count).coerceIn(28.dp,44.dp) else ((height-24.dp-2.dp*(count-1))/count).coerceIn(28.dp,44.dp)
    val iconSize=minOf(24.dp,button*.55f)
    val controls:@Composable ()->Unit={
        RailIcon(Icons.AutoMirrored.Filled.ArrowBack,"Back",button,iconSize){activity();GeckoHost.back()}
        RailIcon(Icons.Filled.Home,"YouTube home",button,iconSize){activity();GeckoHost.home()}
        FilledTonalIconButton(onClick={
            activity();pending=if(playing)"pause" else "play";sourceId=videoId
            if(playing)GeckoHost.pause() else GeckoHost.play()
        },enabled=GeckoPolicy.transportReady(has,true,pending.isNotEmpty()),modifier=Modifier.size(button)){
            Icon(if(playing)Icons.Filled.Pause else Icons.Filled.PlayArrow,if(playing)"Pause" else "Play",Modifier.size(iconSize))
        }
        RailIcon(Icons.Filled.SkipPrevious,"Previous",button,iconSize,GeckoPolicy.transportReady(has,canPrev,pending.isNotEmpty())){
            activity();if(!GeckoPreferences.skipSeeks){pending="prev";sourceId=videoId};GeckoHost.previous()
        }
        RailIcon(Icons.Filled.SkipNext,"Next",button,iconSize,GeckoPolicy.transportReady(has,canNext,pending.isNotEmpty())){
            activity();if(!GeckoPreferences.skipSeeks){pending="next";sourceId=videoId};GeckoHost.next()
        }
        RailIcon(Icons.Filled.MusicNote,"Lyrics",button,iconSize,LyricsPrefs.enabled&&videoId.isNotEmpty()){
            activity();LyricsPrefs.set(context,"show",!LyricsPrefs.shown)
        }
        if(fitVisible)RailIcon(Icons.Filled.AspectRatio,"Video fit: "+GeckoPreferences.fit,button,iconSize){
            activity();val fits=GeckoPreferences.fits;GeckoPreferences.selectFit(fits[(fits.indexOf(GeckoPreferences.fit)+1)%fits.size])
        }
        RailIcon(if(GeckoLibrary.favourites.any{it.id==videoId})Icons.Filled.Favorite else Icons.Filled.FavoriteBorder,
            if(GeckoLibrary.favourites.any{it.id==videoId})"Remove favourite" else "Favourite",button,iconSize,videoId.isNotEmpty()){
            activity();GeckoHost.favourite()
        }
        if(onPip!=null)RailIcon(Icons.Filled.PictureInPictureAlt,"Picture in picture",button,iconSize,playing){activity();onPip()}
        RailIcon(Icons.Filled.Settings,"Settings",button,iconSize){activity();onSettings()}
        RailIcon(Icons.Filled.Close,"Quit",button,iconSize){onQuit()}
    }
    Surface(Modifier.align(alignment).padding(8.dp).zIndex(20f).then(drag),shape=RoundedCornerShape(50),
        color=MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha=.88f),tonalElevation=3.dp,shadowElevation=6.dp){
        if(landscape)Row(Modifier.padding(4.dp),horizontalArrangement=Arrangement.spacedBy(2.dp),verticalAlignment=Alignment.CenterVertically){controls()}
        else Column(Modifier.padding(4.dp),verticalArrangement=Arrangement.spacedBy(2.dp),horizontalAlignment=Alignment.CenterHorizontally){controls()}
    }
}
@Composable
private fun RailIcon(icon:ImageVector,description:String,button:Dp,iconSize:Dp,enabled:Boolean=true,action:()->Unit){
    IconButton(onClick=action,enabled=enabled,modifier=Modifier.size(button)){
        Icon(icon,description,Modifier.size(iconSize))
    }
}
