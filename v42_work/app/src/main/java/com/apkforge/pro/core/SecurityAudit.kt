package com.apkforge.pro.core

import java.io.File

/** Quick manifest and permission review. Findings are hints to check, not proof of a flaw. */
object SecurityAudit {
    fun report(apk: File): String {
        val r = ApkAnalyzer.analyze(apk)
        val m = r.manifest ?: return "Cannot read AndroidManifest.xml"
        val findings = mutableListOf<String>()
        if (m.debuggable) findings.add("HIGH   application is debuggable")
        if (m.xml.contains("usesCleartextTraffic=\"true\"")) findings.add("MEDIUM cleartext (HTTP) traffic is allowed")
        if (m.xml.contains("allowBackup=\"true\"")) findings.add("MEDIUM app data may be backed up (allowBackup)")
        if (r.signatureSchemes.isEmpty()) findings.add("INFO   no signature found")
        m.exported.forEach { findings.add("REVIEW exported component: ${it.toString().take(160)}") }
        return "Findings: ${findings.size}\n" + findings.joinToString("\n") + PermissionAudit.report(r.permissions)
    }
}
