package com.rayneodex.hands

import com.rayneodex.hands.PinchDrill.Phase
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Random

/** Una persona finta fa la prova guidata: i conti devono dire quello che è successo davvero. */
class PinchDrillTest {
    private val ms = 1_000_000L

    /** [tap] = dopo quanti ms dal suono pizzica (null = quel suono lo perde), dato il numero del suono; [keep] = quanto tiene la presa; [stray] = pizzichi non chiesti muovendo la mano. */
    private fun run(tap: (Int) -> Long?, keep: (Int) -> Long, stray: Int = 0, hand: Boolean = true, away: (Phase, Int) -> Boolean = { _, _ -> false }): PinchDrill.Result {
        var now = 1_000_000_000L
        var out: PinchDrill.Result? = null
        var said = 0L
        var n = 0
        var from = 0L; var to = 0L
        var lostAt = 0L
        lateinit var d: PinchDrill
        d = PinchDrill(object : PinchDrill.Cues {
            override fun say(p: Phase) { said = now; n = 0; from = 0L; to = 0L }
            override fun beep(high: Boolean) {
                if (!high) return
                val i = n++
                tap(i)?.let { from = now + it * ms; to = from + (if (d.phase == Phase.HOLD) keep(i) else 150L) * ms }
            }
            override fun lost() { lostAt = now }
            override fun over(r: PinchDrill.Result) { out = r }
        }, Random(5))
        d.start(now)
        var was = false
        var i = 0
        var moved = 0
        while (out == null && i++ < 20_000) {
            now += 15 * ms
            if (said != 0L && now - said > 3_000 * ms) { said = 0L; d.spoken(now); if (d.phase == Phase.MOVE) moved = stray }
            d.tick(now)
            if (i % 2 == 0 && hand && !(away(d.phase, n) && lostAt == 0L)) {
                if (moved > 0 && d.phase == Phase.MOVE && now > to + 1_000 * ms) { moved--; from = now; to = now + 150 * ms }
                val down = from != 0L && now in from..to
                d.hand(now, down && !was, down, false)
                was = down
            }
        }
        return out!!
    }

    @Test
    fun chiFaTuttoBenePrendeTutto() {
        val r = run({ 500 }, { 2_100 })
        assertEquals(PinchDrill.TAPS, r.hit); assertEquals(0, r.extra); assertEquals(0, r.moving)
        assertEquals(PinchDrill.HOLDS, r.held); assertEquals(0, r.dropped); assertEquals(0, r.stuck)
        assertTrue("${r.delayMs}", r.delayMs in 480..560)
        assertEquals(0, r.lostPct)
    }

    @Test
    fun persiEDiTroppoSiContano() {
        val r = run({ if (it % 3 == 0) null else 400 }, { if (it == 1) 500 else 2_300 }, stray = 2)
        assertEquals(8, r.hit)
        assertEquals("muovendo la mano", 2, r.moving)
        assertEquals(1, r.dropped)
        // cinque suoni: il primo e il quarto li perde, il secondo lo lascia presto
        assertEquals(2, r.held)
        assertEquals(0, r.extra)
    }

    @Test
    fun inRitardoNonVale() {
        val r = run({ 1_700 }, { 300 })
        assertEquals(0, r.hit)
        assertEquals(PinchDrill.TAPS + PinchDrill.HOLDS, r.extra)
    }

    /** Mano abbassata dopo la prima presa: si aspetta e si avvisa, e i suoni ripartono solo quando torna. */
    @Test
    fun seLaManoSparisceSiAspetta() {
        val r = run({ 500 }, { 2_100 }, away = { p, n -> p == Phase.HOLD && n == 2 })
        assertEquals(1, r.waits)
        assertEquals(PinchDrill.HOLDS, r.holds)
        assertTrue("${r.held}", r.held >= PinchDrill.HOLDS - 1)
        assertEquals(PinchDrill.TAPS, r.hit)
    }

    @Test
    fun senzaManoFinisceDaSola() {
        val r = run({ 500 }, { 2_100 }, hand = false)
        assertFalse(r.seen)
        assertEquals("mano mai vista", r.text())
    }
}
