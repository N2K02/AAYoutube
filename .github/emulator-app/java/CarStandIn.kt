package com.aayoutube.app

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.graphics.PixelFormat
import android.hardware.display.DisplayManager
import android.hardware.display.VirtualDisplay
import android.media.ImageReader

/**
 * An emulator has no Android Auto. This does to the app what FullscreenCarService does when the car connects and
 * leaves: the page moves to the car's display, and the phone goes on with its own copy.
 * Never part of a published build: the emulator check copies it into the build that it makes for itself.
 */
class CarStandIn : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.getBooleanExtra("on", false)) connect(context.applicationContext) else leave()
    }

    private companion object {
        const val TOKEN = "stand-in-car"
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
            pictures.setOnImageAvailableListener({ it.acquireLatestImage()?.close() }, null)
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
