package com.aayoutube.app

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.PixelFormat
import android.hardware.display.DisplayManager
import android.hardware.display.VirtualDisplay
import android.media.Image
import android.media.ImageReader
import java.io.File

/**
 * An emulator has no Android Auto. This does to the app what FullscreenCarService does when the car connects and
 * leaves: the page moves to the car's display, and the phone goes on with its own copy.
 * Never part of a published build: the emulator check copies it into the build that it makes for itself.
 */
class CarStandIn : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.getBooleanExtra("shot", false)) wantsShot = File(context.getExternalFilesDir(null), "car.png")
        else if (intent.getBooleanExtra("on", false)) connect(context.applicationContext) else leave()
    }

    private companion object {
        const val TOKEN = "stand-in-car"
        /** The next picture on the car's screen goes there: the shell cannot see a screen that belongs to an app. */
        var wantsShot: File? = null

        fun taken(picture: Image) {
            val file = wantsShot ?: return
            wantsShot = null
            val plane = picture.planes[0]
            val wide = Bitmap.createBitmap(plane.rowStride / plane.pixelStride, picture.height, Bitmap.Config.ARGB_8888)
            wide.copyPixelsFromBuffer(plane.buffer)
            File(file.path + ".part").apply {
                outputStream().use { Bitmap.createBitmap(wide, 0, 0, picture.width, picture.height).compress(Bitmap.CompressFormat.PNG, 100, it) }
                renameTo(file)
            }
        }

        var reader: ImageReader? = null
        var display: VirtualDisplay? = null
        var screen: FullscreenCarPresentation? = null

        fun connect(context: Context) {
            if (screen != null) return
            WebHost.claimCarHost(TOKEN) { screen?.bindWebView() }
            WebHost.showOnCar(true, TOKEN)
            WebHost.prepareForCarProjection()
            WebHost.setHold(false)
            PlaybackService.carAttached(context, true)
            val pictures = ImageReader.newInstance(1280, 720, PixelFormat.RGBA_8888, 3)
            pictures.setOnImageAvailableListener({ it.acquireLatestImage()?.use(::taken) }, null)
            val made = context.getSystemService(DisplayManager::class.java).createVirtualDisplay("Stand-in car", 1280, 720, 160,
                pictures.surface, DisplayManager.VIRTUAL_DISPLAY_FLAG_OWN_CONTENT_ONLY or DisplayManager.VIRTUAL_DISPLAY_FLAG_PRESENTATION)
            reader = pictures
            display = made
            screen = FullscreenCarPresentation(context, made.display, TOKEN).also { it.show(); it.bindWebView() }
        }

        fun leave() {
            WebHost.releaseCarHost(TOKEN)
            WebHost.showOnCar(false, TOKEN)
            screen?.dismiss()
            display?.release()
            reader?.close()
            screen = null; display = null; reader = null
            WebHost.requestReattachment()
        }
    }
}
