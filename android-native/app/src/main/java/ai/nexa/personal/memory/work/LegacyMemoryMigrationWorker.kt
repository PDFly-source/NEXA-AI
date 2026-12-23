package ai.nexa.personal.memory.work

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.util.Log
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import ai.nexa.personal.core.NexaPrefs
import ai.nexa.personal.memory.room.MemoryDocumentEntity
import ai.nexa.personal.memory.room.MemoryDocumentFtsEntity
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
        // Room currently uses the bundled plaintext SQLite driver. Do not copy personal
        // legacy memory until an encrypted Room-compatible driver is installed and verified.
        return@withContext if (!MemoryDatabaseEncryption.isVerified) {
            Result.failure(workDataOf("reason" to "encrypted_memory_database_not_verified"))
        } else {
            migrateLegacyDatabase()
        }
    }

    private suspend fun migrateLegacyDatabase(): Result {
        val legacyFile = applicationContext.getDatabasePath(LEGACY_DATABASE)
        if (!legacyFile.exists()) return Result.success()

        try {
            val room = MemoryRoomDatabase.get(applicationContext)
            val dao = room.memoryDao()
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
                            dao.upsertTurn(MemoryTurnEntity(id, role, body, at))
                            indexDocument(dao, LegacyMemorySourceKey.turn(id), "turn", role, body, at)
                        }
                    }
                }
                if (hasTable(legacy, "facts")) {
                    legacy.rawQuery("SELECT name, body, at FROM facts", null).use { c ->
                        while (c.moveToNext()) {
                            val name = c.getString(0).orEmpty()
                            val body = c.getString(1).orEmpty()
                            val at = c.getLong(2)
                            dao.upsertFact(MemoryFactEntity(name, body, at))
                            indexDocument(dao, LegacyMemorySourceKey.fact(name), "fact", name, body, at)
                        }
                    }
                }
                if (hasTable(legacy, "aliases")) {
                    legacy.rawQuery("SELECT name, target, at FROM aliases", null).use { c ->
                        while (c.moveToNext()) {
                            val name = c.getString(0).orEmpty()
                            val target = c.getString(1).orEmpty()
                            val at = c.getLong(2)
                            dao.upsertAlias(MemoryAliasEntity(name, target, at))
                            indexDocument(dao, LegacyMemorySourceKey.alias(name), "alias", name, target, at)
                        }
                    }
                }
                if (hasTable(legacy, "learned_preferences")) {
                    legacy.rawQuery("SELECT name, body, at FROM learned_preferences", null).use { c ->
                        while (c.moveToNext()) {
                            val name = c.getString(0).orEmpty()
                            val body = c.getString(1).orEmpty()
                            val at = c.getLong(2)
                            dao.upsertPreference(MemoryPreferenceEntity(name, body, at))
                            indexDocument(dao, LegacyMemorySourceKey.preference(name), "preference", name, body, at)
                        }
                    }
                }
            }
            Log.i(TAG, "Legacy memory copy completed; source database retained")
            return Result.success()
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: Exception) {
            Log.e(TAG, "Legacy memory copy failed; source database retained", error)
            return Result.retry()
        }
    }

    private suspend fun indexDocument(
        dao: ai.nexa.personal.memory.room.MemoryDao,
        sourceKey: String,
        kind: String,
        title: String,
        body: String,
        updatedAt: Long
    ) {
        if (body.isBlank()) return
        dao.upsertSearchableDocument(
            MemoryDocumentEntity(
                sourceKey = sourceKey,
                kind = kind,
                title = title,
                body = body,
                updatedAt = updatedAt
            )
        )
    }

    private fun hasTable(db: SQLiteDatabase, table: String): Boolean =
        db.rawQuery("SELECT 1 FROM sqlite_master WHERE type='table' AND name=?", arrayOf(table)).use { it.moveToFirst() }

    companion object {
        private const val TAG = "NexaMemoryMigration"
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


/**
 * Security gate for legacy-memory migration.
 * Keep false until the Room driver is cryptographically encrypted and verified on-device.
 */
internal object MemoryDatabaseEncryption {
    const val isVerified: Boolean = false
}
