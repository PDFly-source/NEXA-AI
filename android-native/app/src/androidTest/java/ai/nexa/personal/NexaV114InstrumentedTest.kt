package ai.nexa.personal

import ai.nexa.personal.ai.NexaDiagnosticAssistant
import ai.nexa.personal.ai.NexaPromptManager
import ai.nexa.personal.ai.NexaRouter
import ai.nexa.personal.auth.NexaFirestoreSync
import ai.nexa.personal.core.NexaCapabilityId
import ai.nexa.personal.core.NexaCapabilityRegistry
import ai.nexa.personal.core.NexaPrefs
import ai.nexa.personal.core.NexaQaReportStore
import ai.nexa.personal.core.QaResultState
import ai.nexa.personal.memory.room.AlarmRecordEntity
import ai.nexa.personal.memory.room.MemoryRoomDatabase
import ai.nexa.personal.memory.room.NotificationHistoryEntity
import ai.nexa.personal.memory.room.RoomBackedNexaMemory
import ai.nexa.personal.service.NexaAlarmVoiceParser
import ai.nexa.personal.service.NexaRecurrence
import ai.nexa.personal.service.NexaScheduleKind
import ai.nexa.personal.service.NexaScheduledItem
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class NexaV114InstrumentedTest {

    @Test
    fun capabilityRegistry_inspectsAllCoreCapabilities() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val all = NexaCapabilityRegistry.inspectAll(context)
        assertTrue(all.any { it.id == NexaCapabilityId.MICROPHONE })
        assertTrue(all.any { it.id == NexaCapabilityId.CAMERA })
        assertTrue(all.any { it.id == NexaCapabilityId.EXACT_ALARM })
        assertTrue(all.any { it.id == NexaCapabilityId.ACCESSIBILITY })
        assertTrue(all.any { it.id == NexaCapabilityId.NOTIFICATION_LISTENER })
        assertTrue(all.any { it.id == NexaCapabilityId.OVERLAY })
        assertTrue(NexaCapabilityRegistry.summaryText(context).contains("capabilities ready"))
    }

    @Test
    fun remotePrompt_validatesIntegrityAndRejectsTampering() {
        val prompt = "CORE SYSTEM PROMPT — NEXA ONE\nCreator: PKD"
        val hash = NexaPromptManager.sha256Hex(prompt)
        val validJson = """
            {
              "promptVersion": "1.1.4-20261225",
              "minimumAppVersion": 10100,
              "systemPrompt": "CORE SYSTEM PROMPT — NEXA ONE\nCreator: PKD",
              "updatedAt": "2026-12-25T13:00:00Z",
              "configurationVersion": 1,
              "integrityHash": "$hash"
            }
        """.trimIndent()
        val parsed = NexaPromptManager.parseAndValidate(validJson, currentAppVersionCode = 10104)
        assertEquals("1.1.4-20261225", parsed.promptVersion)

        val tamperedJson = validJson.replace(hash, "0".repeat(64))
        assertTrue(runCatching { NexaPromptManager.parseAndValidate(tamperedJson, currentAppVersionCode = 10104) }.isFailure)
    }

    @Test
    fun alarmItem_jsonRoundTripPreservesPausedAndRecurrenceState() {
        val now = 1_766_650_000_000L
        val item = NexaScheduledItem(
            id = "test-id-1",
            kind = NexaScheduleKind.ALARM,
            title = "Morning Walk",
            hour = 6,
            minute = 30,
            triggerAtMillis = now,
            recurrence = NexaRecurrence.DAILY,
            enabled = false
        )
        val roundTrip = NexaScheduledItem.fromJson(item.toJson())
        assertNotNull(roundTrip)
        assertFalse(roundTrip!!.enabled)
        assertEquals("Morning Walk", roundTrip.title)
        assertEquals(NexaRecurrence.DAILY, roundTrip.recurrence)
    }

    @Test
    fun accountIsolation_switchingUidWipesPriorAccountMemories() = runBlocking {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        NexaPrefs.init(context)
        NexaPrefs.lastAuthenticatedUid = "uid_account_A"
        NexaPrefs.firstName = "AccountA"
        NexaPrefs.memoryText = "Secret A"
        val mem = RoomBackedNexaMemory(context)
        mem.rememberFact("city", "Guwahati")
        assertTrue(mem.factsList().isNotEmpty())

        // Same UID login preserves local state
        NexaFirestoreSync.isolateForAuthenticatedUid(context, "uid_account_A")
        assertEquals("AccountA", NexaPrefs.firstName)
        assertTrue(mem.factsList().isNotEmpty())

        // Switching to Account B must wipe Account A's local profile, memoryText, and Room facts
        NexaFirestoreSync.isolateForAuthenticatedUid(context, "uid_account_B")
        assertEquals("", NexaPrefs.firstName)
        assertEquals("", NexaPrefs.memoryText)
        assertEquals("uid_account_B", NexaPrefs.lastAuthenticatedUid)
        assertTrue(mem.factsList().isEmpty())
    }

    @Test
    fun diagnosticAndMultilingualRoutes_executeDeterministically() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val diag = NexaDiagnosticAssistant.handleIfDiagnosticQuery(context, "मेरा अलार्म सेट नहीं हुआ, इसका कारण बताओ")
        assertNotNull(diag)
        assertTrue(diag!!.contains("1. Problem understood"))

        val camReply = NexaRouter.route(context, "ক্যামেরা খোলো ও ইছ বস্তু কো পহচানো")
        assertNotNull(camReply)
    }

    @Test
    fun qaReportStore_persistsAndExportsJsonAndPdf() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        NexaPrefs.init(context)
        val updated = NexaQaReportStore.updateEntry("installation", QaResultState.PASS)
        assertEquals(20, updated.size)
        assertEquals(QaResultState.PASS, updated.first { it.id == "installation" }.state)
        assertEquals(QaResultState.NOT_TESTED, updated.first { it.id == "self_test" }.state)

        val jsonFile = NexaQaReportStore.exportJsonFile(context)
        val pdfFile = NexaQaReportStore.exportPdfFile(context)
        assertTrue(jsonFile.exists() && jsonFile.length() > 100L)
        assertTrue(pdfFile.exists() && pdfFile.length() > 100L)
    }

    @Test
    fun encryptedRoomDatabase_supportsV2AlarmAndNotificationCrud() = runBlocking {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val db = MemoryRoomDatabase.get(context)
        val dao = db.memoryDao()

        val alarm = AlarmRecordEntity(
            id = "test_mig_alarm_1",
            kind = "ALARM",
            title = "Migration Check",
            hour = 7,
            minute = 15,
            triggerAtMillis = System.currentTimeMillis() + 3_600_000L
        )
        dao.upsertAlarmRecord(alarm)
        assertTrue(dao.listActiveAlarmRecords().any { it.id == "test_mig_alarm_1" })
        dao.softDeleteAlarmRecord("test_mig_alarm_1")

        val notif = NotificationHistoryEntity(
            id = "test_mig_notif_1",
            title = "Audit Alert",
            message = "Verified v2 schema",
            category = "SYSTEM_NOTIFICATIONS"
        )
        dao.upsertNotificationHistory(notif)
        assertTrue(dao.listNotificationHistory(10).any { it.id == "test_mig_notif_1" })
        assertEquals(0, dao.listActiveAlarmRecords().count { it.id == "test_mig_alarm_1" })
    }

    @Test
    fun alarmEngine_scheduleTriggerSnoozeEditCancelAndBootRestore() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        NexaPrefs.init(context)
        val activeId = "inst_alarm_active_${System.currentTimeMillis()}"
        val pausedId = "inst_alarm_paused_${System.currentTimeMillis()}"
        val futureMs = System.currentTimeMillis() + 172_800_000L

        val activeItem = ai.nexa.personal.service.NexaScheduledItem(
            id = activeId,
            kind = ai.nexa.personal.service.NexaScheduleKind.ALARM,
            title = "Instrumentation Alarm",
            hour = 7,
            minute = 30,
            triggerAtMillis = futureMs
        )
        val pausedItem = activeItem.copy(id = pausedId, title = "Paused Alarm", enabled = false)

        try {
            val res = ai.nexa.personal.service.NexaAlarmEngine.schedule(context, activeItem)
            if (ai.nexa.personal.service.NexaAlarmEngine.canScheduleExact(context)) {
                assertTrue(res is ai.nexa.personal.service.ScheduleResult.Scheduled)
                assertTrue(ai.nexa.personal.service.NexaAlarmStore.listAll().any { it.id == activeId })

                // Edit & snooze
                val snoozeRes = ai.nexa.personal.service.NexaAlarmEngine.snooze(context, activeId, 10)
                assertTrue(snoozeRes is ai.nexa.personal.service.ScheduleResult.Scheduled)
            }

            // Pause second item and invoke BootReceiver: paused must stay disabled
            ai.nexa.personal.service.NexaAlarmStore.upsert(pausedItem)
            assertTrue(ai.nexa.personal.service.NexaAlarmEngine.pause(context, pausedId))
            ai.nexa.personal.service.NexaBootReceiver().onReceive(
                context,
                android.content.Intent(android.content.Intent.ACTION_BOOT_COMPLETED)
            )
            val pausedAfterBoot = ai.nexa.personal.service.NexaAlarmStore.listAll().firstOrNull { it.id == pausedId }
            assertNotNull(pausedAfterBoot)
            assertFalse(pausedAfterBoot!!.enabled)

            // Receiver dismiss action cancels cleanly
            ai.nexa.personal.service.NexaAlarmReceiver().onReceive(
                context,
                android.content.Intent(ai.nexa.personal.service.NexaAlarmEngine.ACTION_DISMISS)
                    .putExtra(ai.nexa.personal.service.NexaAlarmEngine.EXTRA_ID, activeId)
            )
        } finally {
            ai.nexa.personal.service.NexaAlarmEngine.cancel(context, activeId)
            ai.nexa.personal.service.NexaAlarmEngine.cancel(context, pausedId)
        }
    }

    @Test
    fun selfQaEngine_runsAndExportsValidPdfAndJson() = runBlocking {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        NexaPrefs.init(context)
        val report = ai.nexa.personal.core.NexaSelfQaEngine.runQa(
            context,
            ai.nexa.personal.core.QaCategoryFilter.ALL
        )
        assertNotNull(report)
        assertTrue(report!!.tests.size >= 15)
        // Verify every test has expected/actual and no PENDING test is marked PASS
        report.tests.forEach { t ->
            assertTrue("Missing expected for ${t.id}", t.expected.isNotBlank())
            assertTrue("Missing actual for ${t.id}", t.actual.isNotBlank())
            if (t.status == QaResultState.PENDING) {
                assertTrue("Pending test ${t.id} must have manualActionRequired", t.manualActionRequired.isNotBlank())
            }
        }
        assertTrue(report.pendingCount >= 3)

        val pdf = NexaQaReportStore.exportRunPdfFile(context, report)
        val json = NexaQaReportStore.exportRunJsonFile(context, report)
        val pdfText = pdf.readBytes().decodeToString()
        assertTrue(pdf.exists() && pdfText.startsWith("%PDF") && pdfText.contains("%%EOF"))

        val jsonObj = org.json.JSONObject(json.readText(Charsets.UTF_8))
        assertEquals("1.1.4-qa-1", jsonObj.getString("schemaVersion"))
        assertTrue(jsonObj.getString("qaRunId").isNotBlank())
        assertTrue(jsonObj.has("summary") && jsonObj.has("categories") && jsonObj.has("tests"))
        assertEquals(report.tests.size, jsonObj.getJSONArray("tests").length())

        val uri = androidx.core.content.FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", pdf)
        assertNotNull(uri)
    }

    @Test
    fun visionModelStore_rejectsCorruptModelFile() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val tempRoot = java.io.File(context.cacheDir, "test_vision_store_${System.currentTimeMillis()}").apply { mkdirs() }
        try {
            val corrupt = java.io.File(tempRoot, ai.nexa.personal.vision.NexaVisionModelStore.EFFICIENTDET_LITE0_INT8.fileName)
            corrupt.writeText("corrupt-model-bytes")
            val store = ai.nexa.personal.vision.NexaVisionModelStore(tempRoot)
            assertFalse(store.isObjectDetectorReady())
            assertFalse(store.isAssameseOcrReady())
        } finally {
            tempRoot.deleteRecursively()
        }
    }

    @Test
    fun cloudClient_contractPayloadsMatchInRepoWorkerSchema() {
        val dev = ai.nexa.personal.core.NexaCloudClient.buildDeviceRegisterPayload(
            "Infinix-X6857B", "tok123", "Infinix X6857B", "16", "Asia/Kolkata"
        )
        assertEquals("Infinix-X6857B", dev.getString("deviceId"))
        assertEquals("tok123", dev.getString("fcmToken"))
        assertEquals("1.1.5", dev.getString("appVersion"))

        val rem = ai.nexa.personal.core.NexaCloudClient.buildReminderPayload(
            "rem-uuid-1", "Medicine", "reminder", 1_766_700_000_000L, "daily", "Asia/Kolkata"
        )
        assertEquals("rem-uuid-1", rem.getString("id"))
        assertEquals("REMINDER", rem.getString("kind"))
        assertEquals("DAILY", rem.getString("recurrence"))
        assertEquals("rem:rem-uuid-1:1766700000000", rem.getString("idempotencyKey"))
        assertEquals("Asia/Kolkata", rem.getString("timezone"))

        val cancel = ai.nexa.personal.core.NexaCloudClient.buildCancelReminderPayload("rem-uuid-1")
        assertEquals("rem-uuid-1", cancel.getString("id"))
        assertEquals("cancel:rem-uuid-1", cancel.getString("idempotencyKey"))

        val auto = ai.nexa.personal.core.NexaCloudClient.buildAutomationPayload(
            "Daily Summary", "Summarize day", "daily", "22:00", "Asia/Kolkata"
        )
        assertTrue(auto.getString("idempotencyKey").startsWith("auto:"))
        assertEquals("daily", auto.getString("scheduleType"))
    }
}
