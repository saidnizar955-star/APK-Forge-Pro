package com.apkforge.pro.core

import java.io.File

object Validator {

    fun validateApk(apk: File): ValidationReport {
        val lines = mutableListOf<String>()
        if (!apk.exists()) { lines.add("FAIL File does not exist: ${apk.absolutePath}"); return ValidationReport(lines) }
        if (apk.length() == 0L) { lines.add("FAIL File is empty"); return ValidationReport(lines) }
        lines.add("PASS File exists (${apk.length()} bytes)")
        val r = ApkAnalyzer.analyze(apk)
        lines.add(if (r.isValidZip) "PASS Valid ZIP archive" else "FAIL Invalid ZIP: ${r.error}")
        lines.add(if (r.hasManifest) "PASS AndroidManifest.xml found" else "FAIL AndroidManifest.xml missing")
        lines.add(if (r.hasResources) "PASS resources.arsc found" else "WARN resources.arsc missing (may be a plain JAR/ZIP)")
        lines.add(if (r.dexFiles.isNotEmpty()) "PASS DEX files: ${r.dexFiles.joinToString(", ")}" else "FAIL No DEX files found")
        lines.add(if (r.signatureSchemes.isNotEmpty()) "PASS Signature present (${r.signatureSchemes.joinToString(", ")}), not verified" else "WARN No signature found (unsigned APK)")
        r.warnings.forEach { lines.add("WARN $it") }
        lines.add("INFO Entries: ${r.entryCount}, Native libs: ${r.nativeLibs.size}, Assets: ${r.assets.size}")
        lines.add("INFO SHA-256: ${r.sha256}")
        if (r.duplicates.isNotEmpty()) lines.add("WARN ${r.duplicates.size} duplicate-content group(s)")
        val integrity = ApkAnalyzer.checkIntegrity(apk)
        lines.add(if (integrity.startsWith("OK")) "PASS Integrity: $integrity" else "FAIL Integrity: $integrity")
        return ValidationReport(lines)
    }

    fun validateProject(project: ProjectManager): ValidationReport {
        val lines = mutableListOf<String>()
        lines.add(if (project.source.exists()) "PASS source/ exists" else "FAIL source/ missing")
        lines.add(if (project.meta.exists()) "PASS project.json exists" else "WARN project.json missing")
        val manifest = File(project.source, "AndroidManifest.xml")
        val apktoolYml = File(project.source, "apktool.yml")
        lines.add(if (manifest.exists()) "PASS AndroidManifest.xml in source" else "WARN No AndroidManifest.xml in source (decoded project expected)")
        lines.add(if (apktoolYml.exists()) "PASS apktool.yml found (apktool project)" else "INFO Not an apktool project (no apktool.yml)")
        val count = project.listFiles().size
        lines.add("INFO Project files: $count")
        return ValidationReport(lines)
    }
}
