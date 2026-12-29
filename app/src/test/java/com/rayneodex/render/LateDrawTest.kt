package com.rayneodex.render

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Random

/** Un compositore finto: a ogni giro ritira il primo fotogramma pronto in coda e lo mostra dopo [lead]. */
class LateDrawTest {
    private val p = 16_666_667L
    private val lead = 21_000_000L

    private class Frame(val ready: Long, val sampled: Long, val plan: Long) { var latch = 0L; var present = 0L }

    /** Ritorna (età media della posa quando si vede, in ms; quota di giri senza fotogramma nuovo) dell'ultima metà. */
    private fun run(late: LateDraw?, drawMs: (Int) -> Double, seconds: Int = 20, p: Long = this.p): Pair<Double, Double> {
        val queue = ArrayDeque<Frame>()
        val done = ArrayList<Frame>()
        var now = 1_000_000_000L
        var tick = now + 5_000_000
        var i = 0
        var told = 0
        var empty = 0
        var ticks = 0
        val end = now + seconds * 1_000_000_000L
        fun advance(to: Long) {
            while (tick <= to) {
                val f = queue.firstOrNull()
                if (tick > end - seconds * 500_000_000L) ticks++
                if (f != null && f.ready <= tick) {
                    queue.removeFirst()
                    f.latch = tick; f.present = tick + lead
                    done += f
                } else if (tick > end - seconds * 500_000_000L) empty++
                tick += p
            }
        }
        while (now < end) {
            while (told < done.size && done[told].present <= now) {
                late?.shown(done[told].latch, done[told].present, done[told].plan); told++
            }
            val plan = late?.plan(now)
            if (plan != null && plan.wakeNs > now) now = plan.wakeNs
            advance(now)
            val sampled = now
            now += 1_000_000 // il disegno sulla CPU
            queue += Frame(sampled + (drawMs(i++) * 1e6).toLong(), sampled, plan?.presentNs ?: 0L)
            advance(now)
            while (queue.size >= 2) { now = tick; advance(now) } // buffer finiti: si aspetta
        }
        val half = done.filter { it.latch > end - seconds * 500_000_000L }
        return half.map { (it.present - it.sampled) / 1e6 }.average() to empty.toDouble() / ticks
    }

    @Test
    fun laPosaEPiuFresca() {
        val r = Random(1)
        val (before, _) = run(null, { 4 + r.nextDouble() })
        val (after, lost) = run(LateDraw(p), { 4 + r.nextDouble() })
        assertTrue("prima $before, dopo $after", after < before - 10)
        assertTrue("persi $lost", lost < 0.02)
    }

    @Test
    fun conDisegniLentiSiAdatta() {
        val r = Random(2)
        val l = LateDraw(p)
        val (after, lost) = run(l, { 9 + 2 * r.nextDouble() })
        assertFalse(l.givenUp)
        assertTrue("persi $lost", lost < 0.04)
        assertTrue("età $after", after < 40)
    }

    @Test
    fun troppoLentoRinuncia() {
        val l = LateDraw(p)
        run(l, { if (it % 3 == 0) 30.0 else 12.0 }, 40)
        assertTrue(l.givenUp)
    }

    @Test
    fun ancheA120Hz() {
        val r = Random(3)
        val fast = 8_333_333L
        val l = LateDraw(fast)
        val (_, lost) = run(l, { 2.5 + r.nextDouble() }, p = fast)
        assertFalse(l.givenUp)
        assertTrue("persi $lost", lost < 0.04)
    }

    @Test
    fun senzaMisureDisegnaComePrima() {
        assertTrue(LateDraw(p).plan(1_000_000_000L) == null)
    }
}
