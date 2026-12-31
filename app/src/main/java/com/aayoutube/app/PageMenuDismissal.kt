package com.aayoutube.app

import android.os.Handler
import android.os.Looper
import android.webkit.WebView

/** A page menu gets first chance at Back, but an unresponsive renderer must not trap navigation. */
internal fun WebView.dismissTransientMenu(done: (Boolean) -> Unit) {
    val main = Handler(Looper.getMainLooper())
    var finished = false
    val expired = Runnable {
        if (!finished) { finished = true; done(false) }
    }
    main.postDelayed(expired, 350L)
    runCatching {
        evaluateJavascript("Boolean(window.__aay && window.__aay.dismissTransientMenu && window.__aay.dismissTransientMenu())") { result ->
            if (!finished) {
                finished = true
                main.removeCallbacks(expired)
                done(result == "true")
            }
        }
    }.onFailure {
        main.removeCallbacks(expired)
        if (!finished) { finished = true; done(false) }
    }
}
