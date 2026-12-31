package ai.nexa.personal

import ai.nexa.personal.ai.LocalToolClassification
import ai.nexa.personal.ai.NexaLocalChatEngine
import ai.nexa.personal.core.NexaUnifiedCapabilityRegistry
import ai.nexa.personal.power.NexaWeatherEngine
import ai.nexa.personal.power.NexaWeatherSnapshot
import ai.nexa.personal.ui.NexaMotionPolicy
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class NexaPhase9Test {

    @Test
    fun weatherVoiceQueriesRecognizeAssameseHindiAndEnglish() {
        val queries = listOf(
            "Aaji weather kenekuwa?",
            "Mor weather kowa.",
            "Aj weather kaisa hai?",
            "Kalir weather kenekuwa?",
            "Will it rain today?",
            "Temperature kiman?"
        )
        queries.forEach { q ->
            assertTrue("Expected weather query match for: $q", NexaWeatherEngine.isWeatherQuery(q))
        }
        assertTrue(NexaWeatherEngine.isTomorrowWeatherQuery("Kalir weather kenekuwa?"))
        assertTrue(NexaWeatherEngine.isTomorrowRainQuery("Kal barish hogi kya?"))
    }

    @Test
    fun weatherReplyFormatsLanguageAndHonestOfflineCacheLabel() {
        val liveSnap = NexaWeatherSnapshot(
            city = "Guwahati",
            temperatureC = 29.0,
            feelsLikeC = 32.0,
            condition = "Partly cloudy",
            weatherCode = 2,
            windKmh = 11.0,
            humidityPct = 68,
            todayRainProbPct = 35,
            tomorrowRainProbPct = 60,
            updatedAtMillis = 1_700_000_000_000L,
            isCached = false
        )
        val asReply = NexaWeatherEngine.formatWeatherReply(liveSnap, false, "Aaji weather kenekuwa?")
        assertTrue(asReply.contains("Guwahati"))
        assertTrue(asReply.contains("29°C"))

        val hiReply = NexaWeatherEngine.formatWeatherReply(liveSnap, false, "Aj weather kaisa hai?")
        assertTrue(hiReply.contains("Guwahati"))
        assertTrue(hiReply.contains("29°C"))

        val cachedSnap = liveSnap.copy(isCached = true)
        val offlineReply = NexaWeatherEngine.formatWeatherReply(cachedSnap, false, "Will it rain today?")
        assertTrue(offlineReply.contains("offline cached"))
    }

    @Test
    fun weatherAreaChangeDistanceDetectsMeaningfulMove() {
        val sameKm = NexaWeatherEngine.haversineKm(26.14, 91.73, 26.145, 91.735)
        assertTrue(sameKm < 2.0)
        val movedKm = NexaWeatherEngine.haversineKm(26.14, 91.73, 26.25, 91.85)
        assertTrue(movedKm > 5.0)
    }

    @Test
    fun typeToNexaBlocksOnlineToolsAndPreservesOriginalQuery() {
        val blocked = NexaLocalChatEngine.processPureLocal("Web search best phone under 15000", localOnlyMode = true)
        assertTrue(blocked.blockedOnline)
        assertFalse(blocked.ok)
        assertEquals(LocalToolClassification.ONLINE, blocked.classification)
        assertEquals("Web search best phone under 15000", blocked.originalQuery)

        val weatherBlocked = NexaLocalChatEngine.processPureLocal("Weather today", localOnlyMode = true)
        assertTrue(weatherBlocked.blockedOnline)
    }

    @Test
    fun typeToNexaExecutesLocalMathTranslateAndSummarize() {
        val math = NexaLocalChatEngine.processPureLocal("25 * 4")
        assertTrue(math.text.contains("100"))
        assertFalse(math.blockedOnline)

        val trans = NexaLocalChatEngine.processPureLocal("Translate hello")
        assertTrue(trans.text.contains("নমস্কাৰ"))
        assertTrue(trans.text.contains("नमस्ते"))

        val shortSum = NexaLocalChatEngine.processPureLocal("Summarize: hi")
        assertFalse(shortSum.ok)

        val longSum = NexaLocalChatEngine.processPureLocal(
            "Summarize: NEXA runs local tools offline on your phone. It protects privacy with SQLCipher. You can also import GGUF models."
        )
        assertTrue(longSum.ok)
        assertTrue(longSum.text.contains("NEXA runs local tools offline"))
    }

    @Test
    fun unifiedRegistryRoutesCoreCapabilities() {
        val cam = NexaUnifiedCapabilityRegistry.resolveIntent("Open Camera")
        assertNotNull(cam.capability)
        assertEquals("vision_eye", cam.capability?.id)

        val mem = NexaUnifiedCapabilityRegistry.resolveIntent("Remember where I kept my keys")
        assertNotNull(mem.capability)
        assertEquals("personal_memory_brain", mem.capability?.id)
    }

    @Test
    fun motionPolicyRespectsReduceMotionAndBatterySaver() {
        val normal = NexaMotionPolicy(reducedMotion = false, batterySaver = false)
        assertTrue(normal.normalDurationMs in 250..400)

        val saver = NexaMotionPolicy(reducedMotion = false, batterySaver = true)
        assertTrue(saver.normalDurationMs < normal.normalDurationMs)

        val reduced = NexaMotionPolicy(reducedMotion = true, batterySaver = true)
        assertEquals(0, reduced.normalDurationMs)
        assertEquals(0, reduced.modalDurationMs)
        assertTrue(reduced.disableMotion)
    }
}
