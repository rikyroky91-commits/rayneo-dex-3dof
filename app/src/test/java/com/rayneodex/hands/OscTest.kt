package com.rayneodex.hands

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import java.util.Random

class OscTest {
    private fun text(s: String) = s.toByteArray() + ByteArray(4 - s.length % 4)
    private fun message(name: String, vararg v: Float) = text(name) + text("," + "f".repeat(v.size)) + ByteBuffer.allocate(4 * v.size).apply { v.forEach { putFloat(it) } }.array()
    private fun bundle(vararg m: ByteArray) = ByteArrayOutputStream().apply {
        write(text("#bundle")); write(ByteArray(8))
        for (x in m) { write(ByteBuffer.allocate(4).putInt(x.size).array()); write(x) }
    }.toByteArray()

    private fun read(b: ByteArray) = ArrayList<Pair<String, List<Float>>>().also { l -> Osc.read(b, b.size) { n, v -> l += n to v.toList() } }

    @Test
    fun messaggiEPacchettiDiMessaggi() {
        assertEquals(listOf("/watch/accel/x" to listOf(0.5f)), read(message("/watch/accel/x", 0.5f)))
        // lunghezze del nome diverse: gli zeri in fondo vanno da 1 a 4
        for (n in 1..8) assertEquals(listOf("/" + "a".repeat(n) to listOf(1f, 2f)), read(message("/" + "a".repeat(n), 1f, 2f)))
        assertEquals(listOf("/a" to listOf(1f), "/bcd" to listOf(2f, 3f)), read(bundle(message("/a", 1f), bundle(message("/bcd", 2f, 3f)))))
    }

    /** Arriva dalla rete: non deve mai far cadere l'app. */
    @Test
    fun spazzaturaIgnorata() {
        val r = Random(1)
        repeat(20_000) { read(ByteArray(r.nextInt(80)).also { b -> r.nextBytes(b) }) }
        val good = bundle(message("/watch/accel/x", 1f), message("/watch/accel/y", 2f))
        for (n in good.indices) read(good.copyOf(n))
        repeat(20_000) { read(good.copyOf().also { b -> repeat(3) { b[r.nextInt(b.size)] = r.nextInt().toByte() } }) }
    }

    @Test
    fun unaRigaPerIstante() {
        val w = WatchRows()
        val names = listOf("motion/pitch", "motion/roll", "motion/yaw", "accel/x", "accel/y", "accel/z", "gravity/x", "gravity/y", "gravity/z", "rotation/x", "rotation/y", "rotation/z")
        val out = ArrayList<Pair<Long, FloatArray>>()
        for (k in 0..2) {
            for ((i, n) in names.withIndex()) w.add("/watch/$n", floatArrayOf(k * 100f + i), 1000L + k * 20)?.let { out += it }
            assertEquals(null, w.add("/watch/heart/bpm", floatArrayOf(70f), 1005))
            w.add("/watch/crown/delta", floatArrayOf(0.25f), 1005)
        }
        assertEquals(listOf(1000L, 1020L), out.map { it.first })
        assertArrayEquals(FloatArray(12) { it.toFloat() } + 0.25f, out[0].second, 0f)
        // la stessa cosa con tre numeri per messaggio
        val t = WatchRows()
        t.add("/watch/rotation", floatArrayOf(1f, 2f, 3f), 5)
        val r = t.add("/watch/rotation", floatArrayOf(4f, 5f, 6f), 25)!!
        assertEquals(5L, r.first)
        assertEquals(listOf(1f, 2f, 3f), r.second.slice(9..11))
        assertTrue(r.second[0].isNaN())
    }
}
