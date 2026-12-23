package com.apkforge.pro.core

import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Two layouts are supported: a project created in the app (files under source/), and a flat
 * folder (extracted or apktool-decoded APK) where the root itself is the source.
 */
class ProjectManager(val root: File) {
    val meta: File get() = File(root, "project.json")
    private val wrapped: Boolean get() = meta.exists() && File(root, "source").isDirectory
    val source: File get() = if (wrapped) File(root, "source") else root

    /** Backups of a flat project live beside it, so they are never searched or rebuilt. */
    val backups: File
        get() = if (wrapped) File(root, "backups") else File(root.absoluteFile.parentFile, "${root.name}_backups")

    fun init(apkPath: String? = null) {
        File(root, "source").mkdirs()
        File(root, "output").mkdirs()
        File(root, "backups").mkdirs()
        fun q(s: String) = "\"" + s.replace("\\", "\\\\").replace("\"", "\\\"") + "\""
        meta.writeText(
            "{\n  \"name\": ${q(root.name)},\n  \"apk\": ${apkPath?.let { q(it) } ?: "null"},\n" +
                "  \"created\": ${System.currentTimeMillis()},\n  \"version\": \"16.0.0\"\n}",
            Charsets.UTF_8
        )
    }

    fun newBackupDir(prefix: String): File {
        val stamp = SimpleDateFormat("yyyyMMdd_HHmmss_SSS", Locale.US).format(Date())
        return File(backups, "${prefix}_$stamp")
    }

    fun snapshot(): File {
        require(source.isDirectory) { "Project source folder is missing: ${source.absolutePath}" }
        val target = newBackupDir("snapshot")
        source.copyRecursively(target, overwrite = false)
        return target
    }

    /** Restores only project source files from a previously created snapshot. */
    fun restoreSnapshot(snapshot: File) {
        require(snapshot.isDirectory) { "Snapshot is missing: ${snapshot.absolutePath}" }
        require(snapshot.canonicalPath != source.canonicalPath) { "Refusing to restore source onto itself." }
        require(snapshot.canonicalFile.path.startsWith(backups.canonicalFile.path + File.separator)) {
            "Snapshot is outside the managed backup directory."
        }
        source.listFiles()?.forEach { it.deleteRecursively() }
        snapshot.copyRecursively(source, overwrite = false)
    }

    fun listFiles(dir: File = source, depth: Int = 0, out: MutableList<File> = mutableListOf()): List<File> {
        if (!dir.exists()) return out
        dir.listFiles()?.sortedWith(compareBy({ !it.isDirectory }, { it.name.lowercase() }))?.forEach { f ->
            out.add(f)
            if (f.isDirectory && depth < 32) listFiles(f, depth + 1, out)
        }
        return out
    }
}
