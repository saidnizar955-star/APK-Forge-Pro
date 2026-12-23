package com.apkforge.pro.core

import java.io.File

/**
 * Offline, no-key AI companion. This is intentionally deterministic: it does not claim to be
 * a neural model. It turns common APK Forge requests into useful project-aware actions using
 * the same local analysis/tooling already shipped with the app.
 */
object LocalAi {
    const val PROVIDER = "local"
    const val MODEL = "APK Forge Local Brain"
    const val LABEL = "Local AI · No API Key"

    fun ask(question: String, context: String = "", projectRoot: File? = null): String {
        require(question.isNotBlank()) { "Enter a question" }
        val q = question.trim()
        val lower = q.lowercase()
        val root = projectRoot

        return buildString {
            appendLine("LOCAL AI")
            appendLine("Offline · no API key · project-aware")
            appendLine()
            when {
                root != null && (lower.contains("health") || lower.contains("صحة") || lower.contains("status")) -> {
                    val h = AiMission.health(root)
                    appendLine("Project health: ${h.score}/100")
                    appendLine("Files=${h.files}, Smali=${h.smali}, XML=${h.xml}, Native=${h.native}")
                    appendLine("Manifest=${h.manifestPresent}, apktool.yml=${h.apktoolPresent}")
                    h.suspicious.take(8).forEach { appendLine("⚠ $it") }
                    appendLine()
                    appendLine("Next: use Mission Planner or launch an Agent mission with a specific goal.")
                }
                root != null && (lower.contains("plan") || lower.contains("خطة")) -> {
                    appendLine("Mission plan:")
                    AiMission.plan(root, q.removePrefix("plan").removePrefix("خطة").trim().ifBlank { "Analyze and improve this APK project" })
                        .forEachIndexed { i, s -> appendLine("${i + 1}. ${s.title} — ${s.detail}") }
                }
                lower.contains("manifest") || lower.contains("permission") || lower.contains("صلاح") -> {
                    val manifest = context.ifBlank { "No manifest context is attached. Open the Manifest source first." }
                    appendLine("Manifest-focused review:")
                    appendLine("• Inspect package, components and permissions first.")
                    appendLine("• Verify exported components and intent filters.")
                    appendLine("• Avoid changing permissions without understanding callers and platform behavior.")
                    appendLine()
                    appendLine(manifest.take(5000))
                }
                lower.contains("smali") || lower.contains("class") || lower.contains("method") -> {
                    appendLine("Smali workflow:")
                    appendLine("1. Search for the class/method or a distinctive string.")
                    appendLine("2. Read the surrounding method and its invoke-* references.")
                    appendLine("3. Make the smallest reversible patch.")
                    appendLine("4. Verify the changed text, then build/validate.")
                    if (context.isNotBlank()) {
                        appendLine()
                        appendLine("Attached context:")
                        appendLine(context.take(5000))
                    }
                }
                lower.contains("build") || lower.contains("compile") || lower.contains("بناء") -> {
                    appendLine("Build workflow:")
                    appendLine("• Preflight project health.")
                    appendLine("• Create a checkpoint before multi-file changes.")
                    appendLine("• Build the APK.")
                    appendLine("• Validate the output and inspect the first error if the build fails.")
                }
                else -> {
                    appendLine("I am running in Local AI mode, so there is no remote model or API key.")
                    appendLine("I can still analyze the project with APK Forge's offline tools.")
                    appendLine()
                    appendLine("Try: 'project health', 'create a plan for …', 'analyze manifest', 'find this Smali method', or 'build the project'.")
                    if (context.isNotBlank()) {
                        appendLine()
                        appendLine("Context received (${context.length} chars).")
                    }
                }
            }
        }.trimEnd()
    }
}
