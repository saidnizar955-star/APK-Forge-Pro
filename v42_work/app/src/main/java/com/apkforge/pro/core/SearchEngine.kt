package com.apkforge.pro.core

import java.io.File

object SearchEngine {

    private const val MAX_FILE = 10_000_000L

    private fun textFiles(root: File): Sequence<File> = root.walkTopDown()
        .filter { it.isFile && "." + it.extension.lowercase() in ApkAnalyzer.TEXT_EXTS && it.length() <= MAX_FILE }

    fun search(root: File, query: String, limit: Int = 2000): List<SearchHit> {
        val out = mutableListOf<SearchHit>()
        if (query.isEmpty() || !root.exists()) return out
        for (p in textFiles(root)) {
            val text = runCatching { Files2.decodeText(p.readBytes()) }.getOrNull() ?: continue
            text.lineSequence().forEachIndexed { idx, line ->
                if (out.size < limit && line.contains(query, ignoreCase = true)) {
                    out.add(SearchHit(p.absolutePath, idx + 1, line.take(500)))
                }
            }
            if (out.size >= limit) break
        }
        return out
    }

    data class ReplaceResult(val occurrences: Int, val files: Int, val failed: List<String>)

    /**
     * Case-sensitive literal replace. Binary files (including binary XML) are left untouched.
     * Each changed file is first copied to [backupDir] under its path relative to [root].
     */
    fun replace(
        root: File, old: String, new: String, backupDir: File,
        regex: Boolean = false, dryRun: Boolean = false
    ): ReplaceResult {
        // In regex mode [new] may use groups such as $1. An invalid pattern throws before any file changes.
        val pattern = Regex(if (regex) old else Regex.escape(old))
        var occurrences = 0
        var files = 0
        val failed = mutableListOf<String>()
        if (old.isEmpty() || !root.exists()) return ReplaceResult(0, 0, failed)
        val backups = backupDir.canonicalPath + File.separator
        for (p in textFiles(root).toList()) {
            if (p.canonicalPath.startsWith(backups)) continue
            try {
                val text = Files2.decodeText(p.readBytes()) ?: continue
                val count = pattern.findAll(text).count()
                if (count == 0) continue
                if (!dryRun) {
                    val changed = if (regex) pattern.replace(text, new) else text.replace(old, new)
                    p.copyTo(File(backupDir, p.relativeTo(root).path), overwrite = false)
                    p.writeText(changed, Charsets.UTF_8)
                }
                occurrences += count
                files++
            } catch (ex: Exception) {
                failed.add("${p.name}: ${ex.message}")
            }
        }
        return ReplaceResult(occurrences, files, failed)
    }

    /** Copies the originals saved by [replace] back over [root]. Returns the number of files restored. */
    fun restore(backupDir: File, root: File): Int {
        val saved = backupDir.walkTopDown().filter { it.isFile }.toList()
        saved.forEach { it.copyTo(File(root, it.relativeTo(backupDir).path), overwrite = true) }
        return saved.size
    }
}
