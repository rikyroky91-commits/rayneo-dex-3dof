package com.rayneodex.pose

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import kotlin.math.hypot

class WalkLogTest {
    /** Il diario basta a rifare la camminata: si scrive una passeggiata finta e si ricalcola da lì. */
    @Test
    fun dalDiarioSiRifannoIConti() {
        val path = FakePath("0:0:0,3:0:0,5:0:1,8:0:1,10:0.6:1,13:0.6:1")
        val lines = ArrayList<String>(); val rot = FloatArray(9); val pos = FloatArray(3)
        for (i in 0 until 1300) {
            val t = i / 100f
            lines += WalkLog.line('a', i * 10_000L, FloatArray(3), FloatArray(1), FloatArray(3))
            if (i % 3 == 0) { path.at(t, rot, pos); lines += WalkLog.line('p', i * 10_000L + 1, rot, pos) }
        }
        lines += "riga rotta,x"
        lines.add(0, "e,0,parte: al petto")
        val r = WalkReplay(lines)
        val end = r.run().last()
        assertEquals("destra ${end[1]}", 0.6f, end[1], 0.03f)
        assertEquals("avanti ${end[3]}", -1f, end[3], 0.03f)
        assertTrue(r.report().contains("al petto"))
    }

    @Test
    fun numeriRottiNonRovinanoIlDiario() = assertEquals("a,12,10000,0,-5", WalkLog.line('a', 12, floatArrayOf(1f, Float.NaN), floatArrayOf(-0.0005f)))

    /** Solo se si passa un diario vero. */
    @Test
    fun rifaiUnaCamminataVera() {
        val f = System.getProperty("camminata")?.takeIf { it.isNotEmpty() } ?: return
        println(WalkReplay.of(File(f)).report())
    }

    @Test
    fun laCamminataFintaRiparteConUnMondoNuovo() {
        val p = FakePath("0:0:0,2:0:1b,3:0:1,4:0:1r,6:1:1")
        // una rotazione vera, non uno specchio: con destra e sinistra scambiate i conti tornerebbero solo per caso
        val m = FloatArray(9)
        for (s in listOf(0f, 1.5f, 5f)) {
            p.at(s, m, FloatArray(3))
            val det = m[0] * (m[4] * m[8] - m[5] * m[7]) - m[1] * (m[3] * m[8] - m[5] * m[6]) + m[2] * (m[3] * m[7] - m[4] * m[6])
            assertEquals("specchiata a $s", 1f, det, 1e-4f)
        }
        assertEquals(6f, p.end)
        assertTrue(p.blind(2.5f) && !p.blind(3.5f) && !p.blind(1f))
        assertEquals(0, p.worlds(3.9f)); assertEquals(1, p.worlds(4.1f))
        val rot = FloatArray(9); val a = FloatArray(3); val b = FloatArray(3)
        p.at(3.99f, rot, a); p.at(4.01f, rot, b)
        assertTrue("mondo nuovo, coordinate nuove", hypot(a[0] - b[0], a[1] - b[1]) > 0.5f)
        // la rotazione dev'essere una rotazione, col telefono in piedi
        assertEquals(1f, rot[0] * rot[0] + rot[3] * rot[3] + rot[6] * rot[6], 1e-4f)
        assertEquals(1f, rot[7], 1e-4f)
        for (bad in listOf("", "1:2", "a:b:c")) assertTrue(bad, runCatching { FakePath(bad) }.isFailure)
    }

    @Test
    fun siDiceCosaFareSoloQuandoServe() {
        val c = WalkCoach(); fun s(x: Double) = 1_000_000_000L + (x * 1e9).toLong()
        c.reset(s(0.0))
        assertEquals(WalkCoach.Say.WAIT, c.say(s(0.5), false, false, false))
        assertEquals(WalkCoach.Say.WAIT, c.say(s(1.0), true, false, false))
        assertEquals(WalkCoach.Say.MOVE, c.say(s(4.0), true, false, false))
        assertEquals(WalkCoach.Say.STILL, c.say(s(5.0), true, true, false))
        assertEquals(WalkCoach.Say.NOTHING, c.say(s(7.0), true, true, true))
        assertEquals("un attimo capita sempre", WalkCoach.Say.NOTHING, c.say(s(8.0), true, false, true))
        assertEquals(WalkCoach.Say.NOTHING, c.say(s(10.0), true, false, true))
        assertEquals(WalkCoach.Say.LOST, c.say(s(13.0), true, false, true))
        assertEquals("dopo un po' darebbe fastidio", WalkCoach.Say.NOTHING, c.say(s(21.0), true, false, true))
        assertEquals(WalkCoach.Say.NOTHING, c.say(s(22.0), true, true, true))
        assertEquals("riaprire la camera ci mette un attimo", WalkCoach.Say.WAIT, c.say(s(23.0), false, false, true))
        assertEquals(WalkCoach.Say.OFF, c.say(s(30.0), false, false, true))
    }
}
