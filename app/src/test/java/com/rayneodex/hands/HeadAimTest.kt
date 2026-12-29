package com.rayneodex.hands

import com.rayneodex.math.OneEuro
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Random
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.sin
import kotlin.math.sqrt

class HeadAimTest {
    private val frame = 1_000_000_000L / 60

    @Test
    fun ilPuntatoreVaDoveSiGuardaSenzaSaltare() {
        val h = HeadAim()
        val p = floatArrayOf(6f, -3f) // lasciato lì da un trascinamento
        var t = 1L
        var jump = 0f
        fun look(yaw: Float, pitch: Float) {
            val a = p[0]; val b = p[1]
            t += frame
            h.follow(yaw, pitch, t, p)
            jump = maxOf(jump, hypot(p[0] - a, p[1] - b))
        }
        repeat(60) { look(0f, 0f) }
        assertEquals("a testa ferma resta dov'è", 6f, p[0], 0.01f)
        for (i in 0..90) look(i * 0.3f, 0f)
        repeat(30) { look(27f, 0f) }
        assertEquals("girata la testa è al centro dello sguardo", 27f, p[0], 0.5f)
        assertEquals(0f, p[1], 0.3f)
        assertTrue("salto $jump", jump < 0.6f)
        // trascinando comanda la mano, e lasciata la presa si riparte da lì
        h.hold()
        p[0] = 20f; p[1] = 5f
        look(27f, 0f)
        assertEquals(20f, p[0], 0.01f); assertEquals(5f, p[1], 0.01f)
    }

    /** La testa porta vicino, la mano ritocca: il suo tremito resta fuori, lo spostamento voluto no. */
    @Test
    fun laManoRitoccaSenzaPortareIlTremito() {
        val r = Random(3)
        val h = HeadAim(); val p = floatArrayOf(0f, 0f)
        var t = 1L
        for (i in 0..60) { t += frame; h.follow(i * 0.2f, 0f, t, p) }
        repeat(60) { t += frame; h.follow(12f, 0f, t, p) }
        val at = p[0]
        // letture che ballano di 3 mm attorno a un punto: 0,1 gradi ogni millimetro
        var wasX = 0f; var wasY = 0f; var far = 0f
        repeat(300) {
            val x = (r.nextFloat() - 0.5f) * 0.6f; val y = (r.nextFloat() - 0.5f) * 0.6f
            h.nudge(x - wasX, y - wasY); wasX = x; wasY = y
            t += frame; h.follow(12f, 0f, t, p)
            far = maxOf(far, hypot(p[0] - at, p[1]))
        }
        assertTrue("trema di $far", far < 0.15f)
        // uno spostamento voluto arriva, anche a testa ferma, ma resta un ritocco: era fino a 4 gradi, e la mano vera portava via il puntatore
        repeat(50) { h.nudge(0.1f, 0f); t += frame; h.follow(12f, 0f, t, p) }
        assertEquals(1.2f, p[0] - at, 0.2f)
        // e girando di nuovo la testa torna a comandare lei
        for (i in 0..150) { t += frame; h.follow(12f + i * 0.2f, 0f, t, p) }
        repeat(30) { t += frame; h.follow(42f, 0f, t, p) }
        assertEquals(42f, p[0], 0.5f)
    }

    /** Movimenti da un punto all'altro con soste, visti con 1 mm di errore: gradi al secondo da fermo, errore in movimento. */
    private fun run(filter: (Float, Float, Float) -> FloatArray): FloatArray {
        val r = Random(7)
        var shake = 0f; var still = 0; var err = 0f; var moving = 0
        var fromX = 0f; var toX = 0f
        var px = 0f; var py = 0f
        val dt = 1 / 40f
        for (i in 0 until 4000) {
            val s = (i % 60) * dt
            if (i % 60 == 0) { fromX = toX; toX = (r.nextFloat() - 0.5f) * 30f }
            fun at(x: Float): Float { val u = (x / 0.5f).coerceIn(0f, 1f); return fromX + (toX - fromX) * u * u * u * (10 - 15 * u + 6 * u * u) }
            val o = filter(at(s) + r.nextGaussian().toFloat() * 0.2f, sin(i * 0.02f) + r.nextGaussian().toFloat() * 0.2f, dt)
            if (s > 1f) { shake += hypot(o[0] - px, o[1] - py) / dt; still++ }
            // quando si vede sono passati altri 45 ms
            if (s in 0.05f..0.45f) { val e = o[0] - at(s + 0.045f); err += e * e; moving++ }
            px = o[0]; py = o[1]
        }
        return floatArrayOf(shake / still, sqrt(err / moving))
    }

    @Test
    fun tremaMenoERestaMenoIndietro() {
        val a = OneEuro(1.2f, 0.25f); val b = OneEuro(1.2f, 0.25f)
        val before = run { x, y, dt -> floatArrayOf(a.filter(x, dt), b.filter(y, dt)) }
        val l = HandLead()
        val now = run { x, y, dt -> l.add(x, y, dt); floatArrayOf(l.x, l.y) }
        println("da fermo %.2f > %.2f gradi/s, in movimento %.2f > %.2f gradi".format(before[0], now[0], before[1], now[1]))
        assertTrue(now[0] < before[0] * 0.8f)
        assertTrue(now[1] < before[1] * 0.8f)
    }

    @Test
    fun fermandosiNonRestaNienteDellAnticipo() {
        val l = HandLead()
        var far = 0f
        for (i in 0..80) { val x = minOf(i * 1.5f, 30f); l.add(x, 0f, 1 / 40f); far = maxOf(far, l.x) }
        assertEquals(30f, l.x, 0.05f)
        // fermata di colpo da 60 gradi al secondo: una mano vera rallenta e passa oltre molto meno
        assertTrue("oltre di ${far - 30f}", abs(far - 30f) < 1.4f)
    }
}
