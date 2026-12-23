package com.apkforge.pro.core

import java.io.File

data class EntryInfo(val name: String, val size: Long, val compressed: Long)

data class AnalysisResult(
    val file: File,
    val sha256: String,
    val entries: List<EntryInfo>,
    val dexFiles: List<String>,
    val nativeLibs: List<String>,
    val assets: List<String>,
    val certificates: List<String>,
    val permissions: List<String>,
    val hasManifest: Boolean,
    val hasResources: Boolean,
    val types: Map<String, Int>,
    val largest: List<EntryInfo>,
    val duplicates: List<List<String>>,
    val isValidZip: Boolean,
    val error: String? = null,
    val manifest: ManifestInfo? = null,
    val signatureSchemes: List<String> = emptyList(),
    val warnings: List<String> = emptyList()
) {
    val sizeBytes: Long get() = file.length()
    val entryCount: Int get() = entries.size
}

data class SearchHit(val file: String, val line: Int, val text: String)

data class DiffResult(
    val added: List<String>,
    val removed: List<String>,
    val changed: List<String>,
    val common: Int
)

data class BuildProfile(
    val name: String,
    val apktoolPath: String = "",
    val zipalignPath: String = "",
    val apksignerPath: String = "",
    val keystorePath: String = "",
    val alias: String = "androiddebugkey",
    val keyPassword: String = "android"
)

data class ValidationReport(val lines: List<String>) {
    fun toText(): String = lines.joinToString("\n")
    val ok: Boolean get() = lines.none { it.startsWith("FAIL") }
}
