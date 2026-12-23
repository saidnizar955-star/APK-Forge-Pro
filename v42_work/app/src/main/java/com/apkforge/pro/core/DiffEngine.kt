package com.apkforge.pro.core

import java.io.File
import java.util.zip.ZipFile

object DiffEngine {

    fun apkDiff(a: File, b: File): DiffResult {
        fun hashes(f: File): Map<String, String> {
            val map = mutableMapOf<String, String>()
            ZipFile(f).use { zip ->
                for (e in zip.entries()) {
                    map[e.name] = try {
                        zip.getInputStream(e).use { Files2.digest(it).sha256 }
                    } catch (_: Exception) {
                        "<unreadable:${f.name}>"
                    }
                }
            }
            return map
        }
        val ha = hashes(a)
        val hb = hashes(b)
        val added = (hb.keys - ha.keys).sorted()
        val removed = (ha.keys - hb.keys).sorted()
        val changed = ha.keys.intersect(hb.keys).filter { ha[it] != hb[it] }.sorted()
        return DiffResult(added, removed, changed, ha.keys.intersect(hb.keys).size)
    }

    private const val MAX_CELLS = 4_000_000L

    /** Line diff using an LCS table over the part that differs; huge regions fall back to replace-all. */
    fun textDiff(oldText: String, newText: String, label: String = "entry"): String {
        val a = oldText.lines()
        val b = newText.lines()
        val sb = StringBuilder()
        sb.appendLine("--- APK-A:$label")
        sb.appendLine("+++ APK-B:$label")
        if (a == b) return sb.appendLine("(identical)").toString()

        var start = 0
        while (start < a.size && start < b.size && a[start] == b[start]) start++
        var endA = a.size
        var endB = b.size
        while (endA > start && endB > start && a[endA - 1] == b[endB - 1]) { endA--; endB-- }

        for (i in maxOf(0, start - 3) until start) sb.appendLine("  ${a[i]}")
        val n = endA - start
        val m = endB - start
        if (n.toLong() * m <= MAX_CELLS) {
            val t = Array(n + 1) { IntArray(m + 1) }
            for (i in n - 1 downTo 0) for (j in m - 1 downTo 0) {
                t[i][j] = if (a[start + i] == b[start + j]) t[i + 1][j + 1] + 1 else maxOf(t[i + 1][j], t[i][j + 1])
            }
            var i = 0
            var j = 0
            while (i < n || j < m) {
                when {
                    i < n && j < m && a[start + i] == b[start + j] -> { sb.appendLine("  ${a[start + i]}"); i++; j++ }
                    i < n && (j == m || t[i + 1][j] >= t[i][j + 1]) -> { sb.appendLine("- ${a[start + i]}"); i++ }
                    else -> { sb.appendLine("+ ${b[start + j]}"); j++ }
                }
            }
        } else {
            sb.appendLine("(changed region too large for a line-by-line diff)")
            for (i in start until endA) sb.appendLine("- ${a[i]}")
            for (i in start until endB) sb.appendLine("+ ${b[i]}")
        }
        for (i in endA until minOf(a.size, endA + 3)) sb.appendLine("  ${a[i]}")
        return sb.toString()
    }

    fun entryTextDiff(a: File, b: File, entry: String): String {
        return try {
            textDiff(ApkAnalyzer.readTextEntry(a, entry), ApkAnalyzer.readTextEntry(b, entry), entry)
        } catch (ex: Exception) {
            "No text diff for $entry: ${ex.message}"
        }
    }

    fun summary(d: DiffResult, aName: String, bName: String): String {
        val sb = StringBuilder()
        sb.appendLine("APK Diff: $aName  vs  $bName")
        sb.appendLine("Common entries: ${d.common}")
        sb.appendLine()
        sb.appendLine("ADDED (${d.added.size}):")
        d.added.forEach { sb.appendLine("  + $it") }
        sb.appendLine()
        sb.appendLine("REMOVED (${d.removed.size}):")
        d.removed.forEach { sb.appendLine("  - $it") }
        sb.appendLine()
        sb.appendLine("CHANGED (${d.changed.size}):")
        d.changed.forEach { sb.appendLine("  ~ $it") }
        return sb.toString()
    }
}
