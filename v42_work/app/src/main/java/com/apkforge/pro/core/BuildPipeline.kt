package com.apkforge.pro.core

import android.content.Context
import brut.androlib.ApkBuilder
import brut.androlib.ApkDecoder
import brut.androlib.android.ApktoolAndroid
import java.io.File
import java.util.logging.Handler
import java.util.logging.LogRecord
import java.util.logging.Logger

/** apktool runs inside the app process, with the aapt2 shipped in the APK. */
object BuildPipeline {

    @Volatile private var cancelled = false

    /** A library call cannot be killed: the current step finishes, then the pipeline stops. */
    fun cancel() { cancelled = true }

    private fun <T> withLog(log: (String) -> Unit, block: () -> T): T {
        val handler = object : Handler() {
            override fun publish(r: LogRecord) {
                if (r.loggerName?.startsWith("brut") == true) log(r.message ?: "")
            }
            override fun flush() {}
            override fun close() {}
        }
        val root = Logger.getLogger("")
        root.addHandler(handler)
        return try { block() } finally { root.removeHandler(handler) }
    }

    fun decompile(context: Context, apk: File, outDir: File, log: (String) -> Unit): Int {
        cancelled = false
        return try {
            // isForced stays false so a folder holding edits is never overwritten.
            val config = ApktoolAndroid.configure(context)
            withLog(log) { ApkDecoder(apk, config).decode(outDir) }
            if (cancelled) -99 else 0
        } catch (t: Throwable) {
            log("ERROR: apktool decode: ${t.message ?: t.javaClass.simpleName}")
            -1
        }
    }

    /** build -> zipalign. Returns the unsigned aligned APK, or null on failure or cancel. */
    fun fullBuild(context: Context, projectDir: File, outputDir: File, baseName: String, log: (String) -> Unit): File? {
        cancelled = false
        val safeName = baseName.replace(Regex("[^\\p{L}\\p{N}._-]"), "_").ifBlank { "forge_output" }
        outputDir.mkdirs()
        val unsigned = File(outputDir, "${safeName}_unsigned.apk")
        val aligned = File(outputDir, "${safeName}_aligned.apk")
        listOf(unsigned, aligned, File(outputDir, "${safeName}_aligned_signed.apk")).forEach { it.delete() }
        return try {
            log("=== Build (apktool) ===")
            val config = ApktoolAndroid.configure(context)
            config.isForced = true // rebuild everything so deleted files do not linger
            withLog(log) { ApkBuilder(projectDir, config).build(unsigned) }
            if (cancelled) return null
            log("=== Zipalign ===")
            ZipAlign.align(unsigned, aligned)
            aligned.takeUnless { cancelled }
        } catch (t: Throwable) {
            log("ERROR: build: ${t.message ?: t.javaClass.simpleName}")
            null
        }
    }
}
