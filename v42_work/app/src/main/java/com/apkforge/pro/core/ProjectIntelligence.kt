package com.apkforge.pro.core

import java.io.File

/**
 * Deterministic offline project-intelligence layer used before an AI agent edits files.
 * It ranks likely target files, extracts symbols/dependencies, and highlights risk.
 * No network and no file mutation.
 */
object ProjectIntelligence {
    data class Candidate(val path: String, val score: Int, val reasons: List<String>)

    fun inspect(root: File, mission: String): String {
        if (!root.isDirectory) return "PROJECT INTELLIGENCE: project directory unavailable"
        val tokens = tokenize(mission)
        val files = root.walkTopDown()
            .filter { it.isFile && !it.path.contains("/.gradle/") && !it.path.contains("/build/") }
            .take(2500)
            .toList()

        val candidates = files.mapNotNull { file ->
            val rel = runCatching { file.relativeTo(root).path.replace('\\', '/') }.getOrNull() ?: return@mapNotNull null
            if (file.length() > 2_000_000L) return@mapNotNull null
            val nameText = rel.lowercase()
            val content = if (file.extension.lowercase() in setOf("kt", "java", "xml", "smali", "gradle", "kts", "properties")) {
                runCatching { file.readText().take(120_000).lowercase() }.getOrDefault("")
            } else ""
            var score = 0
            val reasons = mutableListOf<String>()
            tokens.forEach { token ->
                if (nameText.contains(token)) { score += 8; reasons += "name:$token" }
                if (content.contains(token)) { score += 3; reasons += "content:$token" }
            }
            when (file.extension.lowercase()) {
                "kt", "java", "smali" -> if (tokens.any { it in setOf("screen", "ui", "login", "activity", "service", "agent", "api", "build") }) score += 2
                "xml" -> if (tokens.any { it in setOf("ui", "screen", "manifest", "permission") }) score += 2
                "gradle", "kts" -> if (tokens.any { it in setOf("dependency", "library", "firebase", "api", "build") }) score += 4
            }
            if (score == 0) null else Candidate(rel, score, reasons.distinct().take(8))
        }.sortedByDescending { it.score }.take(20)

        val manifest = File(root, "AndroidManifest.xml")
        val manifestSummary = if (manifest.isFile) {
            val text = runCatching { manifest.readText() }.getOrDefault("")
            val activities = Regex("android:name\\s*=\\s*\"([^\"]+)\"").findAll(text).map { it.groupValues[1] }.distinct().take(20).toList()
            "manifest=present components=${activities.size} names=${activities.joinToString(", ")}"
        } else "manifest=missing"

        val dependencyFiles = files.filter { it.name == "build.gradle" || it.name == "build.gradle.kts" || it.name == "libs.versions.toml" }
        val deps = dependencyFiles.flatMap { f ->
            Regex("(?:implementation|api|kapt|compileOnly|runtimeOnly)\\s*\\(?\\s*[\"']([^\"']+)[\"']").findAll(runCatching { f.readText() }.getOrDefault(""))
                .map { it.groupValues[1] }.toList()
        }.distinct().take(30)

        val graph = ProjectGraph.analyze(root)
        val risky = mutableListOf<String>()
        if (graph.nodes.isEmpty()) risky += "Architecture graph has no nodes"
        if (!manifest.isFile) risky += "Missing AndroidManifest.xml"
        if (files.any { it.length() > 8_000_000L }) risky += "Large files may make broad edits expensive"
        if (candidates.isEmpty()) risky += "No high-confidence target file found; require lead inspection before editing"

        return buildString {
            appendLine("PROJECT INTELLIGENCE (offline, read-only)")
            appendLine("TOKENS: ${tokens.take(20).joinToString(", ")}")
            appendLine("$manifestSummary")
            appendLine("GRAPH: ${graph.summary}")
            appendLine("DEPENDENCIES: ${if (deps.isEmpty()) "none detected" else deps.joinToString(", ")}")
            appendLine("TOP TARGET CANDIDATES:")
            candidates.forEach { appendLine("- ${it.path} | score=${it.score} | ${it.reasons.joinToString(" ")}") }
            appendLine("RISKS:")
            if (risky.isEmpty()) appendLine("- none detected by deterministic preflight") else risky.forEach { appendLine("- $it") }
            appendLine("RULE: candidates are hypotheses; the execution lead must inspect the file before editing.")
        }.take(24_000)
    }

    private fun tokenize(text: String): List<String> = Regex("[A-Za-z0-9_]{3,}|[\\p{L}]{4,}")
        .findAll(text.lowercase())
        .map { it.value }
        .filterNot { it in STOP }
        .distinct()
        .take(40)
        .toList()

    private val STOP = setOf(
        "the", "and", "with", "from", "that", "this", "make", "create", "add", "into", "for", "then",
        "على", "من", "إلى", "الى", "هذا", "هذه", "ثم", "مع", "في", "أن", "او", "أو", "اجعل", "قم"
    )
}
