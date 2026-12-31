package com.aayoutube.app

import kotlin.math.roundToInt
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

/**
 * Where the map card is and how big it is. The place is a share of the free room, so that it fits every
 * car's screen, and [size] is the card's share of the screen's height.
 */
internal data class MapCardPlace(val x: Float = 0f, val y: Float = 1f, val size: Float = MapCardPolicy.START_SIZE)

/** What the card's window shows of the shared app: the picture's whole size, and how far it is moved up. */
internal data class MapCardCrop(val width: Int, val height: Int, val up: Int)

/** The numbers of the map card on the car's video, apart from Android. */
internal object MapCardPolicy {
    const val START_SIZE = 0.55f
    const val MIN_SIZE = 0.35f
    const val MAX_SIZE = 0.85f
    /** Never more than half of the video. */
    private const val MAX_WIDTH = 0.5f
    /**
     * A phone's window is much taller than wide. This narrow, the card has room for what a map app shows from its
     * next turn at the top down to the car below the middle.
     */
    private const val NARROWEST = 0.6f
    private const val WIDEST = 1.8f
    /** The room of the phone's status bar, which is empty in a shared window. */
    private const val STATUS_BAR = 0.035f
    /** The card stays while the next video loads or one is paused for a moment. */
    const val LINGER_MS = 12_000L
    /** The sharing goes on this long without a card, so that a look at another screen of the car doesn't end it. */
    const val KEEP_MS = 20 * 60_000L

    /** Off: nothing. A video on the car's screen: the card, whether the car is parked or not. */
    fun wanted(on: Boolean, activeHost: Boolean, fullPlayer: Boolean, watchPage: Boolean, playing: Boolean): Boolean =
        on && activeHost && fullPlayer && watchPage && playing

    /** Only with a map to show: an app behind another one, or a locked phone, leaves no empty frame. */
    fun shown(wanted: Boolean, sharing: Boolean, visible: Boolean, closed: Boolean): Boolean =
        wanted && sharing && visible && !closed

    /**
     * The note on the phone is there while a video plays in the car and no map is shared, and goes with the video.
     * [answered]: the user has said yes, no or stop to it. It isn't asked again then, only from Settings.
     */
    fun asks(wanted: Boolean, sharing: Boolean, closed: Boolean, answered: Boolean, supported: Boolean): Boolean =
        wanted && !sharing && !closed && !answered && supported

    /**
     * Android's own question, whatever leads to it. The app that is picked there comes to the front, so without
     * our video on the car's screen nothing may open it.
     */
    fun mayOpenQuestion(on: Boolean, carVideo: Boolean, supported: Boolean): Boolean = on && carVideo && supported

    /** A sharing that the user ended stays ended. One that a locked phone or a long break ended may be asked for again. */
    fun answeredAfterEnd(byUser: Boolean, byAndroid: Boolean, phoneInUse: Boolean): Boolean = byUser || (byAndroid && phoneInUse)

    /** Width over height of the card for a window of this size. */
    fun aspect(contentWidth: Int, contentHeight: Int): Float =
        if (contentWidth <= 0 || contentHeight <= 0) NARROWEST
        else (contentWidth.toFloat() / contentHeight).coerceIn(NARROWEST, WIDEST)

    fun normalize(place: MapCardPlace): MapCardPlace = MapCardPlace(
        place.x.safe(0f).coerceIn(0f, 1f), place.y.safe(1f).coerceIn(0f, 1f), place.size.safe(START_SIZE).coerceIn(MIN_SIZE, MAX_SIZE))

    private fun Float.safe(other: Float) = if (isNaN() || isInfinite()) other else this

    /** Width and height in the unit of the room. */
    fun card(roomWidth: Float, roomHeight: Float, aspect: Float, size: Float): Pair<Float, Float> {
        val height = roomHeight * size.coerceIn(MIN_SIZE, MAX_SIZE)
        val width = height * aspect
        val most = roomWidth * MAX_WIDTH
        return if (width <= most) width to height else most to most / aspect
    }

    /** A drag of [dx], [dy] in a room with [freeX], [freeY] left beside the card. */
    fun moved(place: MapCardPlace, dx: Float, dy: Float, freeX: Float, freeY: Float): MapCardPlace =
        normalize(place.copy(x = place.x + dx / freeX.coerceAtLeast(1f), y = place.y + dy / freeY.coerceAtLeast(1f)))

    /** A drag of the lower right corner: the card grows with whichever way the finger went further. */
    fun resized(place: MapCardPlace, dx: Float, dy: Float, roomHeight: Float, aspect: Float): MapCardPlace {
        val taller = if (kotlin.math.abs(dy) * aspect >= kotlin.math.abs(dx)) dy else dx / aspect
        return normalize(place.copy(size = place.size + taller / roomHeight.coerceAtLeast(1f)))
    }

    /** Where the upper left corner has to be as a share, once the size has changed under a finger that holds the other corner. */
    fun keepCorner(left: Float, top: Float, freeX: Float, freeY: Float, place: MapCardPlace): MapCardPlace =
        normalize(place.copy(x = if (freeX <= 0f) 0f else left / freeX, y = if (freeY <= 0f) 0f else top / freeY))

    /** For screens that only pass on taps: corner after corner, clockwise. */
    fun nextCorner(place: MapCardPlace): MapCardPlace {
        val right = place.x >= 0.5f
        val low = place.y >= 0.5f
        return when {
            !right && !low -> place.copy(x = 1f, y = 0f)
            right && !low -> place.copy(x = 1f, y = 1f)
            right -> place.copy(x = 0f, y = 1f)
            else -> place.copy(x = 0f, y = 0f)
        }
    }

    /** And three sizes, one after the other. */
    fun nextSize(place: MapCardPlace): MapCardPlace = place.copy(size = when {
        place.size < 0.5f -> 0.55f
        place.size < 0.68f -> 0.75f
        else -> 0.4f
    })

    /**
     * The whole window as wide as the card, in the window's own shape. Android draws the shared app into it, so
     * it is no bigger than what is seen: that is what keeps the phone's work small.
     */
    fun crop(contentWidth: Int, contentHeight: Int, cardWidth: Int, cardHeight: Int): MapCardCrop {
        val w = cardWidth.coerceAtLeast(2)
        val h = cardHeight.coerceAtLeast(2)
        if (contentWidth <= 0 || contentHeight <= 0) return MapCardCrop(even(w), even(h), 0)
        val shape = contentHeight.toFloat() / contentWidth
        return if (w * shape >= h) {
            val height = even((w * shape).roundToInt())
            MapCardCrop(even(w), height, (height * STATUS_BAR).roundToInt().coerceIn(0, (height - h).coerceAtLeast(0)))
        } else MapCardCrop(even((h / shape).roundToInt()), even(h), 0)
    }

    private fun even(n: Int) = (n + n % 2).coerceAtLeast(2)
}

/** Which of the car's screens shows our playing video, if one does. A new window isn't cleared by the old one's end. */
internal class CarVideoOnScreen {
    private val _owner = MutableStateFlow<String?>(null)
    val owner: StateFlow<String?> = _owner

    fun set(screen: String, plays: Boolean) {
        if (plays) _owner.value = screen else _owner.compareAndSet(screen, null)
    }
}

/** Pictures of the map a second, for the log. */
internal class MapPictureRate(private val firstMs: Long = 10_000L, private val everyMs: Long = 120_000L) {
    private var since = 0L
    private var pictures = 0
    private var reports = 0

    fun start(nowMs: Long) { since = nowMs; pictures = 0; reports = 0 }

    /** Pictures a second since the last answer, when it is time for one. */
    fun picture(nowMs: Long): Float? {
        pictures++
        val took = nowMs - since
        if (took < if (reports == 0) firstMs else everyMs) return null
        val rate = pictures * 1000f / took
        since = nowMs; pictures = 0; reports++
        return rate
    }
}
