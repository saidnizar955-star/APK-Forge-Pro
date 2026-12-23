package com.apkforge.pro.core

import java.io.File
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.nio.ByteOrder

object BinaryTools {

    /** Classic hex dump of [length] bytes starting at [offset]. */
    fun hexDump(file: File, offset: Long, length: Int = 512): String = RandomAccessFile(file, "r").use { f ->
        if (offset < 0 || offset >= f.length()) return "(offset outside file, size ${f.length()})"
        val buf = ByteArray(minOf(length.toLong(), f.length() - offset).toInt())
        f.seek(offset)
        f.readFully(buf)
        buf.indices.step(16).joinToString("\n") { row ->
            val end = minOf(row + 16, buf.size)
            val hex = (row until end).joinToString(" ") { "%02x".format(buf[it].toInt() and 0xff) }
            val asc = (row until end).joinToString("") {
                val c = buf[it].toInt() and 0xff
                if (c in 32..126) c.toChar().toString() else "."
            }
            "%08x  %-47s  %s".format(offset + row, hex, asc)
        }
    }

    /** Printable ASCII runs with their file offsets, optionally filtered. */
    fun strings(file: File, filter: String = "", minLength: Int = 4, limit: Int = 1000): List<Pair<Long, String>> {
        val out = mutableListOf<Pair<Long, String>>()
        val run = StringBuilder()
        var pos = 0L
        fun flush() {
            if (run.length >= minLength && out.size < limit && run.contains(filter, ignoreCase = true)) {
                out.add(pos - run.length to run.toString())
            }
            run.setLength(0)
        }
        file.inputStream().buffered().use { input ->
            while (out.size < limit) {
                val c = input.read()
                if (c < 0) break
                if (c in 32..126 && run.length < 4096) run.append(c.toChar())
                else {
                    flush()
                    if (c in 32..126) run.append(c.toChar())
                }
                pos++
            }
        }
        flush()
        return out
    }
}

/** Read-only view of an ELF shared library: machine and dynamic symbols. Little-endian only. */
object ElfInspector {

    data class Symbol(val name: String, val address: Long, val size: Long, val exported: Boolean)

    data class Info(val bits: Int, val machine: String, val sections: List<String>, val symbols: List<Symbol>)

    private const val SHT_DYNSYM = 11
    private const val MAX_SIZE = 256L * 1024 * 1024

    fun parse(file: File): Info {
        require(file.length() in 52..MAX_SIZE) { "File too small or larger than 256 MB" }
        return parse(file.readBytes())
    }

    fun parse(data: ByteArray): Info {
        require(data.size >= 52 && data[0] == 0x7f.toByte() && String(data, 1, 3, Charsets.US_ASCII) == "ELF") {
            "Not an ELF file"
        }
        val is64 = data[4].toInt() == 2
        require(data[5].toInt() == 1) { "Big-endian ELF is not supported" }
        val b = ByteBuffer.wrap(data).order(ByteOrder.LITTLE_ENDIAN)
        fun u16(o: Int) = b.getShort(o).toInt() and 0xffff
        fun u32(o: Int) = b.getInt(o).toLong() and 0xffffffffL
        fun word(o: Int) = if (is64) b.getLong(o) else u32(o)
        fun idx(v: Long): Int {
            require(v >= 0 && v <= data.size) { "Offset outside file" }
            return v.toInt()
        }

        val machine = when (val m = u16(18)) {
            3 -> "x86"
            40 -> "ARM (armeabi)"
            62 -> "x86_64"
            183 -> "AArch64 (arm64-v8a)"
            243 -> "RISC-V"
            else -> "machine $m"
        }
        val shoff = idx(word(if (is64) 0x28 else 0x20))
        val shentsize = u16(if (is64) 0x3a else 0x2e)
        val shnum = u16(if (is64) 0x3c else 0x30)
        val shstrndx = u16(if (is64) 0x3e else 0x32)
        if (shoff == 0 || shnum == 0) return Info(if (is64) 64 else 32, machine, emptyList(), emptyList())

        data class Section(val name: Int, val type: Int, val offset: Int, val size: Int, val link: Int, val entsize: Int)
        val sections = (0 until shnum).map { i ->
            val o = idx(shoff + i.toLong() * shentsize)
            val type = b.getInt(o + 4)
            val noBits = type == 8
            Section(
                b.getInt(o), type,
                if (noBits) 0 else idx(word(o + if (is64) 0x18 else 0x10)),
                if (noBits) 0 else idx(word(o + if (is64) 0x20 else 0x14)),
                b.getInt(o + if (is64) 0x28 else 0x18),
                word(o + if (is64) 0x38 else 0x24).toInt()
            )
        }
        fun cString(table: Section, at: Int): String {
            if (at < 0 || at >= table.size) return ""
            val start = table.offset + at
            var end = start
            while (end < table.offset + table.size && data[end] != 0.toByte()) end++
            return String(data, start, end - start, Charsets.UTF_8)
        }
        val names = sections.getOrNull(shstrndx)?.let { t -> sections.map { cString(t, it.name) } }.orEmpty()
        val symbols = mutableListOf<Symbol>()
        sections.filter { it.type == SHT_DYNSYM && it.entsize >= if (is64) 24 else 16 }.forEach { s ->
            val strtab = sections.getOrNull(s.link) ?: return@forEach
            for (i in 1 until s.size / s.entsize) {
                val o = s.offset + i * s.entsize
                val name = cString(strtab, b.getInt(o))
                if (name.isEmpty()) continue
                val info = data[o + if (is64) 4 else 12].toInt() and 0xff
                val shndx = u16(o + if (is64) 6 else 14)
                val value = word(o + if (is64) 8 else 4)
                val size = word(o + if (is64) 16 else 8)
                symbols.add(Symbol(name, value, size, exported = shndx != 0 && (info shr 4) != 0))
            }
        }
        return Info(if (is64) 64 else 32, machine, names.filter { it.isNotEmpty() }, symbols)
    }

    fun report(file: File, filter: String, limit: Int = 500): String {
        val info = parse(file)
        val match = info.symbols.filter { it.name.contains(filter, ignoreCase = true) }
        val sb = StringBuilder()
        sb.appendLine("${file.name}: ELF${info.bits} ${info.machine}")
        sb.appendLine("Dynamic symbols: ${info.symbols.size} (${info.symbols.count { it.exported }} exported), matching: ${match.size}")
        match.take(limit).forEach {
            sb.appendLine("${if (it.exported) "T" else "U"} 0x%08x %6d  %s".format(it.address, it.size, it.name))
        }
        if (match.size > limit) sb.appendLine("… ${match.size - limit} more, narrow the filter")
        return sb.toString()
    }
}

/** Header counts, defined classes and string pool of a DEX file (layout from the Dalvik Executable format). */
object DexInspector {

    data class Info(
        val version: String,
        val strings: Int,
        val types: Int,
        val fields: Int,
        val methods: Int,
        val classes: List<String>,
        val pool: List<String>
    )

    private const val MAX_SIZE = 128L * 1024 * 1024

    fun parse(file: File): Info {
        require(file.length() in 0x70..MAX_SIZE) { "Not a DEX file, or larger than 128 MB" }
        return parse(file.readBytes())
    }

    fun parse(data: ByteArray): Info {
        require(data.size >= 0x70 && String(data, 0, 4, Charsets.US_ASCII) == "dex\n") { "Not a DEX file" }
        val b = ByteBuffer.wrap(data).order(ByteOrder.LITTLE_ENDIAN)
        require(b.getInt(0x28) == 0x12345678) { "Unsupported DEX byte order" }
        fun count(at: Int, itemSize: Int): Int {
            val n = b.getInt(at)
            val off = b.getInt(at + 4)
            require(n >= 0 && off >= 0 && off + n.toLong() * itemSize <= data.size) { "Corrupt DEX table" }
            return n
        }
        val nStrings = count(0x38, 4)
        val nTypes = count(0x40, 4)
        val nFields = count(0x50, 8)
        val nMethods = count(0x58, 8)
        val nClasses = count(0x60, 32)

        val stringsOff = b.getInt(0x3c)
        val pool = (0 until nStrings).map { i ->
            var p = b.getInt(stringsOff + i * 4)
            while (data[p++].toInt() and 0x80 != 0) { /* skip ULEB128 length */ }
            var end = p
            while (data[end] != 0.toByte()) end++
            // MUTF-8 equals UTF-8 except for NUL and supplementary characters.
            String(data, p, end - p, Charsets.UTF_8)
        }
        val typesOff = b.getInt(0x44)
        val classesOff = b.getInt(0x64)
        val classes = (0 until nClasses).map { i ->
            val type = b.getInt(classesOff + i * 32)
            pool[b.getInt(typesOff + type * 4)].removePrefix("L").removeSuffix(";").replace('/', '.')
        }
        return Info(String(data, 4, 3, Charsets.US_ASCII), nStrings, nTypes, nFields, nMethods, classes, pool)
    }

    fun report(file: File, filter: String, limit: Int = 300): String {
        val d = parse(file)
        val classes = d.classes.filter { it.contains(filter, ignoreCase = true) }
        val sb = StringBuilder()
        sb.appendLine("${file.name}: DEX ${d.version}")
        sb.appendLine("Strings ${d.strings} • types ${d.types} • fields ${d.fields} • methods ${d.methods} • classes ${d.classes.size}")
        sb.appendLine()
        sb.appendLine("Classes matching (${classes.size}):")
        classes.take(limit).forEach { sb.appendLine("  $it") }
        if (filter.isNotEmpty()) {
            val hits = d.pool.filter { it.contains(filter, ignoreCase = true) }
            sb.appendLine()
            sb.appendLine("Strings matching (${hits.size}):")
            hits.take(limit).forEach { sb.appendLine("  ${it.take(300)}") }
        }
        return sb.toString()
    }
}
