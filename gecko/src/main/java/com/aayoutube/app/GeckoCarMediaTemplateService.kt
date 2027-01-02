package com.aayoutube.app

import android.content.Intent
import androidx.car.app.CarAppService
import androidx.car.app.CarContext
import androidx.car.app.Screen
import androidx.car.app.Session
import androidx.car.app.model.Action
import androidx.car.app.model.MessageTemplate
import androidx.car.app.model.Template
import androidx.car.app.validation.HostValidator

/**
 * Modern Car App Library MEDIA entry for the Gecko variant, separate from video projection.
 * Uses the already-existing [GeckoPlaybackService] as the only MediaBrowser/media
 * session owner. Never tries to move the GeckoView to a templated car surface.
 *
 * Same-to-same port of the WebView module's [CarMediaTemplateService].
 */
class GeckoCarMediaTemplateService : CarAppService() {
    override fun createHostValidator(): HostValidator =
        HostValidator.Builder(applicationContext)
            .addAllowedHosts(androidx.car.app.R.array.hosts_allowlist_sample)
            .build()

    override fun onCreateSession(): Session = object : Session() {
        override fun onCreateScreen(intent: Intent): Screen = MediaInfoScreen(carContext)
    }

    private class MediaInfoScreen(context: CarContext) : Screen(context) {
        override fun onGetTemplate(): Template =
            MessageTemplate.Builder(
                "Use AAYT Gecko Media for YouTube playback, playlists and media controls. " +
                    "Video projection is a separate parked-only Android Auto entry."
            ).setTitle("AAYT Gecko Media")
                .setHeaderAction(Action.APP_ICON)
                .build()
    }
}
