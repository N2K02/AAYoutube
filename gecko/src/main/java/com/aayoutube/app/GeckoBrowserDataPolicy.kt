package com.aayoutube.app

import org.mozilla.geckoview.StorageController.ClearFlags

/** Only the embedded Gecko profile is affected, never Android app preferences or library data. */
internal enum class GeckoBrowserDataAction(val title:String,val confirmation:String,val success:String,val flags:Long){
    CACHE("Clear cache","Playback will stop and YouTube will reopen. Your sign-in, favourites, history and settings are kept.","Browser cache cleared.",ClearFlags.ALL_CACHES),
    COOKIES("Clear cookies","Playback will stop. Website cookies will be deleted and you may need to sign in again. App settings and library are kept.","Browser cookies cleared.",ClearFlags.COOKIES),
    SIGN_OUT("Sign out","Playback will stop. Saved login cookies, authentication sessions and website storage in AAYouTube will be removed. Other apps and devices are not signed out.","Saved YouTube login and session data cleared. Open Home to sign in again.",ClearFlags.COOKIES or ClearFlags.AUTH_SESSIONS or ClearFlags.DOM_STORAGES)
}
internal object GeckoBrowserDataPolicy {
    fun canStart(busy:Boolean,carShown:Boolean,runtimeReady:Boolean)=!busy&&!carShown&&runtimeReady
}
