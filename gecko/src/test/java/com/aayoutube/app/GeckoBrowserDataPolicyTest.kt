package com.aayoutube.app

import org.junit.Assert.*
import org.junit.Test
import org.mozilla.geckoview.StorageController.ClearFlags

class GeckoBrowserDataPolicyTest {
    @Test fun cacheNeverClearsLogin(){
        val cache=GeckoBrowserDataAction.CACHE.flags
        assertEquals(ClearFlags.NETWORK_CACHE or ClearFlags.IMAGE_CACHE,cache)
        assertEquals(0L,cache and (ClearFlags.COOKIES or ClearFlags.AUTH_SESSIONS or ClearFlags.DOM_STORAGES))
    }
    @Test fun cookieResetAndSignOutUseDistinctBoundedFlags(){
        assertEquals(ClearFlags.COOKIES,GeckoBrowserDataAction.COOKIES.flags)
        assertEquals(ClearFlags.COOKIES or ClearFlags.AUTH_SESSIONS or ClearFlags.DOM_STORAGES,GeckoBrowserDataAction.SIGN_OUT.flags)
        assertEquals(0L,GeckoBrowserDataAction.SIGN_OUT.flags and (ClearFlags.ALL_CACHES or ClearFlags.PERMISSIONS))
    }
    @Test fun maintenanceIsSerializedAndDisallowedDuringCarUse(){
        assertTrue(GeckoBrowserDataPolicy.canStart(false,false,true))
        assertFalse(GeckoBrowserDataPolicy.canStart(true,false,true))
        assertFalse(GeckoBrowserDataPolicy.canStart(false,true,true))
        assertFalse(GeckoBrowserDataPolicy.canStart(false,false,false))
    }
}
