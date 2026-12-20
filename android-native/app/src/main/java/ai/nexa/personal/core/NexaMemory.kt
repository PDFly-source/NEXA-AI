package ai.nexa.personal.core

import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import android.util.Log

/**
 * On-device memory: turns, owner facts and contact aliases, in the app's private SQLite file.
 * Contact numbers are resolved here, on the phone, and never placed in a model request.
 */
class NexaMemory private constructor(context: Context) :
    SQLiteOpenHelper(context.applicationContext, DB, null, 3) {

    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL("CREATE TABLE IF NOT EXISTS turns (id INTEGER PRIMARY KEY AUTOINCREMENT, role TEXT NOT NULL, body TEXT NOT NULL, at INTEGER NOT NULL)")
        db.execSQL("CREATE TABLE IF NOT EXISTS facts (name TEXT PRIMARY KEY, body TEXT NOT NULL, at INTEGER NOT NULL)")
        db.execSQL("CREATE TABLE IF NOT EXISTS aliases (name TEXT PRIMARY KEY, target TEXT NOT NULL, at INTEGER NOT NULL)")
        db.execSQL("CREATE TABLE IF NOT EXISTS learned_preferences (name TEXT PRIMARY KEY, body TEXT NOT NULL, confidence INTEGER NOT NULL, at INTEGER NOT NULL)")
        db.execSQL("CREATE TABLE IF NOT EXISTS knowledge_notes (id INTEGER PRIMARY KEY AUTOINCREMENT, title TEXT NOT NULL, body TEXT NOT NULL, source_url TEXT NOT NULL, at INTEGER NOT NULL)")
    }

    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) = onCreate(db)

    fun addTurn(role: String, body: String) {
        val text = body.trim().take(2000)
        if (text.isEmpty()) return
        try {
            val db = writableDatabase
            db.insert("turns", null, ContentValues().apply {
                put("role", role)
                put("body", text)
                put("at", System.currentTimeMillis())
            })
            db.execSQL("DELETE FROM turns WHERE id NOT IN (SELECT id FROM turns ORDER BY id DESC LIMIT $MAX_TURNS)")
        } catch (e: Exception) {
            Log.w(TAG, "addTurn failed", e)
        }
    }

    fun recentTurns(limit: Int = CONTEXT_TURNS): List<Pair<String, String>> {
        val out = ArrayList<Pair<String, String>>()
        try {
            readableDatabase.rawQuery(
                "SELECT role, body FROM turns ORDER BY id DESC LIMIT $limit", null
            ).use { c ->
                while (c.moveToNext()) out.add(0, c.getString(0) to c.getString(1))
            }
        } catch (e: Exception) {
            Log.w(TAG, "recentTurns failed", e)
        }
        return out
    }

    fun contextBlock(limit: Int = CONTEXT_TURNS): String {
        val builder = StringBuilder()
        for ((role, body) in recentTurns(limit)) {
            if (builder.isNotEmpty()) builder.append('\n')
            builder.append(if (role == "owner") "Owner" else "NEXA").append(": ").append(body)
        }
        val facts = factsBlock()
        if (facts.isNotEmpty()) {
            if (builder.isNotEmpty()) builder.append('\n')
            builder.append("Saved facts: ").append(facts)
        }
        val learned = if (NexaPrefs.continuousLearningEnabled) learnedPreferencesBlock() else ""
        if (learned.isNotEmpty()) {
            if (builder.isNotEmpty()) builder.append('\n')
            builder.append("Owner preferences learned from explicit statements: ").append(learned)
        }
        val notes = researchNotes()
        if (notes.isNotEmpty()) {
            if (builder.isNotEmpty()) builder.append('\n')
            builder.append("Owner-approved research notes (source attributed): ")
            builder.append(notes.take(8).joinToString("; ") { it.second + ": " + it.third.take(240) })
        }
        return builder.toString()
    }

    fun rememberFact(name: String, value: String) {
        if (name.isBlank()) return
        try {
            writableDatabase.insertWithOnConflict("facts", null, ContentValues().apply {
                put("name", name.trim().lowercase())
                put("body", value.trim())
                put("at", System.currentTimeMillis())
            }, SQLiteDatabase.CONFLICT_REPLACE)
        } catch (e: Exception) {
            Log.w(TAG, "rememberFact failed", e)
        }
    }

    fun fact(name: String): String {
        if (name.isBlank()) return ""
        try {
            readableDatabase.rawQuery("SELECT body FROM facts WHERE name = ?", arrayOf(name.trim().lowercase())).use { c ->
                if (c.moveToFirst()) return c.getString(0).orEmpty()
            }
        } catch (e: Exception) {
            Log.w(TAG, "fact failed", e)
        }
        return ""
    }

    fun factsList(): List<Pair<String, String>> {
        val out = ArrayList<Pair<String, String>>()
        try {
            readableDatabase.rawQuery("SELECT name, body FROM facts ORDER BY at DESC LIMIT 100", null).use { c ->
                while (c.moveToNext()) out.add(c.getString(0) to c.getString(1))
            }
        } catch (e: Exception) { Log.w(TAG, "factsList failed", e) }
        return out
    }

    fun updateFact(name: String, body: String): Boolean {
        if (name.isBlank() || body.isBlank()) return false
        return try {
            writableDatabase.update("facts", ContentValues().apply {
                put("body", body.trim().take(1000))
                put("at", System.currentTimeMillis())
            }, "name = ?", arrayOf(name.trim().lowercase())) > 0
        } catch (e: Exception) { Log.w(TAG, "updateFact failed", e); false }
    }

    fun deleteFact(name: String): Boolean {
        if (name.isBlank()) return false
        return try {
            writableDatabase.delete("facts", "name = ?", arrayOf(name.trim().lowercase())) > 0
        } catch (e: Exception) {
            Log.w(TAG, "deleteFact failed", e)
            false
        }
    }

    /**
     * Learn only durable preferences explicitly expressed by the owner.
     * Conversation turns remain local; arbitrary assistant output/research is never promoted
     * to trusted knowledge automatically. Sensitive strings are excluded from this extractor.
     */
    fun learnFromOwnerTurn(raw: String): Int {
        // Preferred name is a low-risk personalization fact. Store only a high-confidence
        // explicit self-identification or narrow greeting-vocative match.
        NexaNameExtractor.extract(raw)?.let { rememberFact("preferred_name", it) }
        if (!NexaPrefs.continuousLearningEnabled) return 0
        val (key, candidate) = NexaPreferenceExtractor.extract(raw) ?: return 0
        return try {
            writableDatabase.insertWithOnConflict("learned_preferences", null, ContentValues().apply {
                put("name", key)
                put("body", candidate.take(220))
                put("confidence", 1)
                put("at", System.currentTimeMillis())
            }, SQLiteDatabase.CONFLICT_REPLACE).let { if (it == -1L) 0 else 1 }
        } catch (e: Exception) {
            Log.w(TAG, "learnFromOwnerTurn failed", e)
            0
        }
    }

    /** Snapshot for the owner's Memory & Learning screen. */
    fun learnedPreferences(): List<Pair<String, String>> {
        val out = ArrayList<Pair<String, String>>()
        try {
            readableDatabase.rawQuery(
                "SELECT name, body FROM learned_preferences ORDER BY at DESC LIMIT 100", null
            ).use { c -> while (c.moveToNext()) out.add(c.getString(0) to c.getString(1)) }
        } catch (e: Exception) { Log.w(TAG, "learnedPreferences failed", e) }
        return out
    }

    private fun redactLearnedTextFromTurns(oldText: String) {
        if (oldText.isBlank()) return
        try {
            val db = writableDatabase
            db.rawQuery("SELECT id, body FROM turns", null).use { c ->
                val updates = ArrayList<Pair<Long, String>>()
                while (c.moveToNext()) {
                    val body = c.getString(1)
                    if (body.contains(oldText, ignoreCase = true)) {
                        updates.add(c.getLong(0) to Regex(Regex.escape(oldText), RegexOption.IGNORE_CASE)
                            .replace(body, "[preference updated or forgotten]"))
                    }
                }
                updates.forEach { (id, body) ->
                    db.update("turns", ContentValues().apply { put("body", body) }, "id = ?", arrayOf(id.toString()))
                }
            }
        } catch (e: Exception) { Log.w(TAG, "redactLearnedTextFromTurns failed", e) }
    }

    fun updateLearnedPreference(key: String, body: String): Boolean {
        if (key.isBlank() || body.isBlank()) return false
        return try {
            val db = writableDatabase
            val old = readableDatabase.rawQuery("SELECT body FROM learned_preferences WHERE name = ?", arrayOf(key))
                .use { c -> if (c.moveToFirst()) c.getString(0) else "" }
            redactLearnedTextFromTurns(old)
            db.update("learned_preferences", ContentValues().apply {
                put("body", body.trim().take(220))
                put("at", System.currentTimeMillis())
            }, "name = ?", arrayOf(key)) > 0
        } catch (e: Exception) { Log.w(TAG, "updateLearnedPreference failed", e); false }
    }

    fun deleteLearnedPreference(key: String) {
        try {
            val db = writableDatabase
            val old = readableDatabase.rawQuery("SELECT body FROM learned_preferences WHERE name = ?", arrayOf(key))
                .use { c -> if (c.moveToFirst()) c.getString(0) else "" }
            redactLearnedTextFromTurns(old)
            db.delete("learned_preferences", "name = ?", arrayOf(key))
        } catch (e: Exception) { Log.w(TAG, "deleteLearnedPreference failed", e) }
    }

    /** Save a researched fact only when the owner explicitly asks to remember it. */
    fun rememberResearch(title: String, body: String, sourceUrl: String): Boolean {
        if (title.isBlank() || body.isBlank() || sourceUrl.isBlank()) return false
        if (!sourceUrl.startsWith("https://")) return false
        return try {
            writableDatabase.insert("knowledge_notes", null, ContentValues().apply {
                put("title", title.trim().take(160))
                put("body", body.trim().take(1600))
                put("source_url", sourceUrl.trim().take(600))
                put("at", System.currentTimeMillis())
            }) != -1L
        } catch (e: Exception) { Log.w(TAG, "rememberResearch failed", e); false }
    }

    fun researchNotes(): List<Triple<Long, String, String>> {
        val out = ArrayList<Triple<Long, String, String>>()
        try {
            readableDatabase.rawQuery(
                "SELECT id, title, body || char(10) || source_url FROM knowledge_notes ORDER BY at DESC LIMIT 100", null
            ).use { c -> while (c.moveToNext()) out.add(Triple(c.getLong(0), c.getString(1), c.getString(2))) }
        } catch (e: Exception) { Log.w(TAG, "researchNotes failed", e) }
        return out
    }

    fun deleteResearchNote(id: Long) {
        try { writableDatabase.delete("knowledge_notes", "id = ?", arrayOf(id.toString())) }
        catch (e: Exception) { Log.w(TAG, "deleteResearchNote failed", e) }
    }

    /** Clear only learned preferences and owner-approved research notes; keep chat/facts/aliases. */
    fun clearLearnedMemory() {
        try {
            val db = writableDatabase
            val oldValues = ArrayList<String>()
            db.rawQuery("SELECT body FROM learned_preferences", null).use { c ->
                while (c.moveToNext()) oldValues.add(c.getString(0))
            }
            oldValues.forEach { redactLearnedTextFromTurns(it) }
            db.delete("learned_preferences", null, null)
            db.delete("knowledge_notes", null, null)
        } catch (e: Exception) { Log.w(TAG, "clearLearnedMemory failed", e) }
    }

    fun learnedPreferencesBlock(limit: Int = 20): String {
        val out = StringBuilder()
        try {
            readableDatabase.rawQuery(
                "SELECT body FROM learned_preferences ORDER BY at DESC LIMIT ?",
                arrayOf(limit.coerceIn(1, 30).toString())
            ).use { c ->
                while (c.moveToNext()) {
                    if (out.isNotEmpty()) out.append("; ")
                    out.append(c.getString(0))
                }
            }
        } catch (e: Exception) {
            Log.w(TAG, "learnedPreferencesBlock failed", e)
        }
        return out.toString()
    }

    fun factsBlock(): String {
        val builder = StringBuilder()
        try {
            readableDatabase.rawQuery("SELECT name, body FROM facts ORDER BY at DESC LIMIT 20", null).use { c ->
                while (c.moveToNext()) {
                    if (builder.isNotEmpty()) builder.append("; ")
                    builder.append(c.getString(0)).append(" = ").append(c.getString(1))
                }
            }
        } catch (e: Exception) {
            Log.w(TAG, "factsBlock failed", e)
        }
        return builder.toString()
    }

    fun rememberAlias(name: String, target: String) {
        if (name.isBlank() || target.isBlank()) return
        try {
            writableDatabase.insertWithOnConflict("aliases", null, ContentValues().apply {
                put("name", name.trim().lowercase())
                put("target", target.trim())
                put("at", System.currentTimeMillis())
            }, SQLiteDatabase.CONFLICT_REPLACE)
        } catch (e: Exception) {
            Log.w(TAG, "rememberAlias failed", e)
        }
    }

    fun aliasFor(name: String): String {
        if (name.isBlank()) return ""
        try {
            readableDatabase.rawQuery("SELECT target FROM aliases WHERE name = ?", arrayOf(name.trim().lowercase())).use { c ->
                if (c.moveToFirst()) return c.getString(0).orEmpty()
            }
        } catch (e: Exception) {
            Log.w(TAG, "aliasFor failed", e)
        }
        return ""
    }

    fun turnCount(): Int {
        try {
            readableDatabase.rawQuery("SELECT COUNT(*) FROM turns", null).use { c ->
                if (c.moveToFirst()) return c.getInt(0)
            }
        } catch (e: Exception) {
            Log.w(TAG, "turnCount failed", e)
        }
        return 0
    }

    fun clearTurns() {
        try {
            writableDatabase.delete("turns", null, null)
        } catch (e: Exception) {
            Log.w(TAG, "clearTurns failed", e)
        }
    }

    fun clearAll() {
        try {
            val db = writableDatabase
            db.delete("turns", null, null)
            db.delete("facts", null, null)
            db.delete("aliases", null, null)
            db.delete("learned_preferences", null, null)
            db.delete("knowledge_notes", null, null)
        } catch (e: Exception) {
            Log.w(TAG, "clearAll failed", e)
        }
    }

    companion object {
        private const val TAG = "NexaMemory"
        private const val DB = "nexa-memory.db"
        private const val MAX_TURNS = 400
        const val CONTEXT_TURNS = 8

        @Volatile private var instance: NexaMemory? = null

        fun get(context: Context): NexaMemory = instance ?: synchronized(this) {
            instance ?: NexaMemory(context).also { memory ->
                // Seed the requested feature wishlist once so it appears in Saved by NEXA
                // and remains editable/deletable with the other local facts.
                if (memory.fact("app_feature_preferences").isBlank()) {
                    memory.rememberFact(
                        "app_feature_preferences",
                        "Rich text, images, drawing, voice notes, categories/tags, search, passkey, local backup, Markdown, and custom layouts."
                    )
                }
                instance = memory
            }
        }
    }
}
