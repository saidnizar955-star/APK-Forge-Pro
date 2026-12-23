package com.apkforge.pro.core

import java.io.File
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.nio.ByteOrder

/** Detects (does not verify) APK Signature Scheme v2/v3/v3.1 blocks in front of the ZIP central directory. */
object SigningBlock {

    private val IDS = mapOf(0x7109871a to "v2", 0xf05368c0.toInt() to "v3", 0x1b93ad61 to "v3.1")
    private const val MAGIC = "APK Sig Block 42"

    fun schemes(apk: File): List<String> = RandomAccessFile(apk, "r").use { f ->
        val len = f.length()
        if (len < 22) return emptyList()
        val tail = ByteArray(minOf(len, 65557L).toInt())
        f.seek(len - tail.size)
        f.readFully(tail)
        val t = ByteBuffer.wrap(tail).order(ByteOrder.LITTLE_ENDIAN)
        val eocd = (tail.size - 22 downTo 0).firstOrNull { t.getInt(it) == 0x06054b50 } ?: return emptyList()
        val cd = t.getInt(eocd + 16).toLong() and 0xffffffffL
        if (cd < 32 || cd > len) return emptyList()

        val footer = ByteArray(24)
        f.seek(cd - 24)
        f.readFully(footer)
        if (String(footer, 8, 16, Charsets.US_ASCII) != MAGIC) return emptyList()
        val blockSize = ByteBuffer.wrap(footer).order(ByteOrder.LITTLE_ENDIAN).getLong(0)
        if (blockSize < 24 || blockSize > cd - 8 || blockSize > 16L * 1024 * 1024) return emptyList()

        // Layout: u64 size | (u64 length, u32 id, value)* | u64 size | magic
        val pairs = ByteArray((blockSize - 24).toInt())
        f.seek(cd - blockSize)
        f.readFully(pairs)
        val p = ByteBuffer.wrap(pairs).order(ByteOrder.LITTLE_ENDIAN)
        val found = mutableListOf<String>()
        while (p.remaining() >= 12) {
            val n = p.long
            if (n < 4 || n > p.remaining()) break
            val next = p.position() + n.toInt()
            IDS[p.int]?.let { found.add(it) }
            p.position(next)
        }
        found
    }
}
