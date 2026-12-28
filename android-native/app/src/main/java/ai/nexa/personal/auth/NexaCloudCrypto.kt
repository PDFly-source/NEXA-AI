package ai.nexa.personal.auth

import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.SecretKey
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.PBEKeySpec
import javax.crypto.spec.SecretKeySpec

data class EncryptedEnvelope(
    val ciphertextB64: String,
    val ivB64: String,
    val algo: String = "AES-256-GCM"
)

data class RecoveryBundle(
    val saltB64: String,
    val verifierB64: String,
    val ivB64: String,
    val kdfIterations: Int
)

/**
 * Pure-JVM recoverable client-side encryption for cloud-synced private memories & API keys.
 *
 * Security invariants:
 * - Zero hardcoded master keys anywhere in source, APK, BuildConfig, or git.
 * - Uses PBKDF2WithHmacSHA256 (120,000 iterations, random 128-bit salt) -> AES-256-GCM.
 * - After clearing Android app data, re-entering the same user recovery passphrase
 *   re-derives the exact decryption key and verifies it against the stored verifier.
 * - Uses an embedded pure-JVM Base64 codec so it works on Android API 24+ and JVM unit tests.
 */
object NexaCloudCrypto {
    const val DEFAULT_ITERATIONS = 120_000
    private const val SALT_BYTES = 16
    private const val IV_BYTES = 12
    private const val TAG_BITS = 128
    private const val VERIFIER_PLAINTEXT = "NEXA_ONE_RECOVERY_VERIFIER_V1"

    private const val B64_CHARS = "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789+/"
    private val B64_INV = IntArray(128) { -1 }.apply {
        B64_CHARS.forEachIndexed { idx, c -> this[c.code] = idx }
    }

    private object PureBase64 {
        fun encodeToString(input: ByteArray): String {
            if (input.isEmpty()) return ""
            val sb = StringBuilder(((input.size + 2) / 3) * 4)
            var i = 0
            while (i < input.size) {
                val b0 = input[i].toInt() and 0xFF
                val has1 = i + 1 < input.size
                val has2 = i + 2 < input.size
                val b1 = if (has1) input[i + 1].toInt() and 0xFF else 0
                val b2 = if (has2) input[i + 2].toInt() and 0xFF else 0
                val n = (b0 shl 16) or (b1 shl 8) or b2
                sb.append(B64_CHARS[(n shr 18) and 0x3F])
                sb.append(B64_CHARS[(n shr 12) and 0x3F])
                sb.append(if (has1) B64_CHARS[(n shr 6) and 0x3F] else '=')
                sb.append(if (has2) B64_CHARS[n and 0x3F] else '=')
                i += 3
            }
            return sb.toString()
        }

        fun decode(input: String): ByteArray {
            val clean = input.filter { !it.isWhitespace() }
            if (clean.isEmpty()) return ByteArray(0)
            require(clean.length % 4 == 0) { "Invalid Base64 length." }
            val pad = when {
                clean.endsWith("==") -> 2
                clean.endsWith("=") -> 1
                else -> 0
            }
            val out = ByteArray((clean.length / 4) * 3 - pad)
            var o = 0
            var i = 0
            while (i < clean.length) {
                val c0 = decodeChar(clean[i])
                val c1 = decodeChar(clean[i + 1])
                val c2 = if (clean[i + 2] == '=') 0 else decodeChar(clean[i + 2])
                val c3 = if (clean[i + 3] == '=') 0 else decodeChar(clean[i + 3])
                val n = (c0 shl 18) or (c1 shl 12) or (c2 shl 6) or c3
                out[o++] = ((n shr 16) and 0xFF).toByte()
                if (clean[i + 2] != '=' && o < out.size) out[o++] = ((n shr 8) and 0xFF).toByte()
                if (clean[i + 3] != '=' && o < out.size) out[o++] = (n and 0xFF).toByte()
                i += 4
            }
            return out
        }

        private fun decodeChar(c: Char): Int {
            val code = c.code
            if (code !in 0..127) throw IllegalArgumentException("Invalid Base64 char: $c")
            val v = B64_INV[code]
            if (v < 0) throw IllegalArgumentException("Invalid Base64 char: $c")
            return v
        }
    }

    private val encoder = PureBase64
    private val decoder = PureBase64

    fun generateSaltB64(): String {
        val salt = ByteArray(SALT_BYTES)
        SecureRandom().nextBytes(salt)
        return encoder.encodeToString(salt)
    }

    fun deriveKey(passphrase: String, saltB64: String, iterations: Int = DEFAULT_ITERATIONS): SecretKey {
        require(passphrase.length >= 6) { "Recovery passphrase must be at least 6 characters." }
        val salt = decoder.decode(saltB64)
        val spec = PBEKeySpec(passphrase.toCharArray(), salt, iterations.coerceIn(50_000, 600_000), 256)
        val factory = SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256")
        val derived = factory.generateSecret(spec).encoded
        spec.clearPassword()
        return SecretKeySpec(derived, "AES")
    }

    fun createRecoveryBundle(passphrase: String, iterations: Int = DEFAULT_ITERATIONS): RecoveryBundle {
        val saltB64 = generateSaltB64()
        val key = deriveKey(passphrase, saltB64, iterations)
        val env = encrypt(key, VERIFIER_PLAINTEXT)
        return RecoveryBundle(
            saltB64 = saltB64,
            verifierB64 = env.ciphertextB64,
            ivB64 = env.ivB64,
            kdfIterations = iterations
        )
    }

    fun verifyRecoveryPassphrase(passphrase: String, bundle: RecoveryBundle): Boolean = runCatching {
        val key = deriveKey(passphrase, bundle.saltB64, bundle.kdfIterations)
        decrypt(key, EncryptedEnvelope(bundle.verifierB64, bundle.ivB64)) == VERIFIER_PLAINTEXT
    }.getOrDefault(false)

    const val ALGO_LEGACY_PASSPHRASE = "AES-256-GCM"
    const val ALGO_ENVELOPE_V2 = "AES-256-GCM-ENV-V2"

    fun generateRandomDek(): SecretKey {
        val raw = ByteArray(32)
        SecureRandom().nextBytes(raw)
        return SecretKeySpec(raw, "AES")
    }

    fun dekToB64(key: SecretKey): String = encoder.encodeToString(key.encoded)

    fun dekFromB64(b64: String): SecretKey {
        val raw = decoder.decode(b64)
        require(raw.size == 32) { "Account DEK must be exactly 32 bytes (AES-256)." }
        return SecretKeySpec(raw, "AES")
    }

    fun encrypt(key: SecretKey, plaintext: String, algo: String = ALGO_LEGACY_PASSPHRASE): EncryptedEnvelope {
        val iv = ByteArray(IV_BYTES)
        SecureRandom().nextBytes(iv)
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, key, GCMParameterSpec(TAG_BITS, iv))
        val ct = cipher.doFinal(plaintext.toByteArray(Charsets.UTF_8))
        return EncryptedEnvelope(
            ciphertextB64 = encoder.encodeToString(ct),
            ivB64 = encoder.encodeToString(iv),
            algo = algo
        )
    }

    fun decrypt(key: SecretKey, envelope: EncryptedEnvelope): String {
        val iv = decoder.decode(envelope.ivB64)
        val ct = decoder.decode(envelope.ciphertextB64)
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(TAG_BITS, iv))
        return String(cipher.doFinal(ct), Charsets.UTF_8)
    }

    fun encryptEnvelopeV2(dek: SecretKey, plaintext: String, uid: String): EncryptedEnvelope {
        require(uid.isNotBlank()) { "UID required for AAD binding." }
        val iv = ByteArray(IV_BYTES)
        SecureRandom().nextBytes(iv)
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, dek, GCMParameterSpec(TAG_BITS, iv))
        cipher.updateAAD("nexa-mem-v2:$uid".toByteArray(Charsets.UTF_8))
        val ct = cipher.doFinal(plaintext.toByteArray(Charsets.UTF_8))
        return EncryptedEnvelope(
            ciphertextB64 = encoder.encodeToString(ct),
            ivB64 = encoder.encodeToString(iv),
            algo = ALGO_ENVELOPE_V2
        )
    }

    fun decryptEnvelopeV2(dek: SecretKey, envelope: EncryptedEnvelope, uid: String): String {
        require(uid.isNotBlank()) { "UID required for AAD binding." }
        val iv = decoder.decode(envelope.ivB64)
        val ct = decoder.decode(envelope.ciphertextB64)
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE, dek, GCMParameterSpec(TAG_BITS, iv))
        cipher.updateAAD("nexa-mem-v2:$uid".toByteArray(Charsets.UTF_8))
        return String(cipher.doFinal(ct), Charsets.UTF_8)
    }

    fun maskSecret(raw: String): String {
        val clean = raw.trim()
        if (clean.isEmpty()) return ""
        return if (clean.length <= 4) "••••" else "••••${clean.takeLast(4)}"
    }
}
