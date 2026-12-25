package ai.nexa.personal

import ai.nexa.personal.ai.NexaPromptManager
import ai.nexa.personal.ai.NexaProviderRouter
import ai.nexa.personal.ai.ProviderPriorityTier
import ai.nexa.personal.auth.NexaFirestoreSync
import ai.nexa.personal.service.NexaAlarmEngine
import ai.nexa.personal.service.NexaAlarmVoiceParser
import ai.nexa.personal.service.NexaRecurrence
import ai.nexa.personal.service.NexaScheduleKind
import ai.nexa.personal.service.NexaScheduledItem
import ai.nexa.personal.vision.NexaVisionSession
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class NexaV114UpgradeTest {

    @Test
    fun creatorIdentity_matchesPkdAcrossEnglishAndAssamese() {
        assertEquals("I was created and developed by PKD.", NexaPromptManager.CREATOR_REPLY_EN)
        assertTrue(NexaPromptManager.BUNDLED_CORE_SYSTEM_PROMPT.contains("PKD"))
        assertTrue(NexaPromptManager.isCreatorQuestion("Who created you?"))
        assertTrue(NexaPromptManager.isCreatorQuestion("Who is your developer?"))
        assertTrue(NexaPromptManager.isCreatorQuestion("Who owns NEXA?"))
        assertTrue(NexaPromptManager.isCreatorQuestion("তোমাক কোনে বনাইছে?"))
        assertFalse(NexaPromptManager.isCreatorQuestion("What is the weather today?"))
    }

    @Test
    fun promptHash_computesDeterministicSha256() {
        val h1 = NexaPromptManager.sha256Hex("CORE SYSTEM PROMPT — NEXA ONE")
        val h2 = NexaPromptManager.sha256Hex("CORE SYSTEM PROMPT — NEXA ONE")
        val h3 = NexaPromptManager.sha256Hex("DIFFERENT PROMPT")
        assertEquals(64, h1.length)
        assertEquals(h1, h2)
        assertFalse(h1 == h3)
    }

    @Test
    fun providerRouter_enforcesZeroCostLocalFirstOrder() {
        val gguf = NexaProviderRouter.resolveActiveProvider(
            localModelInstalled = true,
            localModelEnabled = true,
            ollamaEnabled = true,
            ollamaUrl = "http://localhost:11434",
            geminiKey = "test-key"
        )
        assertEquals(ProviderPriorityTier.LOCAL_GGUF, gguf.activeTier)

        val ollama = NexaProviderRouter.resolveActiveProvider(
            localModelInstalled = false,
            localModelEnabled = false,
            ollamaEnabled = true,
            ollamaUrl = "http://localhost:11434",
            geminiKey = "test-key"
        )
        assertEquals(ProviderPriorityTier.LOCAL_OLLAMA, ollama.activeTier)

        val offline = NexaProviderRouter.resolveActiveProvider(
            localModelInstalled = false,
            localModelEnabled = false,
            ollamaEnabled = false,
            ollamaUrl = "",
            geminiKey = ""
        )
        assertEquals(ProviderPriorityTier.OFFLINE_FALLBACK, offline.activeTier)
    }

    @Test
    fun voiceAlarmParser_handlesMultilingualClockDisambiguation() {
        assertEquals(Pair(6, 0), NexaAlarmVoiceParser.parseClockTime("wake me up at 6 in the morning"))
        assertEquals(Pair(19, 0), NexaAlarmVoiceParser.parseClockTime("set alarm 7 baje evening"))
        assertEquals(Pair(5, 30), NexaAlarmVoiceParser.parseClockTime("subah 5:30 baje utha dena"))
        assertEquals(Pair(20, 15), NexaAlarmVoiceParser.parseClockTime("8:15 tat godhuli"))
    }

    @Test
    fun cloudSnapshot_respectsNewerLocalTimestamp() {
        val newerLocalSkipped = NexaFirestoreSync.applyCloudSnapshot(
            profile = mapOf("firstName" to "OldCloud", "updatedAt" to 1000L),
            preferences = mapOf("themeId" to "old_theme", "updatedAt" to 1000L),
            automation = null,
            localLastUpdatedMs = 5000L,
            localFirstNameBlank = false
        )
        assertFalse(newerLocalSkipped)
    }

    @Test
    fun visionSession_enforcesFrameFreshnessAndReportsStaleFrames() {
        val staleMs = System.currentTimeMillis() - 25_000L
        NexaVisionSession.updateState {
            it.copy(cameraOpen = true, frozen = false, updatedAt = staleMs, ocrText = "old text")
        }
        val staleReply = NexaVisionSession.describeCurrentScene("Read this text")
        assertTrue(staleReply.contains("stale", ignoreCase = true))

        NexaVisionSession.updateState {
            it.copy(cameraOpen = true, frozen = true, updatedAt = staleMs, ocrText = "Total: ₹420")
        }
        val frozenReply = NexaVisionSession.describeCurrentScene("Read this text")
        assertTrue(frozenReply.contains("₹420"))
    }

    @Test
    fun alarmEngine_computesFutureTriggersAndRecurrence() {
        val now = 1_766_650_000_000L
        val next = NexaAlarmEngine.computeNextTriggerMillis(6, 30, tomorrow = false, nowMillis = now)
        assertTrue(next > now)

        val item = NexaScheduledItem(
            id = "test-id-1",
            kind = NexaScheduleKind.ALARM,
            title = "Morning Walk",
            hour = 6,
            minute = 30,
            triggerAtMillis = now - 60_000L,
            recurrence = NexaRecurrence.DAILY,
            enabled = false
        )
        val recNext = NexaAlarmEngine.nextRecurrenceMillis(item, nowMillis = now)
        assertNotNull(recNext)
        assertTrue(recNext!! > now)
    }
}
