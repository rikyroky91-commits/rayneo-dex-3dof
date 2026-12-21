package com.rayneodex.shizuku

import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.math.BigInteger
import java.security.KeyPair
import java.security.Signature
import java.security.cert.CertificateFactory
import java.security.cert.X509Certificate

/** Certificato X.509 autofirmato per la chiave ADB dell'app, scritto a mano: Android non ha un modo pubblico per farlo. */
internal object SelfSigned {
    fun make(pair: KeyPair, name: String, serial: Long): X509Certificate {
        val algorithm = seq(oid(0x2A, 0x86, 0x48, 0x86, 0xF7, 0x0D, 0x01, 0x01, 0x0B), tlv(0x05)) // sha256WithRSAEncryption
        val who = seq(tlv(0x31, seq(oid(0x55, 0x04, 0x03), tlv(0x0C, name.toByteArray())))) // CN=
        val body = seq(
            tlv(0xA0, integer(BigInteger.TWO)), // versione 3
            integer(BigInteger.valueOf(serial)),
            algorithm,
            who,
            seq(tlv(0x17, "250101000000Z".toByteArray()), tlv(0x18, "20550101000000Z".toByteArray())),
            who,
            pair.public.encoded,
        )
        val signature = Signature.getInstance("SHA256withRSA").run { initSign(pair.private); update(body); sign() }
        val der = seq(body, algorithm, tlv(0x03, byteArrayOf(0) + signature))
        return CertificateFactory.getInstance("X.509").generateCertificate(ByteArrayInputStream(der)) as X509Certificate
    }

    private fun integer(v: BigInteger) = tlv(0x02, v.toByteArray())
    private fun oid(vararg b: Int) = tlv(0x06, ByteArray(b.size) { b[it].toByte() })
    private fun seq(vararg parts: ByteArray) = tlv(0x30, *parts)

    private fun tlv(tag: Int, vararg parts: ByteArray): ByteArray {
        val n = parts.sumOf { it.size }
        val out = ByteArrayOutputStream(n + 6)
        out.write(tag)
        when {
            n < 0x80 -> out.write(n)
            n < 0x100 -> { out.write(0x81); out.write(n) }
            else -> { out.write(0x82); out.write(n shr 8); out.write(n) }
        }
        for (p in parts) out.write(p)
        return out.toByteArray()
    }
}
