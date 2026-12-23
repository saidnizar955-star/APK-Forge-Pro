package com.apkforge.pro.core

import android.content.Context
import org.json.JSONObject

/** Durable lifecycle journal for agent runs. It stores metadata/checkpoint paths only. */
object MissionJournal {
    private const val PREFS = "apk_forge_mission_journal"
    private const val KEY = "active"

    data class Entry(
        val id: Long,
        val task: String,
        val mode: String,
        val provider: String,
        val checkpoint: String,
        val phase: String,
        val status: String,
        val startedAt: Long,
        val updatedAt: Long
    )

    fun start(context: Context, task: String, mode: String, provider: String, checkpoint: String): Long {
        val id = System.currentTimeMillis()
        save(context, Entry(id, task.take(240), mode, provider, checkpoint, "STARTED", "RUNNING", id, id))
        return id
    }

    fun update(context: Context, phase: String) {
        val current = load(context) ?: return
        save(context, current.copy(phase = phase.take(80), updatedAt = System.currentTimeMillis()))
    }

    fun finish(context: Context, status: String) {
        val current = load(context) ?: return
        save(context, current.copy(status = status.take(40), updatedAt = System.currentTimeMillis()))
    }

    fun clear(context: Context) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().remove(KEY).apply()
    }

    fun load(context: Context): Entry? = runCatching {
        val raw = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(KEY, null) ?: return null
        val o = JSONObject(raw)
        Entry(o.optLong("id"), o.optString("task"), o.optString("mode"), o.optString("provider"), o.optString("checkpoint"), o.optString("phase"), o.optString("status"), o.optLong("startedAt"), o.optLong("updatedAt"))
    }.getOrNull()

    private fun save(context: Context, e: Entry) {
        val o = JSONObject().apply {
            put("id", e.id); put("task", e.task); put("mode", e.mode); put("provider", e.provider)
            put("checkpoint", e.checkpoint); put("phase", e.phase); put("status", e.status)
            put("startedAt", e.startedAt); put("updatedAt", e.updatedAt)
        }
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putString(KEY, o.toString()).apply()
    }
}
