package ai.nexa.personal.auth

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class NexaCloudCryptoTest {

    @Test
    fun recoveryBundleVerifiesCorrectPassphraseAndRejectsWrong() {
        val bundle = NexaCloudCrypto.createRecoveryBundle("nexa-pass-2026", iterations = 50_000)
        assertTrue(bundle.saltB64.isNotBlank())
        assertTrue(bundle.verifierB64.isNotBlank())
        assertTrue(bundle.ivB64.isNotBlank())
        assertTrue(NexaCloudCrypto.verifyRecoveryPassphrase("nexa-pass-2026", bundle))
        assertFalse(NexaCloudCrypto.verifyRecoveryPassphrase("wrong-pass-2026", bundle))
    }

    @Test
    fun encryptDecryptRoundTripAndUniqueIvs() {
        val salt = NexaCloudCrypto.generateSaltB64()
        val key = NexaCloudCrypto.deriveKey("strong-recovery-key", salt, iterations = 50_000)
        val secret = "AIzaSyTEST-NOT-A-REAL-KEY-123456"
        val env1 = NexaCloudCrypto.encrypt(key, secret)
        val env2 = NexaCloudCrypto.encrypt(key, secret)
        assertNotEquals(env1.ivB64, env2.ivB64)
        assertNotEquals(env1.ciphertextB64, env2.ciphertextB64)
        assertEquals(secret, NexaCloudCrypto.decrypt(key, env1))
        assertEquals(secret, NexaCloudCrypto.decrypt(key, env2))
    }

    @Test(expected = Exception::class)
    fun tamperedCiphertextIsRejectedByGcmTag() {
        val salt = NexaCloudCrypto.generateSaltB64()
        val key = NexaCloudCrypto.deriveKey("strong-recovery-key", salt, iterations = 50_000)
        val env = NexaCloudCrypto.encrypt(key, "private memory payload")
        val flipped = env.ciphertextB64.mapIndexed { idx, ch ->
            if (idx == 0) (if (ch == 'A') 'B' else 'A') else ch
        }.joinToString("")
        NexaCloudCrypto.decrypt(key, env.copy(ciphertextB64 = flipped))
    }

    @Test(expected = IllegalArgumentException::class)
    fun shortPassphraseIsRejected() {
        NexaCloudCrypto.deriveKey("12345", NexaCloudCrypto.generateSaltB64())
    }

    @Test
    fun maskSecretHidesAllButLast4Chars() {
        assertEquals("", NexaCloudCrypto.maskSecret("   "))
        assertEquals("••••", NexaCloudCrypto.maskSecret("abcd"))
        assertEquals("••••5678", NexaCloudCrypto.maskSecret("AIzaSy12345678"))
    }
}
