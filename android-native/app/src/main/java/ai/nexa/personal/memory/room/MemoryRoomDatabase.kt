package ai.nexa.personal.memory.room

import android.content.Context
import androidx.room3.Database
import androidx.room3.Room
import androidx.room3.RoomDatabase
import androidx.sqlite.execSQL
import kotlinx.coroutines.Dispatchers
import net.zetetic.database.sqlcipher.driver.SQLCipherDriver

@Database(
    entities = [
        MemoryTurnEntity::class,
        MemoryFactEntity::class,
        MemoryAliasEntity::class,
        MemoryPreferenceEntity::class,
        MemoryDocumentEntity::class,
        MemoryDocumentFtsEntity::class,
        AlarmRecordEntity::class,
        NotificationHistoryEntity::class
    ],
    version = 2,
    exportSchema = true
)
abstract class MemoryRoomDatabase : RoomDatabase() {
    abstract fun memoryDao(): MemoryDao

    companion object {
        private const val DATABASE_NAME = "nexa-memory-room.db"

        @Volatile private var instance: MemoryRoomDatabase? = null
        @Volatile private var encryptionVerified = false

        val MIGRATION_1_2 = object : androidx.room3.migration.Migration(1, 2) {
            override suspend fun migrate(connection: androidx.sqlite.SQLiteConnection) {
                connection.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS alarm_records (
                        id TEXT NOT NULL PRIMARY KEY,
                        uid TEXT NOT NULL DEFAULT '',
                        kind TEXT NOT NULL,
                        title TEXT NOT NULL,
                        hour INTEGER NOT NULL,
                        minute INTEGER NOT NULL,
                        triggerAtMillis INTEGER NOT NULL,
                        recurrence TEXT NOT NULL DEFAULT 'NONE',
                        enabled INTEGER NOT NULL DEFAULT 1,
                        speakAloud INTEGER NOT NULL DEFAULT 1,
                        completed INTEGER NOT NULL DEFAULT 0,
                        createdAt INTEGER NOT NULL,
                        updatedAt INTEGER NOT NULL,
                        schemaVersion INTEGER NOT NULL DEFAULT 2,
                        syncStatus TEXT NOT NULL DEFAULT 'local',
                        deleted INTEGER NOT NULL DEFAULT 0
                    )
                    """.trimIndent()
                )
                connection.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS notification_history (
                        id TEXT NOT NULL PRIMARY KEY,
                        uid TEXT NOT NULL DEFAULT '',
                        title TEXT NOT NULL,
                        message TEXT NOT NULL,
                        category TEXT NOT NULL,
                        createdAt INTEGER NOT NULL,
                        deliveryStatus TEXT NOT NULL DEFAULT 'delivered',
                        relatedScheduleId TEXT,
                        isRead INTEGER NOT NULL DEFAULT 0
                    )
                    """.trimIndent()
                )
            }
        }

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
                    .addMigrations(MIGRATION_1_2)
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
