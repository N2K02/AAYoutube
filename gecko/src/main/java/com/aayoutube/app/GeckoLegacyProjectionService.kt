package com.aayoutube.app

import android.util.Log
import com.google.android.apps.auto.sdk.CarActivity
import com.google.android.apps.auto.sdk.CarActivityService

/**
 * AABrowser's classic projection entry point for the Gecko variant.
 * This is distinct from the AndroidX Car App navigation-template fallback.
 *
 * Android Auto owns CarActivity creation; do not launch it as an Android Activity.
 *
 * Same-to-same port of the WebView module's [LegacyProjectionService].
 */
class GeckoLegacyProjectionService : CarActivityService() {
    override fun onCreate() {
        Log.i(TAG, "Android Auto requested legacy projection service (Gecko)")
        super.onCreate()
    }

    override fun getCarActivity(): Class<out CarActivity?> {
        Log.i(TAG, "Android Auto resolving projected video activity (Gecko)")
        return GeckoLegacyProjectionActivity::class.java
    }

    private companion object {
        const val TAG = "GeckoCar"
    }
}
