package com.rayneodex.shizuku

import android.content.Context
import android.os.Build
import io.github.muntashirakon.adb.AbsAdbConnectionManager
import java.io.File
import java.security.KeyFactory
import java.security.KeyPairGenerator
import java.security.PrivateKey
import java.security.cert.Certificate
import java.security.cert.CertificateFactory
import java.security.spec.PKCS8EncodedKeySpec

/** Il debug wireless del telefono visto dall'app stessa. La chiave resta nei file privati dell'app, fuori dai backup. */
internal class AdbLink(context: Context) : AbsAdbConnectionManager() {
    private val key: PrivateKey
    private val certificate: Certificate

    init {
        setApi(Build.VERSION.SDK_INT)
        val dir = File(context.filesDir, "adb").apply { mkdirs() }
        val k = File(dir, "chiave")
        val c = File(dir, "certificato")
        val saved = try {
            KeyFactory.getInstance("RSA").generatePrivate(PKCS8EncodedKeySpec(k.readBytes())) to
                c.inputStream().use { CertificateFactory.getInstance("X.509").generateCertificate(it) }
        } catch (_: Exception) {
            null
        }
        if (saved != null) {
            key = saved.first
            certificate = saved.second
        } else {
            val pair = KeyPairGenerator.getInstance("RSA").apply { initialize(2048) }.generateKeyPair()
            key = pair.private
            certificate = SelfSigned.make(pair, "RayNeo Desk", System.currentTimeMillis())
            k.writeBytes(key.encoded)
            c.writeBytes(certificate.encoded)
        }
    }

    override fun getPrivateKey() = key
    override fun getCertificate() = certificate
    override fun getDeviceName() = "RayNeo Desk"
}
