package ai.nexa.personal.memory.room

import android.content.Context
import android.content.SharedPreferences
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import android.util.Base64
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.util.UUID

@RunWith(AndroidJUnit4::class)
class MemoryDatabaseKeyEnvelopeInstrumentedTest {
    private val prefsName = "nexa_memory_key_envelope_v1"

    @Test
    fun modifiedCiphertextIsRejectedInsteadOfCreatingANewDatabaseKey() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val prefs = context.getSharedPreferences(prefsName, Context.MODE_PRIVATE)
        val original = prefs.all
        val database = File(context.cacheDir, "key-envelope-${UUID.randomUUID()}.db")
        database.delete()

        try {
            prefs.edit().clear().commit()
            MemoryDatabaseKeyManager.getOrCreate(context, database)
            val ciphertext = requireNotNull(prefs.getString("ciphertext", null))
            val tampered = Base64.decode(ciphertext, Base64.NO_WRAP).also { bytes ->
                bytes[0] = (bytes[0].toInt() xor 0x40).toByte()
            }
            check(prefs.edit().putString("ciphertext", Base64.encodeToString(tampered, Base64.NO_WRAP)).commit())

            var rejected = false
            try {
                MemoryDatabaseKeyManager.getOrCreate(context, database)
            } catch (_: Exception) {
                rejected = true
            }
            assertTrue("AES-GCM authentication must reject modified ciphertext", rejected)
            assertNotEquals(
                "The tampered envelope must remain present; the key manager must not silently replace it",
                null,
                prefs.getString("ciphertext", null)
            )
        } finally {
            restore(prefs, original)
            database.delete()
        }
    }

    @Test
    fun malformedIvEnvelopeIsRejectedWithoutRekeying() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val prefs = context.getSharedPreferences(prefsName, Context.MODE_PRIVATE)
        val original = prefs.all
        val database = File(context.cacheDir, "bad-iv-${UUID.randomUUID()}.db")
        database.delete()

        try {
            prefs.edit().clear()
                .putString("iv", Base64.encodeToString(ByteArray(7), Base64.NO_WRAP))
                .putString("ciphertext", Base64.encodeToString(ByteArray(48), Base64.NO_WRAP))
                .commit()

            var rejected = false
            try {
                MemoryDatabaseKeyManager.getOrCreate(context, database)
            } catch (_: Exception) {
                rejected = true
            }
            assertTrue("Malformed GCM IV must be rejected", rejected)
            assertTrue("Malformed envelope must not be silently replaced", prefs.contains("iv"))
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
