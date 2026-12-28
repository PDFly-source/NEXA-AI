package ai.nexa.personal.memory.room

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import java.io.File
import java.security.KeyStore
import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/**
 * Wraps a random SQLCipher passphrase with an Android Keystore AES-256-GCM key.
 * The database passphrase is never stored in plaintext preferences or files.
 * Existing non-empty database files without a wrapped key are rejected.
 */
internal object MemoryDatabaseKeyManager {
    private const val PREFS = "nexa_memory_key_envelope_v1"
    private const val KEY_ALIAS = "nexa_memory_db_wrap_v1"
    private const val CIPHER = "AES/GCM/NoPadding"
    private const val KEY_BYTES = 32
    private const val GCM_TAG_BITS = 128

    @Synchronized
    fun getOrCreate(
        context: Context,
        databaseFile: File,
        keyAlias: String = KEY_ALIAS,
        prefsName: String = PREFS
    ): ByteArray {
        val prefs = context.applicationContext.getSharedPreferences(prefsName, Context.MODE_PRIVATE)
        val ivText = prefs.getString("iv", null)
        val ciphertextText = prefs.getString("ciphertext", null)
        if (ivText != null || ciphertextText != null) {
            check(!ivText.isNullOrBlank() && !ciphertextText.isNullOrBlank()) {
                "Incomplete encrypted memory database key envelope"
            }
            val iv = Base64.decode(ivText, Base64.NO_WRAP)
            val ciphertext = Base64.decode(ciphertextText, Base64.NO_WRAP)
            require(iv.size == 12) { "Invalid memory database key IV" }
            val cipher = Cipher.getInstance(CIPHER)
            cipher.init(Cipher.DECRYPT_MODE, getWrappingKey(keyAlias, createIfMissing = false), GCMParameterSpec(GCM_TAG_BITS, iv))
            return cipher.doFinal(ciphertext).also {
                check(it.size == KEY_BYTES) { "Invalid memory database key length" }
            }
        }

        check(!databaseFile.exists() || databaseFile.length() == 0L) {
            "Existing memory database has no Keystore-wrapped key; refusing unsafe re-key"
        }
        val passphrase = ByteArray(KEY_BYTES).also { SecureRandom().nextBytes(it) }
        val cipher = Cipher.getInstance(CIPHER)
        cipher.init(Cipher.ENCRYPT_MODE, getWrappingKey(keyAlias, createIfMissing = true))
        val ciphertext = cipher.doFinal(passphrase)
        check(
            prefs.edit()
                .putString("iv", Base64.encodeToString(cipher.iv, Base64.NO_WRAP))
                .putString("ciphertext", Base64.encodeToString(ciphertext, Base64.NO_WRAP))
                .commit()
        ) { "Could not persist encrypted memory database key envelope" }
        return passphrase
    }

    private fun getWrappingKey(keyAlias: String, createIfMissing: Boolean): SecretKey {
        val keyStore = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (keyStore.getKey(keyAlias, null) as? SecretKey)?.let { return it }
        check(createIfMissing) {
            "Android Keystore wrapping key is missing; refusing to replace the key for an existing encrypted database"
        }
        val generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore")
        generator.init(
            KeyGenParameterSpec.Builder(
                keyAlias,
                KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT
            )
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256)
                .setRandomizedEncryptionRequired(true)
                .build()
        )
        return generator.generateKey()
    }
}
