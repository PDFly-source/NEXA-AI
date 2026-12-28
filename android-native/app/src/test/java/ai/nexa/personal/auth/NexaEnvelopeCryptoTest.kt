package ai.nexa.personal.auth

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Pure-JVM unit tests for zero-manual-passphrase envelope encryption (`AES-256-GCM-ENV-V2`),
 * per-account AAD isolation, ciphertext tampering detection, and legacy passphrase migration.
 */
class NexaEnvelopeCryptoTest {

    @Test
    fun randomDekBase64RoundTripAndRejectsWrongLength() {
        val dek = NexaCloudCrypto.generateRandomDek()
        assertEquals(32, dek.encoded.size)
        val b64 = NexaCloudCrypto.dekToB64(dek)
        val restored = NexaCloudCrypto.dekFromB64(b64)
        assertTrue(dek.encoded.contentEquals(restored.encoded))

        val tooShort = NexaCloudCrypto.dekToB64(javax.crypto.spec.SecretKeySpec(ByteArray(16), "AES"))
        assertTrue(runCatching { NexaCloudCrypto.dekFromB64(tooShort) }.isFailure)
    }

    @Test
    fun envelopeV2RoundTripsAndBindsUidViaAad() {
        val dekA = NexaCloudCrypto.generateRandomDek()
        val dekB = NexaCloudCrypto.generateRandomDek()
        val uidA = "google-sub-alice-001"
        val uidB = "google-sub-bob-002"
        val secretApiKey = "TEST-ONLY-FAKE-GEMINI-KEY-NOT-REAL-0001"
        val secretMemory = "Remembers 10 important facts across clear data"

        val envKey = NexaCloudCrypto.encryptEnvelopeV2(dekA, secretApiKey, uidA)
        val envMem = NexaCloudCrypto.encryptEnvelopeV2(dekA, secretMemory, uidA)

        assertEquals(NexaCloudCrypto.ALGO_ENVELOPE_V2, envKey.algo)
        assertEquals(NexaCloudCrypto.ALGO_ENVELOPE_V2, envMem.algo)
        assertNotEquals(secretApiKey, envKey.ciphertextB64)
        assertNotEquals(secretMemory, envMem.ciphertextB64)

        // Exact match succeeds
        assertEquals(secretApiKey, NexaCloudCrypto.decryptEnvelopeV2(dekA, envKey, uidA))
        assertEquals(secretMemory, NexaCloudCrypto.decryptEnvelopeV2(dekA, envMem, uidA))

        // Cross-account UID swap with SAME DEK must fail (AAD mismatch)
        assertTrue(runCatching { NexaCloudCrypto.decryptEnvelopeV2(dekA, envKey, uidB) }.isFailure)
        // Wrong DEK with SAME UID must fail
        assertTrue(runCatching { NexaCloudCrypto.decryptEnvelopeV2(dekB, envKey, uidA) }.isFailure)
        // Blank UID rejected
        assertTrue(runCatching { NexaCloudCrypto.encryptEnvelopeV2(dekA, secretMemory, "") }.isFailure)
    }

    @Test
    fun corruptedCiphertextAndIvAreDetectedCleanly() {
        val dek = NexaCloudCrypto.generateRandomDek()
        val uid = "google-sub-integrity-001"
        val env = NexaCloudCrypto.encryptEnvelopeV2(dek, "Sensitive note", uid)

        val flippedChar = if (env.ciphertextB64.first() == 'A') 'B' else 'A'
        val tamperedCt = env.copy(ciphertextB64 = flippedChar + env.ciphertextB64.drop(1))
        assertTrue(runCatching { NexaCloudCrypto.decryptEnvelopeV2(dek, tamperedCt, uid) }.isFailure)

        val flippedIvChar = if (env.ivB64.first() == 'A') 'B' else 'A'
        val tamperedIv = env.copy(ivB64 = flippedIvChar + env.ivB64.drop(1))
        assertTrue(runCatching { NexaCloudCrypto.decryptEnvelopeV2(dek, tamperedIv, uid) }.isFailure)
    }

    @Test
    fun legacyPassphraseRecordMigratesLosslesslyToEnvelopeV2() {
        val uid = "google-sub-migrate-001"
        val pass = "LegacyPass#2026"
        val bundle = NexaCloudCrypto.createRecoveryBundle(pass)
        assertTrue(NexaCloudCrypto.verifyRecoveryPassphrase(pass, bundle))
        assertFalse(NexaCloudCrypto.verifyRecoveryPassphrase("WrongPass", bundle))

        val legacyKey = NexaCloudCrypto.deriveKey(pass, bundle.saltB64)
        val original = """{"title":"home_city","body":"Guwahati"}"""
        val legacyEnv = NexaCloudCrypto.encrypt(legacyKey, original, NexaCloudCrypto.ALGO_LEGACY_PASSPHRASE)
        assertEquals(NexaCloudCrypto.ALGO_LEGACY_PASSPHRASE, legacyEnv.algo)

        // Simulate migration: decrypt with legacy key -> re-encrypt with per-account DEK -> verify round-trip
        val dek = NexaCloudCrypto.generateRandomDek()
        val decryptedLegacy = NexaCloudCrypto.decrypt(legacyKey, legacyEnv)
        assertEquals(original, decryptedLegacy)

        val v2Env = NexaCloudCrypto.encryptEnvelopeV2(dek, decryptedLegacy, uid)
        assertEquals(NexaCloudCrypto.ALGO_ENVELOPE_V2, v2Env.algo)
        assertEquals(original, NexaCloudCrypto.decryptEnvelopeV2(dek, v2Env, uid))

        // Legacy ciphertext remains intact and decryptable with legacy key
        assertEquals(original, NexaCloudCrypto.decrypt(legacyKey, legacyEnv))
    }

    @Test
    fun maskSecretNeverLeaksFullValue() {
        assertEquals("", NexaCloudCrypto.maskSecret("   "))
        assertEquals("••••", NexaCloudCrypto.maskSecret("1234"))
        assertEquals("••••7890", NexaCloudCrypto.maskSecret("test-key-1234567890"))
    }
}
