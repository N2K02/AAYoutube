package com.aayoutube.app

import java.io.File
import org.junit.Assert.*
import org.junit.Test

class CarAudioHandoffContractTest {
    private fun read(name: String): String {
        val path = "app/src/main/java/com/aayoutube/app/$name"
        return listOf(File(path), File("../$path")).first { it.isFile }.readText()
    }

    @Test fun videoExitDoesNotAutomaticallyRecreateTheAudioDocument() {
        val web = read("WebHost.kt")
        val handoff = web.substringAfter("fun showOnCar(").substringBefore("fun requestReattachment()")
        assertTrue(handoff.contains("carAudioRetained.value = true"))
        assertFalse(handoff.contains("recreateRenderer("))
        assertFalse(handoff.contains("loadUrl("))
        assertTrue(web.contains("if (!carShown && !carAudioRetained.value) webVersion.update"))
        assertTrue(web.contains("modeMeter.onState("))
        assertTrue(web.contains("rendererRecreated="))
        assertTrue(read("Screens.kt").contains("if ((projectedToCar || audioRetained) && !onCar)"))
    }

    @Test fun disconnectBeforeTeardownDoesNotRetainAudio() {
        val web = read("WebHost.kt")
        val handoff = web.substringAfter("fun showOnCar(").substringBefore("fun requestReattachment()")
        assertTrue(handoff.contains("playbackWanted && !carDisconnected &&"))
        assertTrue(handoff.contains("if (alreadyProjected && !carShown && carDisconnected) main.post { onCarDisconnected() }"))
    }

    @Test fun aPlayerThatIsHeardIsNeverWithoutAWindow() {
        fun read(name: String) = listOf("src/main", "app/src/main").map { java.io.File(it, "java/com/aayoutube/app/$name") }
            .first { it.isFile }.readText()
        val web = read("WebHost.kt")
        // Chromium takes a WebView without a window for hidden, and stops every play there: Video to Music got stuck.
        val exit = web.substringAfter("retainedRendererDetached = true").substringBefore("retainedRendererDetached survives")
        assertTrue(exit.contains("parking::take"))
        val detach = web.substringAfter("fun detach(container: ViewGroup) {").substringBefore("fun onActivityVisible")
        assertTrue(detach.indexOf("parking::take") in 0 until detach.indexOf("container.removeAllViews()"))
        assertTrue("the next car window takes it from there",
            web.contains("retainedRendererDetached && (web?.parent == null || parking.holds(web))"))
        assertTrue(web.contains("if (type != CarConnectionPolicy.NOT_CONNECTED) parking.prepare()"))
        assertTrue(web.substringAfter("fun release(preserveCarOwners").contains("parking.release()"))
        assertTrue(read("RendererHandover.kt").contains("parking.take(old)"))
        val take = read("ParkingWindow.kt").substringAfter("fun take(w: WebView) {").substringBefore("\n    }")
        assertTrue("ready before it leaves its old window", take.indexOf("prepare()") in 0 until take.indexOf("removeView(w)"))
    }

    @Test fun theNewScreensPageIsSilentUntilTheOldOneIsGone() {
        val web = read("WebHost.kt")
        assertTrue(web.contains("window.__AAY_QUIET_UNTIL=\" + handover.until"))
        val end = read("RendererHandover.kt").substringAfter("fun end(why: String) {")
        assertTrue("later pages of this player are not silent", end.indexOf("until = 0L") in 0 until end.indexOf("loud()"))
        assertTrue("Android gives the sound to the new one first", end.indexOf("loud()") < end.indexOf("old.destroy()"))
        val loud = web.substringAfter("RendererHandover(main, parking) {").substringBefore("\n    }")
        assertTrue(loud.contains("installScript") && loud.contains("window.__aay.loud()"))
    }

    @Test fun theNextPageKnowsFromItsStartThatItIsInTheCarsMusicMode() {
        val web = read("WebHost.kt")
        val sync = web.substringAfter("private fun syncWebAudioMode(").substringBefore("\n    }")
        assertTrue(sync.contains("scriptPlace != scriptPlace()") && sync.contains("installScript"))
        val install = web.substringAfter("private fun installScript(").substringBefore("\n    }")
        assertTrue("installed once for each change", install.contains("scriptPlace = scriptPlace()"))
    }
}
