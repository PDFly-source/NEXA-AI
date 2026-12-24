package ai.nexa.personal.memory.room

import android.content.Context
import android.security.keystore.KeyStore
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.security.KeyStore as JavaKeyStore
import java.util.UUID

@RunWith(AndroidJUnit4::class)
class MemoryDatabaseMissingKeystoreAliasInstrumentedTest {
    @Test
    fun missingWrappingAliasDoesNotSilentlyRekeyExistingDatabase() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val alias = "nexa_test_wrap_${UUID.randomUUID()}"
        val prefsName = "nexa_test_envelope_${UUID.randomUUID()}"
        val prefs = context.getSharedPreferences(prefsName, Context.MODE_PRIVATE)
        val database = File(context.cacheDir, "keystore-loss-${UUID.randomUUID()}.db")
        database.writeBytes(byteArrayOf(1, 2, 3, 4))
        val keyStore = JavaKeyStore.getInstance("AndroidKeyStore").apply { load(null) }

        try {
            val first = MemoryDatabaseKeyManager.getOrCreate(context, database, alias, prefsName)
            assertEquals(32, first.size)
            val originalIv = prefs.getString("iv", null)
            val originalCiphertext = prefs.getString("ciphertext", null)
            assertNotNull(originalIv)
            assertNotNull(originalCiphertext)

            keyStore.deleteEntry(alias)

            var rejected = false
            try {
                MemoryDatabaseKeyManager.getOrCreate(context, database, alias, prefsName)
            } catch (_: Exception) {
                rejected = true
            }
            assertTrue("Missing Keystore alias must fail closed", rejected)
            assertEquals("The original IV envelope must remain unchanged", originalIv, prefs.getString("iv", null))
            assertEquals("The original ciphertext must remain unchanged", originalCiphertext, prefs.getString("ciphertext", null))
            assertTrue("Existing database bytes must remain untouched", database.readBytes().contentEquals(byteArrayOf(1, 2, 3, 4)))
        } finally {
            keyStore.deleteEntry(alias)
            prefs.edit().clear().commit()
            database.delete()
        }
    }
}
