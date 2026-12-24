package ai.nexa.personal.memory.room

import android.content.Context
import android.content.SharedPreferences
import android.util.Base64
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.util.UUID

@RunWith(AndroidJUnit4::class)
class MemoryDatabaseKeyEnvelopeCorruptionInstrumentedTest {
    @Test
    fun authenticatedCiphertextTamperingIsRejectedWithoutReplacingEnvelope() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val prefs = context.getSharedPreferences("nexa_memory_key_envelope_v1", Context.MODE_PRIVATE)
        val original = prefs.all
        val database = File(context.cacheDir, "tampered-envelope-${UUID.randomUUID()}.db")
        database.delete()

        try {
            check(prefs.edit().clear().commit())
            MemoryDatabaseKeyManager.getOrCreate(context, database)
            val encoded = requireNotNull(prefs.getString("ciphertext", null))
            val bytes = Base64.decode(encoded, Base64.NO_WRAP)
            bytes[0] = (bytes[0].toInt() xor 0x20).toByte()
            val tampered = Base64.encodeToString(bytes, Base64.NO_WRAP)
            check(prefs.edit().putString("ciphertext", tampered).commit())

            var rejected = false
            try {
                MemoryDatabaseKeyManager.getOrCreate(context, database)
            } catch (_: Exception) {
                rejected = true
            }
            assertTrue("AES-GCM must reject a modified wrapped passphrase", rejected)
            assertTrue("Tampered envelope must remain present for explicit recovery", prefs.getString("ciphertext", null) == tampered)
        } finally {
            restore(prefs, original)
            database.delete()
        }
    }

    @Test
    fun malformedEnvelopeIvIsRejectedWithoutGeneratingANewKey() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val prefs = context.getSharedPreferences("nexa_memory_key_envelope_v1", Context.MODE_PRIVATE)
        val original = prefs.all
        val database = File(context.cacheDir, "malformed-iv-${UUID.randomUUID()}.db")
        database.delete()

        try {
            val invalidIv = Base64.encodeToString(ByteArray(7), Base64.NO_WRAP)
            check(
                prefs.edit().clear()
                    .putString("iv", invalidIv)
                    .putString("ciphertext", Base64.encodeToString(ByteArray(48), Base64.NO_WRAP))
                    .commit()
            )

            var rejected = false
            try {
                MemoryDatabaseKeyManager.getOrCreate(context, database)
            } catch (_: Exception) {
                rejected = true
            }
            assertTrue("A malformed GCM IV must be rejected", rejected)
            assertTrue("Malformed envelope must not be silently replaced", prefs.getString("iv", null) == invalidIv)
        } finally {
            restore(prefs, original)
            database.delete()
        }
    }

    @Test
    fun existingNonEmptyDatabaseWithoutEnvelopeIsRejectedWithoutRekey() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val prefs = context.getSharedPreferences("nexa_memory_key_envelope_v1", Context.MODE_PRIVATE)
        val original = prefs.all
        val database = File(context.cacheDir, "missing-envelope-${UUID.randomUUID()}.db")
        val marker = "existing encrypted database marker".toByteArray(Charsets.UTF_8)

        try {
            check(prefs.edit().clear().commit())
            database.writeBytes(marker)
            var rejected = false
            try {
                MemoryDatabaseKeyManager.getOrCreate(context, database)
            } catch (_: IllegalStateException) {
                rejected = true
            }
            assertTrue("A non-empty database without a wrapped key must fail closed", rejected)
            assertTrue("The existing database must not be modified", database.readBytes().contentEquals(marker))
            assertTrue("No replacement envelope may be generated", prefs.all.isEmpty())
        } finally {
            restore(prefs, original)
            database.delete()
        }
    }

    @Test
    fun incompleteEnvelopeIsRejectedWithoutGeneratingReplacementKey() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val prefs = context.getSharedPreferences("nexa_memory_key_envelope_v1", Context.MODE_PRIVATE)
        val original = prefs.all
        val database = File(context.cacheDir, "incomplete-envelope-\${UUID.randomUUID()}.db")
        database.delete()

        try {
            val partialIv = Base64.encodeToString(ByteArray(12) { 7 }, Base64.NO_WRAP)
            check(prefs.edit().clear().putString("iv", partialIv).commit())

            var rejected = false
            try {
                MemoryDatabaseKeyManager.getOrCreate(context, database)
            } catch (_: IllegalStateException) {
                rejected = true
            }
            assertTrue("A partial key envelope must fail closed", rejected)
            assertTrue("The partial envelope must remain untouched", prefs.getString("iv", null) == partialIv)
            assertTrue("No ciphertext or replacement envelope may be generated", prefs.getString("ciphertext", null) == null)
        } finally {
            restore(prefs, original)
            database.delete()
        }
    }

    private fun restore(prefs: SharedPreferences, original: Map<String, *>) {
        val editor = prefs.edit().clear()
        original.forEach { (key, value) ->
            when (value) {
                is String -> editor.putString(key, value)
                is Boolean -> editor.putBoolean(key, value)
                is Int -> editor.putInt(key, value)
                is Long -> editor.putLong(key, value)
                is Float -> editor.putFloat(key, value)
                is Set<*> -> editor.putStringSet(key, value.filterIsInstance<String>().toSet())
            }
        }
        check(editor.commit())
    }
}
