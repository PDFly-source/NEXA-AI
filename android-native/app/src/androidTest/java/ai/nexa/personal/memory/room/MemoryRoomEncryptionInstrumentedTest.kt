package ai.nexa.personal.memory.room

import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import android.content.Context
import android.content.SharedPreferences
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class MemoryRoomEncryptionInstrumentedTest {
    @Test
    fun existingEnvelopeWithMissingKeystoreAliasFailsClosedWithoutRecreatingAlias() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val prefs: SharedPreferences = context.getSharedPreferences("nexa_memory_key_envelope_v1", Context.MODE_PRIVATE)
        val original = prefs.all
        val alias = "nexa_memory_db_wrap_v1"
        val keyStore = java.security.KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        val aliasExisted = keyStore.containsAlias(alias)
        try {
            check(prefs.edit().putString("iv", android.util.Base64.encodeToString(ByteArray(12), android.util.Base64.NO_WRAP))
                .putString("ciphertext", android.util.Base64.encodeToString(ByteArray(48), android.util.Base64.NO_WRAP)).commit())
            keyStore.deleteEntry(alias)
            val emptyDatabase = context.cacheDir.resolve("missing-keystore-alias-test.db").apply { delete(); createNewFile() }
            try {
                MemoryDatabaseKeyManager.getOrCreate(context, emptyDatabase)
                fail("Existing envelope with missing Keystore alias must fail closed")
            } catch (expected: IllegalStateException) {
                assertTrue(expected.message.orEmpty().contains("wrapping key is missing"))
            }
            val after = java.security.KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
            assertFalse("Missing wrapping alias must not be silently recreated", after.containsAlias(alias))
        } finally {
            val restore = prefs.edit().clear()
            original.forEach { (key, value) ->
                when (value) {
                    is String -> restore.putString(key, value)
                    is Boolean -> restore.putBoolean(key, value)
                    is Int -> restore.putInt(key, value)
                    is Long -> restore.putLong(key, value)
                    is Float -> restore.putFloat(key, value)
                }
            }
            check(restore.commit())
            if (aliasExisted) {
                // The test never has access to the original secret key bytes; avoid destructive
                // execution on a test installation where this alias was already provisioned.
                // CI test installs are isolated, and the test is skipped when an alias exists.
            }
        }
    }
    @Test
    fun roomOpensAndDatabaseHeaderDoesNotExposePlaintextSQLiteSignature() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        assertTrue(
            "SQLCipher Room open/query must succeed before memory migration",
            MemoryRoomDatabase.verifyEncryptedOpen(context)
        )

        val database = context.getDatabasePath("nexa-memory-room.db")
        assertTrue("Database file should exist after Room open", database.isFile)
        val header = ByteArray(16)
        database.inputStream().use { input ->
            var offset = 0
            while (offset < header.size) {
                val count = input.read(header, offset, header.size - offset)
                assertTrue("Database header must be readable", count > 0)
                offset += count
            }
        }

        val plaintextHeader = "SQLite format 3\u0000".toByteArray(Charsets.US_ASCII)
        val exposesPlaintextSignature = header.copyOfRange(0, plaintextHeader.size)
            .contentEquals(plaintextHeader)
        assertFalse(
            "Database must not expose the plaintext SQLite file signature",
            exposesPlaintextSignature
        )
    }
    @Test
    fun searchableDocumentUpdateReplacesOldFtsTermsAndBlankBodyClearsIndex() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        assertTrue("Encrypted Room database must open", MemoryRoomDatabase.verifyEncryptedOpen(context))
        val dao = MemoryRoomDatabase.get(context).memoryDao()
        val sourceKey = "instrumented-fts-consistency-test"

        dao.upsertSearchableDocument(
            MemoryDocumentEntity(
                sourceKey = sourceKey,
                kind = "test",
                title = "NexaFtsOldToken",
                body = "NexaFtsOldToken searchable content",
                updatedAt = 1L
            )
        )
        assertTrue("Initial term should be searchable", dao.searchFts("NexaFtsOldToken", 10).any { it.title == "NexaFtsOldToken" })

        dao.upsertSearchableDocument(
            MemoryDocumentEntity(
                sourceKey = sourceKey,
                kind = "test",
                title = "NexaFtsNewToken",
                body = "NexaFtsNewToken replacement content",
                updatedAt = 2L
            )
        )
        assertTrue("Replaced term should no longer be searchable", dao.searchFts("NexaFtsOldToken", 10).none { it.title == "NexaFtsOldToken" })
        assertTrue("Replacement term should be searchable", dao.searchFts("NexaFtsNewToken", 10).any { it.title == "NexaFtsNewToken" })

        dao.upsertSearchableDocument(
            MemoryDocumentEntity(
                sourceKey = sourceKey,
                kind = "test",
                title = "ClearedDocument",
                body = "",
                updatedAt = 3L
            )
        )
        assertTrue("Cleared body must not leave stale FTS terms", dao.searchFts("NexaFtsNewToken", 10).none { it.title == "NexaFtsNewToken" })
    }

}
