package ai.nexa.personal

import ai.nexa.personal.ai.NexaPromptManager
import ai.nexa.personal.ai.NexaProviderRouter
import ai.nexa.personal.ai.ProviderPriorityTier
import ai.nexa.personal.auth.NexaFirestoreSync
import ai.nexa.personal.service.NexaAlarmVoiceParser
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class NexaV114UpgradeTest {

    @Test
    fun creatorIdentity_matchesPkdAcrossEnglishAndAssamese() {
        assertEquals("I was created and developed by PKD.", NexaPromptManager.CREATOR_REPLY_EN)
        assertTrue(NexaPromptManager.isCreatorQuestion("Who created you?"))
        assertTrue(NexaPromptManager.isCreatorQuestion("Who is your developer?"))
        assertTrue(NexaPromptManager.isCreatorQuestion("Who owns NEXA?"))
        assertTrue(NexaPromptManager.isCreatorQuestion("তোমাক কোনে বনাইছে?"))
        assertFalse(NexaPromptManager.isCreatorQuestion("What is the weather today?"))
    }

    @Test
    fun remotePrompt_validatesIntegrityAndRejectsTampering() {
        val prompt = "CORE SYSTEM PROMPT — NEXA ONE\nCreator: PKD"
        val hash = NexaPromptManager.sha256Hex(prompt)
        val validJson = """
            {
              "promptVersion": "1.1.4-20261225",
              "minimumAppVersion": "1.1.0",
              "systemPrompt": "CORE SYSTEM PROMPT — NEXA ONE\nCreator: PKD",
              "updatedAt": 1766650000000,
              "configurationVersion": "2026.12.25-v1.1.4",
              "integrityHash": "$hash"
            }
        """.trimIndent()
        val parsed = NexaPromptManager.parseAndValidate(validJson, currentAppVersion = "1.1.4")
        assertNotNull(parsed)
        assertEquals("1.1.4-20261225", parsed!!.promptVersion)

        val tamperedJson = validJson.replace(hash, "0".repeat(64))
        assertEquals(null, NexaPromptManager.parseAndValidate(tamperedJson, currentAppVersion = "1.1.4"))

        val futureMinVersionJson = validJson.replace("\"1.1.0\"", "\"9.9.0\"")
        assertEquals(null, NexaPromptManager.parseAndValidate(futureMinVersionJson, currentAppVersion = "1.1.4"))
    }

    @Test
    fun providerRouter_enforcesZeroCostLocalFirstOrder() {
        val order = NexaProviderRouter.priorityOrder()
        assertEquals(
            listOf(
                ProviderPriorityTier.LOCAL_GGUF,
                ProviderPriorityTier.LOCAL_OLLAMA,
                ProviderPriorityTier.OWNER_EXTERNAL_API,
                ProviderPriorityTier.OFFLINE_FALLBACK
            ),
            order
        )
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
            localLastUpdatedMs = 5000L
        )
        assertFalse(newerLocalSkipped)
    }

    @Test
    fun visionSession_enforcesFrameFreshnessAndReportsStaleFrames() {
        val staleMs = System.currentTimeMillis() - 25_000L
        ai.nexa.personal.vision.NexaVisionSession.updateState {
            it.copy(cameraOpen = true, frozen = false, updatedAt = staleMs, ocrText = "old text")
        }
        val staleReply = ai.nexa.personal.vision.NexaVisionSession.describeCurrentScene("Read this text")
        assertTrue(staleReply.contains("stale", ignoreCase = true))

        ai.nexa.personal.vision.NexaVisionSession.updateState {
            it.copy(cameraOpen = true, frozen = true, updatedAt = staleMs, ocrText = "Total: ₹420")
        }
        val frozenReply = ai.nexa.personal.vision.NexaVisionSession.describeCurrentScene("Read this text")
        assertTrue(frozenReply.contains("₹420"))
    }

    @Test
    fun alarmEngine_computesFutureTriggersAndRecurrence() {
        val now = 1_766_650_000_000L
        val next = ai.nexa.personal.service.NexaAlarmEngine.computeNextTriggerMillis(6, 30, tomorrow = false, nowMillis = now)
        assertTrue(next > now)

        val item = ai.nexa.personal.service.NexaScheduledItem(
            id = "test-id-1",
            kind = ai.nexa.personal.service.NexaScheduleKind.ALARM,
            title = "Morning Walk",
            hour = 6,
            minute = 30,
            triggerAtMillis = now - 60_000L,
            recurrence = ai.nexa.personal.service.NexaRecurrence.DAILY,
            enabled = false
        )
        val roundTrip = ai.nexa.personal.service.NexaScheduledItem.fromJson(item.toJson())
        assertNotNull(roundTrip)
        assertFalse(roundTrip!!.enabled)
        assertEquals("Morning Walk", roundTrip.title)

        val recNext = ai.nexa.personal.service.NexaAlarmEngine.nextRecurrenceMillis(item, nowMillis = now)
        assertNotNull(recNext)
        assertTrue(recNext!! > now)
    }
}
