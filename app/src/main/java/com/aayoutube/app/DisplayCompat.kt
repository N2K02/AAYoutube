package com.aayoutube.app

import android.content.Context
import android.os.Build
import android.view.Display
import android.view.WindowManager

/**
 * Display of a context on every supported Android version. Context.getDisplay() exists only
 * from Android 11 (API 30); minSdk is 26. Before 30 the context's own WindowManager reports
 * the display the context is bound to (an Activity or Presentation on the car display included).
 */
internal object DisplayCompat {
    /** Display id of [context], or null when it is not bound to a display. */
    fun displayIdOrNull(context: Context): Int? = runCatching {
        if (Build.VERSION.SDK_INT >= 30) context.display.displayId
        else @Suppress("DEPRECATION")
            (context.getSystemService(Context.WINDOW_SERVICE) as? WindowManager)?.defaultDisplay?.displayId
    }.getOrNull()

    fun displayId(context: Context): Int = displayIdOrNull(context) ?: Display.DEFAULT_DISPLAY
}
