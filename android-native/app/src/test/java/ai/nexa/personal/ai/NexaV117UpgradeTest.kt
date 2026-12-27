package ai.nexa.personal.ai

import ai.nexa.personal.core.NexaBus
import ai.nexa.personal.service.NexaAlarmVoiceParser
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class NexaV117UpgradeTest {

    @Test
    fun localOnlyPolicyBlocksCloudAiHostsAndOnlineTools() {
        assertTrue(LocalOnlyExecutionPolicy.isHostBlocked("https://generativelanguage.googleapis.com/v1beta/models"))
        assertTrue(LocalOnlyExecutionPolicy.isHostBlocked("https://api.openai.com/v1/chat/completions"))
        assertTrue(LocalOnlyExecutionPolicy.isHostBlocked("api.anthropic.com"))
        assertTrue(LocalOnlyExecutionPolicy.isToolBlocked("web_search"))
        assertTrue(LocalOnlyExecutionPolicy.isToolBlocked("weather"))
        assertTrue(LocalOnlyExecutionPolicy.isToolBlocked("news"))
        assertFalse(LocalOnlyExecutionPolicy.isHostBlocked("https://nexa-push-reminder.sbn50088.workers.dev/health"))
        assertFalse(LocalOnlyExecutionPolicy.isToolBlocked("ocr"))
    }

    @Test
    fun localOnlyPolicyThrowsOnBlockedCloudHost() {
        var threw = false
        try {
            LocalOnlyExecutionPolicy.assertAllowed("https://generativelanguage.googleapis.com/v1beta/test")
        } catch (e: SecurityException) {
            threw = true
        }
        assertTrue(threw)
    }

    @Test
    fun multilingualVoiceParserHandlesAssameseHindiEnglish() {
        // Assamese evening reminder
        val asNorm = NexaAlarmVoiceParser.normalizeMultilingual("NEXA, আজি সন্ধিয়া ৭ বজাত মোক পঢ়িবলৈ মনত পেলাবা।")
        assertTrue("Expected today: $asNorm", asNorm.contains("today"))
        assertTrue("Expected evening: $asNorm", asNorm.contains("evening"))
        assertTrue("Expected remind: $asNorm", asNorm.contains("remind"))
        assertEquals(Pair(19, 0), NexaAlarmVoiceParser.parseClockTime("NEXA, আজি সন্ধিয়া ৭ বজাত মোক পঢ়িবলৈ মনত পেলাবা।"))

        // Assamese tomorrow morning alarm
        assertEquals(Pair(6, 0), NexaAlarmVoiceParser.parseClockTime("কাইলৈ পুৱা ৬ বজাত এলাৰ্ম লগাই দিয়া।"))

        // Assamese daily alarm
        val asDaily = NexaAlarmVoiceParser.normalizeMultilingual("প্ৰতিদিনে পুৱা ৫ বজাত এলাৰ্ম দিবা।")
        assertTrue("Expected daily: $asDaily", asDaily.contains("daily"))
        assertEquals(Pair(5, 0), NexaAlarmVoiceParser.parseClockTime("প্ৰতিদিনে পুৱা ৫ বজাত এলাৰ্ম দিবা।"))

        // Hindi evening reminder
        assertEquals(Pair(19, 0), NexaAlarmVoiceParser.parseClockTime("NEXA, mujhe shaam 7 baje phone karne ki yaad dilana."))

        // Hindi morning alarm
        assertEquals(Pair(6, 0), NexaAlarmVoiceParser.parseClockTime("Kal subah 6 baje alarm laga do."))

        // English exact & half-hour alarm
        assertEquals(Pair(5, 30), NexaAlarmVoiceParser.parseClockTime("Wake me up every day at 5:30 AM."))
        assertEquals(Pair(19, 0), NexaAlarmVoiceParser.parseClockTime("remind me to call my brother at 7 PM."))
    }

    @Test
    fun localChatEngineBlocksOnlineToolsInStrictLocalOnlyMode() {
        val weather = NexaLocalChatEngine.processPureLocal("weather in Guwahati", localOnlyMode = true)
        assertTrue(weather.blockedOnline)
        assertEquals(LocalToolClassification.ONLINE, weather.classification)

        val news = NexaLocalChatEngine.processPureLocal("latest headlines today", localOnlyMode = true)
        assertTrue(news.blockedOnline)

        val math = NexaLocalChatEngine.processPureLocal("25 * 4", localOnlyMode = true)
        assertFalse(math.blockedOnline)
        assertTrue(math.text.contains("100"))
    }

    @Test
    fun cameraVoiceCommandBusRequestAndConsume() {
        NexaBus.consumeCameraCommand()
        assertNull(NexaBus.cameraCommand.value)

        NexaBus.requestCameraCommand(NexaBus.CameraVoiceCommand.SWITCH_FRONT)
        assertNotNull(NexaBus.cameraCommand.value)
        assertEquals(NexaBus.CameraVoiceCommand.SWITCH_FRONT, NexaBus.cameraCommand.value)

        NexaBus.consumeCameraCommand()
        assertNull(NexaBus.cameraCommand.value)
    }
}
