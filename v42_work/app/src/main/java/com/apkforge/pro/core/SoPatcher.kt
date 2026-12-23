package com.apkforge.pro.core

import java.io.File
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.zip.ZipFile

/** Byte-level patching of native libraries, with a journal for undo. */
object SoPatcher {

    data class Segment(val offset: Long, val vaddr: Long, val fileSize: Long)

    /** PT_LOAD segments; symbol addresses are virtual and must be mapped to file offsets through these. */
    fun segments(file: File): List<Segment> = RandomAccessFile(file, "r").use { f ->
        val head = ByteArray(64)
        require(f.length() >= 64) { "Not an ELF file" }
        f.readFully(head)
        require(head[0] == 0x7f.toByte() && String(head, 1, 3, Charsets.US_ASCII) == "ELF" && head[5].toInt() == 1) {
            "Not a little-endian ELF file"
        }
        val is64 = head[4].toInt() == 2
        val h = ByteBuffer.wrap(head).order(ByteOrder.LITTLE_ENDIAN)
        val phoff = if (is64) h.getLong(0x20) else h.getInt(0x1c).toLong() and 0xffffffffL
        val entry = h.getShort(if (is64) 0x36 else 0x2a).toInt() and 0xffff
        val count = h.getShort(if (is64) 0x38 else 0x2c).toInt() and 0xffff
        require(entry >= (if (is64) 56 else 32) && phoff >= 0 && phoff + entry.toLong() * count <= f.length()) {
            "Corrupt program headers"
        }
        val raw = ByteArray(entry)
        (0 until count).mapNotNull { i ->
            f.seek(phoff + i.toLong() * entry)
            f.readFully(raw)
            val p = ByteBuffer.wrap(raw).order(ByteOrder.LITTLE_ENDIAN)
            fun u32(o: Int) = p.getInt(o).toLong() and 0xffffffffL
            if (p.getInt(0) != 1) null
            else if (is64) Segment(p.getLong(8), p.getLong(16), p.getLong(32))
            else Segment(u32(4), u32(8), u32(16))
        }
    }

    fun vaToOffset(file: File, va: Long): Long {
        val s = segments(file).firstOrNull { va >= it.vaddr && va - it.vaddr < it.fileSize }
            ?: throw IllegalArgumentException("Address 0x%x is not backed by file data".format(va))
        return s.offset + (va - s.vaddr)
    }

    fun parseHex(text: String): ByteArray = parsePattern(text).map {
        requireNotNull(it) { "Wildcards are not allowed here" }.toByte()
    }.toByteArray()

    /** "1F 20 ?? D5" -> byte values, null for a wildcard. */
    fun parsePattern(text: String): List<Int?> {
        val compact = text.filterNot { it.isWhitespace() }
        require(compact.isNotEmpty() && compact.length % 2 == 0) { "Enter whole bytes, e.g. 1F 20 ?? D5" }
        return compact.chunked(2).map {
            if (it == "??") null
            else {
                require(it.all { c -> c.digitToIntOrNull(16) != null }) { "Bad hex byte: $it" }
                it.toInt(16)
            }
        }
    }

    fun find(file: File, pattern: String, limit: Int = 200): List<Long> {
        val p = parsePattern(pattern)
        require(p.any { it != null }) { "Pattern is all wildcards" }
        require(file.length() <= 256L * 1024 * 1024) { "File larger than 256 MB" }
        val data = file.readBytes()
        val out = mutableListOf<Long>()
        var i = 0
        while (i <= data.size - p.size && out.size < limit) {
            var j = 0
            while (j < p.size && (p[j] == null || (data[i + j].toInt() and 0xff) == p[j])) j++
            if (j == p.size) out.add(i.toLong())
            i++
        }
        return out
    }

    fun read(file: File, offset: Long, length: Int): ByteArray = RandomAccessFile(file, "r").use { f ->
        require(offset >= 0 && length > 0 && offset + length <= f.length()) { "Range outside file" }
        ByteArray(length).also { f.seek(offset); f.readFully(it) }
    }

    fun toHex(b: ByteArray): String = b.joinToString(" ") { "%02X".format(it.toInt() and 0xff) }

    private fun journal(file: File) = File(file.path + ".patches")
    fun original(file: File) = File(file.path + ".orig")

    /** Writes [bytes] at [offset]. When [expected] is given, the current bytes must equal it. */
    fun patch(file: File, offset: Long, bytes: ByteArray, expected: ByteArray? = null) {
        val old = read(file, offset, bytes.size)
        if (expected != null) {
            require(expected.size <= old.size && old.copyOf(expected.size).contentEquals(expected)) {
                "Current bytes are ${toHex(old)}, not the expected ${toHex(expected)}"
            }
        }
        if (!original(file).exists()) file.copyTo(original(file))
        journal(file).appendText("$offset:${toHex(old)}:${toHex(bytes)}\n")
        RandomAccessFile(file, "rw").use { it.seek(offset); it.write(bytes) }
    }

    fun history(file: File): List<String> = journal(file).takeIf { it.exists() }?.readLines().orEmpty()

    /** Reverts the last patch; false when there is nothing to undo. */
    fun undo(file: File): Boolean {
        val lines = history(file)
        val last = lines.lastOrNull() ?: return false
        val (offset, old, _) = last.split(":")
        RandomAccessFile(file, "rw").use { it.seek(offset.toLong()); it.write(parseHex(old)) }
        journal(file).writeText(lines.dropLast(1).joinToString("") { "$it\n" })
        return true
    }

    enum class Arch(val label: String) { ARM64("ARM64"), ARM32("ARM (A32)"), THUMB("Thumb"), X64("x86_64") }

    private fun le32(v: Long) = ByteArray(4) { (v shr (8 * it)).toByte() }

    /** Function body "return [value]". Ranges are limited to what one move instruction encodes. */
    fun returnValue(arch: Arch, value: Int): ByteArray = when (arch) {
        Arch.ARM64 -> {
            require(value in 0..0xffff) { "ARM64 template takes 0..65535" }
            le32(0x52800000L or (value.toLong() shl 5)) + le32(0xD65F03C0L) // MOVZ W0,#v ; RET
        }
        Arch.ARM32 -> {
            require(value in 0..255) { "ARM template takes 0..255" }
            le32(0xE3A00000L or value.toLong()) + le32(0xE12FFF1EL) // MOV R0,#v ; BX LR
        }
        Arch.THUMB -> {
            require(value in 0..255) { "Thumb template takes 0..255" }
            byteArrayOf(value.toByte(), 0x20, 0x70, 0x47) // MOVS R0,#v ; BX LR
        }
        Arch.X64 -> byteArrayOf(0xB8.toByte()) + le32(value.toLong()) + byteArrayOf(0xC3.toByte()) // mov eax,v ; ret
    }

    fun returnVoid(arch: Arch): ByteArray = when (arch) {
        Arch.ARM64 -> le32(0xD65F03C0L)
        Arch.ARM32 -> le32(0xE12FFF1EL)
        Arch.THUMB -> byteArrayOf(0x70, 0x47)
        Arch.X64 -> byteArrayOf(0xC3.toByte())
    }

    fun nop(arch: Arch): ByteArray = when (arch) {
        Arch.ARM64 -> le32(0xD503201FL)
        Arch.ARM32 -> le32(0xE320F000L)
        Arch.THUMB -> byteArrayOf(0x00, 0xBF.toByte())
        Arch.X64 -> byteArrayOf(0x90.toByte())
    }

    fun repack(apk: File, entry: String, replacement: File, out: File) {
        ZipFile(apk).use { requireNotNull(it.getEntry(entry)) { "Entry not in APK: $entry" } }
        ApkRebuilder.rebuild(apk, mapOf(entry to replacement), out)
    }
}
