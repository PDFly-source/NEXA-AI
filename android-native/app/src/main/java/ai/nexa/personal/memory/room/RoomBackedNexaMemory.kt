package ai.nexa.personal.memory.room

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.util.concurrent.atomic.AtomicLong

/**
 * Coroutine-first Room implementation of NEXA's memory operations.
 *
 * This adapter intentionally coexists with the legacy synchronous NexaMemory facade while
 * call sites are migrated to suspend APIs. It never reads, deletes, or rewrites the legacy DB.
 * The opt-in LegacyMemoryMigrationWorker remains the only legacy-to-Room copy path.
 */
class RoomBackedNexaMemory(context: Context) {
    private val dao = MemoryRoomDatabase.get(context.applicationContext).memoryDao()

    suspend fun addTurn(role: String, body: String) = withContext(Dispatchers.IO) {
        val text = body.trim().take(MAX_TURN_CHARS)
        if (text.isEmpty()) return@withContext
        val now = System.currentTimeMillis()
        dao.upsertTurn(
            MemoryTurnEntity(
                id = nextTurnId(now),
                role = role,
                body = text,
                createdAt = now
            )
        )
    }

    suspend fun recentTurns(limit: Int = CONTEXT_TURNS): List<Pair<String, String>> =
        dao.recentTurns(limit.coerceIn(1, MAX_TURNS))
            .asReversed()
            .map { it.role to it.body }

    suspend fun rememberFact(name: String, value: String) {
        val key = name.trim().lowercase()
        val body = value.trim()
        if (key.isEmpty() || body.isEmpty()) return
        val now = System.currentTimeMillis()
        dao.upsertFact(MemoryFactEntity(key, body, now))
        dao.upsertSearchableDocument(
            MemoryDocumentEntity(
                sourceKey = factSourceKey(key),
                kind = "fact",
                title = key,
                body = body,
                updatedAt = now
            )
        )
    }

    suspend fun fact(name: String): String =
        dao.facts().firstOrNull { it.name == name.trim().lowercase() }?.body.orEmpty()

    suspend fun factsList(): List<Pair<String, String>> =
        dao.facts().map { it.name to it.body }

    suspend fun rememberPreference(name: String, value: String) {
        val key = name.trim().lowercase()
        val body = value.trim()
        if (key.isEmpty() || body.isEmpty()) return
        val now = System.currentTimeMillis()
        dao.upsertPreference(MemoryPreferenceEntity(key, body, now))
        dao.upsertSearchableDocument(
            MemoryDocumentEntity(
                sourceKey = preferenceSourceKey(key),
                kind = "preference",
                title = key,
                body = body,
                updatedAt = now
            )
        )
    }

    suspend fun learnedPreferences(): List<Pair<String, String>> =
        dao.preferences().map { it.name to it.body }

    suspend fun turnCount(): Int = dao.turnCount()

    suspend fun contextBlock(limit: Int = CONTEXT_TURNS): String {
        val turns = recentTurns(limit).joinToString("\\n") { (role, body) ->
            "${if (role == "owner") "Owner" else "NEXA"}: $body"
        }
        val facts = factsList().take(20).joinToString("; ") { (name, body) -> "$name = $body" }
        return listOf(turns, facts.takeIf { it.isNotEmpty() }?.let { "Saved facts: $it" })
            .filterNotNull()
            .filter { it.isNotEmpty() }
            .joinToString("\\n")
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

        private fun factSourceKey(name: String) = "room-fact:" + name.encodeKey()
        private fun preferenceSourceKey(name: String) = "room-preference:" + name.encodeKey()
        private fun String.encodeKey() =
            toByteArray(Charsets.UTF_8).joinToString("") { byte -> "%02x".format(byte) }
    }
}
