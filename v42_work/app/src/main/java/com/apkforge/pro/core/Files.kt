package com.apkforge.pro.core

import java.io.File
import java.io.InputStream
import java.nio.ByteBuffer
import java.nio.charset.CodingErrorAction
import java.security.MessageDigest
import java.util.zip.CRC32

object Files2 {

    /** Resolves a ZIP entry name under [root]; rejects names that escape it (Zip Slip). */
    fun safeResolve(root: File, name: String): File {
        val base = root.canonicalFile
        val out = File(base, name).canonicalFile
        require(out.path.startsWith(base.path + File.separator)) { "Unsafe entry path: $name" }
        return out
    }

    data class Digest(val sha256: String, val size: Long, val crc32: Long)

    /** Hashes a stream in fixed-size chunks, so large entries do not have to fit in memory. */
    fun digest(input: InputStream): Digest {
        val md = MessageDigest.getInstance("SHA-256")
        val crc = CRC32()
        val buf = ByteArray(64 * 1024)
        var total = 0L
        while (true) {
            val n = input.read(buf)
            if (n < 0) break
            md.update(buf, 0, n)
            crc.update(buf, 0, n)
            total += n
        }
        return Digest(md.digest().joinToString("") { "%02x".format(it) }, total, crc.value)
    }

    /** Returns the text only if the bytes are valid UTF-8 without NUL; otherwise null. */
    fun decodeText(bytes: ByteArray): String? {
        if (bytes.any { it == 0.toByte() }) return null
        return try {
            Charsets.UTF_8.newDecoder()
                .onMalformedInput(CodingErrorAction.REPORT)
                .onUnmappableCharacter(CodingErrorAction.REPORT)
                .decode(ByteBuffer.wrap(bytes))
                .toString()
        } catch (_: Exception) { null }
    }
}
