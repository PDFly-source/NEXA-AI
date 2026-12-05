package __PACKAGE__;

import android.content.ContentValues;
import android.content.Context;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;
import android.database.sqlite.SQLiteOpenHelper;
import android.util.Log;

import java.util.ArrayList;
import java.util.List;

/**
 * NEXA's on-device memory: conversation turns, owner facts and contact aliases.
 *
 * Everything stays in one SQLite file inside the app's private storage. Nothing here is
 * uploaded anywhere, and no contact number is ever sent to a model: aliases are resolved
 * on the phone, at the moment an action runs.
 *
 * The database is the reason a cold "Hey NEXA" can answer "what did I ask you before"
 * without a WebView, and the reason a reply can carry the last few turns as context.
 */
public final class NexaMemory extends SQLiteOpenHelper {

    private static final String TAG = "NexaMemory";
    private static final String DB_NAME = "nexa-memory.db";
    private static final int DB_VERSION = 1;

    /** Turns are cheap; keeping a bounded window keeps the file small on a phone. */
    private static final int MAX_TURNS = 400;
    /** How much history is handed to the model as context. */
    public static final int CONTEXT_TURNS = 8;

    private static volatile NexaMemory instance;

    public static NexaMemory get(Context ctx) {
        if (ctx == null) return null;
        NexaMemory local = instance;
        if (local == null) {
            synchronized (NexaMemory.class) {
                local = instance;
                if (local == null) {
                    local = new NexaMemory(ctx.getApplicationContext());
                    instance = local;
                }
            }
        }
        return local;
    }

    private NexaMemory(Context ctx) {
        super(ctx, DB_NAME, null, DB_VERSION);
    }

    @Override
    public void onCreate(SQLiteDatabase db) {
        db.execSQL("CREATE TABLE IF NOT EXISTS turns ("
            + "id INTEGER PRIMARY KEY AUTOINCREMENT,"
            + "role TEXT NOT NULL,"
            + "body TEXT NOT NULL,"
            + "at INTEGER NOT NULL)");
        db.execSQL("CREATE TABLE IF NOT EXISTS facts ("
            + "name TEXT PRIMARY KEY,"
            + "body TEXT NOT NULL,"
            + "at INTEGER NOT NULL)");
        db.execSQL("CREATE TABLE IF NOT EXISTS aliases ("
            + "name TEXT PRIMARY KEY,"
            + "target TEXT NOT NULL,"
            + "at INTEGER NOT NULL)");
        db.execSQL("CREATE INDEX IF NOT EXISTS turns_at ON turns (at)");
    }

    @Override
    public void onUpgrade(SQLiteDatabase db, int oldVersion, int newVersion) {
        // Only additive migrations exist so far; a fresh table is always safe to create.
        onCreate(db);
    }

    // ------------------------------------------------------------------ turns

    /** Stores one turn. Roles are "owner" and "nexa"; anything else is ignored. */
    public void addTurn(String role, String body) {
        if (role == null || body == null) return;
        String text = body.trim();
        if (text.isEmpty()) return;
        if (text.length() > 2000) text = text.substring(0, 2000);
        try {
            SQLiteDatabase db = getWritableDatabase();
            ContentValues values = new ContentValues();
            values.put("role", role);
            values.put("body", text);
            values.put("at", System.currentTimeMillis());
            db.insert("turns", null, values);
            db.execSQL("DELETE FROM turns WHERE id NOT IN "
                + "(SELECT id FROM turns ORDER BY id DESC LIMIT " + MAX_TURNS + ")");
        } catch (Exception e) {
            Log.w(TAG, "addTurn failed: " + e);
        }
    }

    /** Oldest-first list of {role, body} pairs, newest `limit` turns. */
    public List<String[]> recentTurns(int limit) {
        List<String[]> out = new ArrayList<>();
        int want = limit <= 0 ? CONTEXT_TURNS : limit;
        Cursor cursor = null;
        try {
            cursor = getReadableDatabase().rawQuery(
                "SELECT role, body FROM turns ORDER BY id DESC LIMIT " + want, null);
            while (cursor.moveToNext()) {
                out.add(0, new String[] { cursor.getString(0), cursor.getString(1) });
            }
        } catch (Exception e) {
            Log.w(TAG, "recentTurns failed: " + e);
        } finally {
            if (cursor != null) try { cursor.close(); } catch (Exception ignored) {}
        }
        return out;
    }

    /**
     * A compact context block for the model: the last few turns plus the owner's saved
     * facts. Returns "" when the memory is still empty, so a first run sends nothing.
     */
    public String contextBlock(int limit) {
        StringBuilder builder = new StringBuilder();
        List<String[]> turns = recentTurns(limit);
        for (String[] turn : turns) {
            String who = "owner".equals(turn[0]) ? "Owner" : "NEXA";
            if (builder.length() > 0) builder.append('\n');
            builder.append(who).append(": ").append(turn[1]);
        }
        String facts = factsBlock();
        if (!facts.isEmpty()) {
            if (builder.length() > 0) builder.append('\n');
            builder.append("Saved facts: ").append(facts);
        }
        return builder.toString();
    }

    public int turnCount() {
        Cursor cursor = null;
        try {
            cursor = getReadableDatabase().rawQuery("SELECT COUNT(*) FROM turns", null);
            if (cursor.moveToFirst()) return cursor.getInt(0);
        } catch (Exception e) {
            Log.w(TAG, "turnCount failed: " + e);
        } finally {
            if (cursor != null) try { cursor.close(); } catch (Exception ignored) {}
        }
        return 0;
    }

    // ------------------------------------------------------------------ facts

    public void rememberFact(String name, String body) {
        if (name == null || name.trim().isEmpty()) return;
        if (body == null) body = "";
        try {
            SQLiteDatabase db = getWritableDatabase();
            ContentValues values = new ContentValues();
            values.put("name", name.trim().toLowerCase(java.util.Locale.US));
            values.put("body", body.trim());
            values.put("at", System.currentTimeMillis());
            db.insertWithOnConflict("facts", null, values, SQLiteDatabase.CONFLICT_REPLACE);
        } catch (Exception e) {
            Log.w(TAG, "rememberFact failed: " + e);
        }
    }

    public String fact(String name) {
        if (name == null) return "";
        Cursor cursor = null;
        try {
            cursor = getReadableDatabase().rawQuery(
                "SELECT body FROM facts WHERE name = ?",
                new String[] { name.trim().toLowerCase(java.util.Locale.US) });
            if (cursor.moveToFirst()) return cursor.getString(0);
        } catch (Exception e) {
            Log.w(TAG, "fact failed: " + e);
        } finally {
            if (cursor != null) try { cursor.close(); } catch (Exception ignored) {}
        }
        return "";
    }

    public String factsBlock() {
        StringBuilder builder = new StringBuilder();
        Cursor cursor = null;
        try {
            cursor = getReadableDatabase().rawQuery(
                "SELECT name, body FROM facts ORDER BY at DESC LIMIT 20", null);
            while (cursor.moveToNext()) {
                if (builder.length() > 0) builder.append("; ");
                builder.append(cursor.getString(0)).append(" = ").append(cursor.getString(1));
            }
        } catch (Exception e) {
            Log.w(TAG, "factsBlock failed: " + e);
        } finally {
            if (cursor != null) try { cursor.close(); } catch (Exception ignored) {}
        }
        return builder.toString();
    }

    // ------------------------------------------------------------------ aliases

    /** "Maa" -> a number the owner typed once, so a call never needs the digits again. */
    public void rememberAlias(String name, String target) {
        if (name == null || name.trim().isEmpty()) return;
        if (target == null || target.trim().isEmpty()) return;
        try {
            SQLiteDatabase db = getWritableDatabase();
            ContentValues values = new ContentValues();
            values.put("name", name.trim().toLowerCase(java.util.Locale.US));
            values.put("target", target.trim());
            values.put("at", System.currentTimeMillis());
            db.insertWithOnConflict("aliases", null, values, SQLiteDatabase.CONFLICT_REPLACE);
        } catch (Exception e) {
            Log.w(TAG, "rememberAlias failed: " + e);
        }
    }

    public String aliasFor(String name) {
        if (name == null) return "";
        Cursor cursor = null;
        try {
            cursor = getReadableDatabase().rawQuery(
                "SELECT target FROM aliases WHERE name = ?",
                new String[] { name.trim().toLowerCase(java.util.Locale.US) });
            if (cursor.moveToFirst()) return cursor.getString(0);
        } catch (Exception e) {
            Log.w(TAG, "aliasFor failed: " + e);
        } finally {
            if (cursor != null) try { cursor.close(); } catch (Exception ignored) {}
        }
        return "";
    }

    // ------------------------------------------------------------------ housekeeping

    /** Wipes the conversation window but keeps saved facts and aliases. */
    public void clearTurns() {
        try {
            getWritableDatabase().delete("turns", null, null);
        } catch (Exception e) {
            Log.w(TAG, "clearTurns failed: " + e);
        }
    }

    /** Wipes everything the owner asked to forget. */
    public void clearAll() {
        try {
            SQLiteDatabase db = getWritableDatabase();
            db.delete("turns", null, null);
            db.delete("facts", null, null);
            db.delete("aliases", null, null);
        } catch (Exception e) {
            Log.w(TAG, "clearAll failed: " + e);
        }
    }

    /** One-line status for the shell's diagnostics panel. */
    public String status() {
        Cursor cursor = null;
        int facts = 0, aliases = 0;
        try {
            SQLiteDatabase db = getReadableDatabase();
            cursor = db.rawQuery("SELECT COUNT(*) FROM facts", null);
            if (cursor.moveToFirst()) facts = cursor.getInt(0);
            cursor.close();
            cursor = db.rawQuery("SELECT COUNT(*) FROM aliases", null);
            if (cursor.moveToFirst()) aliases = cursor.getInt(0);
        } catch (Exception e) {
            Log.w(TAG, "status failed: " + e);
        } finally {
            if (cursor != null) try { cursor.close(); } catch (Exception ignored) {}
        }
        return turnCount() + " turns, " + facts + " facts, " + aliases + " contacts";
    }
}
