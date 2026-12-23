package com.apkforge.pro.core

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject

/** Lightweight local mission history. It stores metadata only, never API keys or prompt secrets. */
object AiRunStore {
    private const val PREFS = "apk_forge_ai_runs"
    private const val KEY = "history"
    data class Run(val id: Long, val preset: String, val mode: String, val task: String, val status: String, val edits: Int, val startedAt: Long, val durationMs: Long)

    fun load(context: Context): List<Run> = runCatching {
        val raw = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(KEY, "[]") ?: "[]"
        val a = JSONArray(raw)
        buildList {
            for (i in 0 until a.length()) {
                val o = a.getJSONObject(i)
                add(Run(o.optLong("id"), o.optString("preset"), o.optString("mode"), o.optString("task"), o.optString("status"), o.optInt("edits"), o.optLong("startedAt"), o.optLong("durationMs")))
            }
        }
    }.getOrDefault(emptyList())

    fun add(context: Context, run: Run) {
        val list = (load(context) + run).takeLast(30)
        val a = JSONArray()
        list.forEach { r -> a.put(JSONObject().apply {
            put("id", r.id); put("preset", r.preset); put("mode", r.mode); put("task", r.task.take(240)); put("status", r.status); put("edits", r.edits); put("startedAt", r.startedAt); put("durationMs", r.durationMs)
        }) }
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putString(KEY, a.toString()).apply()
    }

    fun clear(context: Context) { context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().remove(KEY).apply() }
}
