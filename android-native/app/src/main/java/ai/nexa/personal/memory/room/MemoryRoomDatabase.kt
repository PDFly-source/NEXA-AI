package ai.nexa.personal.memory.room

import android.content.Context
import androidx.room3.Database
import androidx.room3.Room
import androidx.room3.RoomDatabase
import androidx.sqlite.driver.bundled.BundledSQLiteDriver
import kotlinx.coroutines.Dispatchers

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

        fun get(context: Context): MemoryRoomDatabase = instance ?: synchronized(this) {
            instance ?: Room.databaseBuilder<MemoryRoomDatabase>(
                context = context.applicationContext,
                name = context.applicationContext.getDatabasePath(DATABASE_NAME).absolutePath
            )
                .setDriver(BundledSQLiteDriver())
                .setQueryCoroutineContext(Dispatchers.IO)
                .build()
                .also { instance = it }
        }
    }
}
