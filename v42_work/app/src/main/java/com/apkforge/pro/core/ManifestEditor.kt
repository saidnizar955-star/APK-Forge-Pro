package com.apkforge.pro.core

import java.nio.ByteBuffer
import java.nio.ByteOrder

/**
 * Edits a binary AndroidManifest.xml in place of a full apktool round trip. Elements are cut or
 * moved as whole chunks, so the string pool and resource map stay untouched.
 */
object ManifestEditor {

    private const val START = 0x0102
    private const val END = 0x0103
    private const val ATTR_EXPORTED = 0x01010010

    private class Element(val tag: String, val start: Int, val parent: Element?) {
        var end = 0 // exclusive, includes the END chunk
        var endChunk = 0
        val children = mutableListOf<Element>()
        var attrs = emptyList<Pair<String, Int>>() // name to byte offset of the 20-byte attribute
        val values = mutableMapOf<String, String>()
    }

    data class Screen(val name: String, val launcher: Boolean, val exported: String?)

    private fun le(d: ByteArray) = ByteBuffer.wrap(d).order(ByteOrder.LITTLE_ENDIAN)

    /** Elements in document order. Parsing through [Axml] first validates every chunk. */
    private fun elements(data: ByteArray): List<Element> {
        val tree = Axml.parse(data)
        val flat = ArrayList<Axml.Node>()
        fun walk(n: Axml.Node) { flat.add(n); n.children.forEach(::walk) }
        walk(tree)

        val b = le(data)
        val out = ArrayList<Element>()
        val stack = ArrayList<Element>()
        var off = b.getShort(2).toInt()
        while (off + 8 <= data.size) {
            val type = b.getShort(off).toInt() and 0xffff
            val header = b.getShort(off + 2).toInt() and 0xffff
            val size = b.getInt(off + 4)
            if (type == START) {
                val node = flat[out.size]
                val e = Element(node.tag, off, stack.lastOrNull())
                val ext = off + header
                val attrStart = b.getShort(ext + 8).toInt() and 0xffff
                val attrSize = b.getShort(ext + 10).toInt() and 0xffff
                e.attrs = node.attrs.mapIndexed { i, a -> a.name to ext + attrStart + i * attrSize }
                node.attrs.forEach { e.values[it.name] = it.value }
                stack.lastOrNull()?.children?.add(e)
                stack.add(e)
                out.add(e)
            } else if (type == END && stack.isNotEmpty()) {
                val e = stack.removeAt(stack.lastIndex)
                e.endChunk = off
                e.end = off + size
            }
            off += size
        }
        require(stack.isEmpty()) { "Unbalanced manifest" }
        return out
    }

    private fun packageName(all: List<Element>) = all.first().values["package"].orEmpty()

    private fun full(all: List<Element>, name: String): String = when {
        name.startsWith(".") -> packageName(all) + name
        '.' !in name -> packageName(all) + "." + name
        else -> name
    }

    private fun isLauncherFilter(e: Element) = e.tag == "intent-filter" &&
        e.children.any { it.tag == "action" && it.values["name"] == "android.intent.action.MAIN" } &&
        e.children.any { it.tag == "category" && it.values["name"] == "android.intent.category.LAUNCHER" }

    private fun activity(all: List<Element>, name: String): Element =
        all.firstOrNull { (it.tag == "activity" || it.tag == "activity-alias") && full(all, it.values["name"].orEmpty()) == name }
            ?: throw IllegalArgumentException("Screen not found: $name")

    fun screens(data: ByteArray): List<Screen> {
        val all = elements(data)
        return all.filter { it.tag == "activity" || it.tag == "activity-alias" }.map { e ->
            Screen(full(all, e.values["name"].orEmpty()), e.children.any(::isLauncherFilter), e.values["exported"])
        }
    }

    private fun splice(data: ByteArray, from: Int, to: Int, insert: ByteArray): ByteArray {
        val out = data.copyOfRange(0, from) + insert + data.copyOfRange(to, data.size)
        le(out).putInt(4, out.size)
        return out
    }

    /** Removes an activity and any alias pointing at it. Code that still starts it will crash. */
    fun removeScreen(data: ByteArray, name: String): ByteArray {
        val all = elements(data)
        val target = activity(all, name)
        val doomed = listOf(target) + all.filter {
            it.tag == "activity-alias" && it !== target && full(all, it.values["targetActivity"].orEmpty()) == name
        }
        require(doomed.none { d -> d.children.any(::isLauncherFilter) }) {
            "This is the start screen. Set another start screen first."
        }
        return doomed.sortedByDescending { it.start }.fold(data) { d, e -> splice(d, e.start, e.end, ByteArray(0)) }
    }

    /** Moves the MAIN/LAUNCHER filter to [name], e.g. to skip a splash screen. */
    fun setStartScreen(data: ByteArray, name: String): ByteArray {
        var all = elements(data)
        require(activity(all, name).children.none(::isLauncherFilter)) { "Already the start screen" }
        val filter = all.firstOrNull(::isLauncherFilter) ?: throw IllegalArgumentException("No start screen found")
        val source = filter.parent!!
        val exported = source.attrs.firstOrNull { it.first == "exported" }
            ?.let { data.copyOfRange(it.second, it.second + 20) }
        val chunk = data.copyOfRange(filter.start, filter.end)
        var out = splice(data, filter.start, filter.end, ByteArray(0))
        all = elements(out)
        out = splice(out, activity(all, name).endChunk, activity(all, name).endChunk, chunk)

        // Android 12+ refuses to install an activity with an intent filter but no exported="true".
        all = elements(out)
        val target = activity(all, name)
        return if (target.attrs.any { it.first == "exported" }) {
            setBoolean(out, target, "exported", true)
        } else if (exported != null) {
            addExported(out, target, exported)
        } else {
            out // the source had none either, so the app targets an older SDK
        }
    }

    private fun resourceIds(data: ByteArray): IntArray {
        val b = le(data)
        var off = b.getShort(2).toInt()
        while (off + 8 <= data.size) {
            val size = b.getInt(off + 4)
            if (b.getShort(off).toInt() == 0x0180) return IntArray((size - 8) / 4) { b.getInt(off + 8 + it * 4) }
            off += size
        }
        return IntArray(0)
    }

    /** Inserts a copy of an exported="..." attribute; attributes must stay ordered by resource id. */
    private fun addExported(data: ByteArray, e: Element, template: ByteArray): ByteArray {
        val attr = template.copyOf()
        le(attr).putInt(8, -1).putInt(16, -1).put(15, 0x12)
        val ids = resourceIds(data)
        val b = le(data)
        val position = e.attrs.indexOfFirst {
            val id = ids.getOrNull(b.getInt(it.second + 4))
            id == null || id > ATTR_EXPORTED
        }.let { if (it < 0) e.attrs.size else it }
        val header = b.getShort(e.start + 2).toInt()
        val ext = e.start + header
        val at = ext + (b.getShort(ext + 8).toInt()) + position * (b.getShort(ext + 10).toInt())
        require(b.getShort(ext + 10).toInt() == 20) { "Unexpected attribute size" }
        val out = splice(data, at, at, attr)
        val o = le(out)
        o.putInt(e.start + 4, o.getInt(e.start + 4) + 20)
        o.putShort(ext + 12, (o.getShort(ext + 12) + 1).toShort())
        // id/class/style indexes are 1-based positions and shift when something is inserted before them.
        for (field in listOf(14, 16, 18)) {
            val v = o.getShort(ext + field).toInt()
            if (v > position) o.putShort(ext + field, (v + 1).toShort())
        }
        return out
    }

    private fun setBoolean(data: ByteArray, e: Element, attr: String, value: Boolean): ByteArray {
        val at = e.attrs.firstOrNull { it.first == attr }?.second
            ?: throw IllegalArgumentException("<${e.tag}> does not declare $attr; adding it is not supported here")
        val out = data.copyOf()
        le(out).putInt(at + 8, -1).put(at + 15, 0x12).putInt(at + 16, if (value) -1 else 0)
        return out
    }

    /** Changes an already declared boolean on <application>, such as debuggable or allowBackup. */
    fun setApplicationFlag(data: ByteArray, attr: String, value: Boolean): ByteArray {
        val app = elements(data).firstOrNull { it.tag == "application" } ?: error("No <application>")
        return setBoolean(data, app, attr, value)
    }

    fun setExported(data: ByteArray, screen: String, value: Boolean): ByteArray =
        setBoolean(data, activity(elements(data), screen), "exported", value)
}
