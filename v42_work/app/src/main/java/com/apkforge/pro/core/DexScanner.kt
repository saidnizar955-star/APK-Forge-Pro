package com.apkforge.pro.core

import java.io.File
import java.security.MessageDigest
import java.util.zip.ZipFile

/** Scans the DEX files of an APK (or a single .dex) for links and well-known SDKs. */
object DexScanner {

    private val URL = Regex("""\b(https?|wss?|ftp)://[^\s"'<>\\]{4,}""")

    private val SDKS = mapOf(
        "com.google.android.gms.ads." to "Google AdMob (ads)",
        "com.google.firebase.analytics." to "Firebase Analytics",
        "com.facebook.ads." to "Meta Audience Network (ads)",
        "com.facebook.appevents." to "Meta App Events (analytics)",
        "com.appsflyer." to "AppsFlyer (attribution)",
        "com.adjust.sdk." to "Adjust (attribution)",
        "com.unity3d.ads." to "Unity Ads",
        "com.applovin." to "AppLovin (ads)",
        "com.onesignal." to "OneSignal (push)",
        "okhttp3." to "OkHttp (network)",
        "retrofit2." to "Retrofit (network)"
    )

    private fun dexFiles(file: File): Sequence<DexInspector.Info> = sequence {
        if (file.extension.equals("dex", true)) yield(DexInspector.parse(file))
        else ZipFile(file).use { zip ->
            val names = zip.entries().asSequence().map { it.name }
                .filter { it.matches(Regex("classes\\d*\\.dex")) }.toList()
            require(names.isNotEmpty()) { "No DEX files in ${file.name}" }
            for (n in names) yield(DexInspector.parse(zip.getInputStream(zip.getEntry(n)).use { it.readBytes() }))
        }
    }

    fun urlsIn(strings: List<String>): List<String> =
        strings.flatMap { s -> URL.findAll(s).map { it.value }.toList() }.distinct().sorted()

    fun links(file: File, filter: String): String {
        val found = urlsIn(dexFiles(file).flatMap { it.pool.asSequence() }.toList())
            .filter { it.contains(filter, ignoreCase = true) }
        return "Links in DEX: ${found.size}\n" + found.take(500).joinToString("\n")
    }

    /** Matches class prefixes, so renamed (obfuscated) libraries are not detected. */
    fun sdks(file: File): String {
        val classes = dexFiles(file).flatMap { it.classes.asSequence() }.toList()
        val found = SDKS.filterKeys { prefix -> classes.any { it.startsWith(prefix) } }.values
        return "Known SDKs found: ${found.size}\n" + found.joinToString("\n") +
            "\n\nObfuscated libraries are not detected."
    }

    fun hashes(file: File): String = listOf("MD5", "SHA-1", "SHA-256").joinToString("\n") { algorithm ->
        val md = MessageDigest.getInstance(algorithm)
        file.inputStream().use { input ->
            val buf = ByteArray(64 * 1024)
            while (true) {
                val n = input.read(buf)
                if (n < 0) break
                md.update(buf, 0, n)
            }
        }
        "$algorithm: " + md.digest().joinToString("") { "%02x".format(it) }
    }
}
