package com.rayneodex.hands

import com.rayneodex.desktop.SnapTargets
import com.rayneodex.desktop.SnapTargets.Box
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Random
import kotlin.math.sin

class AimMemoryTest {
    private val a = Box(0f, 0f, 60f, 60f)
    private val b = Box(80f, 0f, 140f, 60f)
    private val ms = 1_000_000L

    private fun play(vararg steps: Pair<Box?, Int>): Box? {
        val m = AimMemory(); var t = 1_000 * ms
        for ((box, long) in steps) repeat(long / 16) { t += 16 * ms; m.add(box?.let { Box(it.l, it.t, it.r, it.b) }, t) }
        return m.wanted(t)
    }

    @Test
    fun scivolandoPizzicandoValeQuelloDiPrima() {
        assertTrue(play(a to 400, b to 64)!!.same(a))
        assertTrue(play(a to 400, null to 80)!!.same(a))
        assertTrue("fermo sul nuovo", play(a to 400, b to 300)!!.same(b))
        assertTrue("solo di passaggio", play(a to 60, b to 60)!!.same(b))
        assertNull("nel vuoto da un po'", play(a to 400, null to 400))
    }

    /** Col flusso il puntatore è già avanti quando le dita si vedono chiudere: vale il pulsante di allora. */
    @Test
    fun valeQuelloDiQuandoSiSonoChiuseLeDita() {
        val m = AimMemory()
        m.add(a, 0L); m.add(b, 100 * ms)
        assertTrue(m.wanted(60 * ms)!!.same(a))
        assertTrue(m.wanted(120 * ms)!!.same(b))
        m.reset(); m.add(a, 0L); m.add(null, 400 * ms); m.add(b, 440 * ms)
        assertTrue("scivolato via da poco", m.wanted(430 * ms)!!.same(a))
    }

    @Test
    fun ilToccoSiSpostaSulPulsante() {
        val p = PinchTouch(); p.hover(300f, 300f, 0); p.pressAt(300f, 300f, 200 * ms)
        p.retarget(30f, 30f)
        assertEquals(30f, p.x, 0f); assertTrue(!p.moved)
        p.slop = 10f; p.drag(330f, 300f, 400 * ms); p.drag(350f, 300f, 420 * ms)
        assertEquals("da lì si trascina", 50f, p.x, 0f)
    }

    /** Icone da 64 px ogni 96, puntate con la testa: errore di mira e ondeggiamento (0,6 e 0,25 gradi) sono un'ipotesi, non misure. */
    @Test
    fun conLaTestaSiPrendeIlPulsanteGiusto() {
        val all = (0 until 12).flatMap { x -> (0 until 5).map { y -> Box(100f + x * 96, 100f + y * 96, 164f + x * 96, 164f + y * 96) } }
        fun run(level: Int): Pair<Int, Int> {
            val r = Random(7); var right = 0; var swaps = 0
            repeat(1000) {
                val want = all[r.nextInt(all.size)]
                val ex = r.nextGaussian() * .6 * 48; val ey = r.nextGaussian() * .6 * 48; val ph = r.nextDouble() * 6
                var held: Box? = null; var n = 0
                for (i in 0 until 60) {
                    val x = (want.l + 32 + ex + 12 * sin(i * .12 + ph) + r.nextGaussian() * 3).toFloat()
                    val y = (want.t + 32 + ey + 12 * sin(i * .09 + ph * 2) + r.nextGaussian() * 3).toFloat()
                    val now = SnapTargets.pick(all, x, y, held, level)
                    if (i > 0 && now !== held) n++
                    held = now
                }
                if (held === want) right++
                swaps += n
            }
            return right to swaps
        }
        val old = run(SnapTargets.MEDIUM); val new = run(SnapTargets.HEAD)
        println("pulsante giusto su 1000: prima ${old.first}, adesso ${new.first}; cambi mentre si sta fermi: ${old.second}, adesso ${new.second}")
        assertTrue(new.first >= old.first && new.second < old.second)
    }

    @Test
    fun girandoLaTestaLaManoNonConta() {
        val h = HeadAim(); val p = FloatArray(2); var t = 1L
        h.follow(0f, 0f, t, p)
        for (i in 1..60) { t += 16 * ms; h.nudge(.15f, 0f); h.follow(i * .5f, 0f, t, p) }
        println("girando la testa la mano ha aggiunto %.1f gradi".format(p[0] - 30f))
        assertTrue("${p[0]}", p[0] < 31f)
    }
}
