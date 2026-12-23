package com.apkforge.pro.core

import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest

/** Web research + controlled artifact download for the Agent. Downloads are never executed automatically. */
object WebTools {
    private const val SEARCH_ENDPOINT = "https://api.deepseek.com/v1/tools/search"
    private const val FETCH_ENDPOINT = "https://api.deepseek.com/v1/tools/fetch"
    private const val MAX_DOWNLOAD = 50L * 1024L * 1024L

    data class Result(val text: String, val url: String = "")

    fun search(apiKey: String, query: String, count: Int = 8): String {
        require(apiKey.isNotBlank()) { "Web search needs a DeepSeek API key." }
        require(query.isNotBlank()) { "Search query is empty." }
        val body = Json.write(mapOf("query" to query.take(10_000), "count" to count.coerceIn(1, 20)))
        val response = postJson(SEARCH_ENDPOINT, apiKey, body)
        val root = Json.read(response) as? Map<*, *> ?: error("Invalid search response")
        val results = root["results"] as? List<*> ?: emptyList<Any>()
        if (results.isEmpty()) return "No web results."
        return buildString {
            results.forEachIndexed { i, raw ->
                val r = raw as? Map<*, *> ?: return@forEachIndexed
                appendLine("${i + 1}. ${r["title"] ?: "(untitled)"}")
                appendLine("URL: ${r["url"] ?: ""}")
                appendLine("${r["snippet"] ?: ""}")
                if (r["published_at"] != null) appendLine("Published: ${r["published_at"]}")
                appendLine()
            }
        }.take(24_000)
    }

    fun fetch(apiKey: String, url: String): String {
        require(apiKey.isNotBlank()) { "URL reading needs a DeepSeek API key." }
        require(url.startsWith("https://")) { "Only HTTPS URLs are allowed." }
        val body = Json.write(mapOf("url" to url))
        return postJson(FETCH_ENDPOINT, apiKey, body).take(40_000)
    }

    fun download(base: File, url: String, suggestedName: String, approve: suspend (String, String, String) -> Boolean): String {
        require(url.startsWith("https://")) { "Only HTTPS downloads are allowed." }
        val name = suggestedName.ifBlank { URL(url).path.substringAfterLast('/').ifBlank { "download.bin" } }
            .replace(Regex("[^A-Za-z0-9._-]"), "_").take(120)
        val dir = File(base, ".forge/downloads").apply { mkdirs() }
        val out = File(dir, name)
        if (!approve("DOWNLOAD/${out.relativeTo(base).path}", "download from $url", "save as ${out.name}")) return "User rejected download."
        val c = URL(url).openConnection() as HttpURLConnection
        try {
            c.requestMethod = "GET"
            c.connectTimeout = 20_000
            c.readTimeout = 120_000
            c.instanceFollowRedirects = true
            c.setRequestProperty("User-Agent", "APKForge-Agent/32")
            val code = c.responseCode
            require(code in 200..299) { "Download HTTP $code" }
            val declared = c.contentLengthLong
            require(declared <= MAX_DOWNLOAD || declared < 0) { "Download exceeds 50 MB limit." }
            var total = 0L
            val tmp = File(dir, ".${name}.part")
            c.inputStream.use { input -> tmp.outputStream().use { output ->
                val buf = ByteArray(32 * 1024)
                while (true) {
                    val n = input.read(buf)
                    if (n < 0) break
                    total += n
                    require(total <= MAX_DOWNLOAD) { "Download exceeded 50 MB limit." }
                    output.write(buf, 0, n)
                }
            }}
            require(tmp.renameTo(out)) { "Could not finalize download." }
            val sha = sha256(out)
            return "DOWNLOAD_OK\nFILE: ${out.relativeTo(base).path}\nSIZE: $total\nSHA256: $sha\nCONTENT_TYPE: ${c.contentType ?: "unknown"}\nNOTE: downloaded artifact is inert; it was NOT executed."
        } finally {
            c.disconnect()
        }
    }


    fun listDownloads(base: File): String {
        val dir = File(base, ".forge/downloads")
        if (!dir.isDirectory) return "No downloaded artifacts."
        return dir.listFiles()?.filter { it.isFile && !it.name.endsWith(".part") }
            ?.sortedByDescending { it.lastModified() }
            ?.take(30)
            ?.joinToString("\n") { "${it.relativeTo(base).path} · ${it.length()} bytes · ${sha256(it).take(12)}…" }
            .orEmpty().ifBlank { "No downloaded artifacts." }
    }

    fun inspect(base: File, path: String): String {
        val file = Files2.safeResolve(base, path)
        require(file.isFile) { "Downloaded file not found: $path" }
        return "FILE: ${file.relativeTo(base).path}\nSIZE: ${file.length()}\nSHA256: ${sha256(file)}\nEXTENSION: ${file.extension}\nEXECUTABLE_AUTO_RUN: false"
    }

    private fun sha256(file: File): String {
        val md = MessageDigest.getInstance("SHA-256")
        file.inputStream().use { input ->
            val buf = ByteArray(32 * 1024)
            while (true) { val n = input.read(buf); if (n < 0) break; md.update(buf, 0, n) }
        }
        return md.digest().joinToString("") { "%02x".format(it) }
    }

    private fun postJson(endpoint: String, apiKey: String, body: String): String {
        val c = URL(endpoint).openConnection() as HttpURLConnection
        try {
            c.requestMethod = "POST"
            c.connectTimeout = 20_000
            c.readTimeout = 90_000
            c.doOutput = true
            c.setRequestProperty("Content-Type", "application/json")
            c.setRequestProperty("Authorization", "Bearer ${apiKey.trim()}")
            c.outputStream.use { it.write(body.toByteArray(Charsets.UTF_8)) }
            val code = c.responseCode
            val reply = (if (code in 200..299) c.inputStream else c.errorStream)?.use { it.readBytes().toString(Charsets.UTF_8) }.orEmpty()
            if (code !in 200..299) error("Web API error $code: ${reply.take(500)}")
            return reply
        } finally { c.disconnect() }
    }
}
