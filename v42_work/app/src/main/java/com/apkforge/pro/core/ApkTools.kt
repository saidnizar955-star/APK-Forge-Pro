package com.apkforge.pro.core

import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.zip.ZipFile

object ApkTools {

    /** Smallest PT_LOAD alignment of a little-endian ELF file, or null if it cannot be read. */
    fun loadAlignment(data: ByteArray): Long? = runCatching {
        require(data[0] == 0x7f.toByte() && String(data, 1, 3, Charsets.US_ASCII) == "ELF" && data[5].toInt() == 1)
        val b = ByteBuffer.wrap(data).order(ByteOrder.LITTLE_ENDIAN)
        val is64 = data[4].toInt() == 2
        val table = if (is64) b.getLong(0x20).toInt() else b.getInt(0x1c)
        val size = b.getShort(if (is64) 0x36 else 0x2a).toInt() and 0xffff
        val count = b.getShort(if (is64) 0x38 else 0x2c).toInt() and 0xffff
        (0 until count).map { table + it * size }
            .filter { b.getInt(it) == 1 } // PT_LOAD
            .minOfOrNull { if (is64) b.getLong(it + 0x30) else b.getInt(it + 0x1c).toLong() }
    }.getOrNull()

    /** 64-bit libraries need ELF segments aligned to 16 KB to load on 16 KB page devices. */
    fun pageSizeReport(apk: File): String = ZipFile(apk).use { zip ->
        val libs = zip.entries().asSequence()
            .filter { (it.name.startsWith("lib/arm64-v8a/") || it.name.startsWith("lib/x86_64/")) && it.name.endsWith(".so") }
            .toList()
        if (libs.isEmpty()) return@use "No 64-bit native libraries."
        val lines = libs.map { e ->
            val align = loadAlignment(zip.getInputStream(e).use { it.readBytes() })
            val state = when {
                align == null -> "UNKNOWN"
                align >= 16384 -> "OK     "
                else -> "FAIL   "
            }
            "$state ${e.name} (align ${align ?: "?"})"
        }
        "16 KB ELF alignment:\n" + lines.joinToString("\n") +
            "\n\nThis checks ELF segments only. Use the Zipalign tool to check ZIP alignment."
    }

    fun category(name: String): String = when {
        name.matches(Regex("classes\\d*\\.dex")) -> "DEX code"
        name.startsWith("lib/") -> "Native libraries"
        name.startsWith("res/") || name == "resources.arsc" -> "Resources"
        name.startsWith("assets/") -> "Assets"
        else -> "Other"
    }

    fun sizeReport(apk: File): String = ZipFile(apk).use { zip ->
        val groups = zip.entries().asSequence().toList()
            .groupBy({ category(it.name) }, { it.compressedSize.coerceAtLeast(0) })
            .mapValues { it.value.sum() }
        val total = groups.values.sum().coerceAtLeast(1)
        "Compressed size by category:\n" + groups.entries.sortedByDescending { it.value }.joinToString("\n") {
            "%-18s %8.2f MB  %3d%%".format(it.key, it.value / 1048576.0, it.value * 100 / total)
        }
    }
}
