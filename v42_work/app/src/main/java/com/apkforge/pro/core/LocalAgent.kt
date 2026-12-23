package com.apkforge.pro.core

import java.io.File

/** Offline mission runner used when the user does not configure any API key. */
object LocalAgent {
    const val LABEL = "Local AI Agent"

    suspend fun run(
        project: File,
        task: String,
        backup: File,
        log: (String) -> Unit,
        stopped: () -> Boolean
    ): String = runInternal(project, task, backup, log, stopped, readOnly = false)

    /**
     * Strict discovery/review path. It never exposes write-capable tools, even if
     * the task text asks the local agent to edit the project.
     */
    suspend fun runReadOnly(
        project: File,
        task: String,
        backup: File,
        log: (String) -> Unit,
        stopped: () -> Boolean
    ): String = runInternal(project, task, backup, log, stopped, readOnly = true)

    private suspend fun runInternal(
        project: File,
        task: String,
        backup: File,
        log: (String) -> Unit,
        stopped: () -> Boolean,
        readOnly: Boolean
    ): String {
        require(project.isDirectory) { "Project is not ready" }
        val ctx = ToolContext(
            base = project,
            backupDir = backup,
            approve = { _, _, _ -> false },
            stopped = stopped
        )
        val lower = task.lowercase()
        log(if (readOnly) "LOCAL AI: read-only preflight" else "LOCAL AI: preflight")
        if (stopped()) return "Stopped before execution."

        val out = StringBuilder("LOCAL AI AGENT\nOffline · no API key\n\n")
        fun tool(name: String, args: Map<String, String> = emptyMap()): String {
            val t = AgentTools.all.firstOrNull { it.name == name } ?: return "Tool unavailable: $name"
            if (readOnly && !t.readOnly) return "Blocked in read-only mode: $name"
            log("LOCAL AI → ${t.name}")
            return kotlinx.coroutines.runBlocking { t.run(ctx, args) }
        }

        when {
            lower.contains("health") || lower.contains("صحة") || lower.contains("status") -> {
                out.append(tool("project_health"))
            }
            lower.contains("plan") || lower.contains("خطة") -> {
                out.appendLine(tool("project_health"))
                out.appendLine()
                out.appendLine("MISSION PLAN")
                out.append(tool("mission_plan", mapOf("goal" to task)))
            }
            lower.contains("manifest") || lower.contains("permission") || lower.contains("صلاح") -> {
                out.appendLine(tool("project_health"))
                out.appendLine("\nMANIFEST")
                out.append(tool("read_manifest"))
            }
            lower.contains("graph") || lower.contains("architecture") || lower.contains("بنية") -> {
                out.appendLine(tool("project_health"))
                out.appendLine("\nARCHITECTURE")
                out.append(tool("graph_query", mapOf("query" to "")))
            }
            lower.contains("find ") || lower.contains("search ") || lower.contains("ابحث") -> {
                val query = task.substringAfter("find ", task.substringAfter("search ", task.substringAfter("ابحث", ""))).trim()
                if (query.isBlank()) {
                    out.append("Give me a search term, e.g. 'find MainActivity'.")
                } else {
                    out.append(tool("search", mapOf("query" to query)))
                }
            }
            else -> {
                out.append(tool("project_health"))
                out.appendLine("\nI can execute offline project analysis without a key.")
                out.appendLine("Try: health, plan <goal>, analyze manifest, architecture graph, or find <term>.")
            }
        }
        log(if (readOnly) "LOCAL AI: read-only mission finished" else "LOCAL AI: mission finished")
        return out.toString().take(60_000)
    }
}
