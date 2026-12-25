package ai.nexa.personal

import ai.nexa.personal.core.NexaCapabilityId
import ai.nexa.personal.core.NexaCapabilityRegistry
import ai.nexa.personal.memory.room.AlarmRecordEntity
import ai.nexa.personal.memory.room.MemoryRoomDatabase
import ai.nexa.personal.memory.room.NotificationHistoryEntity
import ai.nexa.personal.service.NexaAlarmVoiceParser
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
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
    fun voiceParser_returnsDeterministicResponsesForPauseAndResume() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val pauseMsg = NexaAlarmVoiceParser.handle(context, "pause my alarm")
        val resumeMsg = NexaAlarmVoiceParser.handle(context, "resume my alarm")
        assertTrue(pauseMsg == "No active alarm or reminder found to pause." || pauseMsg.orEmpty().startsWith("Paused "))
        assertTrue(resumeMsg == "No paused alarm or reminder found to resume." || resumeMsg.orEmpty().contains("set for"))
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
}
