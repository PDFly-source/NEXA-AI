package ai.nexa.personal.memory.room

import android.content.Context
import androidx.room3.Database
import androidx.room3.Room
import androidx.room3.RoomDatabase
import kotlinx.coroutines.Dispatchers
import net.zetetic.database.sqlcipher.driver.SQLCipherDriver

@Database(
    entities = [
        MemoryTurnEntity::class,
        MemoryFactEntity::class,
        MemoryAliasEntity::class,
        MemoryPreferenceEntity::class,
        MemoryDocumentEntity::class,
        MemoryDocumentFtsEntity::class
    ],
    version = 1,
    exportSchema = true
)
abstract class MemoryRoomDatabase : RoomDatabase() {
    abstract fun memoryDao(): MemoryDao

    companion object {
        private const val DATABASE_NAME = "nexa-memory-room.db"

        @Volatile private var instance: MemoryRoomDatabase? = null
        @Volatile private var encryptionVerified = false

        /**
         * Builds Room exclusively on SQLCipher. A pre-existing DB without its wrapped
         * Keystore key is rejected by MemoryDatabaseKeyManager; no plaintext fallback.
         */
        fun get(context: Context): MemoryRoomDatabase = instance ?: synchronized(this) {
            instance ?: run {
                System.loadLibrary("sqlcipher")
                val app = context.applicationContext
                val file = app.getDatabasePath(DATABASE_NAME)
                val passphrase = MemoryDatabaseKeyManager.getOrCreate(app, file)
                // SQLCipherDriver retains the passphrase for later connection opens;
                // do not zero this array before Room has finished using the driver.
                Room.databaseBuilder<MemoryRoomDatabase>(
                    context = app,
                    name = file.absolutePath
                )
                    .setDriver(SQLCipherDriver(passphrase, null, null))
                    .setQueryCoroutineContext(Dispatchers.IO)
                    .build()
                    .also { instance = it }
            }
        }

        /**
         * Forces a real encrypted database open/read before migration may proceed.
         * This is a runtime gate, not a compile-time claim of encryption.
         */
        suspend fun verifyEncryptedOpen(context: Context): Boolean = try {
            val db = get(context)
            db.memoryDao().turnCount()
            encryptionVerified = true
            true
        } catch (_: Exception) {
            encryptionVerified = false
            false
        } catch (_: LinkageError) {
            // Missing/incompatible SQLCipher native libraries are a verification failure too.
            // Do not let an UnsatisfiedLinkError crash the migration worker or bypass this gate.
            encryptionVerified = false
            false
        }

        fun isEncryptionVerified(): Boolean = encryptionVerified
    }
}
