package com.sameer.jarviswake.core

import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper

/** Small on-device conversation store. Data stays in the app's private database. */
class JarvisMemory(context: Context) : SQLiteOpenHelper(
    context.applicationContext, "jarvis_memory.db", null, 1
) {
    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL("CREATE TABLE conversations (id INTEGER PRIMARY KEY AUTOINCREMENT, role TEXT NOT NULL, message TEXT NOT NULL, created_at INTEGER NOT NULL)")
        db.execSQL("CREATE INDEX idx_conversations_created ON conversations(created_at DESC)")
    }

    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) = Unit

    @Synchronized
    fun save(role: String, message: String) {
        val clean = message.trim().take(12000)
        if (clean.isEmpty()) return
        val values = ContentValues().apply {
            put("role", role)
            put("message", clean)
            put("created_at", System.currentTimeMillis())
        }
        writableDatabase.insert("conversations", null, values)
        // Keep a bounded history so the database cannot grow without limit.
        writableDatabase.execSQL("DELETE FROM conversations WHERE id NOT IN (SELECT id FROM conversations ORDER BY id DESC LIMIT 500)")
    }

    @Synchronized
    fun recent(limit: Int = 8): List<Pair<String, String>> {
        val result = mutableListOf<Pair<String, String>>()
        readableDatabase.rawQuery(
            "SELECT role, message FROM conversations ORDER BY id DESC LIMIT ?",
            arrayOf(limit.coerceIn(1, 30).toString())
        ).use { cursor ->
            while (cursor.moveToNext()) result.add(cursor.getString(0) to cursor.getString(1))
        }
        return result.asReversed()
    }

    @Synchronized
    fun clear() {
        writableDatabase.delete("conversations", null, null)
    }
}
