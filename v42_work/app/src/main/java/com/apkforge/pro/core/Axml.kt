package com.apkforge.pro.core

import java.nio.ByteBuffer
import java.nio.ByteOrder

/**
 * Decoder for Android binary XML (the format of AndroidManifest.xml and res/ XML inside an APK).
 * Chunk layout follows AOSP ResourceTypes.h. Resource references are printed as @0x........;
 * resources.arsc is not resolved.
 */
object Axml {

    data class Attr(val namespace: String?, val name: String, val value: String)

    class Node(val tag: String, val attrs: List<Attr>) {
        val children = mutableListOf<Node>()
        fun attr(name: String): String? = attrs.firstOrNull { it.name == name }?.value
    }

    private const val CHUNK_XML = 0x0003
    private const val CHUNK_STRING_POOL = 0x0001
    private const val CHUNK_RESOURCE_MAP = 0x0180
    private const val CHUNK_START_ELEMENT = 0x0102
    private const val CHUNK_END_ELEMENT = 0x0103
    private const val UTF8_FLAG = 0x100

    /** android:* attribute ids, used when a packer or shrinker has blanked the attribute names. */
    private val KNOWN_ATTR_IDS = mapOf(
        0x01010003 to "name",
        0x01010006 to "permission",
        0x0101000f to "debuggable",
        0x01010010 to "exported",
        0x0101020c to "minSdkVersion",
        0x0101021b to "versionCode",
        0x0101021c to "versionName",
        0x01010270 to "targetSdkVersion",
        0x01010280 to "allowBackup"
    )

    fun isBinaryXml(b: ByteArray): Boolean =
        b.size >= 8 && b[0] == 3.toByte() && b[1] == 0.toByte() && b[2] == 8.toByte() && b[3] == 0.toByte()

    fun parse(data: ByteArray): Node {
        require(isBinaryXml(data)) { "Not Android binary XML" }
        val b = ByteBuffer.wrap(data).order(ByteOrder.LITTLE_ENDIAN)
        fun u16(o: Int) = b.getShort(o).toInt() and 0xffff
        fun i32(o: Int) = b.getInt(o)
        require(u16(0) == CHUNK_XML) { "Not an XML chunk" }

        var strings = emptyList<String>()
        var resIds = IntArray(0)
        fun str(i: Int): String? = strings.getOrNull(i)

        var root: Node? = null
        val stack = ArrayList<Node>()
        var off = u16(2)
        while (off + 8 <= data.size) {
            val type = u16(off)
            val header = u16(off + 2)
            val size = i32(off + 4)
            require(size >= 8 && header >= 8 && header <= size && size <= data.size - off) {
                "Corrupt chunk at offset $off"
            }
            when (type) {
                CHUNK_STRING_POOL -> strings = readPool(b, data, off)
                CHUNK_RESOURCE_MAP -> resIds = IntArray((size - header) / 4) { i32(off + header + it * 4) }
                CHUNK_START_ELEMENT -> {
                    val ext = off + header
                    val tag = str(i32(ext + 4)) ?: "?"
                    val attrStart = u16(ext + 8)
                    val attrSize = u16(ext + 10)
                    val count = u16(ext + 12)
                    require(attrSize >= 20 && ext + attrStart + count.toLong() * attrSize <= off + size) {
                        "Corrupt attribute table at offset $off"
                    }
                    val attrs = (0 until count).map { i ->
                        val a = ext + attrStart + i * attrSize
                        val ns = str(i32(a))
                        val nameIdx = i32(a + 4)
                        val raw = str(i32(a + 8))
                        val dataType = data[a + 15].toInt() and 0xff
                        val value = i32(a + 16)
                        val id = resIds.getOrNull(nameIdx)
                        val name = str(nameIdx)?.takeIf { it.isNotEmpty() }
                            ?: id?.let { KNOWN_ATTR_IDS[it] ?: "attr_0x%08x".format(it) } ?: "?"
                        Attr(ns, name, raw ?: typed(dataType, value, ::str))
                    }
                    val node = Node(tag, attrs)
                    stack.lastOrNull()?.children?.add(node)
                    if (root == null) root = node
                    stack.add(node)
                }
                CHUNK_END_ELEMENT -> if (stack.isNotEmpty()) stack.removeAt(stack.lastIndex)
            }
            off += size
        }
        return root ?: throw IllegalArgumentException("No elements in binary XML")
    }

    private fun typed(type: Int, v: Int, str: (Int) -> String?): String = when (type) {
        0x00 -> ""
        0x01 -> "@0x%08x".format(v)
        0x02 -> "?0x%08x".format(v)
        0x03 -> str(v) ?: ""
        0x04 -> java.lang.Float.intBitsToFloat(v).toString()
        0x10 -> v.toString()
        0x11 -> "0x%x".format(v)
        0x12 -> (v != 0).toString()
        else -> "type0x%02x:0x%08x".format(type, v)
    }

    private fun readPool(b: ByteBuffer, data: ByteArray, off: Int): List<String> {
        val header = b.getShort(off + 2).toInt() and 0xffff
        val size = b.getInt(off + 4)
        val count = b.getInt(off + 8)
        val utf8 = (b.getInt(off + 16) and UTF8_FLAG) != 0
        val start = b.getInt(off + 20)
        require(count >= 0 && count <= (size - header) / 4) { "Corrupt string pool" }
        return (0 until count).map { i ->
            var p = off + start + b.getInt(off + header + i * 4)
            if (utf8) {
                fun len(): Int {
                    var n = data[p++].toInt() and 0xff
                    if (n and 0x80 != 0) n = ((n and 0x7f) shl 8) or (data[p++].toInt() and 0xff)
                    return n
                }
                len() // UTF-16 length, unused
                val bytes = len()
                String(data, p, bytes, Charsets.UTF_8)
            } else {
                var n = b.getShort(p).toInt() and 0xffff
                p += 2
                if (n and 0x8000 != 0) {
                    n = ((n and 0x7fff) shl 16) or (b.getShort(p).toInt() and 0xffff)
                    p += 2
                }
                String(data, p, n * 2, Charsets.UTF_16LE)
            }
        }
    }

    fun toXml(root: Node): String {
        val sb = StringBuilder("<?xml version=\"1.0\" encoding=\"utf-8\"?>\n")
        fun esc(s: String) = s.replace("&", "&amp;").replace("<", "&lt;").replace("\"", "&quot;")
        fun write(n: Node, depth: Int) {
            val pad = "  ".repeat(depth.coerceAtMost(64))
            sb.append(pad).append('<').append(n.tag)
            n.attrs.forEach { a ->
                val prefix = if (a.namespace?.endsWith("/res/android") == true) "android:" else ""
                sb.append(' ').append(prefix).append(a.name).append("=\"").append(esc(a.value)).append('"')
            }
            if (n.children.isEmpty()) sb.append("/>\n") else {
                sb.append(">\n")
                n.children.forEach { write(it, depth + 1) }
                sb.append(pad).append("</").append(n.tag).append(">\n")
            }
        }
        write(root, 0)
        return sb.toString()
    }
}

data class ManifestInfo(
    val packageName: String,
    val versionName: String?,
    val versionCode: String?,
    val minSdk: String?,
    val targetSdk: String?,
    val debuggable: Boolean,
    val permissions: List<String>,
    val exported: List<String>,
    val xml: String
) {
    companion object {
        fun from(bytes: ByteArray): ManifestInfo {
            val root = Axml.parse(bytes)
            val sdk = root.children.firstOrNull { it.tag == "uses-sdk" }
            val app = root.children.firstOrNull { it.tag == "application" }
            return ManifestInfo(
                packageName = root.attr("package").orEmpty(),
                versionName = root.attr("versionName"),
                versionCode = root.attr("versionCode"),
                minSdk = sdk?.attr("minSdkVersion"),
                targetSdk = sdk?.attr("targetSdkVersion"),
                debuggable = app?.attr("debuggable") == "true",
                permissions = root.children.filter { it.tag.startsWith("uses-permission") }
                    .mapNotNull { it.attr("name") },
                // Only components that declare exported="true"; implicit export is not evaluated.
                exported = app?.children.orEmpty().filter { it.attr("exported") == "true" }
                    .map { "${it.tag}: ${it.attr("name")}" },
                xml = Axml.toXml(root)
            )
        }
    }
}
