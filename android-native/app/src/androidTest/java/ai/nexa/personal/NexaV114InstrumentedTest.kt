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
    fun selfQaEngine_runsAndExportsValidPdfAndJson() = runBlocking {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        NexaPrefs.init(context)
        val report = ai.nexa.personal.core.NexaSelfQaEngine.runQa(
            context,
            ai.nexa.personal.core.QaCategoryFilter.APP_HEALTH
        )
        assertNotNull(report)
        assertTrue(report!!.tests.isNotEmpty())
        val pdf = NexaQaReportStore.exportRunPdfFile(context, report)
        val json = NexaQaReportStore.exportRunJsonFile(context, report)
        assertTrue(pdf.exists() && pdf.readBytes().take(4).toByteArray().decodeToString() == "%PDF")
        assertTrue(json.exists() && json.readText().contains("\"schemaVersion\""))
    }
}
