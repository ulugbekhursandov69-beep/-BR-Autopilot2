package com.brautopilot.app.core.localai

import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import com.brautopilot.app.core.model.AgentCommand
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

data class LocalExperience(
    val id: Long,
    val goal: String,
    val observation: String,
    val action: String,
    val outcome: String,
    val createdAtMs: Long
)

class LocalExperienceStore(context: Context) : SQLiteOpenHelper(context, "local_agent_memory.db", null, 1) {
    private val json = Json { encodeDefaults = true }

    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL(
            """CREATE TABLE experiences (
                id INTEGER PRIMARY KEY AUTOINCREMENT,
                goal TEXT NOT NULL,
                observation TEXT NOT NULL,
                action_json TEXT NOT NULL,
                outcome TEXT NOT NULL,
                frame_hash TEXT NOT NULL,
                duration_ms INTEGER NOT NULL,
                created_at_ms INTEGER NOT NULL
            )""".trimIndent()
        )
        db.execSQL("CREATE INDEX experiences_goal_time ON experiences(goal, created_at_ms DESC)")
    }

    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) = Unit

    @Synchronized
    fun record(goal: String, observation: String, command: AgentCommand?, outcome: String, frameHash: String, durationMs: Long) {
        val values = ContentValues().apply {
            put("goal", goal.take(300))
            put("observation", observation.take(600))
            put("action_json", command?.let { json.encodeToString(it) } ?: "null")
            put("outcome", outcome.take(300))
            put("frame_hash", frameHash.take(64))
            put("duration_ms", durationMs.coerceAtLeast(0))
            put("created_at_ms", System.currentTimeMillis())
        }
        writableDatabase.insert("experiences", null, values)
    }

    @Synchronized
    fun recent(goal: String, limit: Int = 6): List<String> {
        val result = mutableListOf<String>()
        readableDatabase.query(
            "experiences",
            arrayOf("observation", "action_json", "outcome"),
            "goal = ?",
            arrayOf(goal.take(300)),
            null, null, "created_at_ms DESC", limit.coerceIn(1, 12).toString()
        ).use { cursor ->
            while (cursor.moveToNext()) {
                result += "видел: ${cursor.getString(0)}; действие: ${cursor.getString(1)}; итог: ${cursor.getString(2)}"
            }
        }
        return result
    }

    @Synchronized
    fun stats(): Pair<Long, Long> {
        readableDatabase.rawQuery(
            "SELECT COUNT(*), SUM(CASE WHEN outcome LIKE 'success%' THEN 1 ELSE 0 END) FROM experiences",
            null
        ).use { cursor ->
            if (cursor.moveToFirst()) return cursor.getLong(0) to cursor.getLong(1)
        }
        return 0L to 0L
    }
}
