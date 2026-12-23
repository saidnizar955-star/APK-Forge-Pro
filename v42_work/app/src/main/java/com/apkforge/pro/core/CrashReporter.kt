package com.apkforge.pro.core

import android.content.Context
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Minimal on-device crash evidence. It deliberately records no API keys, prompts or file contents.
 * Reports are capped and kept locally so a crash can be diagnosed without leaking secrets.
 */
object CrashReporter {
    private const val DIR = "crash_reports"
    private const val MAX_REPORTS = 10
    private const val MAX_STACK = 24_000

    fun install(context: Context) {
        val app = context.applicationContext
        val previous = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread, error ->
            runCatching { write(app, thread, error) }
            previous?.uncaughtException(thread, error)
        }
    }

    fun write(context: Context, thread: Thread, error: Throwable): File? = runCatching {
        val dir = File(context.filesDir, DIR).apply { mkdirs() }
        val stamp = SimpleDateFormat("yyyyMMdd_HHmmss_SSS", Locale.US).format(Date())
        val file = File(dir, "crash_$stamp.txt")
        val stack = error.stackTraceToString().take(MAX_STACK)
        file.writeText(
            buildString {
                appendLine("APK FORGE PRO CRASH REPORT")
                appendLine("TIMESTAMP=${System.currentTimeMillis()}")
                appendLine("THREAD=${thread.name}")
                appendLine("TYPE=${error::class.java.name}")
                appendLine("MESSAGE=${error.message?.replace(Regex("(?i)(api[_ -]?key|authorization|bearer)\\s*[:=]?\\s*\\S+"), "[REDACTED]")?.take(1000) ?: ""}")
                appendLine("STACKTRACE=")
                append(stack)
            }, Charsets.UTF_8
        )
        trim(dir)
        file
    }.getOrNull()

    private fun trim(dir: File) {
        dir.listFiles()?.sortedByDescending { it.lastModified() }?.drop(MAX_REPORTS)?.forEach { it.delete() }
    }

    fun reports(context: Context): List<File> = File(context.filesDir, DIR).listFiles()
        ?.filter { it.isFile }
        ?.sortedByDescending { it.lastModified() }
        .orEmpty()
}
