package ai.nexa.personal.memory.room

import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import android.content.Context
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class MemoryRoomEncryptionInstrumentedTest {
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
}
