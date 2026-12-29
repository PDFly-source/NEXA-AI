package ai.nexa.personal.memory.room

import android.content.Context
import androidx.room3.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import kotlinx.coroutines.runBlocking
import net.zetetic.database.sqlcipher.driver.SQLCipherDriver
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.util.UUID

@RunWith(AndroidJUnit4::class)
class MemoryRoomWrongKeyRecoveryInstrumentedTest {
    @Test
    fun wrongPassphraseCannotOpenExistingEncryptedRoomDatabase() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        System.loadLibrary("sqlcipher")
        val name = "wrong-key-${UUID.randomUUID()}.db"
        val file = context.getDatabasePath(name)
        file.parentFile?.mkdirs()
        file.delete()
        val correctKey = ByteArray(32) { (it + 1).toByte() }
        val wrongKey = ByteArray(32) { (it + 33).toByte() }

        val writer = open(context, name, correctKey)
        try {
            assertEquals(0, writer.memoryDao().turnCount())
        } finally {
            writer.close()
        }

        val wrongReader = open(context, name, wrongKey)
        try {
            var rejected = false
            try {
                wrongReader.memoryDao().turnCount()
            } catch (_: Exception) {
                rejected = true
            }
            assertTrue("SQLCipher must reject a database opened with a wrong passphrase", rejected)
        } finally {
            wrongReader.close()
            file.delete()
        }
    }

    @Test
    fun encryptedDatabaseSurvivesCloseAndFreshInstanceReopen() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        System.loadLibrary("sqlcipher")
        val name = "process-reopen-${UUID.randomUUID()}.db"
        val file = context.getDatabasePath(name)
        file.parentFile?.mkdirs()
        file.delete()
        val passphrase = ByteArray(32) { (it * 7 + 11).toByte() }
        val markerId = System.currentTimeMillis()

        val firstInstance = open(context, name, passphrase)
        try {
            firstInstance.memoryDao().upsertTurn(
                MemoryTurnEntity(markerId, "owner", "process recovery marker", markerId)
            )
        } finally {
            firstInstance.close()
        }

        val recoveredInstance = open(context, name, passphrase)
        try {
            val recovered = recoveredInstance.memoryDao().recentTurns(20)
                .singleOrNull { it.id == markerId }
            assertTrue(
                "A fresh Room instance must recover committed encrypted rows",
                recovered?.body == "process recovery marker"
            )
        } finally {
            recoveredInstance.close()
            file.delete()
        }
    }

    private fun open(context: Context, name: String, passphrase: ByteArray): MemoryRoomDatabase =
        Room.databaseBuilder<MemoryRoomDatabase>(
            context = context.applicationContext,
            name = context.getDatabasePath(name).absolutePath
        )
            .setDriver(SQLCipherDriver(passphrase.copyOf(), null, null))
            .build()
}
