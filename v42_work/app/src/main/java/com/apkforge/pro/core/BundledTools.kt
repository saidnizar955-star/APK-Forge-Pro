package com.apkforge.pro.core

import android.content.Context
import java.io.File
import java.util.concurrent.TimeUnit

/** Checks that each tool shipped inside the APK is really there and, for aapt2, runs. */
object BundledTools {
    fun report(context: Context): String {
        fun has(name: String) = runCatching { Class.forName(name, false, context.classLoader) }.isSuccess
        fun line(label: String, ok: Boolean) = "${if (ok) "PASS" else "FAIL"} $label"
        val aapt2 = File(context.applicationInfo.nativeLibraryDir, "libaapt2.so")
        val version = runCatching {
            val p = ProcessBuilder(aapt2.path, "version").redirectErrorStream(true).start()
            check(p.waitFor(10, TimeUnit.SECONDS)) { p.destroy(); "timeout" }
            val out = p.inputStream.bufferedReader().readText().trim()
            check(p.exitValue() == 0) { out }
            out
        }
        return listOf(
            line("aapt2: ${version.getOrElse { it.message }}", version.isSuccess),
            line("apktool", has("brut.androlib.ApkDecoder")),
            line("jadx", has("jadx.api.JadxDecompiler")),
            "INFO zipalign and v2 signer are built in"
        ).joinToString("\n")
    }
}
