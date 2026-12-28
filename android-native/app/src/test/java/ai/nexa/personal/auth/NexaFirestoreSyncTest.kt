package ai.nexa.personal.auth

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class NexaFirestoreSyncTest {
    @Test
    fun payloadsContainOnlyPermittedFieldsAndNeverIncludeSecretsOrPlaintextMemory() {
        val ts = "SERVER_TS"
        val profile = NexaFirestoreSync.buildProfilePayload("uid123", "  Aarav ", " Sharma ", "male", "deep", ts)
        assertEquals(setOf("uid", "firstName", "lastName", "voiceGender", "voicePreset", "updatedAt"), profile.keys)
        assertEquals("Aarav", profile["firstName"])
        assertEquals("male", profile["voiceGender"])

        val prefs = NexaFirestoreSync.buildPreferencesPayload(
            uid = "uid123",
            themeId = "cosmic",
            autoCycle = false,
            enabledLanguages = listOf("en-IN", "zh-CN", "hi-IN"),
            silenceTimeoutMs = 500L,
            headsetAutoRoute = true,
            offlineSpeechOnly = true,
            timestampValue = ts
        )
        assertEquals(
            setOf("uid", "themeId", "autoCycle", "enabledLanguages", "silenceTimeoutMs", "headsetAutoRoute", "offlineSpeechOnly", "updatedAt"),
            prefs.keys
        )
        assertEquals(listOf("en-IN", "hi-IN"), prefs["enabledLanguages"])
        assertEquals(1500L, prefs["silenceTimeoutMs"])

        val auto = NexaFirestoreSync.buildAutomationPayload("uid123", true, "invalid", true, true, false, ts)
        assertEquals(setOf("uid", "heyNexaEnabled", "wakeSensitivity", "bubbleEnabled", "showHeard", "notificationReading", "updatedAt"), auto.keys)
        assertEquals("normal", auto["wakeSensitivity"])

        val meta = NexaFirestoreSync.buildBackupMetadataPayload("uid123", true, "ok", 1, ts)
        assertEquals(setOf("uid", "cloudSyncEnabled", "syncStatus", "schemaVersion", "lastSyncAt"), meta.keys)

        val allKeys = profile.keys + prefs.keys + auto.keys + meta.keys
        assertFalse(allKeys.contains("geminiKey"))
        assertFalse(allKeys.contains("memoryContent"))
        assertFalse(allKeys.contains("passphrase"))
        assertTrue(NexaFirestoreSync.SCHEMA_VERSION >= 1)
    }
}
