package ai.nexa.personal.memory.room

import androidx.room3.Dao
import androidx.room3.Insert
import androidx.room3.OnConflictStrategy
import androidx.room3.Query
import androidx.room3.Upsert
import androidx.room3.Transaction

@Dao
interface MemoryDao {
    @Upsert suspend fun upsertTurn(turn: MemoryTurnEntity)
    @Upsert suspend fun upsertFact(fact: MemoryFactEntity)
    @Upsert suspend fun upsertAlias(alias: MemoryAliasEntity)
    @Upsert suspend fun upsertPreference(preference: MemoryPreferenceEntity)
    @Upsert suspend fun upsertDocument(document: MemoryDocumentEntity)
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertFts(document: MemoryDocumentFtsEntity)

    /**
     * Keeps canonical document text and its rebuildable FTS row in one SQLite transaction.
     * Stable sourceKey makes retries idempotent without leaving a stale searchable index.
     */
    @Transaction
    suspend fun upsertSearchableDocument(document: MemoryDocumentEntity) {
        val existingId = documentId(document.sourceKey)
        val rowId = if (existingId == null) {
            insertDocument(document.copy(id = 0))
        } else {
            upsertDocument(document.copy(id = existingId))
            existingId
        }
        upsertFts(MemoryDocumentFtsEntity(rowId, document.title, document.body))
    }

    /** Atomically persist each legacy row and its canonical searchable document + FTS row. */
    @Transaction
    suspend fun migrateLegacyTurn(turn: MemoryTurnEntity, document: MemoryDocumentEntity) {
        upsertTurn(turn)
        upsertSearchableDocument(document)
    }

    @Transaction
    suspend fun migrateLegacyFact(fact: MemoryFactEntity, document: MemoryDocumentEntity) {
        upsertFact(fact)
        upsertSearchableDocument(document)
    }

    @Transaction
    suspend fun migrateLegacyAlias(alias: MemoryAliasEntity, document: MemoryDocumentEntity) {
        upsertAlias(alias)
        upsertSearchableDocument(document)
    }

    @Transaction
    suspend fun migrateLegacyPreference(preference: MemoryPreferenceEntity, document: MemoryDocumentEntity) {
        upsertPreference(preference)
        upsertSearchableDocument(document)
    }

    @Transaction
    suspend fun upsertFactWithDocument(fact: MemoryFactEntity, document: MemoryDocumentEntity) {
        upsertFact(fact)
        upsertSearchableDocument(document)
    }

    @Transaction
    suspend fun upsertPreferenceWithDocument(preference: MemoryPreferenceEntity, document: MemoryDocumentEntity) {
        upsertPreference(preference)
        upsertSearchableDocument(document)
    }

    @Transaction
    suspend fun upsertAliasWithDocument(alias: MemoryAliasEntity, document: MemoryDocumentEntity) {
        upsertAlias(alias)
        upsertSearchableDocument(document)
    }

    @Query("SELECT * FROM memory_turns WHERE id = :id LIMIT 1")
    suspend fun turnById(id: Long): MemoryTurnEntity?

    @Query("SELECT * FROM memory_turns WHERE role = :role AND body = :body ORDER BY createdAt DESC LIMIT 1")
    suspend fun turnByRoleAndBody(role: String, body: String): MemoryTurnEntity?

    @Transaction
    suspend fun upsertTurnWithDocument(turn: MemoryTurnEntity, document: MemoryDocumentEntity) {
        upsertTurn(turn)
        upsertSearchableDocument(document)
    }

    @Query("DELETE FROM memory_facts")
    suspend fun deleteAllFacts()

    @Query("DELETE FROM memory_preferences")
    suspend fun deleteAllPreferences()

    @Query("DELETE FROM memory_aliases")
    suspend fun deleteAllAliases()

    @Query("DELETE FROM memory_turns")
    suspend fun deleteAllTurns()

    @Query("DELETE FROM memory_documents")
    suspend fun deleteAllDocuments()

    @Query("DELETE FROM memory_documents_fts")
    suspend fun deleteAllFts()

    @Transaction
    suspend fun clearAllMemory() {
        deleteAllFts()
        deleteAllDocuments()
        deleteAllTurns()
        deleteAllFacts()
        deleteAllPreferences()
        deleteAllAliases()
    }

    @Query("SELECT target FROM memory_aliases WHERE name = :name LIMIT 1")
    suspend fun aliasTarget(name: String): String?

    @Query("SELECT * FROM memory_aliases ORDER BY updatedAt DESC")
    suspend fun aliases(): List<MemoryAliasEntity>

    @Query("SELECT id FROM memory_documents WHERE sourceKey = :sourceKey LIMIT 1")
    suspend fun documentId(sourceKey: String): Long?

    @Query("DELETE FROM memory_documents_fts WHERE rowid = :rowId")
    suspend fun deleteFts(rowId: Long)

    @Query("DELETE FROM memory_documents WHERE id = :id")
    suspend fun deleteDocumentRow(id: Long)

    @Transaction
    suspend fun deleteSearchableDocument(sourceKey: String) {
        val id = documentId(sourceKey) ?: return
        deleteFts(id)
        deleteDocumentRow(id)
    }

    @Query("DELETE FROM memory_turns WHERE id = :id")
    suspend fun deleteTurn(id: Long)

    @Transaction
    suspend fun deleteTurnWithDocument(id: Long, sourceKey: String): Boolean {
        val existing = turnById(id) ?: return false
        deleteTurn(existing.id)
        deleteSearchableDocument(sourceKey)
        return true
    }

    @Query("SELECT id FROM memory_documents WHERE kind = 'turn'")
    suspend fun turnDocumentIds(): List<Long>

    @Query("SELECT sourceKey FROM memory_documents")
    suspend fun allDocumentSourceKeys(): List<String>

    @Transaction
    suspend fun clearAllTurnsAndSearchProjection() {
        val ids = turnDocumentIds()
        ids.forEach { deleteFts(it) }
        ids.forEach { deleteDocumentRow(it) }
        deleteAllTurns()
    }

    @Query("DELETE FROM memory_facts WHERE name = :name")
    suspend fun deleteFact(name: String): Int

    @Query("DELETE FROM memory_preferences WHERE name = :name")
    suspend fun deletePreference(name: String): Int

    @Query("DELETE FROM memory_aliases WHERE name = :name")
    suspend fun deleteAlias(name: String): Int

    /** Delete canonical rows and their FTS projections atomically. */
    @Transaction
    suspend fun deleteFactWithDocument(name: String, sourceKey: String): Boolean {
        val deleted = deleteFact(name) > 0
        if (deleted) deleteSearchableDocument(sourceKey)
        return deleted
    }

    @Transaction
    suspend fun deletePreferenceWithDocument(name: String, sourceKey: String): Boolean {
        val deleted = deletePreference(name) > 0
        if (deleted) deleteSearchableDocument(sourceKey)
        return deleted
    }

    @Transaction
    suspend fun deleteAliasWithDocument(name: String, sourceKey: String): Boolean {
        val deleted = deleteAlias(name) > 0
        if (deleted) deleteSearchableDocument(sourceKey)
        return deleted
    }

    @Insert
    suspend fun insertDocument(document: MemoryDocumentEntity): Long

    @Query("SELECT * FROM memory_turns ORDER BY createdAt DESC LIMIT :limit")
    suspend fun recentTurns(limit: Int): List<MemoryTurnEntity>

    @Query("SELECT * FROM memory_facts ORDER BY updatedAt DESC")
    suspend fun facts(): List<MemoryFactEntity>

    @Query("SELECT * FROM memory_preferences ORDER BY updatedAt DESC")
    suspend fun preferences(): List<MemoryPreferenceEntity>

    @Query("""
        SELECT rowid, title, body
        FROM memory_documents_fts
        WHERE memory_documents_fts MATCH :query
        ORDER BY bm25(memory_documents_fts)
        LIMIT :limit
    """)
    suspend fun searchFts(query: String, limit: Int): List<MemoryDocumentFtsEntity>

    @Query("SELECT * FROM memory_documents ORDER BY updatedAt DESC LIMIT :limit")
    suspend fun recentDocuments(limit: Int): List<MemoryDocumentEntity>

    @Query("SELECT * FROM memory_documents WHERE id > :afterId ORDER BY id ASC LIMIT :limit")
    suspend fun documentsAfter(afterId: Long, limit: Int): List<MemoryDocumentEntity>

    @Query("SELECT * FROM memory_documents WHERE id IN (:ids)")
    suspend fun documentsByIds(ids: List<Long>): List<MemoryDocumentEntity>

    @Query("SELECT * FROM memory_documents WHERE sourceKey IN (:sourceKeys)")
    suspend fun documentsBySourceKeys(sourceKeys: List<String>): List<MemoryDocumentEntity>

    @Query("SELECT COUNT(*) FROM memory_turns")
    suspend fun turnCount(): Int

    @Query("SELECT COUNT(*) FROM memory_documents")
    suspend fun documentCount(): Int

    @Upsert
    suspend fun upsertAlarmRecord(record: AlarmRecordEntity)

    @Query("SELECT * FROM alarm_records WHERE deleted = 0 ORDER BY triggerAtMillis ASC")
    suspend fun listActiveAlarmRecords(): List<AlarmRecordEntity>

    @Query("UPDATE alarm_records SET deleted = 1, enabled = 0, updatedAt = :updatedAt WHERE id = :id")
    suspend fun softDeleteAlarmRecord(id: String, updatedAt: Long = System.currentTimeMillis())

    @Upsert
    suspend fun upsertNotificationHistory(entry: NotificationHistoryEntity)

    @Query("SELECT * FROM notification_history ORDER BY createdAt DESC LIMIT :limit")
    suspend fun listNotificationHistory(limit: Int = 50): List<NotificationHistoryEntity>

    @Query("UPDATE notification_history SET isRead = 1 WHERE id = :id")
    suspend fun markNotificationRead(id: String)

    @Query("DELETE FROM notification_history")
    suspend fun clearNotificationHistory()
}
