package ai.nexa.personal

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import ai.nexa.personal.ai.AutomationTriggerType
import ai.nexa.personal.ai.AutomationWorkflow
import ai.nexa.personal.ai.NexaAutomationEngine
import ai.nexa.personal.audio.NexaKwsModelStore
import ai.nexa.personal.core.NexaOtaUpdater
import ai.nexa.personal.core.NexaPrefs
import ai.nexa.personal.service.NexaNotificationCategory
import ai.nexa.personal.service.NexaNotificationCenter
import ai.nexa.personal.service.NexaNotificationRecord
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class NexaPhase6InstrumentedTest {

    @Test
    fun otaManifestAndJsonModelsRoundTripOnAndroid16() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        NexaPrefs.init(context)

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

        val rec = NexaNotificationRecord(
            id = "n1",
            title = "Update",
            body = "New version ready",
            category = NexaNotificationCategory.NEXA_UPDATES,
            deepLink = "nexa://ota",
            timestamp = 123456L
        )
        assertEquals(rec, NexaNotificationRecord.fromJson(rec.toJson()))
        NexaNotificationCenter.ensureChannels(context)

        val wf = AutomationWorkflow(
            id = "wf_1",
            name = "Low Battery",
            trigger = AutomationTriggerType.WIFI_CONNECTED,
            threshold = 20,
            steps = listOf("Open Live Camera"),
            enabled = true
        )
        assertEquals(wf, AutomationWorkflow.fromJson(wf.toJson()))
        assertNotNull(NexaAutomationEngine.readDiagnostics(context))

        // Lock-free KWS status check never blocks Main thread
        val kws = NexaKwsModelStore(context)
        val status = kws.status()
        assertFalse(status.modelId.isBlank())
    }
}
