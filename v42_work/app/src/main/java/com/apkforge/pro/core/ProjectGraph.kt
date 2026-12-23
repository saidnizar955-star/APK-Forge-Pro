package com.apkforge.pro.core

import java.io.File

/** Lightweight, offline architecture graph for decoded APK projects. */
object ProjectGraph {
    data class Node(val id: String, val type: String, val label: String, val path: String = "")
    data class Edge(val from: String, val to: String, val kind: String)
    data class Result(val nodes: List<Node>, val edges: List<Edge>, val summary: String)

    fun analyze(root: File): Result {
        val nodes = linkedMapOf<String, Node>()
        val edges = mutableListOf<Edge>()
        fun node(id: String, type: String, label: String, path: String = "") {
            if (nodes.size < 600) nodes.putIfAbsent(id, Node(id, type, label, path))
        }
        val manifest = File(root, "AndroidManifest.xml")
        if (manifest.isFile) {
            val xml = runCatching { manifest.readText() }.getOrDefault("")
            val pkg = Regex("""\bpackage\s*=\s*\"([^\"]+)\"""").find(xml)?.groupValues?.get(1) ?: "unknown"
            node("pkg:$pkg", "package", pkg, "AndroidManifest.xml")
            Regex("""<activity[^>]*android:name\s*=\s*\"([^\"]+)\"""").findAll(xml).forEach { m ->
                val name = m.groupValues[1]
                val id = "activity:$name"; node(id, "activity", name, "AndroidManifest.xml"); edges += Edge("pkg:$pkg", id, "declares")
            }
            Regex("""<service[^>]*android:name\s*=\s*\"([^\"]+)\"""").findAll(xml).forEach { m ->
                val name = m.groupValues[1]; val id = "service:$name"; node(id, "service", name, "AndroidManifest.xml"); edges += Edge("pkg:$pkg", id, "declares")
            }
            Regex("""<receiver[^>]*android:name\s*=\s*\"([^\"]+)\"""").findAll(xml).forEach { m ->
                val name = m.groupValues[1]; val id = "receiver:$name"; node(id, "receiver", name, "AndroidManifest.xml"); edges += Edge("pkg:$pkg", id, "declares")
            }
        }
        root.walkTopDown().filter { it.isFile && it.extension == "smali" && it.length() <= 2_000_000 }.take(450).forEach { f ->
            val text = runCatching { Files2.decodeText(f.readBytes()) }.getOrNull() ?: return@forEach
            val cls = Regex("""^\.class[^\n]*\s(L[^;]+;)""", RegexOption.MULTILINE).find(text)?.groupValues?.get(1) ?: return@forEach
            val label = cls.removePrefix("L").removeSuffix(";").replace('/', '.')
            val id = "class:$cls"; node(id, "class", label, f.relativeTo(root).path)
            Regex("""invoke-[^\n]+,\s*(L[^;]+;)->([^(:]+)\(""").findAll(text).take(40).forEach { m ->
                val target = m.groupValues[1]; val method = m.groupValues[2]
                val targetId = "class:$target"; node(targetId, "class", target.removePrefix("L").removeSuffix(";").replace('/', '.'))
                edges += Edge(id, targetId, method)
            }
        }
        val cleanEdges = edges.distinct().take(1200).filter { nodes.containsKey(it.from) && nodes.containsKey(it.to) }
        val counts = nodes.values.groupingBy { it.type }.eachCount()
        return Result(nodes.values.toList(), cleanEdges, "nodes=${nodes.size} edges=${cleanEdges.size} " + counts.entries.joinToString(" ") { "${it.key}=${it.value}" })
    }
}
