package com.apkforge.pro.core

import java.io.ByteArrayOutputStream
import java.io.File
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.nio.ByteOrder

/**
 * Built-in replacement for `zipalign`: stored entries start on a 4-byte boundary, stored
 * lib/...so entries on a 16 KB boundary. Compressed data is copied byte for byte.
 * An existing v2+ signing block is dropped, so sign AFTER aligning. ZIP64 is not supported.
 */
object ZipAlign {

    private const val LOCAL = 0x04034b50
    private const val CENTRAL = 0x02014b50
    private const val EOCD = 0x06054b50
    private const val LIB_ALIGN = 16384

    private fun buffer(bytes: ByteArray) = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)

    private fun RandomAccessFile.read(at: Long, n: Int): ByteArray {
        val b = ByteArray(n)
        seek(at)
        readFully(b)
        return b
    }

    private class Entry(val header: ByteArray, val name: String) {
        private val b = buffer(header)
        val flags = b.getShort(8).toInt() and 0xffff
        val method = b.getShort(10).toInt() and 0xffff
        val crc = b.getInt(16)
        val compressed = b.getInt(20).toLong() and 0xffffffffL
        val size = b.getInt(24).toLong() and 0xffffffffL
        val localOffset = b.getInt(42).toLong() and 0xffffffffL
        val alignment = if (method != 0) 1 else if (name.startsWith("lib/") && name.endsWith(".so")) LIB_ALIGN else 4
    }

    private fun readDirectory(f: RandomAccessFile): List<Entry> {
        val len = f.length()
        require(len >= 22) { "Not a ZIP file" }
        val tail = f.read(len - minOf(len, 65557L), minOf(len, 65557L).toInt())
        val t = buffer(tail)
        val eocd = (tail.size - 22 downTo 0).firstOrNull { t.getInt(it) == EOCD }
            ?: throw IllegalArgumentException("End of central directory not found")
        val count = t.getShort(eocd + 10).toInt() and 0xffff
        var pos = t.getInt(eocd + 16).toLong() and 0xffffffffL
        require(count != 0xffff && pos != 0xffffffffL) { "ZIP64 is not supported" }
        return (0 until count).map {
            val fixed = f.read(pos, 46)
            val b = buffer(fixed)
            require(b.getInt(0) == CENTRAL) { "Corrupt central directory" }
            val n = b.getShort(28).toInt() and 0xffff
            val rest = n + (b.getShort(30).toInt() and 0xffff) + (b.getShort(32).toInt() and 0xffff)
            val full = fixed + f.read(pos + 46, rest)
            pos += 46 + rest
            Entry(full, String(full, 46, n, Charsets.UTF_8))
        }
    }

    private fun dataOffset(f: RandomAccessFile, localOffset: Long): Long {
        val h = buffer(f.read(localOffset, 30))
        require(h.getInt(0) == LOCAL) { "Corrupt local header" }
        return localOffset + 30 + (h.getShort(26).toInt() and 0xffff) + (h.getShort(28).toInt() and 0xffff)
    }

    /** Names of stored entries whose data is not aligned. */
    fun misaligned(apk: File): List<String> = RandomAccessFile(apk, "r").use { f ->
        readDirectory(f).filter { dataOffset(f, it.localOffset) % it.alignment != 0L }.map { it.name }
    }

    fun align(input: File, output: File) {
        require(input.canonicalFile != output.canonicalFile) { "Input and output must differ" }
        var done = false
        try {
            RandomAccessFile(input, "r").use { src ->
                RandomAccessFile(output, "rw").use { dst ->
                    dst.setLength(0)
                    val central = ByteArrayOutputStream()
                    val entries = readDirectory(src)
                    val chunk = ByteArray(64 * 1024)
                    for (e in entries) {
                        val data = dataOffset(src, e.localOffset)
                        val name = e.name.toByteArray(Charsets.UTF_8)
                        val start = dst.filePointer
                        val base = start + 30 + name.size
                        val padding = ((e.alignment - base % e.alignment) % e.alignment).toInt()
                        val flags = e.flags and 0x08.inv() // sizes go in the header, no data descriptor
                        val local = ByteBuffer.allocate(30).order(ByteOrder.LITTLE_ENDIAN)
                        local.putInt(LOCAL).putShort(20).putShort(flags.toShort()).putShort(e.method.toShort())
                        local.put(e.header, 12, 4) // modification time and date
                        local.putInt(e.crc).putInt(e.compressed.toInt()).putInt(e.size.toInt())
                        local.putShort(name.size.toShort()).putShort(padding.toShort())
                        dst.write(local.array())
                        dst.write(name)
                        dst.write(ByteArray(padding))

                        src.seek(data)
                        var left = e.compressed
                        while (left > 0) {
                            val n = minOf(left, chunk.size.toLong()).toInt()
                            src.readFully(chunk, 0, n)
                            dst.write(chunk, 0, n)
                            left -= n
                        }

                        val header = e.header.copyOf()
                        buffer(header).putShort(8, flags.toShort()).putInt(42, start.toInt())
                        central.write(header)
                        require(dst.filePointer < 0xffffffffL) { "Output needs ZIP64" }
                    }
                    val cdOffset = dst.filePointer
                    dst.write(central.toByteArray())
                    val end = ByteBuffer.allocate(22).order(ByteOrder.LITTLE_ENDIAN)
                    end.putInt(EOCD).putShort(0).putShort(0)
                    end.putShort(entries.size.toShort()).putShort(entries.size.toShort())
                    end.putInt(central.size()).putInt(cdOffset.toInt()).putShort(0)
                    dst.write(end.array())
                }
            }
            done = true
        } finally {
            if (!done) output.delete()
        }
    }
}
