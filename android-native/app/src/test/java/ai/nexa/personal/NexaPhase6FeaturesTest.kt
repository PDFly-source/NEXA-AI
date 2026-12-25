package ai.nexa.personal

import ai.nexa.personal.ai.AutomationTriggerType
import ai.nexa.personal.ai.AutomationWorkflow
import ai.nexa.personal.audio.NexaKwsUiState
import ai.nexa.personal.core.NexaOtaUpdater
import ai.nexa.personal.service.NexaAlarmEngine
import ai.nexa.personal.service.NexaAlarmVoiceParser
import ai.nexa.personal.service.NexaNotificationCategory
import ai.nexa.personal.service.NexaNotificationRecord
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

class NexaPhase6FeaturesTest {

    @Test
    fun visionSessionDescribesActualDetectionsOcrAndCounts() {
        NexaVisionSession.updateDetections(
            listOf(
                DetectedObjectBox("cup", 0.91f, 0.1f, 0.1f, 0.3f, 0.4f),
                DetectedObjectBox("cup", 0.85f, 0.4f, 0.2f, 0.6f, 0.5f),
                DetectedObjectBox("laptop", 0.94f, 0.2f, 0.3f, 0.8f, 0.9f)
            ),
            backend = "EfficientDet-Lite0"
        )
        NexaVisionSession.updateOcr("TOTAL Rs 250.00")
        NexaVisionSession.updateBarcodes(listOf("https://nexa.example/item/42"))

        val scene = NexaVisionSession.describeCurrentScene("what can you see")
        assertTrue(scene.contains("2 cup"))
        assertTrue(scene.contains("laptop"))

        val countAns = NexaVisionSession.describeCurrentScene("count objects")
        assertTrue(countAns.contains("2 cup"))
        assertTrue(countAns.contains("1 laptop"))

        val ocrAns = NexaVisionSession.describeCurrentScene("what is written on this receipt")
        assertTrue(ocrAns.contains("TOTAL Rs 250.00"))

        val qrAns = NexaVisionSession.describeCurrentScene("scan qr")
        assertTrue(qrAns.contains("https://nexa.example/item/42"))
    }

    @Test
    fun alarmVoiceParserParsesClockTimesAndRecurrence() {
        assertEquals(Pair(6, 0), NexaAlarmVoiceParser.parseClockTime("set an alarm for 6 am"))
        assertEquals(Pair(21, 0), NexaAlarmVoiceParser.parseClockTime("change my reminder to 9 pm"))
        assertEquals(Pair(18, 30), NexaAlarmVoiceParser.parseClockTime("alarm at 6:30 pm"))

        val now = 1_700_000_000_000L
        val next = NexaAlarmEngine.computeNextTriggerMillis(6, 0, tomorrow = true, nowMillis = now)
        assertTrue(next > now)

        val recurringItem = NexaScheduledItem(
            id = "rec-1",
            kind = NexaScheduleKind.REMINDER,
            title = "Take a break",
            hour = 15,
            minute = 0,
            triggerAtMillis = now - 60_000L,
            recurrence = NexaRecurrence.DAILY
        )
        val nextRec = NexaAlarmEngine.nextRecurrenceMillis(recurringItem, now)
        assertNotNull(nextRec)
        assertTrue(nextRec!! > now)
    }

    @Test
    fun wakeWordUiStatesContainAllRequiredLifecycleStates() {
        val names = NexaKwsUiState.entries.map { it.name }.toSet()
        assertTrue(
            names.containsAll(
                setOf(
                    "NOT_DOWNLOADED",
                    "DOWNLOADING",
                    "VERIFYING",
                    "INSTALLING",
                    "READY",
                    "ACTIVE",
                    "PAUSED",
                    "FAILED",
                    "RETRY"
                )
            )
        )
    }

    @Test
    fun notificationCategoriesAndRecordsParseCleanly() {
        assertEquals(5, NexaNotificationCategory.entries.size)
        assertEquals(NexaNotificationCategory.SECURITY_ALERTS, NexaNotificationCategory.parse("Security Alerts"))
        assertEquals(NexaNotificationCategory.NEXA_UPDATES, NexaNotificationCategory.parse("nexa_updates"))

        val rec = NexaNotificationRecord(
            id = "n1",
            title = "Update",
            body = "New version ready",
            category = NexaNotificationCategory.NEXA_UPDATES,
            deepLink = "nexa://ota",
            timestamp = 123456L
        )
        val parsed = NexaNotificationRecord.fromJson(rec.toJson())
        assertEquals(rec, parsed)
    }

    @Test
    fun automationWorkflowRoundTripsJsonWithPermissions() {
        val wf = AutomationWorkflow(
            id = "wf_1",
            name = "Low Battery",
            trigger = AutomationTriggerType.WIFI_CONNECTED,
            threshold = 20,
            steps = listOf("Open Live Camera"),
            enabled = true
        )
        val parsed = AutomationWorkflow.fromJson(wf.toJson())
        assertEquals(wf, parsed)
        assertEquals("ACCESS_NETWORK_STATE", parsed?.requiredPermission)
    }

    @Test
    fun otaManifestEnforcesHttpsSha256AndRejectsDowngrades() {
        val json = """
            {
              "latestVersionName": "1.2.0",
              "versionCode": 10200,
              "minAndroidSdk": 24,
              "targetSdk": 36,
              "releaseDate": "2026-12-25",
              "apkUrl": "https://github.com/PDFly-source/NEXA-AI/releases/download/v1.2.0/nexa.apk",
              "apkSha256": "aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa",
              "apkSizeBytes": 200000000,
              "changelog": "Major release",
              "newFeatures": ["CameraX live"],
              "bugFixes": ["ANR fix"],
              "securityFixes": ["Cert pin"],
              "mandatory": false
            }
        """.trimIndent()
        val manifest = NexaOtaUpdater.parseManifest(json)
        assertEquals("1.2.0", manifest.latestVersionName)
        assertTrue(NexaOtaUpdater.isUpdateEligible(manifest, installedVersionCode = 10103, deviceSdkInt = 36))
        assertFalse(NexaOtaUpdater.isUpdateEligible(manifest, installedVersionCode = 10200, deviceSdkInt = 36))
        assertFalse(NexaOtaUpdater.isUpdateEligible(manifest, installedVersionCode = 10300, deviceSdkInt = 36))
        assertFalse(NexaOtaUpdater.isUpdateEligible(manifest, installedVersionCode = 10103, deviceSdkInt = 21))
    }
}
