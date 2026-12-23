package ai.nexa.personal.memory.work

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.util.Log
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import ai.nexa.personal.memory.room.MemoryDocumentEntity
import ai.nexa.personal.memory.room.MemoryDocumentFtsEntity
import ai.nexa.personal.memory.room.MemoryFactEntity
import ai.nexa.personal.memory.room.MemoryAliasEntity
import ai.nexa.personal.memory.room.MemoryPreferenceEntity
import ai.nexa.personal.memory.room.MemoryRoomDatabase
import ai.nexa.personal.memory.room.MemoryTurnEntity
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
        val legacyFile = applicationContext.getDatabasePath(LEGACY_DATABASE)
        if (!legacyFile.exists()) return@withContext Result.success()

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
                            indexDocument(dao, "legacy-turn:$id", "turn", role, body, at)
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
                            indexDocument(dao, "legacy-fact:$name", "fact", name, body, at)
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
                            indexDocument(dao, "legacy-alias:$name", "alias", name, target, at)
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
                            indexDocument(dao, "legacy-preference:$name", "preference", name, body, at)
                        }
                    }
                }
            }
            Log.i(TAG, "Legacy memory copy completed; source database retained")
            Result.success()
        } catch (error: Exception) {
            Log.e(TAG, "Legacy memory copy failed; source database retained", error)
            Result.retry()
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
        val existingId = dao.documentId(sourceKey)
        val id = if (existingId != null) {
            dao.upsertDocument(MemoryDocumentEntity(existingId, sourceKey, kind, title, body, "und", updatedAt))
            existingId
        } else {
            dao.insertDocument(MemoryDocumentEntity(sourceKey = sourceKey, kind = kind, title = title, body = body, updatedAt = updatedAt))
        }
        dao.upsertFts(MemoryDocumentFtsEntity(id, title, body))
    }

    private fun hasTable(db: SQLiteDatabase, table: String): Boolean =
        db.rawQuery("SELECT 1 FROM sqlite_master WHERE type='table' AND name=?", arrayOf(table)).use { it.moveToFirst() }

    companion object {
        private const val TAG = "NexaMemoryMigration"
        private const val LEGACY_DATABASE = "nexa-memory.db"
    }
}
