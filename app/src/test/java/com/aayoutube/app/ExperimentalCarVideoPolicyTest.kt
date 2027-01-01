package com.aayoutube.app

import java.io.File
import org.junit.Assert.*
import org.junit.Test

class ExperimentalCarVideoPolicyTest {
    private fun repair(
        enabled: Boolean = true,
        active: Boolean = true,
        attached: Boolean = true,
        frameW: Int = 1280,
        frameH: Int = 720,
        frameDisplay: Int = 323,
        playerAttached: Boolean = true,
        playerW: Int = 1280,
        playerH: Int = 720,
        playerDisplay: Int = 323,
    ) = ExperimentalCarVideoPolicy.needsRebind(
        enabled, active, attached, frameW, frameH, frameDisplay,
        playerAttached, playerW, playerH, playerDisplay,
    )

    @Test fun standardVideoIsNeverModified() {
        assertFalse(repair(enabled = false, playerAttached = false))
        assertFalse(repair(enabled = false, playerDisplay = 0))
        assertFalse(repair(active = false, playerAttached = false))
        assertFalse(repair(attached = false, playerAttached = false))
    }

    @Test fun invalidHostGeometryNeverTriggersRebind() {
        assertFalse(repair(frameW = 0, playerAttached = false))
        assertFalse(repair(frameH = -1, playerAttached = false))
        assertFalse(repair(frameDisplay = -1, playerAttached = false))
    }

    @Test fun onlyInvalidOrMissingRendererRequestsRecovery() {
        assertFalse(repair())
        assertTrue(repair(playerAttached = false))
        assertTrue(repair(playerW = 0))
        assertTrue(repair(playerH = 0))
        assertTrue(repair(playerDisplay = 0))
        assertFalse(repair(playerW = 640, playerH = 360))
        assertEquals(4, ExperimentalCarVideoPolicy.MAX_CHECKS)
    }

    private fun source(path: String): String =
        listOf(File(path), File("../$path")).first { it.isFile }.readText()

    @Test fun carRecoveryBudgetCannotResetOnResumeOrFrameReattachment() {
        val car = source("app/src/main/java/com/aayoutube/app/LegacyProjectionActivity.kt")
        assertTrue(car.contains("private var experimentalRecoveryStarted = false"))
        val schedule = car.substringAfter("private fun scheduleExperimentalRecovery() {")
            .substringBefore("    /** Frames decoded")
        assertTrue(schedule.contains("experimentalRecoveryStarted) return"))
        assertTrue(schedule.contains("experimentalRecoveryStarted = true"))
        assertTrue(schedule.contains("frame?.isAttachedToWindow != true"))
        assertFalse(schedule.contains("experimentalChecks = 0"))
        assertFalse(schedule.contains("experimentalRepairs = 0"))
        assertTrue(car.contains("experimentalRepairs >= ExperimentalCarVideoPolicy.MAX_REBINDS"))
    }

    @Test fun toggleIsOptInPersistedAndDoesNotChangeMusicOrPhoneRendering() {
        val features = source("app/src/main/java/com/aayoutube/app/Features.kt")
        val screens = source("app/src/main/java/com/aayoutube/app/Screens.kt")
        val projection = source("app/src/main/java/com/aayoutube/app/LegacyProjectionActivity.kt")
        val manifest = source("app/src/main/AndroidManifest.xml")
        // The Experimental video page and switch were removed: always off, old saved value cleared.
        assertTrue(features.contains("val experimentalVideo: Boolean = false"))
        assertTrue(features.contains("experimentalVideo = false.also { if (prefs.contains(\"experimentalVideo\")) prefs.edit().remove(\"experimentalVideo\").apply() }"))
        assertFalse(features.contains(".putBoolean(\"experimentalVideo\""))
        assertFalse(screens.contains("Experimental video\""))
        assertFalse(screens.contains("ExperimentalVideoPage"))
        assertFalse(screens.contains("it.copy(experimentalVideo = enabled)"))
        assertTrue(projection.contains("experimentalVideoEnabled = Features.current.experimentalVideo"))
        assertTrue(projection.contains("handler.removeCallbacks(experimentalRecovery)"))
        assertTrue(projection.contains("WebHost.isActiveCarHost(carToken)"))
        assertTrue(projection.contains("WebHost.fullscreenView.value != null"))
        assertTrue(projection.contains("bindVideoToCarFrame(frame)"))
        // Optional updater library is manual-only. Explicit manifest-merger removals
        // are not permission grants or provider declarations; reject every other reference.
        val factory = javax.xml.parsers.DocumentBuilderFactory.newInstance().apply { isNamespaceAware = true }
        val xml = factory.newDocumentBuilder().parse(org.xml.sax.InputSource(manifest.reader()))
        val entries = xml.getElementsByTagName("*")
        val android = "http://schemas.android.com/apk/res/android"
        val tools = "http://schemas.android.com/tools"
        for (i in 0 until entries.length) {
            val element = entries.item(i) as org.w3c.dom.Element
            val name = element.getAttributeNS(android, "name")
            if (name.contains("shizuku", ignoreCase = true)) {
                assertEquals("Manifest must remove optional Shizuku entry: $name", "remove", element.getAttributeNS(tools, "node"))
                assertFalse("No Shizuku provider", element.tagName == "provider")
            }
        }
        assertTrue(manifest.contains("moe.shizuku.manager.permission.API_V23"))
        assertTrue(manifest.contains("moe.shizuku.client.V3_SUPPORT"))
    }
}
