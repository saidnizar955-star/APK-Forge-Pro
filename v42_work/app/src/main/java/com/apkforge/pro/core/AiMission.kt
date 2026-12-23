package com.apkforge.pro.core

import java.io.File

/** Offline mission planner and project-health engine. No project data leaves the device. */
object AiMission {
    data class Health(
        val score: Int,
        val files: Int,
        val smali: Int,
        val xml: Int,
        val native: Int,
        val manifestPresent: Boolean,
        val apktoolPresent: Boolean,
        val suspicious: List<String>,
        val recommendations: List<String>
    )

    data class Step(val title: String, val detail: String, val readOnly: Boolean)

    data class Requirement(
        val id: String,
        val text: String,
        val verificationHint: String,
        val status: String = "OPEN"
    )

    data class MissionSpec(
        val goal: String,
        val requirements: List<Requirement>
    )

    /** Deterministically turns a free-form mission into a small, auditable checklist. */
    fun parseMission(goal: String): MissionSpec {
        val cleaned = goal.replace("\r", " ").replace("\n", " ").trim()
        val parts = cleaned.split(Regex("\\s*(?:;|\\.\\s+|\\s+and\\s+|\\s+ثم\\s+|\\s+و\\s+)\\s*"))
            .map { it.trim(' ', '.', ',', ';', ':', '-') }
            .filter { it.length >= 4 }
            .distinctBy { it.lowercase() }
            .take(12)
        val base = if (parts.isEmpty()) listOf(cleaned.take(240)) else parts
        val reqs = base.mapIndexed { i, text ->
            val hint = when {
                Regex("\\b(build|compile|assemble|بناء|ترجمة)\\b", RegexOption.IGNORE_CASE).containsMatchIn(text) -> "Build evidence and APK validation"
                Regex("\\b(test|verify|runtime|run|اختبار|تشغيل|تحقق)\\b", RegexOption.IGNORE_CASE).containsMatchIn(text) -> "Runtime/test evidence when available"
                Regex("\\b(add|create|implement|modify|fix|إضافة|إنشاء|تعديل|إصلاح)\\b", RegexOption.IGNORE_CASE).containsMatchIn(text) -> "Changed-file diff plus QA confirmation"
                else -> "Direct QA confirmation plus relevant project evidence"
            }
            Requirement("REQ-${i + 1}", text.take(300), hint)
        }
        return MissionSpec(cleaned.take(1000), reqs)
    }

    fun missionChecklist(spec: MissionSpec): String = buildString {
        appendLine("MISSION GOAL: ${spec.goal}")
        appendLine("REQUIREMENTS=${spec.requirements.size}")
        spec.requirements.forEach {
            appendLine("${it.id} [${it.status}] ${it.text}")
            appendLine("  VERIFY: ${it.verificationHint}")
        }
    }

    fun health(root: File): Health {
        var files = 0; var smali = 0; var xml = 0; var native = 0
        val suspicious = mutableListOf<String>()
        root.walkTopDown().filter { it.isFile }.forEach { f ->
            files++
            when (f.extension.lowercase()) { "smali" -> smali++; "xml" -> xml++; "so" -> native++ }
            val p = f.relativeTo(root).path.replace('\\','/')
            if (f.length() > 8_000_000L) suspicious += "Large file: $p (${f.length()} bytes)"
        }
        val manifest = File(root, "AndroidManifest.xml")
        val apktool = File(root, "apktool.yml")
        if (smali == 0) suspicious += "No Smali files detected"
        if (!manifest.isFile) suspicious += "AndroidManifest.xml is missing"
        if (!apktool.isFile) suspicious += "apktool.yml is missing"
        val rec = mutableListOf<String>()
        if (manifest.isFile) rec += "Run manifest/component audit before edits."
        if (smali > 0) rec += "Build a call graph around the target class before changing behavior."
        if (suspicious.isNotEmpty()) rec += "Resolve project warnings before a large multi-file patch."
        rec += "Create a checkpoint before risky changes."
        val deductions = suspicious.size * 8 + if (files == 0) 30 else 0
        return Health((100 - deductions).coerceIn(0, 100), files, smali, xml, native, manifest.isFile, apktool.isFile, suspicious.take(20), rec.distinct().take(8))
    }

    fun plan(root: File, goal: String): List<Step> {
        val h = health(root)
        val steps = mutableListOf<Step>()
        steps += Step("Understand", "Inspect project health, manifest and file layout for: ${goal.trim().take(180)}", true)
        steps += Step("Map", "Build an offline architecture/call graph and locate the smallest relevant code/resource surface.", true)
        if (h.suspicious.isNotEmpty()) steps += Step("Stabilize", "Review ${h.suspicious.size} detected warning(s) before behavior changes.", true)
        steps += Step("Checkpoint", "Create a rollback point before multi-file modifications.", false)
        steps += Step("Patch", "Apply the smallest exact edits and verify every changed file.", false)
        steps += Step("Build", "Build the modified project and capture diagnostics.", false)
        steps += Step("Validate", "Validate the generated APK and compare the result with the requested goal.", true)
        steps += Step("Report", "Summarize files changed, validation results and remaining risks.", true)
        return steps
    }

    fun graphQuery(root: File, query: String): String {
        val g = ProjectGraph.analyze(root)
        val q = query.trim().lowercase()
        val nodes = g.nodes.filter { q.isBlank() || it.label.lowercase().contains(q) || it.path.lowercase().contains(q) }.take(80)
        val ids = nodes.map { it.id }.toSet()
        val edges = g.edges.filter { it.from in ids || it.to in ids }.take(120)
        return buildString {
            appendLine("MATCH: ${if (q.isBlank()) "*" else query}")
            appendLine("NODES=${nodes.size} EDGES=${edges.size}")
            nodes.forEach { appendLine("NODE ${it.type} | ${it.label} | ${it.path}") }
            edges.forEach { appendLine("EDGE ${it.from} -> ${it.to} | ${it.kind}") }
            if (nodes.isEmpty()) appendLine("No matching graph nodes.")
        }
    }
}
