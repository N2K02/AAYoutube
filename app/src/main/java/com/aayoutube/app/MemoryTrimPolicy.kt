package com.aayoutube.app

import android.content.ComponentCallbacks2

internal object MemoryTrimPolicy {
    /** App UI hidden (or memory running low) and the browse page is not what the user sees. */
    fun releaseBrowse(level: Int, browseInUse: Boolean): Boolean =
        NativeMediaPolicy.call(8, NativeMediaPolicy.flags(browseInUse), level.toLong(),
            ComponentCallbacks2.TRIM_MEMORY_UI_HIDDEN.toLong())?.let { it == 1L }
            ?: (!browseInUse && level >= ComponentCallbacks2.TRIM_MEMORY_UI_HIDDEN)
}
