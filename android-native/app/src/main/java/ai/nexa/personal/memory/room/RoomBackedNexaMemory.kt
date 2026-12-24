package ai.nexa.personal.memory.room

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.util.concurrent.atomic.AtomicLong

/**
 * Coroutine-first Room implementation of NEXA's memory API.
 * It coexists with the legacy synchronous facade until all call sites are migrated.
 * Legacy SQLite remains untouched; the explicit migration worker is the only copy path.
 */
class RoomBackedNexaMemory(context: Context) {
    private val dao = MemoryRoomDatabase.get(context.applicationContext).memoryDao()

    suspend fun addTurn(role: String, body: String) = withContext(Dispatchers.IO) {
        val text = body.trim().take(MAX_TURN_CHARS)
        if (text.isEmpty()) return@withContext
        val now = System.currentTimeMillis()
        dao.upsertTurn(MemoryTurnEntity(nextTurnId(now), role, text, now))
        val sourceKey = turnSourceKey(role, nextTurnId(now))
        // Turns remain canonical in memory_turns; this document is an independent search projection.
        dao.upsertSearchableDocument(
            MemoryDocumentEntity(sourceKey = sourceKey, kind = "turn", title = role, body = text, updatedAt = now)
        )
    }

    suspend fun recentTurns(limit: Int = CONTEXT_TURNS): List<Pair<String, String>> =
        dao.recentTurns(limit.coerceIn(1, MAX_TURNS)).asReversed().map { it.role to it.body }

    suspend fun rememberFact(name: String, value: String) {
        val key = name.trim().lowercase()
        val body = value.trim()
        if (key.isEmpty() || body.isEmpty()) return
        val now = System.currentTimeMillis()
        dao.upsertFactWithDocument(
            MemoryFactEntity(key, body, now),
            MemoryDocumentEntity(sourceKey = factSourceKey(key), kind = "fact", title = key, body = body, updatedAt = now)
        )
    }

    suspend fun fact(name: String): String =
        dao.facts().firstOrNull { it.name == name.trim().lowercase() }?.body.orEmpty()

    suspend fun factsList(): List<Pair<String, String>> = dao.facts().map { it.name to it.body }

    suspend fun updateFact(name: String, value: String): Boolean {
        val key = name.trim().lowercase()
        if (key.isEmpty() || value.isBlank() || fact(key).isEmpty()) return false
        rememberFact(key, value)
        return true
    }

    suspend fun deleteFact(name: String): Boolean {
        val key = name.trim().lowercase()
        if (fact(key).isEmpty()) return false
        dao.deleteFact(key)
        dao.deleteSearchableDocument(factSourceKey(key))
        return true
    }

    suspend fun rememberPreference(name: String, value: String) {
        val key = name.trim().lowercase()
        val body = value.trim()
        if (key.isEmpty() || body.isEmpty()) return
        val now = System.currentTimeMillis()
        dao.upsertPreferenceWithDocument(
            MemoryPreferenceEntity(key, body, now),
            MemoryDocumentEntity(sourceKey = preferenceSourceKey(key), kind = "preference", title = key, body = body, updatedAt = now)
        )
    }

    suspend fun learnedPreferences(): List<Pair<String, String>> =
        dao.preferences().map { it.name to it.body }

    suspend fun updateLearnedPreference(name: String, value: String): Boolean {
        val key = name.trim().lowercase()
        if (key.isEmpty() || value.isBlank() || learnedPreferences().none { it.first == key }) return false
        rememberPreference(key, value)
        return true
    }

    suspend fun deleteLearnedPreference(name: String): Boolean {
        val key = name.trim().lowercase()
        if (learnedPreferences().none { it.first == key }) return false
        dao.deletePreference(key)
        dao.deleteSearchableDocument(preferenceSourceKey(key))
        return true
    }

    suspend fun rememberAlias(name: String, target: String) {
        val key = name.trim().lowercase()
        val value = target.trim()
        if (key.isEmpty() || value.isEmpty()) return
        val now = System.currentTimeMillis()
        dao.upsertAliasWithDocument(
            MemoryAliasEntity(key, value, now),
            MemoryDocumentEntity(sourceKey = aliasSourceKey(key), kind = "alias", title = key, body = value, updatedAt = now)
        )
    }

    suspend fun aliasFor(name: String): String = dao.aliasTarget(name.trim().lowercase()).orEmpty()

    suspend fun deleteAlias(name: String): Boolean {
        val key = name.trim().lowercase()
        if (dao.aliasTarget(key).isNullOrEmpty()) return false
        dao.deleteAlias(key)
        dao.deleteSearchableDocument(aliasSourceKey(key))
        return true
    }

    suspend fun turnCount(): Int = dao.turnCount()

    suspend fun clearTurns() {
        val turns = dao.recentTurns(MAX_TURNS)
        turns.forEach { turn ->
            dao.deleteSearchableDocument(turnSourceKey(turn.role, turn.id))
            dao.deleteTurn(turn.id)
        }
    }

    suspend fun clearAll() {
        clearTurns()
        factsList().forEach { deleteFact(it.first) }
        learnedPreferences().forEach { deleteLearnedPreference(it.first) }
        dao.aliases().forEach { deleteAlias(it.name) }
    }

    suspend fun contextBlock(limit: Int = CONTEXT_TURNS): String {
        val turns = recentTurns(limit).joinToString("\\n") { (role, body) ->
            "${if (role == "owner") "Owner" else "NEXA"}: $body"
        }
        val facts = factsList().take(20).joinToString("; ") { (name, body) -> "$name = $body" }
        return listOfNotNull(turns.takeIf { it.isNotEmpty() },
            facts.takeIf { it.isNotEmpty() }?.let { "Saved facts: $it" }).joinToString("\\n")
    }

    companion object {
        const val CONTEXT_TURNS = 8
        private const val MAX_TURNS = 400
        private const val MAX_TURN_CHARS = 2000
        private val lastTurnId = AtomicLong(0L)

        private fun nextTurnId(now: Long): Long {
            val candidate = now * 1000L
            while (true) {
                val previous = lastTurnId.get()
                val next = maxOf(candidate, previous + 1L)
                if (lastTurnId.compareAndSet(previous, next)) return next
            }
        }

        private fun turnSourceKey(role: String, id: Long) = "room-turn:$role:$id"
        private fun factSourceKey(name: String) = "room-fact:" + name.encodeKey()
        private fun preferenceSourceKey(name: String) = "room-preference:" + name.encodeKey()
        private fun aliasSourceKey(name: String) = "room-alias:" + name.encodeKey()
        private fun String.encodeKey() =
            toByteArray(Charsets.UTF_8).joinToString("") { byte -> "%02x".format(byte) }
    }
}
