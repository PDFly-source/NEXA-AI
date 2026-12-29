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

    @Test
    fun signOutClearsSessionAndPreservesLocalEncryptedMemory() = kotlinx.coroutines.runBlocking {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        NexaPrefs.init(context)
        NexaPrefs.markOnboardingCompleted()
        val memory = ai.nexa.personal.memory.room.RoomBackedNexaMemory(context)
        memory.rememberFact("signout_preserve_key", "preserve_local_memory_value")

        NexaPrefs.authEmail = "xbooom9@gmail.com"
        NexaPrefs.lastCloudSyncAt = 1_700_000_000_000L

        val res = ai.nexa.personal.auth.NexaAuthManager.signOutAndClearSession(context)
        assertTrue(res is ai.nexa.personal.auth.AuthResult.Success)
        assertEquals("", NexaPrefs.authEmail)
        assertEquals(0L, NexaPrefs.lastCloudSyncAt)
        assertFalse(ai.nexa.personal.auth.NexaAuthManager.authState.value.isSignedIn)
        assertEquals(ai.nexa.personal.auth.AuthProviderKind.LOCAL, ai.nexa.personal.auth.NexaAuthManager.authState.value.provider)
        assertEquals(null, com.google.firebase.auth.FirebaseAuth.getInstance().currentUser)
        assertTrue(ai.nexa.personal.auth.NexaAuthManager.shouldShowAuthGate(context))
        assertEquals("preserve_local_memory_value", memory.fact("signout_preserve_key"))
    }

    @Test
    fun fcmTokenDiagnosticsAndOtaRejectionWorkOnAndroid16() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        NexaPrefs.init(context)

        // FCM registration & masked diagnostics work independently of Google/Email auth sign-in
        NexaNotificationCenter.onTokenRefreshed("fcm-sample-token-987654")
        val diag = NexaNotificationCenter.diagnostics.value
        assertTrue(diag.tokenRegistered)
        assertEquals("••••987654", diag.maskedTokenSuffix)
        assertFalse(diag.maskedTokenSuffix.contains("fcm-sample-token"))

        // Bogus/corrupted APK is rejected by verifyApkIdentityAndSignature and SHA-256 mismatch
        val bogusApk = java.io.File(context.cacheDir, "bogus-ota.apk").apply {
            writeText("not-a-valid-signed-apk")
        }
        assertFalse(NexaOtaUpdater.verifyApkIdentityAndSignature(context, bogusApk, 10103))
        val actualHash = NexaOtaUpdater.sha256(bogusApk)
        assertFalse(actualHash == "0000000000000000000000000000000000000000000000000000000000000000")
        bogusApk.delete()

        val zeroHashManifest = """
            {"latestVersionName":"1.1.3","versionCode":10103,"apkUrl":"https://github.com/PDFly-source/NEXA-AI/releases/download/v1.1.3/nexa-one-v1.1.3.apk","apkSha256":"0000000000000000000000000000000000000000000000000000000000000000","apkSizeBytes":235959716}
        """.trimIndent()
        assertTrue(runCatching { NexaOtaUpdater.parseManifest(zeroHashManifest) }.isFailure)

        val zeroSizeManifest = """
            {"latestVersionName":"1.1.3","versionCode":10103,"apkUrl":"https://github.com/PDFly-source/NEXA-AI/releases/download/v1.1.3/nexa-one-v1.1.3.apk","apkSha256":"5bbccaacb815e5ba4897d1b9256f185b7d5d3e1de8c8a9965d29bc223435568f","apkSizeBytes":0}
        """.trimIndent()
        assertTrue(runCatching { NexaOtaUpdater.parseManifest(zeroSizeManifest) }.isFailure)
    }
}
