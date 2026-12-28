package ai.nexa.personal.memory.work

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.work.ListenableWorker
import androidx.work.testing.TestListenableWorkerBuilder
import androidx.work.workDataOf
import ai.nexa.personal.memory.room.MemoryRoomDatabase
import ai.nexa.personal.memory.room.MemoryTurnEntity
import ai.nexa.personal.memory.room.MemoryDocumentEntity
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.util.UUID

@RunWith(AndroidJUnit4::class)
class LegacyMemoryMigrationRetryInstrumentedTest {
    @Test
    fun legacyTurnAndSearchIndexAreWrittenAsOneDaoOperation() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        assertTrue("SQLCipher Room must be verified before memory writes", MemoryRoomDatabase.verifyEncryptedOpen(context))
        val dao = MemoryRoomDatabase.get(context).memoryDao()
        val id = System.currentTimeMillis() + 17L
        val key = LegacyMemorySourceKey.turn(id)
        val body = "atomic migration verification"
        try {
            dao.migrateLegacyTurn(
                MemoryTurnEntity(id, "owner", body, id),
                MemoryDocumentEntity(
                    sourceKey = key,
                    kind = "turn",
                    title = "owner",
                    body = body,
                    updatedAt = id
                )
            )

            assertTrue("Canonical turn row must be persisted", dao.recentTurns(100).any { it.id == id && it.body == body })
            assertNotNull("Canonical searchable document must be persisted", dao.documentsBySourceKeys(listOf(key)).singleOrNull())
            val documentId = dao.documentId(key)
            assertNotNull("Canonical document id must exist", documentId)
            assertTrue("FTS row must be visible with its canonical document", dao.searchFts("atomic", 20).any { it.rowId == documentId })
        } finally {
            dao.deleteSearchableDocument(key)
            dao.deleteTurn(id)
        }
    }

    @Test
    fun failedPartialCopyCanBeRetriedByANewWorkerWithoutDuplicateDocuments() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        assertTrue("SQLCipher Room must be verified before migration", MemoryRoomDatabase.verifyEncryptedOpen(context))
        val dao = MemoryRoomDatabase.get(context).memoryDao()
        val legacyFile = File(context.cacheDir, "legacy-retry-${UUID.randomUUID()}.db")
        val turnId = System.currentTimeMillis()
        val turnKey = LegacyMemorySourceKey.turn(turnId)
        val factName = "retry-${UUID.randomUUID()}"
        val factKey = LegacyMemorySourceKey.fact(factName)
        val before = dao.documentCount()

        legacyFile.parentFile?.mkdirs()
        legacyFile.delete()
        SQLiteDatabase.openOrCreateDatabase(legacyFile, null).use { legacy ->
            legacy.execSQL("CREATE TABLE turns (id INTEGER PRIMARY KEY, role TEXT NOT NULL, body TEXT NOT NULL, at INTEGER NOT NULL)")
            legacy.execSQL("INSERT INTO turns(id, role, body, at) VALUES(?, 'owner', 'retry turn', ?)", arrayOf(turnId, turnId))
            // Deliberately malformed first attempt: the worker copies turns, then fails
            // while reading facts. This models a transiently incomplete legacy database.
            legacy.execSQL("CREATE TABLE facts (name TEXT PRIMARY KEY, at INTEGER NOT NULL)")
            legacy.execSQL("INSERT INTO facts(name, at) VALUES(?, ?)", arrayOf(factName, turnId))
        }

        try {
            val firstWorker = TestListenableWorkerBuilder<LegacyMemoryMigrationWorker>(context)
                .setInputData(workDataOf(LegacyMemoryMigrationWorker.INPUT_LEGACY_DATABASE_PATH to legacyFile.absolutePath))
                .build()
            val firstResult = firstWorker.doWork()
            assertTrue("A recoverable mid-copy failure must request WorkManager retry", firstResult is ListenableWorker.Result.Retry)
            assertTrue("Failed migration transaction must roll back every copied row", dao.documentsBySourceKeys(listOf(turnKey, factKey)).isEmpty())
            assertEquals("Rollback must restore the original document count", before, dao.documentCount())

            SQLiteDatabase.openDatabase(legacyFile.absolutePath, null, SQLiteDatabase.OPEN_READWRITE).use { legacy ->
                legacy.execSQL("ALTER TABLE facts ADD COLUMN body TEXT NOT NULL DEFAULT ''")
                legacy.execSQL("UPDATE facts SET body='recovered fact' WHERE name=?", arrayOf(factName))
            }

            // A fresh worker instance simulates process recreation before WorkManager retry.
            val retryWorker = TestListenableWorkerBuilder<LegacyMemoryMigrationWorker>(context)
                .setInputData(workDataOf(LegacyMemoryMigrationWorker.INPUT_LEGACY_DATABASE_PATH to legacyFile.absolutePath))
                .build()
            val retryResult = retryWorker.doWork()
            assertTrue("A corrected legacy source must complete migration", retryResult is ListenableWorker.Result.Success)

            val migrated = dao.documentsBySourceKeys(listOf(turnKey, factKey))
            assertEquals("Retry must leave exactly one canonical row per source key", 2, migrated.size)
            assertEquals("Only two new canonical rows should have been created", before + 2, dao.documentCount())
            assertTrue("Recovered fact must be searchable after retry", dao.searchFts("recovered", 20).any { it.title == factName })
        } finally {
            dao.deleteSearchableDocument(turnKey)
            dao.deleteSearchableDocument(factKey)
            dao.deleteTurn(turnId)
            dao.deleteFact(factName)
            legacyFile.delete()
        }
    }
}
