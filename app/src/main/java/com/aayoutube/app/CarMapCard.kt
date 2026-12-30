package com.aayoutube.app

import android.content.Context
import android.graphics.SurfaceTexture
import android.os.SystemClock
import android.view.Gravity
import android.view.Surface
import android.view.TextureView
import android.widget.FrameLayout
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AspectRatio
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Map
import androidx.compose.material.icons.filled.OpenInFull
import androidx.compose.material.icons.filled.OpenWith
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlin.math.roundToInt

/** Where the card was last put; the same in every car. */
private class MapCardMemory(context: Context) {
    private val prefs = context.applicationContext.getSharedPreferences("car_map_card", Context.MODE_PRIVATE)
    fun load() = MapCardPlace().let { d ->
        MapCardPolicy.normalize(MapCardPlace(prefs.getFloat("x", d.x), prefs.getFloat("y", d.y), prefs.getFloat("size", d.size)))
    }
    fun save(p: MapCardPlace) = prefs.edit().putFloat("x", p.x).putFloat("y", p.y).putFloat("size", p.size).apply()
}

/**
 * The running Google Maps or Waze in a card over the car's video. It lies above the video's own view and never
 * touches it: the page, its sound and its size stay as they are. Off in Settings, nothing in here is made.
 */
@Composable
internal fun CarMapCard(owner: String, modifier: Modifier = Modifier) {
    val flags by Features.state.collectAsState()
    if (!flags.mapCard) return
    val context = LocalContext.current
    val activeHost by WebHost.activeCarHost.collectAsState()
    val mode by WebHost.mode.collectAsState()
    val watchPage by WebHost.onWatchPage.collectAsState()
    // Position reports come every 1.4 s: the card is drawn again only when playing changes.
    val playing by remember { WebHost.snapshot.map { it.playing }.distinctUntilChanged() }.collectAsState(WebHost.snapshot.value.playing)
    val map by RunningMap.state.collectAsState()
    val playsNow = MapCardPolicy.wanted(flags.mapCard, activeHost == owner, mode == WebHost.PlayerMode.FULL, watchPage, playing)
    var wanted by remember { mutableStateOf(playsNow) }
    LaunchedEffect(playsNow) {
        if (!playsNow) delay(MapCardPolicy.LINGER_MS)
        wanted = playsNow
    }
    val closed by RunningMap.closed.collectAsState()
    val answered by RunningMap.answered.collectAsState()
    val asks = MapCardPolicy.asks(wanted, map.sharing, closed, answered, RunningMap.supported)
    LaunchedEffect(wanted) { RunningMap.carVideo.set(owner, wanted) }
    LaunchedEffect(asks) { context.applicationContext.let { if (asks) MapShare.ask(it) else MapShare.askNoMore(it) } }
    DisposableEffect(owner) {
        onDispose {
            RunningMap.carVideo.set(owner, false)
            // Android Auto made its window anew: the new one has its own say.
            if (RunningMap.carVideo.owner.value == null) MapShare.askNoMore(context.applicationContext)
        }
    }
    val shown = MapCardPolicy.shown(wanted, map.sharing, map.visible, closed)
    LaunchedEffect(shown) {
        RunningMap.log(if (shown) "card shown" else
            "card hidden: video=$wanted sharing=${map.sharing} seen=${map.visible} closed=$closed")
    }

    BoxWithConstraints(modifier.fillMaxSize().padding(12.dp)) {
        val density = LocalDensity.current
        val memory = remember { MapCardMemory(context) }
        var place by remember { mutableStateOf(memory.load()) }
        val roomX = with(density) { maxWidth.toPx() }
        val roomY = with(density) { maxHeight.toPx() }
        val aspect = MapCardPolicy.aspect(map.width, map.height)
        val (width, height) = MapCardPolicy.card(roomX, roomY, aspect, place.size)
        val left = (roomX - width).coerceAtLeast(0f) * place.x
        val top = (roomY - height).coerceAtLeast(0f) * place.y
        // Gestures outlive one drawing: they have to read what holds now, not what held when they began.
        val room by rememberUpdatedState(MapCardRoom(roomX, roomY, aspect))

        var controls by remember { mutableStateOf(false) }
        var touched by remember { mutableIntStateOf(0) }
        LaunchedEffect(controls, touched) {
            if (controls) { delay(6_000L); controls = false }
        }
        fun put(next: MapCardPlace, how: String) {
            place = next
            memory.save(next)
            RunningMap.log("card $how: x=${percent(next.x)} y=${percent(next.y)} size=${percent(next.size)}")
        }

        AnimatedVisibility(
            visible = shown,
            enter = fadeIn() + scaleIn(initialScale = 0.92f), exit = fadeOut() + scaleOut(targetScale = 0.92f),
            modifier = Modifier.offset { IntOffset(left.roundToInt(), top.roundToInt()) }
                .size(with(density) { width.toDp() }, with(density) { height.toDp() }),
        ) {
            // Round and easy to press on every screen, but never more than the card itself has room for.
            val wide = with(density) { width.toDp() }
            val shape = RoundedCornerShape(minOf(28.dp, wide * 0.1f))
            val button = minOf(48.dp, (wide - 32.dp) / 3)
            Surface(
                shape = shape,
                color = MaterialTheme.colorScheme.surfaceContainerHigh,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f)),
                shadowElevation = 8.dp,
                modifier = Modifier.fillMaxSize(),
            ) {
                Box(Modifier.fillMaxSize()) {
                    AndroidView(
                        modifier = Modifier.fillMaxSize(),
                        factory = { MapPictureView(it) },
                        update = { it.content(map.width, map.height) },
                        onRelease = { it.close() },
                    )
                    // Above the picture: a touch on the card is for the card, never for the video under it.
                    Box(Modifier.fillMaxSize()
                        .pointerInput(Unit) { detectTapGestures { controls = !controls; touched++ } }
                        .pointerInput(Unit) {
                            detectDragGestures(onDragEnd = { put(place, "moved") }) { change, drag ->
                                change.consume()
                                val (w, h) = MapCardPolicy.card(room.width, room.height, room.aspect, place.size)
                                place = MapCardPolicy.moved(place, drag.x, drag.y, room.width - w, room.height - h)
                            }
                        })
                    if (controls) Row(
                        Modifier.align(Alignment.TopCenter).padding(8.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        CardButton(button, Icons.Filled.OpenWith, "Move the map") { touched++; put(MapCardPolicy.nextCorner(place), "moved") }
                        CardButton(button, Icons.Filled.AspectRatio, "Change the map's size") { touched++; put(MapCardPolicy.nextSize(place), "resized") }
                        CardButton(button, Icons.Filled.Close, "Hide the map") { RunningMap.closed.value = true; controls = false }
                    }
                    Icon(Icons.Filled.OpenInFull, contentDescription = "Drag to resize the map",
                        tint = MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier.align(Alignment.BottomEnd).size(button).pointerInput(Unit) {
                            detectDragGestures(onDragEnd = { put(place, "resized") }) { change, drag ->
                                change.consume()
                                val (w, h) = MapCardPolicy.card(room.width, room.height, room.aspect, place.size)
                                val x = (room.width - w) * place.x
                                val y = (room.height - h) * place.y
                                val next = MapCardPolicy.resized(place, drag.x, drag.y, room.height, room.aspect)
                                val (nw, nh) = MapCardPolicy.card(room.width, room.height, room.aspect, next.size)
                                place = MapCardPolicy.keepCorner(x, y, room.width - nw, room.height - nh, next)
                            }
                        }.padding(button * 0.28f).alpha(if (controls) 0.9f else 0f))
                }
            }
        }
    }
}

/** In the car's video controls while a map is shared: hides the card and brings it back. */
@Composable
internal fun rememberMapButton(): Boolean {
    val flags by Features.state.collectAsState()
    val map by RunningMap.state.collectAsState()
    return flags.mapCard && map.sharing
}

@Composable
internal fun MapButton(size: BarSize, onClick: () -> Unit) {
    val closed by RunningMap.closed.collectAsState()
    BarIcon(Icons.Filled.Map, if (closed) "Show the map" else "Hide the map", size, onClick = {
        RunningMap.closed.value = !closed
        onClick()
    })
}

private data class MapCardRoom(val width: Float, val height: Float, val aspect: Float)

private fun percent(share: Float) = "${(share * 100).roundToInt()}%"

@Composable
private fun CardButton(size: Dp, icon: ImageVector, label: String, onClick: () -> Unit) {
    FilledTonalIconButton(onClick = onClick, modifier = Modifier.size(size)) {
        Icon(icon, contentDescription = label, modifier = Modifier.size(size / 2))
    }
}

/**
 * Android draws the shared window into this view, as wide as the card and in the window's own shape; the card
 * shows a part of it. A TextureView, because it is cut to the round corners and moves with the card.
 */
private class MapPictureView(context: Context) : FrameLayout(context), TextureView.SurfaceTextureListener {
    private val picture = TextureView(context).also { it.surfaceTextureListener = this }
    private val rate = MapPictureRate()
    private var surface: Surface? = null
    private var contentWidth = 0
    private var contentHeight = 0

    init { addView(picture, LayoutParams(1, 1, Gravity.TOP or Gravity.CENTER_HORIZONTAL)) }

    fun content(width: Int, height: Int) {
        if (width == contentWidth && height == contentHeight) return
        contentWidth = width; contentHeight = height
        fit()
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        post(::fit) // not in the middle of a layout
    }

    private fun fit() {
        if (width <= 0 || height <= 0) return
        val crop = MapCardPolicy.crop(contentWidth, contentHeight, width, height)
        val p = picture.layoutParams
        if (p.width != crop.width || p.height != crop.height) {
            p.width = crop.width; p.height = crop.height
            picture.layoutParams = p
        }
        picture.translationY = -crop.up.toFloat()
    }

    override fun onSurfaceTextureAvailable(texture: SurfaceTexture, width: Int, height: Int) {
        if (width <= 1 || height <= 1) return // its real size follows
        val made = Surface(texture)
        surface = made
        rate.start(SystemClock.elapsedRealtime())
        RunningMap.log("card picture ${width}x$height")
        RunningMap.show(made, width, height)
    }

    override fun onSurfaceTextureSizeChanged(texture: SurfaceTexture, width: Int, height: Int) {
        val on = surface ?: return onSurfaceTextureAvailable(texture, width, height)
        RunningMap.show(on, width, height)
    }

    override fun onSurfaceTextureUpdated(texture: SurfaceTexture) {
        rate.picture(SystemClock.elapsedRealtime())?.let { RunningMap.log("map pictures a second: ${"%.1f".format(java.util.Locale.ROOT, it)}") }
    }

    override fun onSurfaceTextureDestroyed(texture: SurfaceTexture): Boolean {
        close()
        return true
    }

    fun close() {
        val s = surface ?: return
        surface = null
        RunningMap.hide(s)
        s.release()
    }
}
