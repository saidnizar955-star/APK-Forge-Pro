package com.apkforge.pro.core

import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import java.io.File
import java.security.KeyPairGenerator
import java.security.KeyStore
import java.security.PrivateKey
import java.security.cert.X509Certificate

/**
 * A signing key kept in the Android Keystore. It stays the same while this app is installed,
 * so APKs signed here can update each other; uninstalling the app destroys it.
 */
object DeviceKey {
    private const val ALIAS = "apk_forge_signing"

    /** Signs with the user's own PKCS#12 (.p12/.pfx) keystore. Android cannot read .jks. */
    fun signWithKeystore(input: File, keystore: File, alias: String, password: String): File {
        val store = KeyStore.getInstance("PKCS12")
        keystore.inputStream().use { store.load(it, password.toCharArray()) }
        val key = store.getKey(alias, password.toCharArray()) as? PrivateKey
        requireNotNull(key) { "Alias not found in keystore: $alias" }
        require(key.algorithm == "RSA") { "Only RSA keys are supported" }
        val out = File(input.parentFile, input.name.removeSuffix(".apk") + "_signed.apk")
        ApkSignerV2.sign(input, out, key, store.getCertificate(alias) as X509Certificate)
        return out
    }

    fun sign(input: File): File {
        val store = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        if (!store.containsAlias(ALIAS)) {
            val generator = KeyPairGenerator.getInstance(KeyProperties.KEY_ALGORITHM_RSA, "AndroidKeyStore")
            generator.initialize(
                KeyGenParameterSpec.Builder(ALIAS, KeyProperties.PURPOSE_SIGN)
                    .setKeySize(2048)
                    .setDigests(KeyProperties.DIGEST_SHA256)
                    .setSignaturePaddings(KeyProperties.SIGNATURE_PADDING_RSA_PKCS1)
                    .build()
            )
            generator.generateKeyPair()
        }
        val out = File(input.parentFile, input.name.removeSuffix(".apk").removeSuffix("_unsigned") + "_signed.apk")
        ApkSignerV2.sign(
            input, out,
            store.getKey(ALIAS, null) as PrivateKey,
            store.getCertificate(ALIAS) as X509Certificate
        )
        return out
    }
}
