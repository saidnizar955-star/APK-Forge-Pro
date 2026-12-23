package com.apkforge.pro.core

import java.io.File
import java.security.MessageDigest
import java.util.zip.ZipFile

/** Shared, evidence-first workspace for web research and acquired artifacts. */
object AiWebWorkspace {
    data class Artifact(
        val path: String,
        val size: Long,
        val sha256: String,
        val extension: String,
        val safe: Boolean,
        val notes: String
    )

    fun report(base: File): String {
        val dir = File(base, ".forge/downloads")
        if (!dir.isDirectory) return "ARTIFACTS=0"
        val items = dir.listFiles()?.filter { it.isFile && !it.name.endsWith(".part") } ?: emptyList()
        if (items.isEmpty()) return "ARTIFACTS=0"
        return buildString {
            appendLine("ARTIFACTS=${items.size}")
            items.sortedByDescending { it.lastModified() }.take(50).forEach { f ->
                val a = inspect(base, f)
                appendLine("- ${a.path} | ${a.size} bytes | ${a.extension.ifBlank { "bin" }} | SHA256=${a.sha256.take(16)}… | ${a.notes}")
            }
        }
    }

    fun inspect(base: File, file: File): Artifact {
        val rel = file.relativeTo(base).path.replace('\\','/')
        val sha = sha256(file)
        val ext = file.extension.lowercase()
        val zipSafe = if (ext in setOf("zip", "jar", "aar", "apk")) inspectZip(file) else "non-archive"
        val safe = !zipSafe.startsWith("UNSAFE")
        return Artifact(rel, file.length(), sha, ext, safe, zipSafe)
    }

    /** Never executes an artifact. Only checks archive structure and suspicious paths. */
    private fun inspectZip(file: File): String = runCatching {
        ZipFile(file).use { zip ->
            var count = 0
            var suspicious = 0
            zip.entries().asSequence().forEach { e ->
                count++
                val n = e.name.replace('\\','/')
                if (n.startsWith("/") || n.contains("../") || Regex("^[A-Za-z]:").containsMatchIn(n)) suspicious++
                if (count > 10000) throw IllegalArgumentException("archive has too many entries")
            }
            if (suspicious > 0) "UNSAFE archive paths=$suspicious" else "archive entries=$count; inert/not executed"
        }
    }.getOrElse { "UNSAFE archive read failed: ${it.message}" }

    private fun sha256(file: File): String {
        val md = MessageDigest.getInstance("SHA-256")
        file.inputStream().use { input ->
            val buf = ByteArray(32 * 1024)
            while (true) { val n = input.read(buf); if (n < 0) break; md.update(buf, 0, n) }
        }
        return md.digest().joinToString("") { "%02x".format(it) }
    }
}
