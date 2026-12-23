package com.apkforge.pro.core

import java.io.ByteArrayOutputStream
import java.io.File
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.security.MessageDigest
import java.security.PrivateKey
import java.security.Signature
import java.security.cert.X509Certificate

/**
 * APK Signature Scheme v2 signer (RSA PKCS#1 v1.5 with SHA-256), as described on source.android.com.
 * v2 alone is enough for Android 7.0+. No v1 or v3 signature is written.
 */
object ApkSignerV2 {

    private const val RSA_SHA256 = 0x0103
    private const val V2_BLOCK_ID = 0x7109871a
    private const val CHUNK = 1 shl 20

    private fun le(n: Int, fill: ByteBuffer.() -> Unit): ByteArray =
        ByteBuffer.allocate(n).order(ByteOrder.LITTLE_ENDIAN).apply(fill).array()

    private fun prefixed(vararg parts: ByteArray): ByteArray {
        val body = ByteArrayOutputStream()
        parts.forEach { body.write(it) }
        return le(4) { putInt(body.size()) } + body.toByteArray()
    }

    /** Aligns [input] (which also drops old v2+ blocks), then writes a signed copy to [output]. */
    fun sign(input: File, output: File, key: PrivateKey, certificate: X509Certificate) {
        require(input.canonicalFile != output.canonicalFile) { "Input and output must differ" }
        val aligned = File(output.path + ".aligned")
        var done = false
        try {
            ZipAlign.align(input, aligned)
            RandomAccessFile(aligned, "r").use { f ->
                // ZipAlign writes an end record without comment, so it is the last 22 bytes.
                val end = ByteArray(22)
                f.seek(f.length() - 22)
                f.readFully(end)
                val e = ByteBuffer.wrap(end).order(ByteOrder.LITTLE_ENDIAN)
                val cdSize = e.getInt(12)
                val cdOffset = e.getInt(16).toLong() and 0xffffffffL
                val central = ByteArray(cdSize).also { f.seek(cdOffset); f.readFully(it) }

                val chunkDigests = ByteArrayOutputStream()
                var chunks = 0
                fun add(data: ByteArray, n: Int) {
                    val md = MessageDigest.getInstance("SHA-256")
                    md.update(le(5) { put(0xa5.toByte()).putInt(n) })
                    md.update(data, 0, n)
                    chunkDigests.write(md.digest())
                    chunks++
                }
                val buf = ByteArray(CHUNK)
                f.seek(0)
                var left = cdOffset
                while (left > 0) {
                    val n = minOf(left, CHUNK.toLong()).toInt()
                    f.readFully(buf, 0, n)
                    add(buf, n)
                    left -= n
                }
                var at = 0
                while (at < central.size) {
                    val n = minOf(central.size - at, CHUNK)
                    add(central.copyOfRange(at, at + n), n)
                    at += n
                }
                // For digesting, the end record points at the signing block, which starts at cdOffset.
                add(end, end.size)
                val top = MessageDigest.getInstance("SHA-256").run {
                    update(le(5) { put(0x5a).putInt(chunks) })
                    update(chunkDigests.toByteArray())
                    digest()
                }

                val algorithm = le(4) { putInt(RSA_SHA256) }
                val signedData = prefixed(
                    prefixed(prefixed(algorithm, prefixed(top))), // digests
                    prefixed(prefixed(certificate.encoded)),      // certificates
                    prefixed()                                    // additional attributes
                )
                // signedData carries its own length prefix; the signature covers the content only.
                val signature = Signature.getInstance("SHA256withRSA").run {
                    initSign(key)
                    update(signedData, 4, signedData.size - 4)
                    sign()
                }
                val signer = prefixed(
                    signedData,
                    prefixed(prefixed(algorithm, prefixed(signature))),
                    prefixed(certificate.publicKey.encoded)
                )
                val value = prefixed(signer) // sequence of length-prefixed signers
                val pair = le(12) { putLong(value.size + 4L).putInt(V2_BLOCK_ID) } + value
                val blockSize = pair.size + 24L
                val block = le(8) { putLong(blockSize) } + pair + le(8) { putLong(blockSize) } +
                    "APK Sig Block 42".toByteArray(Charsets.US_ASCII)

                e.putInt(16, (cdOffset + block.size).toInt())
                output.outputStream().buffered().use { out ->
                    f.seek(0)
                    var rest = cdOffset
                    while (rest > 0) {
                        val n = minOf(rest, CHUNK.toLong()).toInt()
                        f.readFully(buf, 0, n)
                        out.write(buf, 0, n)
                        rest -= n
                    }
                    out.write(block)
                    out.write(central)
                    out.write(end)
                }
            }
            done = true
        } finally {
            aligned.delete()
            if (!done) output.delete()
        }
    }
}
