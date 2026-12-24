package ai.nexa.personal.memory.work

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.util.Log
import androidx.room3.withWriteTransaction
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import ai.nexa.personal.memory.room.MemoryDocumentEntity
import ai.nexa.personal.memory.room.MemoryFactEntity
import ai.nexa.personal.memory.room.MemoryAliasEntity
import ai.nexa.personal.memory.room.MemoryPreferenceEntity
import ai.nexa.personal.memory.room.MemoryRoomDatabase
import ai.nexa.personal.memory.room.MemoryTurnEntity
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

/**
 * Copies the legacy SQLite store into Room without modifying or deleting the source DB.
 * Idempotent: stable source keys + upserts allow safe retries after process death.
 */
class LegacyMemoryMigrationWorker(
    appContext: Context,
    params: WorkerParameters
) : CoroutineWorker(appContext, params) {

    override suspend fun doWork(): Result = withContext(Dispatchers.IO) {
        // Open the SQLCipher database and perform a real query before copying any owner data.
        // Failure is terminal for this run: never fall back to plaintext Room.
        return@withContext if (!MemoryRoomDatabase.verifyEncryptedOpen(applicationContext)) {
            Result.failure(workDataOf("reason" to "sqlcipher_database_open_verification_failed"))
        } else {
            migrateLegacyDatabase()
        }
    }

    private suspend fun migrateLegacyDatabase(): Result {
        val legacyFile = inputData.getString(INPUT_LEGACY_DATABASE_PATH)?.let(::File)
            ?: applicationContext.getDatabasePath(LEGACY_DATABASE)
        if (!legacyFile.exists()) return Result.success()

        try {
            val room = MemoryRoomDatabase.get(applicationContext)
            val dao = room.memoryDao()
            room.withWriteTransaction {
            SQLiteDatabase.openDatabase(
                legacyFile.absolutePath,
                null,
                SQLiteDatabase.OPEN_READONLY
            ).use { legacy ->
                if (hasTable(legacy, "turns")) {
                    legacy.rawQuery("SELECT id, role, body, at FROM turns ORDER BY id ASC", null).use { c ->
                        while (c.moveToNext()) {
                            val id = c.getLong(0)
                            val role = c.getString(1).orEmpty()
                            val body = c.getString(2).orEmpty()
                            val at = c.getLong(3)
                            dao.migrateLegacyTurn(
                                MemoryTurnEntity(id, role, body, at),
                                legacyDocument(LegacyMemorySourceKey.turn(id), "turn", role, body, at)
                            )
                        }
                    }
                }
                if (hasTable(legacy, "facts")) {
                    legacy.rawQuery("SELECT name, body, at FROM facts", null).use { c ->
                        while (c.moveToNext()) {
                            val name = c.getString(0).orEmpty()
                            val body = c.getString(1).orEmpty()
                            val at = c.getLong(2)
                            dao.migrateLegacyFact(
                                MemoryFactEntity(name, body, at),
                                legacyDocument(LegacyMemorySourceKey.fact(name), "fact", name, body, at)
                            )
                        }
                    }
                }
                if (hasTable(legacy, "aliases")) {
                    legacy.rawQuery("SELECT name, target, at FROM aliases", null).use { c ->
                        while (c.moveToNext()) {
                            val name = c.getString(0).orEmpty()
                            val target = c.getString(1).orEmpty()
                            val at = c.getLong(2)
                            dao.migrateLegacyAlias(
                                MemoryAliasEntity(name, target, at),
                                legacyDocument(LegacyMemorySourceKey.alias(name), "alias", name, target, at)
                            )
                        }
                    }
                }
                if (hasTable(legacy, "learned_preferences")) {
                    legacy.rawQuery("SELECT name, body, at FROM learned_preferences", null).use { c ->
                        while (c.moveToNext()) {
                            val name = c.getString(0).orEmpty()
                            val body = c.getString(1).orEmpty()
                            val at = c.getLong(2)
                            dao.migrateLegacyPreference(
                                MemoryPreferenceEntity(name, body, at),
                                legacyDocument(LegacyMemorySourceKey.preference(name), "preference", name, body, at)
                            )
                        }
                    }
                }
            }
            }
            Log.i(TAG, "Legacy memory copy completed atomically; source database retained")
            return Result.success()
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: Exception) {
            Log.e(TAG, "Legacy memory copy failed; source database retained", error)
            return Result.retry()
        }
    }

    private fun legacyDocument(
        sourceKey: String,
        kind: String,
        title: String,
        body: String,
        updatedAt: Long
    ) = MemoryDocumentEntity(
        sourceKey = sourceKey,
        kind = kind,
        title = title,
        body = body,
        updatedAt = updatedAt
    )

    private fun hasTable(db: SQLiteDatabase, table: String): Boolean =
        db.rawQuery("SELECT 1 FROM sqlite_master WHERE type='table' AND name=?", arrayOf(table)).use { it.moveToFirst() }

    companion object {
        private const val TAG = "NexaMemoryMigration"
        const val INPUT_LEGACY_DATABASE_PATH = "legacy_database_path"
        private const val LEGACY_DATABASE = "nexa-memory.db"
    }
}


/**
 * Stable namespace-separated keys make each legacy row idempotent across worker retries.
 * Values are encoded as UTF-8 hex so delimiters in user-provided names cannot collide.
 */
internal object LegacyMemorySourceKey {
    private fun encode(value: String): String =
        value.toByteArray(Charsets.UTF_8).joinToString("") { byte -> "%02x".format(byte) }

    fun turn(id: Long): String = "legacy-turn:$id"
    fun fact(name: String): String = "legacy-fact:${encode(name)}"
    fun alias(name: String): String = "legacy-alias:${encode(name)}"
    fun preference(name: String): String = "legacy-preference:${encode(name)}"
}

