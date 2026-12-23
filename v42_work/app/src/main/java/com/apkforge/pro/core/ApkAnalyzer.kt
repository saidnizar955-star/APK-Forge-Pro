package com.apkforge.pro.core

import java.io.File
import java.security.MessageDigest
import java.util.zip.ZipFile

object ApkAnalyzer {

    val TEXT_EXTS = setOf(
        ".xml", ".smali", ".txt", ".json", ".properties", ".cfg", ".ini",
        ".yml", ".yaml", ".java", ".kt", ".gradle", ".pro", ".md", ".sh"
    )

    fun sha256(file: File): String = file.inputStream().use { Files2.digest(it).sha256 }

    fun sha256(bytes: ByteArray): String = Files2.digest(bytes.inputStream()).sha256

    private const val MAX_TEXT = 8_000_000L
    private val SIGNATURE_EXTS = listOf(".RSA", ".DSA", ".EC", ".SF")

    fun analyze(path: File): AnalysisResult {
        val hashes = mutableMapOf<String, MutableList<String>>()
        val extCounter = mutableMapOf<String, Int>()
        val entries = mutableListOf<EntryInfo>()
        val dex = mutableListOf<String>()
        val native = mutableListOf<String>()
        val assets = mutableListOf<String>()
        val certs = mutableListOf<String>()
        val warnings = mutableListOf<String>()
        var info: ManifestInfo? = null
        var manifest = false
        var resources = false
        try {
            ZipFile(path).use { zip ->
                for (e in zip.entries()) {
                    if (e.isDirectory) continue
                    val n = e.name
                    entries.add(EntryInfo(n, e.size, e.compressedSize))
                    val ext = File(n).extension.lowercase().let { if (it.isEmpty()) "<none>" else ".$it" }
                    extCounter[ext] = (extCounter[ext] ?: 0) + 1
                    try {
                        val d = zip.getInputStream(e).use { Files2.digest(it) }
                        hashes.getOrPut(d.sha256) { mutableListOf() }.add(n)
                    } catch (ex: Exception) {
                        warnings.add("Unreadable entry $n: ${ex.message}")
                    }
                    if (n.endsWith(".dex")) dex.add(n)
                    if (n.startsWith("lib/") && n.endsWith(".so")) native.add(n)
                    if (n.startsWith("assets/")) assets.add(n)
                    if (n == "resources.arsc") resources = true
                    if (n.startsWith("META-INF/") && SIGNATURE_EXTS.any { n.endsWith(it) }) certs.add(n)
                    if (n == "AndroidManifest.xml") {
                        manifest = true
                        try {
                            require(e.size in 1..MAX_TEXT) { "unexpected size ${e.size}" }
                            info = ManifestInfo.from(zip.getInputStream(e).use { it.readBytes() })
                        } catch (ex: Exception) {
                            warnings.add("Manifest not decoded: ${ex.message}")
                        }
                    }
                }
            }
            val schemes = mutableListOf<String>()
            if (certs.any { it.endsWith(".SF") }) schemes.add("v1")
            schemes.addAll(SigningBlock.schemes(path))
            // Split / config APK + ZIP64 heuristics
            val lowerName = path.name.lowercase()
            val splitInfo = SplitApks.classify(path)
            if (splitInfo.kind == SplitApks.SplitInfo.Kind.CONFIG ||
                lowerName.contains("split_") || lowerName.contains(".config.") ||
                (lowerName.endsWith(".apk") && !manifest && dex.isEmpty())
            ) {
                val siblings = SplitApks.findSiblings(path)
                warnings.add(
                    "This looks like a split/config APK (${splitInfo.kind}). " +
                        if (siblings.size > 1)
                            "Found ${siblings.size} related APKs in the same folder — use Merge Splits before decompile."
                        else
                            "Only the selected file is analyzed; put base + all splits in one folder and use Merge Splits."
                )
            } else if (!manifest) {
                warnings.add("No AndroidManifest.xml found — this may be a split APK or a non-standard package.")
            }
            if (SplitApks.hasZip64(path)) {
                warnings.add("ZIP64 structures detected. Full ZIP64 support is limited; large entries may fail.")
            }
            return AnalysisResult(
                file = path,
                sha256 = sha256(path),
                entries = entries,
                dexFiles = dex,
                nativeLibs = native,
                assets = assets,
                certificates = certs,
                permissions = info?.permissions.orEmpty(),
                hasManifest = manifest,
                hasResources = resources,
                types = extCounter,
                largest = entries.sortedByDescending { it.size }.take(25),
                duplicates = hashes.values.filter { it.size > 1 },
                isValidZip = true,
                manifest = info,
                signatureSchemes = schemes,
                warnings = warnings
            )
        } catch (ex: Exception) {
            return AnalysisResult(
                file = path, sha256 = "", entries = emptyList(), dexFiles = emptyList(),
                nativeLibs = emptyList(), assets = emptyList(), certificates = emptyList(),
                permissions = emptyList(), hasManifest = false, hasResources = false,
                types = emptyMap(), largest = emptyList(), duplicates = emptyList(),
                isValidZip = false, error = ex.message
            )
        }
    }

    /** Unpacks into [destDir]. Entries whose path escapes the directory abort the extraction. */
    fun extractApk(apk: File, destDir: File): File {
        destDir.mkdirs()
        ZipFile(apk).use { zip ->
            for (e in zip.entries()) {
                val out = Files2.safeResolve(destDir, e.name)
                if (e.isDirectory) {
                    out.mkdirs()
                } else {
                    out.parentFile?.mkdirs()
                    zip.getInputStream(e).use { input -> out.outputStream().use { input.copyTo(it) } }
                }
            }
        }
        return destDir
    }

    /** Reads every entry and compares size and CRC-32 with the central directory. */
    fun checkIntegrity(apk: File): String {
        return try {
            ZipFile(apk).use { zip ->
                var count = 0
                for (e in zip.entries()) {
                    if (e.isDirectory) continue
                    val d = zip.getInputStream(e).use { Files2.digest(it) }
                    if (d.size != e.size || d.crc32 != e.crc) return "FAIL — CRC/size mismatch: ${e.name}"
                    count++
                }
                "OK — $count entries match their CRC-32 (signature not verified)"
            }
        } catch (ex: Exception) {
            "FAIL — ${ex.message}"
        }
    }

    /** Text of an entry, decoding binary XML. Null when the entry is binary or too large. */
    private fun entryText(zip: ZipFile, e: java.util.zip.ZipEntry): String? {
        if (e.size > MAX_TEXT) return null
        val bytes = zip.getInputStream(e).use { it.readBytes() }
        return if (Axml.isBinaryXml(bytes)) runCatching { Axml.toXml(Axml.parse(bytes)) }.getOrNull()
        else Files2.decodeText(bytes)
    }

    fun searchInApk(apk: File, term: String, limit: Int = 500): List<SearchHit> {
        val out = mutableListOf<SearchHit>()
        if (term.isEmpty()) return out
        ZipFile(apk).use { zip ->
            for (e in zip.entries()) {
                if (out.size >= limit) break
                val ext = "." + File(e.name).extension.lowercase()
                if (e.isDirectory || ext !in TEXT_EXTS) continue
                try {
                    val text = entryText(zip, e) ?: continue
                    text.lineSequence().forEachIndexed { idx, line ->
                        if (out.size < limit && line.contains(term, ignoreCase = true)) {
                            out.add(SearchHit(e.name, idx + 1, line.take(500)))
                        }
                    }
                } catch (_: Exception) { }
            }
        }
        return out
    }

    fun searchEntryNames(apk: File, term: String): List<String> {
        val out = mutableListOf<String>()
        ZipFile(apk).use { zip ->
            val enumeration = zip.entries()
            while (enumeration.hasMoreElements()) {
                val n = enumeration.nextElement().name
                if (n.lowercase().contains(term.lowercase())) out.add(n)
            }
        }
        return out
    }

    fun readTextEntry(apk: File, entry: String): String {
        ZipFile(apk).use { zip ->
            val e = zip.getEntry(entry) ?: throw IllegalArgumentException("Entry not found: $entry")
            return entryText(zip, e) ?: throw IllegalArgumentException("Binary or too large: $entry")
        }
    }

    fun summaryText(r: AnalysisResult): String {
        val sb = StringBuilder()
        sb.appendLine("APK Analysis Report")
        sb.appendLine("===================")
        sb.appendLine("File: ${r.file.name}")
        sb.appendLine("Path: ${r.file.absolutePath}")
        sb.appendLine("Size: ${"%.2f".format(r.sizeBytes / 1024.0 / 1024.0)} MB (${r.sizeBytes} bytes)")
        sb.appendLine("SHA-256: ${r.sha256}")
        sb.appendLine("ZIP valid: ${r.isValidZip}${r.error?.let { " ($it)" } ?: ""}")
        sb.appendLine("Entries: ${r.entryCount}")
        sb.appendLine("DEX files (${r.dexFiles.size}): ${r.dexFiles.joinToString(", ")}")
        sb.appendLine("Native libs: ${r.nativeLibs.size}")
        sb.appendLine("Assets: ${r.assets.size}")
        sb.appendLine("Certificates: ${r.certificates.joinToString(", ")}")
        sb.appendLine("Signature schemes present (not verified): ${r.signatureSchemes.joinToString(", ").ifEmpty { "none" }}")
        sb.appendLine("AndroidManifest.xml: ${r.hasManifest}")
        r.manifest?.let { m ->
            sb.appendLine("Package: ${m.packageName}")
            sb.appendLine("Version: ${m.versionName} (${m.versionCode})")
            sb.appendLine("SDK: min ${m.minSdk}, target ${m.targetSdk}")
            sb.appendLine("Debuggable: ${m.debuggable}")
            sb.appendLine("Explicitly exported components (${m.exported.size}):")
            m.exported.forEach { sb.appendLine("  $it") }
        }
        r.warnings.forEach { sb.appendLine("WARNING: $it") }
        sb.appendLine("resources.arsc: ${r.hasResources}")
        sb.appendLine("Duplicate groups: ${r.duplicates.size}")
        sb.appendLine()
        sb.appendLine("Permissions (${r.permissions.size}):")
        r.permissions.forEach { sb.appendLine("  $it") }
        sb.appendLine()
        sb.appendLine("File types:")
        r.types.entries.sortedByDescending { it.value }.forEach { sb.appendLine("  ${it.key}: ${it.value}") }
        sb.appendLine()
        sb.appendLine("Largest entries:")
        r.largest.forEach { sb.appendLine("  ${it.size}  ${it.name}") }
        return sb.toString()
    }
}
