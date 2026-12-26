package ai.nexa.personal

import ai.nexa.personal.ai.NexaPromptManager
import ai.nexa.personal.ai.NexaProviderRouter
import ai.nexa.personal.ai.NexaRouter
import ai.nexa.personal.ai.ProviderPriorityTier
import ai.nexa.personal.auth.NexaFirestoreSync
import ai.nexa.personal.core.NexaCloudClient
import ai.nexa.personal.core.NexaPrefs
import ai.nexa.personal.core.NexaQaReportStore
import ai.nexa.personal.core.QaResultState
import ai.nexa.personal.core.QaRunReport
import ai.nexa.personal.core.QaTestCaseResult
import ai.nexa.personal.service.BubblePauseState
import ai.nexa.personal.service.NexaAlarmEngine
import ai.nexa.personal.service.NexaAlarmVoiceParser
import ai.nexa.personal.service.NexaNotificationCategory
import ai.nexa.personal.service.NexaRecurrence
import ai.nexa.personal.service.NexaScheduleKind
import ai.nexa.personal.service.NexaScheduledItem
import ai.nexa.personal.vision.DetectedObjectBox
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
    fun providerRouter_enforcesZeroCostLocalFirstAndUnreachableOllamaFallback() {
        val gguf = NexaProviderRouter.resolveActiveProvider(
            localModelInstalled = true,
            localModelEnabled = true,
            ollamaEnabled = true,
            ollamaUrl = "http://localhost:11434",
            geminiKey = "test-key",
            ollamaReachable = true
        )
        assertEquals(ProviderPriorityTier.LOCAL_GGUF, gguf.activeTier)

        val ollamaReachable = NexaProviderRouter.resolveActiveProvider(
            localModelInstalled = false,
            localModelEnabled = false,
            ollamaEnabled = true,
            ollamaUrl = "http://localhost:11434",
            geminiKey = "test-key",
            ollamaReachable = true
        )
        assertEquals(ProviderPriorityTier.LOCAL_OLLAMA, ollamaReachable.activeTier)

        // When Ollama is unreachable and no GGUF is loaded, must NOT report Ollama active
        val ollamaUnreachable = NexaProviderRouter.resolveActiveProvider(
            localModelInstalled = false,
            localModelEnabled = false,
            ollamaEnabled = true,
            ollamaUrl = "http://127.0.0.1:11434",
            geminiKey = "",
            ollamaReachable = false
        )
        assertEquals(ProviderPriorityTier.OFFLINE_FALLBACK, ollamaUnreachable.activeTier)
    }

    @Test
    fun voiceAlarmParser_handlesMultilingualScriptsAndNumbers() {
        assertEquals(Pair(6, 0), NexaAlarmVoiceParser.parseClockTime("wake me up at 6 in the morning"))
        assertEquals(Pair(19, 0), NexaAlarmVoiceParser.parseClockTime("set alarm 7 baje evening"))
        assertEquals(Pair(5, 30), NexaAlarmVoiceParser.parseClockTime("subah 5:30 baje utha dena"))
        assertEquals(Pair(20, 15), NexaAlarmVoiceParser.parseClockTime("8:15 tat godhuli"))

        val relNormalized = NexaAlarmVoiceParser.normalizeMultilingual("দো মিনিট বাদ এক এলার্ম লগাও")
        assertTrue(relNormalized.contains("2 minute after") && relNormalized.contains("alarm"))

        val remNormalized = NexaAlarmVoiceParser.normalizeMultilingual("কাল সুবহ সাত বজে মুঝে উঠনে কি ইয়াদ দিলানা")
        assertTrue(remNormalized.contains("tomorrow") && remNormalized.contains("morning") && remNormalized.contains("7 baje"))

        val snoozeNormalized = NexaAlarmVoiceParser.normalizeMultilingual("এলার্ম কো দছ মিনিট কে লিয়ে স্নুজ করো")
        assertTrue(snoozeNormalized.contains("alarm") && snoozeNormalized.contains("10 minute") && snoozeNormalized.contains("snooze"))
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

    @Test
    fun bubbleStateAndQaSections_enforceCompleteContracts() {
        assertTrue(BubblePauseState.next(false))
        assertFalse(BubblePauseState.next(true))
        assertEquals(20, NexaQaReportStore.DEFAULT_SECTIONS.size)
    }

    @Test
    fun cloudClient_normalizesHttpsUrlsAndRejectsHttp() {
        assertEquals("https://nexa-push-reminder.sbn50088.workers.dev", NexaCloudClient.DEFAULT_PUSH_WORKER_URL)
        assertEquals(
            "https://nexa.example.workers.dev",
            NexaCloudClient.normalizeBaseUrl("https://nexa.example.workers.dev/api/v1/prompt/")
        )
        assertEquals("", NexaCloudClient.normalizeBaseUrl("http://insecure.example.com"))
        assertEquals("", NexaCloudClient.normalizeBaseUrl("   "))
    }

    @Test
    fun fcmCategories_mapAll14BackendKeysToValidChannels() {
        val backendCategories = listOf(
            "AUTOMATION", "TASK_COMPLETION", "TASK_FAILURE", "AI_RESPONSE",
            "MEMORY_SYNC", "BACKUP_COMPLETION", "ACCOUNT_SECURITY", "DEVICE_SYNC",
            "SCHEDULED_SUMMARY", "SYSTEM_STATUS", "WAKE_SERVICE", "APP_UPDATES",
            "ALARMS", "REMINDERS"
        )
        backendCategories.forEach { key ->
            val mapped = NexaNotificationCategory.parse(key)
            assertTrue(mapped.channelId.isNotBlank())
        }
        assertEquals(NexaNotificationCategory.SECURITY_ALERTS, NexaNotificationCategory.parse("ACCOUNT_SECURITY"))
        assertEquals(NexaNotificationCategory.REMINDERS, NexaNotificationCategory.parse("ALARMS"))
        assertEquals(NexaNotificationCategory.NEXA_UPDATES, NexaNotificationCategory.parse("APP_UPDATES"))
        assertEquals(NexaNotificationCategory.AUTOMATION_ALERTS, NexaNotificationCategory.parse("TASK_FAILURE"))
    }

    @Test
    fun router_parsesCloudAutomationVoiceIntents() {
        val listIntent = NexaRouter.parseCloudAutomationIntent("show pending automations")
        assertNotNull(listIntent)
        assertEquals("list_pending", listIntent!!.action)

        val pauseIntent = NexaRouter.parseCloudAutomationIntent("pause automation daily summary")
        assertNotNull(pauseIntent)
        assertEquals("pause", pauseIntent!!.action)

        val createIntent = NexaRouter.parseCloudAutomationIntent("har roz raat 10 baje daily report banana")
        assertNotNull(createIntent)
        assertEquals("create", createIntent!!.action)
        assertEquals("daily", createIntent.scheduleType)
    }

    @Test
    fun alarmParser_handlesRomanizedAssameseMorningAndNightCommands() {
        assertEquals(Pair(6, 0), NexaAlarmVoiceParser.parseClockTime("Hey NEXA, kal puwa 6 baje alarm lagai diya"))
        assertEquals(Pair(21, 0), NexaAlarmVoiceParser.parseClockTime("NEXA, aji rat 9 baje medicine reminder diya"))
        assertEquals(Pair(8, 0), NexaAlarmVoiceParser.parseClockTime("Every Monday at 8 AM remind me"))
    }

    @Test
    fun visionSession_supportsSpatialFollowUpAndClearsContext() {
        NexaVisionSession.clearSession()
        NexaVisionSession.updateState { it.copy(cameraOpen = true) }
        NexaVisionSession.updateDetections(
            listOf(DetectedObjectBox("cup", 0.92f, 0.05f, 0.35f, 0.25f, 0.75f)),
            "EfficientDet-Lite0"
        )
        val spatial = NexaVisionSession.describeCurrentScene("sonsor fale ki ase?")
        assertTrue(spatial.contains("cup", ignoreCase = true))
        assertTrue(spatial.contains("left", ignoreCase = true))

        val purpose = NexaVisionSession.describeCurrentScene("ei bostuto ki kaam hoi?")
        assertTrue(purpose.contains("cup", ignoreCase = true))
        assertTrue(purpose.contains("drinking", ignoreCase = true))

        NexaVisionSession.clearSession()
        assertTrue(NexaVisionSession.snapshot.value.objects.isEmpty())
    }

    @Test
    fun qaReportStore_redactsSecretsAndComparesRuns() {
        val redacted = NexaQaReportStore.redactSecrets("key=AIzaSyDummyKey12345678901234567 Bearer abc.def")
        assertFalse(redacted.contains("AIzaSyDummyKey"))
        assertTrue(redacted.contains("[REDACTED_KEY]"))
        assertTrue(redacted.contains("[REDACTED_TOKEN]"))

        val older = QaRunReport(
            qaRunId = "run-1",
            tests = listOf(
                QaTestCaseResult("t1", "Test 1", "Vision", QaResultState.FAIL, "ok", "err"),
                QaTestCaseResult("t2", "Test 2", "Alarm", QaResultState.PASS, "ok", "ok")
            )
        )
        val newer = QaRunReport(
            qaRunId = "run-2",
            tests = listOf(
                QaTestCaseResult("t1", "Test 1", "Vision", QaResultState.PASS, "ok", "ok"),
                QaTestCaseResult("t2", "Test 2", "Alarm", QaResultState.FAIL, "ok", "err")
            )
        )
        val diff = NexaQaReportStore.compareRuns(newer, older)
        assertEquals(listOf("Test 2"), diff.newlyFailed)
        assertEquals(listOf("Test 1"), diff.newlyFixed)
        assertEquals("Total: 2 · PASS: 1 · FAIL: 1 · BLOCKED: 0 · PENDING: 0 · NOT TESTED: 0", newer.summaryLine())
    }

    @Test
    fun visionModelStore_validatesAssameseUnicodeAndRejectsLatinOnly() {
        assertTrue(ai.nexa.personal.vision.NexaVisionModelStore.hasAssameseUnicodeSupport("অসমীয়া ৰ ৱ ক্ষ"))
        assertFalse(ai.nexa.personal.vision.NexaVisionModelStore.hasAssameseUnicodeSupport("English ASCII 123"))
        assertFalse(ai.nexa.personal.vision.NexaVisionModelStore.hasAssameseUnicodeSupport("বাংলা অ আ ই"))
    }

    @Test
    fun prefs_supportsAssameseHindiEnglishLanguages() {
        assertTrue(NexaPrefs.SUPPORTED_LANGUAGES.containsAll(listOf("as-IN", "hi-IN", "en-IN")))
    }

    @Test
    fun cloudClient_contractPayloadsMatchInRepoWorkerSchema() {
        val dev = NexaCloudClient.buildDeviceRegisterPayload("Infinix-X6857B", "tok123", "Infinix X6857B", "16", "Asia/Kolkata")
        assertEquals("Infinix-X6857B", dev.getString("deviceId"))
        assertEquals("tok123", dev.getString("fcmToken"))
        assertEquals("1.1.4", dev.getString("appVersion"))

        val rem = NexaCloudClient.buildReminderPayload("rem-uuid-1", "Medicine", "reminder", 1_766_700_000_000L, "daily", "Asia/Kolkata")
        assertEquals("rem-uuid-1", rem.getString("id"))
        assertEquals("rem:rem-uuid-1:1766700000000", rem.getString("idempotencyKey"))
        assertEquals("Asia/Kolkata", rem.getString("timezone"))

        val cancel = NexaCloudClient.buildCancelReminderPayload("rem-uuid-1")
        assertEquals("rem-uuid-1", cancel.getString("id"))
        assertEquals("cancel:rem-uuid-1", cancel.getString("idempotencyKey"))

        val auto = NexaCloudClient.buildAutomationPayload("Daily Summary", "Summarize day", "daily", "22:00", "Asia/Kolkata")
        assertTrue(auto.getString("idempotencyKey").startsWith("auto:"))
        assertEquals("daily", auto.getString("scheduleType"))
    }
}
