package com.apkforge.pro.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.ByteArrayOutputStream
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.zip.CRC32
import java.util.zip.ZipEntry
import java.util.zip.ZipFile
import java.util.zip.ZipOutputStream

class CoreTest {
    @get:Rule val tmp = TemporaryFolder()

    private fun zip(name: String, entries: List<Pair<String, ByteArray>>, stored: Set<String> = emptySet()): File {
        val f = tmp.newFile(name)
        ZipOutputStream(f.outputStream()).use { z ->
            for ((n, data) in entries) {
                val e = ZipEntry(n)
                if (n in stored) {
                    e.method = ZipEntry.STORED
                    e.size = data.size.toLong()
                    e.crc = CRC32().apply { update(data) }.value
                }
                z.putNextEntry(e)
                z.write(data)
                z.closeEntry()
            }
        }
        return f
    }

    private fun le(size: Int, fill: ByteBuffer.() -> Unit): ByteArray =
        ByteBuffer.allocate(size).order(ByteOrder.LITTLE_ENDIAN).apply(fill).array()

    /** Hand-built binary manifest: <manifest package="a.b"><uses-permission name="p.X"/></manifest> */
    private fun axml(utf8: Boolean): ByteArray {
        val strings = listOf("manifest", "package", "a.b", "uses-permission", "name", "p.X")
        val data = ByteArrayOutputStream()
        val offsets = strings.map { s ->
            val at = data.size()
            if (utf8) {
                data.write(s.length); data.write(s.length); data.write(s.toByteArray()); data.write(0)
            } else {
                data.write(le(2) { putShort(s.length.toShort()) })
                data.write(s.toByteArray(Charsets.UTF_16LE)); data.write(0); data.write(0)
            }
            at
        }
        while (data.size() % 4 != 0) data.write(0)
        val poolSize = 28 + strings.size * 4 + data.size()
        val pool = le(poolSize) {
            putShort(1).putShort(28).putInt(poolSize).putInt(strings.size).putInt(0)
            putInt(if (utf8) 0x100 else 0).putInt(28 + strings.size * 4).putInt(0)
            offsets.forEach { putInt(it) }
            put(data.toByteArray())
        }
        fun start(tag: Int, attr: Int, value: Int) = le(56) {
            putShort(0x0102).putShort(16).putInt(56).putInt(1).putInt(-1)
            putInt(-1).putInt(tag).putShort(20).putShort(20).putShort(1).putShort(0).putShort(0).putShort(0)
            putInt(-1).putInt(attr).putInt(value).putShort(8).put(0).put(3).putInt(value)
        }
        fun end(tag: Int) = le(24) { putShort(0x0103).putShort(16).putInt(24).putInt(1).putInt(-1).putInt(-1).putInt(tag) }
        val body = pool + start(0, 1, 2) + start(3, 4, 5) + end(3) + end(0)
        return le(8) { putShort(3).putShort(8).putInt(8 + body.size) } + body
    }

    @Test fun manifestDecodesInBothEncodings() {
        for (utf8 in listOf(true, false)) {
            val info = ManifestInfo.from(axml(utf8))
            assertEquals("a.b", info.packageName)
            assertEquals(listOf("p.X"), info.permissions)
            assertTrue(info.xml.contains("<uses-permission name=\"p.X\"/>"))
        }
    }

    @Test(expected = IllegalArgumentException::class)
    fun truncatedManifestIsRejected() {
        ManifestInfo.from(axml(true).copyOf(60))
    }

    @Test fun analyzeReportsManifestAndIntegrity() {
        val apk = zip("a.apk", listOf("AndroidManifest.xml" to axml(true), "classes.dex" to byteArrayOf(1)))
        val r = ApkAnalyzer.analyze(apk)
        assertTrue(r.isValidZip)
        assertEquals(listOf("p.X"), r.permissions)
        assertTrue(r.signatureSchemes.isEmpty())
        assertTrue(ApkAnalyzer.checkIntegrity(apk).startsWith("OK"))
        assertEquals(1, ApkAnalyzer.searchInApk(apk, "p.x").size)
    }

    @Test(expected = IllegalArgumentException::class)
    fun zipSlipIsBlocked() {
        ApkAnalyzer.extractApk(zip("evil.apk", listOf("../escape.txt" to byteArrayOf(1))), tmp.newFolder("out"))
    }

    @Test fun alignKeepsContentAndAlignsStoredEntries() {
        val entries = listOf("x" to ByteArray(3) { 7 }, "lib/arm64-v8a/l.so" to ByteArray(99) { 1 },
            "res/raw.bin" to ByteArray(5) { 2 }, "c.txt" to "hello".repeat(100).toByteArray())
        val src = zip("u.apk", entries, stored = setOf("x", "lib/arm64-v8a/l.so", "res/raw.bin"))
        val out = File(tmp.root, "al.apk")
        ZipAlign.align(src, out)
        assertEquals(emptyList<String>(), ZipAlign.misaligned(out))
        ZipFile(out).use { z ->
            for ((n, data) in entries) assertTrue(z.getInputStream(z.getEntry(n)).readBytes().contentEquals(data))
        }
    }

    @Test fun replaceSkipsBinaryAndBacksUp() {
        val root = tmp.newFolder("p")
        val text = File(root, "a.xml").apply { writeText("foo foo") }
        val binary = File(root, "b.xml").apply { writeBytes(axml(true)) }
        val before = binary.readBytes()
        val pm = ProjectManager(root)
        val backup = pm.newBackupDir("replace")
        val r = SearchEngine.replace(root, "a", "z", backup)
        assertTrue(binary.readBytes().contentEquals(before))
        assertEquals(0, r.occurrences)
        assertEquals(2, SearchEngine.replace(root, "foo", "bar", backup).occurrences)
        assertEquals("bar bar", text.readText())
        assertEquals("foo foo", File(backup, "a.xml").readText())
        assertFalse(backup.path.startsWith(root.path + File.separator))
    }

    @Test fun flatProjectSnapshots() {
        val root = tmp.newFolder("flat")
        File(root, "f.txt").writeText("1")
        val pm = ProjectManager(root)
        assertEquals(root, pm.source)
        assertEquals("1", File(pm.snapshot(), "f.txt").readText())
    }

    @Test fun diffShowsOnlyRealChanges() {
        val d = DiffEngine.textDiff("a\nb\nc\nd", "a\nX\nc\nd\ne")
        assertTrue(d.contains("- b") && d.contains("+ X") && d.contains("+ e"))
        assertFalse(d.contains("- c"))
        assertTrue(DiffEngine.textDiff("a", "a").contains("(identical)"))
    }

    @Test fun dexParsesSyntheticFile() {
        val data = ByteArray(0xa0)
        val b = ByteBuffer.wrap(data).order(ByteOrder.LITTLE_ENDIAN)
        b.put("dex\n035\u0000".toByteArray())
        b.putInt(0x28, 0x12345678)
        b.putInt(0x38, 1).putInt(0x3c, 0x70)
        b.putInt(0x40, 1).putInt(0x44, 0x74)
        b.putInt(0x60, 1).putInt(0x64, 0x78)
        b.putInt(0x70, 0x98).putInt(0x74, 0)
        b.position(0x98); b.put(5).put("La/B;".toByteArray()).put(0)
        assertEquals(listOf("a.B"), DexInspector.parse(data).classes)
    }

    /** Runs against a real shared library of the build machine when one is present. */
    @Test fun elfReadsRealLibrary() {
        val lib = File("/usr/lib/x86_64-linux-gnu/libz.so.1")
        org.junit.Assume.assumeTrue(lib.exists())
        val info = ElfInspector.parse(lib)
        assertEquals(64, info.bits)
        assertTrue(info.symbols.any { it.name == "inflate" && it.exported })
    }

    @Test fun armTemplatesMatchArchitectureEncodings() {
        assertEquals("20 00 80 52 C0 03 5F D6", SoPatcher.toHex(SoPatcher.returnValue(SoPatcher.Arch.ARM64, 1)))
        assertEquals("1F 20 03 D5", SoPatcher.toHex(SoPatcher.nop(SoPatcher.Arch.ARM64)))
        assertEquals("01 00 A0 E3 1E FF 2F E1", SoPatcher.toHex(SoPatcher.returnValue(SoPatcher.Arch.ARM32, 1)))
        assertEquals("01 20 70 47", SoPatcher.toHex(SoPatcher.returnValue(SoPatcher.Arch.THUMB, 1)))
    }

    @Test fun patchChecksExpectedBytesAndUndoes() {
        val f = tmp.newFile("x.so").apply { writeBytes(byteArrayOf(1, 2, 3, 4, 5)) }
        assertEquals(listOf(1L), SoPatcher.find(f, "02 ?? 04"))
        val rejected = runCatching { SoPatcher.patch(f, 1, byteArrayOf(9), byteArrayOf(7)) }
        assertTrue(rejected.isFailure)
        SoPatcher.patch(f, 1, byteArrayOf(9), byteArrayOf(2))
        assertEquals(9.toByte(), f.readBytes()[1])
        assertTrue(SoPatcher.undo(f))
        assertTrue(f.readBytes().contentEquals(byteArrayOf(1, 2, 3, 4, 5)))
        assertFalse(SoPatcher.undo(f))
    }

    @Test fun repackReplacesOneEntryAndDropsSignature() {
        val apk = zip("s.apk", listOf("lib/arm64-v8a/l.so" to byteArrayOf(1), "META-INF/C.RSA" to byteArrayOf(2),
            "a" to byteArrayOf(3)), stored = setOf("lib/arm64-v8a/l.so"))
        val patched = tmp.newFile("l.so").apply { writeBytes(byteArrayOf(8, 8)) }
        val out = File(tmp.root, "r.apk")
        SoPatcher.repack(apk, "lib/arm64-v8a/l.so", patched, out)
        ZipFile(out).use { z ->
            assertEquals(null, z.getEntry("META-INF/C.RSA"))
            assertTrue(z.getInputStream(z.getEntry("lib/arm64-v8a/l.so")).readBytes().contentEquals(byteArrayOf(8, 8)))
        }
        assertEquals(emptyList<String>(), ZipAlign.misaligned(out))
    }

    /** <manifest package="a.b"><application debuggable="false"> Splash(launcher, exported), Main, Extra </application></manifest> */
    private fun screensManifest(): ByteArray {
        val names = listOf("name", "exported", "debuggable", "manifest", "package", "a.b", "application", "activity",
            ".Splash", ".Main", ".Extra", "intent-filter", "action", "category",
            "android.intent.action.MAIN", "android.intent.category.LAUNCHER")
        fun i(s: String) = names.indexOf(s)
        val data = ByteArrayOutputStream()
        val offsets = names.map { s -> data.size().also { data.write(s.length); data.write(s.length); data.write(s.toByteArray()); data.write(0) } }
        while (data.size() % 4 != 0) data.write(0)
        val size = 28 + names.size * 4 + data.size()
        val pool = le(size) {
            putShort(1).putShort(28).putInt(size).putInt(names.size).putInt(0).putInt(0x100).putInt(28 + names.size * 4).putInt(0)
            offsets.forEach { putInt(it) }
            put(data.toByteArray())
        }
        val map = le(20) { putShort(0x180).putShort(8).putInt(20).putInt(0x01010003).putInt(0x01010010).putInt(0x0101000f) }
        fun start(tag: String, vararg attrs: Triple<String, Int, Int>): ByteArray {
            val n = 36 + attrs.size * 20
            return le(n) {
                putShort(0x102).putShort(16).putInt(n).putInt(1).putInt(-1).putInt(-1).putInt(i(tag))
                putShort(20).putShort(20).putShort(attrs.size.toShort()).putShort(0).putShort(0).putShort(0)
                attrs.forEach { (a, type, v) ->
                    putInt(-1).putInt(i(a)).putInt(if (type == 3) v else -1).putShort(8).put(0).put(type.toByte()).putInt(v)
                }
            }
        }
        fun end(tag: String) = le(24) { putShort(0x103).putShort(16).putInt(24).putInt(1).putInt(-1).putInt(-1).putInt(i(tag)) }
        fun named(tag: String, v: String) = start(tag, Triple("name", 3, i(v))) + end(tag)
        val body = pool + map + start("manifest", Triple("package", 3, i("a.b"))) +
            start("application", Triple("debuggable", 0x12, 0)) +
            start("activity", Triple("name", 3, i(".Splash")), Triple("exported", 0x12, -1)) +
            start("intent-filter") + named("action", "android.intent.action.MAIN") +
            named("category", "android.intent.category.LAUNCHER") + end("intent-filter") + end("activity") +
            named("activity", ".Main") + named("activity", ".Extra") + end("application") + end("manifest")
        return le(8) { putShort(3).putShort(8).putInt(8 + body.size) } + body
    }

    @Test fun startScreenMovesAndGetsExported() {
        val out = ManifestEditor.setStartScreen(screensManifest(), "a.b.Main")
        val screens = ManifestEditor.screens(out).associateBy { it.name }
        assertTrue(screens.getValue("a.b.Main").launcher)
        assertEquals("true", screens.getValue("a.b.Main").exported)
        assertFalse(screens.getValue("a.b.Splash").launcher)
        val removed = ManifestEditor.removeScreen(out, "a.b.Splash")
        assertEquals(listOf("a.b.Main", "a.b.Extra"), ManifestEditor.screens(removed).map { it.name })
        assertEquals(removed.size, ByteBuffer.wrap(removed).order(ByteOrder.LITTLE_ENDIAN).getInt(4))
    }

    @Test fun startScreenCannotBeDeleted() {
        assertTrue(runCatching { ManifestEditor.removeScreen(screensManifest(), "a.b.Splash") }.isFailure)
    }

    @Test fun applicationFlagChangesInPlace() {
        val out = ManifestEditor.setApplicationFlag(screensManifest(), "debuggable", true)
        assertTrue(ManifestInfo.from(out).debuggable)
    }

    @Test fun rebuildDeletesReplacesAndAdds() {
        val apk = zip("e.apk", listOf("a" to byteArrayOf(1), "b" to byteArrayOf(2)))
        val f = tmp.newFile("n").apply { writeBytes(byteArrayOf(9)) }
        val out = File(tmp.root, "e2.apk")
        ApkRebuilder.rebuild(apk, mapOf("a" to null, "b" to f, "assets/c" to f), out)
        ZipFile(out).use { z ->
            assertEquals(null, z.getEntry("a"))
            assertEquals(9, z.getInputStream(z.getEntry("b")).read())
            assertEquals(9, z.getInputStream(z.getEntry("assets/c")).read())
        }
    }

    /** One-request HTTP server on a plain socket. Returns the request text through [seen]. */
    private fun serveOnce(status: String, reply: String, seen: StringBuilder): Pair<String, Thread> {
        val server = java.net.ServerSocket(0, 1, java.net.InetAddress.getByName("127.0.0.1"))
        val thread = Thread {
            server.use { it.accept().use { socket ->
                val input = socket.getInputStream()
                val head = StringBuilder()
                while (!head.endsWith("\r\n\r\n")) head.append(input.read().toChar())
                val length = Regex("(?i)content-length: *(\\d+)").find(head)!!.groupValues[1].toInt()
                val body = ByteArray(length)
                java.io.DataInputStream(input).readFully(body)
                seen.append(head).append(body.toString(Charsets.UTF_8))
                val bytes = reply.toByteArray()
                socket.getOutputStream().apply {
                    write("HTTP/1.1 $status\r\nContent-Length: ${bytes.size}\r\nConnection: close\r\n\r\n".toByteArray())
                    write(bytes)
                    flush()
                }
            } }
        }
        thread.start()
        return "http://127.0.0.1:${server.localPort}/" to thread
    }

    @Test fun aiClientSendsKeyAndReadsReply() {
        val seen = StringBuilder()
        val (url, thread) = serveOnce("200 OK", """{"content":[{"type":"text","text":"مرحبا \"x\""}],"stop_reason":"end_turn"}""", seen)
        assertEquals("مرحبا \"x\"", AiClient.ask("k", "m", "q\n\"z\"", "ctx", url))
        thread.join()
        assertTrue(seen.contains("x-api-key: k"))
        val sent = Json.read(seen.substring(seen.indexOf("{"))) as Map<*, *>
        assertEquals("<context>\nctx\n</context>\n\nq\n\"z\"", ((sent["messages"] as List<*>)[0] as Map<*, *>)["content"])

        val (bad, other) = serveOnce("401 Unauthorized", """{"error":{"message":"bad key"}}""", StringBuilder())
        val failure = runCatching { AiClient.ask("bad", "m", "q", "", bad) }.exceptionOrNull()
        other.join()
        assertEquals("API error 401: bad key", failure?.message)
    }

    /** Signs with a throwaway keytool key; checks block detection, content and alignment. */
    @Test fun v2SignedApkStaysReadableAndAligned() {
        val ks = File(tmp.root, "k.p12")
        val keytool = System.getProperty("java.home") + "/bin/keytool"
        val made = ProcessBuilder(keytool, "-genkeypair", "-keystore", ks.path, "-storetype", "PKCS12",
            "-storepass", "secret1", "-alias", "a", "-keyalg", "RSA", "-keysize", "2048", "-dname", "CN=t", "-validity", "2")
            .redirectErrorStream(true).start()
        made.inputStream.readBytes()
        assertEquals(0, made.waitFor())
        val store = java.security.KeyStore.getInstance("PKCS12")
        ks.inputStream().use { store.load(it, "secret1".toCharArray()) }
        val big = ByteArray(3_000_000) { (it * 31).toByte() }
        val apk = zip("in.apk", listOf("lib/arm64-v8a/l.so" to big, "a" to byteArrayOf(1)), stored = setOf("lib/arm64-v8a/l.so"))
        val out = File(tmp.root, "signed.apk")
        ApkSignerV2.sign(apk, out, store.getKey("a", "secret1".toCharArray()) as java.security.PrivateKey,
            store.getCertificate("a") as java.security.cert.X509Certificate)
        assertEquals(listOf("v2"), SigningBlock.schemes(out))
        assertEquals(emptyList<String>(), ZipAlign.misaligned(out))
        ZipFile(out).use { z -> assertTrue(z.getInputStream(z.getEntry("lib/arm64-v8a/l.so")).readBytes().contentEquals(big)) }
        System.getProperty("keep.apk")?.let { out.copyTo(File(it), overwrite = true) }
    }

    @Test fun permissionAuditFlagsOnlyWatchedOnes() {
        val found = PermissionAudit.flagged(listOf("android.permission.READ_SMS", "android.permission.INTERNET"))
        org.junit.Assert.assertEquals(listOf("READ_SMS"), found.map { it.first })
    }

    @Test fun dexScannerExtractsDistinctLinks() {
        val links = DexScanner.urlsIn(listOf("go to https://a.example/x now", "https://a.example/x", "nothing"))
        org.junit.Assert.assertEquals(listOf("https://a.example/x"), links)
    }

    @Test fun aiRequestKeepsEarlierTurnsInOrder() {
        val body = Json.read(AiClient.requestBody("m", "second", "", listOf("first" to "reply"))) as Map<*, *>
        val roles = (body["messages"] as List<*>).map { (it as Map<*, *>)["role"] }
        org.junit.Assert.assertEquals(listOf("user", "assistant", "user"), roles)
    }

    @Test fun apkToolsClassifyEntriesAndRejectNonElf() {
        org.junit.Assert.assertEquals("DEX code", ApkTools.category("classes2.dex"))
        org.junit.Assert.assertEquals("Resources", ApkTools.category("resources.arsc"))
        org.junit.Assert.assertNull(ApkTools.loadAlignment(ByteArray(8)))
    }

    @Test fun regexReplacePreviewsAppliesAndRestores() {
        val root = tmp.newFolder("re")
        val f = java.io.File(root, "a.txt").apply { writeText("v=1 v=2") }
        val backup = tmp.newFolder("bak")
        org.junit.Assert.assertEquals(2, SearchEngine.replace(root, "v=(\\d)", "n=$1", backup, true, true).occurrences)
        org.junit.Assert.assertEquals("v=1 v=2", f.readText())
        SearchEngine.replace(root, "v=(\\d)", "n=$1", backup, true)
        org.junit.Assert.assertEquals("n=1 n=2", f.readText())
        SearchEngine.restore(backup, root)
        org.junit.Assert.assertEquals("v=1 v=2", f.readText())
    }

    @Test fun agentEditsOnlyWhenApproved() {
        val root = tmp.newFolder("agent")
        val f = java.io.File(root, "a.txt").apply { writeText("old") }
        fun runWith(allow: Boolean) {
            val replies = mutableListOf(
                """{"stop_reason":"tool_use","content":[{"type":"tool_use","id":"1","name":"edit_file","input":{"path":"a.txt","old_text":"old","new_text":"new"}}]}""",
                """{"stop_reason":"end_turn","content":[{"type":"text","text":"done"}]}"""
            )
            val agent = AiAgent(root, tmp.newFolder("bak$allow"), { replies.removeAt(0) }, { _, _, _ -> allow }, {})
            kotlinx.coroutines.runBlocking { agent.run("m", "task") }
        }
        runWith(false)
        org.junit.Assert.assertEquals("old", f.readText())
        runWith(true)
        org.junit.Assert.assertEquals("new", f.readText())
    }
}
