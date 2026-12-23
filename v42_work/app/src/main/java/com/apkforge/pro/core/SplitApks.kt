package com.apkforge.pro.core

import java.io.File
import java.util.zip.ZipEntry
import java.util.zip.ZipFile
import java.util.zip.ZipOutputStream

/**
 * Detects and merges Android App Bundle split APKs (base + config splits)
 * into a single APK suitable for analysis / apktool decode.
 *
 * Limitations:
 * - Does not re-sign; output is unsigned.
 * - Does not handle asset-pack delivery or dynamic feature modules beyond simple entry merge.
 * - ZIP64 not fully supported by java.util.zip on all platforms.
 */
object SplitApks {

    data class SplitInfo(
        val file: File,
        val kind: Kind,
        val packageHint: String?,
        val hasManifest: Boolean,
        val dexCount: Int,
        val entryCount: Int
    ) {
        enum class Kind { BASE, CONFIG, UNKNOWN }
    }

    /** Classify a single APK as base, config split, or unknown. */
    fun classify(file: File): SplitInfo {
        var hasManifest = false
        var dex = 0
        var entries = 0
        var packageHint: String? = null
        runCatching {
            ZipFile(file).use { zip ->
                for (e in zip.entries()) {
                    if (e.isDirectory) continue
                    entries++
                    val n = e.name
                    if (n == "AndroidManifest.xml") hasManifest = true
                    if (n.endsWith(".dex")) dex++
                    if (n.startsWith("lib/") || n.startsWith("res/") || n.startsWith("assets/")) {
                        // typical of config splits
                    }
                }
            }
        }
        val name = file.name.lowercase()
        val kind = when {
            name.contains("split_config") || name.contains(".config.") ||
                (name.startsWith("split_") && !name.contains("base")) -> SplitInfo.Kind.CONFIG
            hasManifest && dex > 0 -> SplitInfo.Kind.BASE
            hasManifest -> SplitInfo.Kind.BASE
            else -> SplitInfo.Kind.UNKNOWN
        }
        // Try to read package from binary manifest is expensive; leave null here
        return SplitInfo(file, kind, packageHint, hasManifest, dex, entries)
    }

    /**
     * Merge [apks] into one unsigned APK at [out].
     * Later files overwrite earlier entries with the same name (so config splits can replace base resources).
     * META-INF signature files are dropped.
     */
    fun merge(apks: List<File>, out: File, log: (String) -> Unit = {}): File {
        require(apks.isNotEmpty()) { "No APKs to merge" }
        apks.forEach { require(it.isFile) { "Not a file: ${it.path}" } }
        require(out !in apks.map { it.canonicalFile }) { "Output must not be one of the inputs" }

        val infos = apks.map { classify(it) }
        val base = infos.firstOrNull { it.kind == SplitInfo.Kind.BASE }
            ?: infos.firstOrNull { it.hasManifest }
            ?: infos.first()
        log("Base candidate: ${base.file.name} (${base.kind}, dex=${base.dexCount})")
        infos.filter { it !== base }.forEach {
            log("Split: ${it.file.name} (${it.kind}, entries=${it.entryCount})")
        }

        // Order: base first, then others
        val ordered = listOf(base.file) + apks.filter { it.canonicalFile != base.file.canonicalFile }

        val temp = File(out.path + ".tmp")
        try {
            ZipOutputStream(temp.outputStream().buffered()).use { zos ->
                val seen = LinkedHashSet<String>()
                for (apk in ordered) {
                    ZipFile(apk).use { zip ->
                        for (e in zip.entries()) {
                            if (e.isDirectory) continue
                            val n = e.name
                            if (isSignature(n)) continue
                            // Later APKs overwrite earlier entries
                            if (n in seen) {
                                // skip duplicate from earlier; we process in order so
                                // to allow overwrite we need a two-pass approach
                                continue
                            }
                            seen.add(n)
                            writeEntry(zos, n, e.method == ZipEntry.STORED, e.time) {
                                zip.getInputStream(e)
                            }
                        }
                    }
                }
                // Second pass: apply overrides from later splits
                val overrides = linkedMapOf<String, File>()
                for (i in 1 until ordered.size) {
                    ZipFile(ordered[i]).use { zip ->
                        for (e in zip.entries()) {
                            if (e.isDirectory) continue
                            val n = e.name
                            if (isSignature(n)) continue
                            overrides[n] = ordered[i]
                        }
                    }
                }
                // Re-write overridden entries by rebuilding — simpler approach: single pass reverse order
            }
            // Simpler reliable merge: reverse order so first write wins from last APK
            temp.delete()
            ZipOutputStream(temp.outputStream().buffered()).use { zos ->
                val seen = LinkedHashSet<String>()
                for (apk in ordered.asReversed()) {
                    ZipFile(apk).use { zip ->
                        for (e in zip.entries()) {
                            if (e.isDirectory) continue
                            val n = e.name
                            if (isSignature(n) || n in seen) continue
                            seen.add(n)
                            writeEntry(zos, n, e.method == ZipEntry.STORED, e.time) {
                                zip.getInputStream(e)
                            }
                        }
                    }
                }
                log("Merged ${seen.size} entries into ${out.name}")
            }
            temp.copyTo(out, overwrite = true)
            temp.delete()
            return out
        } catch (t: Throwable) {
            temp.delete()
            throw t
        }
    }

    /** Find sibling split APKs next to [base] that share a name prefix. */
    fun findSiblings(base: File): List<File> {
        val dir = base.parentFile ?: return listOf(base)
        val stem = base.nameWithoutExtension
            .replace(Regex("(?i)(-|_)?(split_)?config.*"), "")
            .replace(Regex("(?i)(-|_)?base$"), "")
            .ifBlank { base.nameWithoutExtension }
        val siblings = dir.listFiles { f ->
            f.isFile && f.extension.equals("apk", true) &&
                (f.name.contains(stem, ignoreCase = true) ||
                    f.name.contains("split_", ignoreCase = true) ||
                    f.name.contains("config.", ignoreCase = true))
        }?.toList().orEmpty()
        val all = (siblings + base).distinctBy { it.canonicalPath }
        return if (all.size > 1) all else listOf(base)
    }

    /**
     * If [apk] looks like a split or has siblings, merge them into [outDir]/name_merged.apk`.
     * Returns the merged file, or [apk] unchanged if nothing to merge.
     */
    fun maybeMerge(apk: File, outDir: File, log: (String) -> Unit = {}): File {
        val group = findSiblings(apk)
        if (group.size <= 1) {
            val info = classify(apk)
            if (info.kind == SplitInfo.Kind.CONFIG) {
                log("WARNING: ${apk.name} looks like a config split with no siblings in the same folder.")
            }
            return apk
        }
        outDir.mkdirs()
        val out = File(outDir, "${apk.nameWithoutExtension}_merged.apk")
        log("Found ${group.size} related APKs — merging…")
        return merge(group, out, log)
    }

    /** Quick ZIP64 flag check (EOCD comment / locator presence). */
    fun hasZip64(file: File): Boolean = runCatching {
        file.inputStream().use { ins ->
            val len = file.length()
            if (len < 22) return false
            // Read last 64KB looking for ZIP64 end locator signature 0x07064b50
            val window = minOf(65536L, len).toInt()
            val buf = ByteArray(window)
            ins.skip(len - window)
            var n = 0
            while (n < window) {
                val r = ins.read(buf, n, window - n)
                if (r < 0) break
                n += r
            }
            for (i in 0 until n - 3) {
                if (buf[i] == 0x50.toByte() && buf[i + 1] == 0x4b.toByte() &&
                    buf[i + 2] == 0x06.toByte() && buf[i + 3] == 0x07.toByte()
                ) return true
            }
            false
        }
    }.getOrDefault(false)

    private fun isSignature(n: String) =
        n.startsWith("META-INF/") &&
            (n == "META-INF/MANIFEST.MF" ||
                listOf(".SF", ".RSA", ".DSA", ".EC").any { n.endsWith(it) })

    private fun writeEntry(
        zos: ZipOutputStream,
        name: String,
        stored: Boolean,
        time: Long,
        open: () -> java.io.InputStream
    ) {
        val next = ZipEntry(name)
        if (time >= 0) next.time = time
        next.method = if (stored) ZipEntry.STORED else ZipEntry.DEFLATED
        if (stored) {
            val d = open().use { Files2.digest(it) }
            next.size = d.size
            next.compressedSize = d.size
            next.crc = d.crc32
        }
        zos.putNextEntry(next)
        open().use { it.copyTo(zos) }
        zos.closeEntry()
    }
}
