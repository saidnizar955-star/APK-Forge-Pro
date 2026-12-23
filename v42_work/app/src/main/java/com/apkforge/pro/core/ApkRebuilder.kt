package com.apkforge.pro.core

import java.io.File
import java.util.zip.ZipEntry
import java.util.zip.ZipFile
import java.util.zip.ZipOutputStream

object ApkRebuilder {

    private fun isSignatureFile(n: String) = n.startsWith("META-INF/") &&
        (n == "META-INF/MANIFEST.MF" || listOf(".SF", ".RSA", ".DSA", ".EC").any { n.endsWith(it) })

    /**
     * Writes a copy of [apk] with [changes] applied: a file replaces or adds that entry, null deletes it.
     * Old signature files are removed. The result is aligned and UNSIGNED.
     */
    fun rebuild(apk: File, changes: Map<String, File?>, out: File) {
        require(apk.canonicalFile != out.canonicalFile) { "Output must differ from input" }
        changes.keys.forEach { n ->
            require(n.isNotBlank() && !n.startsWith("/") && n.split('/').none { it == ".." }) { "Bad entry name: $n" }
        }
        val temp = File(out.path + ".tmp")
        try {
            ZipFile(apk).use { zip ->
                changes.filterValues { it == null }.keys.forEach {
                    require(zip.getEntry(it) != null) { "Entry not in APK: $it" }
                }
                ZipOutputStream(temp.outputStream().buffered()).use { z ->
                    fun write(name: String, stored: Boolean, time: Long, open: () -> java.io.InputStream) {
                        val next = ZipEntry(name)
                        if (time >= 0) next.time = time
                        next.method = if (stored) ZipEntry.STORED else ZipEntry.DEFLATED
                        if (stored) {
                            val d = open().use { Files2.digest(it) }
                            next.size = d.size
                            next.compressedSize = d.size
                            next.crc = d.crc32
                        }
                        z.putNextEntry(next)
                        open().use { it.copyTo(z) }
                        z.closeEntry()
                    }
                    val seen = mutableSetOf<String>()
                    for (e in zip.entries()) {
                        val n = e.name
                        seen.add(n)
                        if (isSignatureFile(n) || (n in changes && changes[n] == null)) continue
                        val replacement = changes[n]
                        write(n, e.method == ZipEntry.STORED, e.time) { replacement?.inputStream() ?: zip.getInputStream(e) }
                    }
                    changes.forEach { (n, f) ->
                        // resources.arsc must be stored uncompressed for apps targeting Android 11+.
                        if (f != null && n !in seen) write(n, n == "resources.arsc", -1) { f.inputStream() }
                    }
                }
            }
            ZipAlign.align(temp, out)
        } finally {
            temp.delete()
        }
    }
}
