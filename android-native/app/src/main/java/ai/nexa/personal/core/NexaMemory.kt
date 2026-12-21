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
    SQLiteOpenHelper(context.applicationContext, DB, null, 2) {

    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL("CREATE TABLE IF NOT EXISTS turns (id INTEGER PRIMARY KEY AUTOINCREMENT, role TEXT NOT NULL, body TEXT NOT NULL, at INTEGER NOT NULL)")
        db.execSQL("CREATE TABLE IF NOT EXISTS facts (name TEXT PRIMARY KEY, body TEXT NOT NULL, at INTEGER NOT NULL)")
        db.execSQL("CREATE TABLE IF NOT EXISTS aliases (name TEXT PRIMARY KEY, target TEXT NOT NULL, at INTEGER NOT NULL)")
        db.execSQL("CREATE TABLE IF NOT EXISTS learned_preferences (name TEXT PRIMARY KEY, body TEXT NOT NULL, at INTEGER NOT NULL)")
    }

    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {
        // Additive, non-destructive migration: preserve existing turns, facts and aliases.
        onCreate(db)
    }

    /** Snapshot of owner-authored facts for the Saved by NEXA editor. */
    fun factsList(): List<Pair<String, String>> = readPairs("facts", "name", "body")

    /** Snapshot of learned preferences kept separately from explicit facts. */
    fun learnedPreferences(): List<Pair<String, String>> = readPairs("learned_preferences", "name", "body")

    private fun readPairs(table: String, key: String, value: String): List<Pair<String, String>> {
        val out = ArrayList<Pair<String, String>>()
        try {
            readableDatabase.rawQuery("SELECT $key, $value FROM $table ORDER BY at DESC", null).use { c ->
                while (c.moveToNext()) out.add(c.getString(0) to c.getString(1))
            }
        } catch (e: Exception) {
            Log.w(TAG, "readPairs failed for $table", e)
        }
        return out
    }

    fun updateFact(name: String, value: String): Boolean =
        updatePair("facts", name, value)

    fun deleteFact(name: String): Boolean = deletePair("facts", name)

    fun updateLearnedPreference(name: String, value: String): Boolean =
        updatePair("learned_preferences", name, value)

    fun deleteLearnedPreference(name: String): Boolean = deletePair("learned_preferences", name)

    fun rememberLearnedPreference(name: String, value: String): Boolean {
        if (name.isBlank() || value.isBlank()) return false
        return try {
            writableDatabase.insertWithOnConflict("learned_preferences", null, ContentValues().apply {
                put("name", name.trim().lowercase())
                put("body", value.trim())
                put("at", System.currentTimeMillis())
            }, SQLiteDatabase.CONFLICT_REPLACE) != -1L
        } catch (e: Exception) {
            Log.w(TAG, "rememberLearnedPreference failed", e)
            false
        }
    }

    private fun updatePair(table: String, name: String, value: String): Boolean {
        if (name.isBlank() || value.isBlank()) return false
        return try {
            writableDatabase.update(table, ContentValues().apply {
                put("body", value.trim())
                put("at", System.currentTimeMillis())
            }, "name = ?", arrayOf(name.trim().lowercase())) > 0
        } catch (e: Exception) {
            Log.w(TAG, "updatePair failed for $table", e)
            false
        }
    }

    private fun deletePair(table: String, name: String): Boolean {
        if (name.isBlank()) return false
        return try {
            writableDatabase.delete(table, "name = ?", arrayOf(name.trim().lowercase())) > 0
        } catch (e: Exception) {
            Log.w(TAG, "deletePair failed for $table", e)
            false
        }
    }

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
            instance ?: NexaMemory(context).also { instance = it }
        }
    }
}
