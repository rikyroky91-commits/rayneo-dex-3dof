package com.rayneodex.usb

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.nio.ByteBuffer
import java.nio.ByteOrder

/** Pacchetti costruiti secondo ar-drivers-rs: nessuno di noi ha ancora gli occhiali. */
class XrealImuTest {
    private fun ByteBuffer.put24(at: Int, v: Int) {
        put(at, v.toByte()); put(at + 1, (v shr 8).toByte()); put(at + 2, (v shr 16).toByte())
    }

    /** Valori grezzi nell'ordine del pacchetto. */
    private fun sample(ns: Long, gyro: IntArray, acc: IntArray): ByteBuffer = ByteBuffer.allocate(64).order(ByteOrder.LITTLE_ENDIAN).apply {
        put(0, 1); put(1, 2)
        putLong(4, ns)
        putShort(12, 2000); putInt(14, 8388608)
        for (i in 0..2) put24(18 + i * 3, gyro[i])
        putShort(27, 16); putInt(29, 8388608)
        for (i in 0..2) put24(33 + i * 3, acc[i])
    }

    @Test
    fun comandoConCrc() {
        val c = XrealImu.command(XrealImu.STREAM, 1)
        assertEquals(64, c.size)
        // CRC-32 di 04 00 19 01, calcolato a parte con zlib
        assertArrayEquals(byteArrayOf(0xAA.toByte(), CRC[0], CRC[1], CRC[2], CRC[3], 4, 0, 0x19, 1, 0), c.copyOf(10))
    }

    @Test
    fun gravitaInAltoDaFermi() {
        val s = XrealImu.Sample()
        val g = 8388608 / 16 // 1 g
        // il terzo valore grezzo è la verticale
        assertTrue(XrealImu.parse(sample(5_000_000_000_000L, intArrayOf(0, 0, 0), intArrayOf(0, 0, g)), FloatArray(3), s))
        assertArrayEquals(floatArrayOf(0f, 9.81f, 0f), s.acc, 1e-3f)
        assertEquals(5_000_000_000L and 0xFFFFFFFFL, s.micros)
    }

    @Test
    fun assiESegni() {
        val s = XrealImu.Sample()
        val deg = 8388608 / 2000 // circa 1 grado/s
        XrealImu.parse(sample(1, intArrayOf(10 * deg, -20 * deg, 30 * deg), intArrayOf(0, 0, 1)), floatArrayOf(0f, 0f, 1f), s)
        assertArrayEquals(floatArrayOf(-10f, 30f, -19f), s.gyro, 0.02f)
    }

    @Test
    fun pacchettiEstranei() {
        val s = XrealImu.Sample()
        assertFalse(XrealImu.parse(ByteBuffer.wrap(XrealImu.command(0x19, 1)).order(ByteOrder.LITTLE_ENDIAN), FloatArray(3), s))
        assertFalse(XrealImu.parse(ByteBuffer.allocate(64).put(0, 1).put(1, 2), FloatArray(3), s)) // divisori a zero
        assertNull(XrealImu.reply(XrealImu.command(0x15, 7), 64, 0x14))
        assertArrayEquals(byteArrayOf(7), XrealImu.reply(XrealImu.command(0x15, 7), 64, 0x15))
    }

    /** Occhiali finti: rispondono ai comandi, con dei campioni in mezzo, e danno la taratura a pezzi. */
    @Test
    fun avvioConTaratura() {
        val json = """{"IMU":{"device_1":{"accel_bias":[0,0,0],"gyro_bias":[0.01,-0.02,0.03]}},"x":"${"a".repeat(200)}"}""".toByteArray()
        val queue = ArrayDeque<ByteArray>()
        var at = 0
        var streaming = true
        val bias = XrealImu.begin({ c ->
            queue += sample(1, IntArray(3), IntArray(3)).array()
            when (c[7]) {
                XrealImu.STREAM -> { streaming = c[8] == 1.toByte(); queue += XrealImu.command(c[7]) }
                XrealImu.CONFIG_LENGTH -> queue += XrealImu.command(c[7], *ByteBuffer.allocate(4).order(ByteOrder.LITTLE_ENDIAN).putInt(json.size).array())
                XrealImu.CONFIG_PART -> {
                    val end = minOf(at + 56, json.size)
                    queue += XrealImu.command(c[7], *json.copyOfRange(at, end))
                    at = end
                }
            }
            true
        }, { b -> queue.removeFirstOrNull()?.also { it.copyInto(b) }?.size ?: -1 })
        assertEquals(json.size, at)
        assertTrue(streaming)
        assertArrayEquals(floatArrayOf(-0.573f, -1.146f, 1.719f), bias, 0.001f)
    }

    /** Senza risposte si parte lo stesso, senza errore di fabbrica. */
    @Test
    fun avvioMuto() {
        var last = byteArrayOf()
        assertArrayEquals(FloatArray(3), XrealImu.begin({ last = it; true }, { -1 }), 0f)
        assertArrayEquals(XrealImu.command(XrealImu.STREAM, 1), last)
        assertArrayEquals(FloatArray(3), XrealImu.bias("niente"), 0f)
    }

    @Test
    fun modelli() {
        assertEquals(GlassesModel.XREAL_AIR_2, GlassesModel.of(0x3318, 0x0428))
        assertEquals(GlassesModel.RAYNEO_AIR_4_PRO, GlassesModel.of(0x1BBB, 0xAF50))
        assertNull(GlassesModel.of(0x3318, 0x9999))
        assertNotNull(GlassesModel.of(0x3318, 0x0432))
    }

    private companion object {
        val CRC = byteArrayOf(0xC5.toByte(), 0xD1.toByte(), 0x21.toByte(), 0x42.toByte())
    }
}
