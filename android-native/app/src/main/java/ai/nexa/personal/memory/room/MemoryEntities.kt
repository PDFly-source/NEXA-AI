package ai.nexa.personal.memory.room

import androidx.room3.ColumnInfo
import androidx.room3.Entity
import androidx.room3.Fts5
import androidx.room3.Index
import androidx.room3.PrimaryKey

@Entity(tableName = "memory_turns", indices = [Index("createdAt")])
data class MemoryTurnEntity(
    @PrimaryKey val id: Long,
    val role: String,
    val body: String,
    val createdAt: Long
)

@Entity(tableName = "memory_facts")
data class MemoryFactEntity(
    @PrimaryKey val name: String,
    val body: String,
    val updatedAt: Long
)

@Entity(tableName = "memory_aliases")
data class MemoryAliasEntity(
    @PrimaryKey val name: String,
    val target: String,
    val updatedAt: Long
)

@Entity(tableName = "memory_preferences")
data class MemoryPreferenceEntity(
    @PrimaryKey val name: String,
    val body: String,
    val updatedAt: Long
)

/** Canonical searchable document. The text remains here; FTS is a rebuildable index. */
@Entity(tableName = "memory_documents", indices = [Index(value = ["sourceKey"], unique = true), Index("updatedAt")])
data class MemoryDocumentEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val sourceKey: String,
    val kind: String,
    val title: String,
    val body: String,
    val language: String = "und",
    val updatedAt: Long
)

/** Room 3 FTS5 index; uses bundled SQLite to guarantee FTS5 on supported Android versions. */
@Entity(tableName = "memory_documents_fts")
@Fts5
data class MemoryDocumentFtsEntity(
    @PrimaryKey
    @ColumnInfo(name = "rowid")
    val rowId: Long,
    val title: String,
    val body: String
)

@Entity(tableName = "alarm_records")
data class AlarmRecordEntity(
    @PrimaryKey val id: String,
    val uid: String = "",
    val kind: String,
    val title: String,
    val hour: Int,
    val minute: Int,
    val triggerAtMillis: Long,
    val recurrence: String = "NONE",
    val enabled: Boolean = true,
    val speakAloud: Boolean = true,
    val completed: Boolean = false,
    val createdAt: Long = System.currentTimeMillis(),
    val updatedAt: Long = System.currentTimeMillis(),
    val schemaVersion: Int = 2,
    val syncStatus: String = "local",
    val deleted: Boolean = false
)

@Entity(tableName = "notification_history")
data class NotificationHistoryEntity(
    @PrimaryKey val id: String,
    val uid: String = "",
    val title: String,
    val message: String,
    val category: String,
    val createdAt: Long = System.currentTimeMillis(),
    val deliveryStatus: String = "delivered",
    val relatedScheduleId: String? = null,
    val isRead: Boolean = false
)
