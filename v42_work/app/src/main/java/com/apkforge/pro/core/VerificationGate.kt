package com.apkforge.pro.core

import java.io.File
import java.security.MessageDigest

/** Evidence-based final gate. AI opinions never count as proof of success. */
object VerificationGate {
    data class Result(
        val passed: Boolean,
        val lines: List<String>,
        val artifact: File? = null
    ) {
        fun toText(): String = lines.joinToString("\n")
    }

    fun run(
        project: File,
        buildApk: ((String) -> File?)?,
        validateApk: ((File) -> String)?,
        log: (String) -> Unit,
        taskLabel: String = "mission"
    ): Result {
        val lines = mutableListOf<String>()
        var passed = true
        fun pass(s: String) { lines += "PASS $s"; log("VERIFY: PASS $s") }
        fun fail(s: String) { lines += "FAIL $s"; log("VERIFY: FAIL $s"); passed = false }
        fun warn(s: String) { lines += "WARN $s"; log("VERIFY: WARN $s") }

        if (!project.exists() || !project.isDirectory) {
            fail("Project directory is missing: ${project.absolutePath}")
            return Result(false, lines)
        }

        val manifest = File(project, "AndroidManifest.xml")
        if (manifest.exists() && manifest.length() > 0L) pass("Manifest exists and is non-empty")
        else fail("AndroidManifest.xml is missing or empty")

        val files = project.walkTopDown().filter { it.isFile }.toList()
        if (files.isEmpty()) fail("Project contains no files") else pass("Project contains ${files.size} files")

        val suspicious = files.filter { it.length() <= 0L && it.extension.lowercase() in setOf("smali", "xml", "json", "kt", "java") }
        if (suspicious.isEmpty()) pass("No empty source files detected")
        else fail("Empty source files: ${suspicious.take(8).joinToString { it.relativeTo(project).path }}")

        val conflictFiles = files.filter { file ->
            runCatching {
                if (file.length() > 2_000_000L) false else {
                    val text = file.readText(Charsets.UTF_8)
                    text.contains("<<<<<<<") || text.contains("=======") || text.contains(">>>>>>>")
                }
            }.getOrDefault(false)
        }
        if (conflictFiles.isEmpty()) pass("No unresolved merge-conflict markers")
        else fail("Unresolved conflict markers in ${conflictFiles.take(5).joinToString { it.relativeTo(project).path }}")

        val dexCount = files.count { it.extension.equals("dex", true) }
        val smaliCount = files.count { it.extension.equals("smali", true) }
        if (dexCount > 0 || smaliCount > 0) pass("Code payload present (DEX=$dexCount, Smali=$smaliCount)")
        else warn("No DEX or Smali found; this may not be a decoded APK project")

        if (buildApk == null) {
            fail("Build callback is unavailable; executable verification cannot be proven")
            return Result(false, lines)
        }
        if (validateApk == null) {
            fail("APK validation callback is unavailable")
            return Result(false, lines)
        }

        log("VERIFY: building artifact for evidence")
        val artifact = runCatching { buildApk("${safeName(taskLabel)}_verified") }.getOrElse {
            fail("Build threw ${it.javaClass.simpleName}: ${it.message ?: "unknown error"}")
            return Result(false, lines)
        }
        if (artifact == null || !artifact.exists() || artifact.length() == 0L) {
            fail("Build did not produce a non-empty APK")
            return Result(false, lines)
        }
        pass("Build produced ${artifact.name} (${artifact.length()} bytes)")

        val validation = runCatching { validateApk(artifact) }.getOrElse {
            fail("APK validation threw ${it.javaClass.simpleName}: ${it.message ?: "unknown error"}")
            return Result(false, lines, artifact)
        }
        val validationLines = validation.lines().map { it.trim() }.filter { it.isNotBlank() }
        if (validationLines.isEmpty()) {
            fail("APK validator returned no evidence")
        } else {
            validationLines.take(100).forEach { lines += "EVIDENCE $it" }

            val hasZipPass = validationLines.any {
                it.startsWith("PASS Valid ZIP archive", ignoreCase = true)
            }
            val hasManifestPass = validationLines.any {
                it.startsWith("PASS AndroidManifest.xml found", ignoreCase = true)
            }
            val hasDexPass = validationLines.any {
                it.startsWith("PASS DEX files:", ignoreCase = true)
            }
            val failures = validationLines.count { it.startsWith("FAIL", ignoreCase = true) }

            if (failures > 0) fail("APK validator reported $failures failure(s)")
            else pass("APK validator reported no FAIL entries")

            if (hasZipPass) pass("APK ZIP structure verified")
            else fail("APK ZIP structure was not positively verified")

            if (hasManifestPass) pass("APK manifest was positively verified")
            else fail("APK manifest was not positively verified")

            if (hasDexPass) pass("APK DEX payload was positively verified")
            else fail("APK DEX payload was not positively verified")
        }

        val sha = sha256(artifact)
        if (sha != null) {
            pass("Artifact SHA-256 recorded: $sha")
            writeEvidence(project, taskLabel, artifact, sha, lines)
        } else {
            warn("Could not calculate artifact SHA-256")
        }
        return Result(passed, lines, artifact)
    }

    private fun writeEvidence(
        project: File,
        taskLabel: String,
        artifact: File,
        sha: String,
        lines: List<String>
    ) {
        runCatching {
            val out = File(project, "output")
            out.mkdirs()
            val name = "verification_${safeName(taskLabel)}.txt"
            File(out, name).writeText(
                buildString {
                    appendLine("APK FORGE PRO — VERIFICATION EVIDENCE")
                    appendLine("TASK=$taskLabel")
                    appendLine("TIMESTAMP=${System.currentTimeMillis()}")
                    appendLine("ARTIFACT=${artifact.absolutePath}")
                    appendLine("SIZE=${artifact.length()}")
                    appendLine("SHA256=$sha")
                    appendLine("STATUS=${if (lines.none { it.startsWith("FAIL") }) "PASS" else "FAIL"}")
                    appendLine()
                    lines.forEach(::appendLine)
                },
                Charsets.UTF_8
            )
        }
    }

    private fun safeName(value: String): String = value.replace(Regex("[^A-Za-z0-9._-]"), "_").take(48).ifBlank { "mission" }

    private fun sha256(file: File): String? = runCatching {
        val md = MessageDigest.getInstance("SHA-256")
        file.inputStream().use { input ->
            val buffer = ByteArray(16 * 1024)
            while (true) {
                val n = input.read(buffer)
                if (n <= 0) break
                md.update(buffer, 0, n)
            }
        }
        md.digest().joinToString("") { "%02x".format(it) }
    }.getOrNull()
}
