package com.rayneodex

import com.rayneodex.pose.HeadPose
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.asin
import kotlin.math.cos
import kotlin.math.sin

/** Ricentrare con la testa piegata di lato non deve lasciare lo schermo storto. */
class HeadLevelTest {
    private var t = 1_000_000_000L

    /** Testa ferma per [n] campioni, con rollio [rollDeg] e sensore inclinato di 20° come sugli occhiali indossati. */
    private fun still(h: HeadPose, rollDeg: Double, n: Int, sensorDeg: Double = 20.0) {
        val r = Math.toRadians(rollDeg)
        val m = Math.toRadians(sensorDeg)
        val ax = (9.81 * sin(r)).toFloat()
        val ay = (9.81 * cos(r) * cos(m)).toFloat()
        val az = (9.81 * cos(r) * sin(m)).toFloat()
        repeat(n) {
            h.onSample(ax, ay, az, bias[0] + sway(it), bias[1] - sway(it + 90), bias[2] + sway(it + 200), t)
            t += 2_000_000L
        }
    }

    /** Errore costante del giroscopio (°/s) e oscillazione della testa. */
    private val bias = floatArrayOf(0f, 0f, 0f)
    private var swayDeg = 0f
    private fun sway(i: Int) = swayDeg * sin(i * 0.03).toFloat()

    private fun yawDeg(m: FloatArray) = Math.toDegrees(kotlin.math.atan2(m[2].toDouble(), m[8].toDouble()))

    /** Le accelerazioni della testa escono negli assi degli schermi, senza gravità. */
    @Test
    fun headMotionIsInScreenAxes() {
        for ((a, axis) in listOf(floatArrayOf(1f, 9.81f, 0f) to 0, floatArrayOf(0f, 10.81f, 0f) to 1, floatArrayOf(0f, 9.81f, 1f) to 2)) {
            val h = HeadPose()
            h.motion.on = true
            var t = 1_000_000_000L
            repeat(1000) { t += 2_000_000; h.onSample(0f, 9.81f, 0f, 0f, 0f, 0f, t) }
            h.recenter()
            repeat(1000) { t += 2_000_000; h.onSample(0f, 9.81f, 0f, 0f, 0f, 0f, t) }
            repeat(15) { t += 2_000_000; h.onSample(a[0], a[1], a[2], 0f, 0f, 0f, t) }
            val o = FloatArray(3)
            assertTrue(h.motion.at(t - 12_000_000, o))
            for (i in 0..2) assertEquals("asse $axis, uscita $i", if (i == axis) 1f else 0f, o[i], 0.1f)
        }
    }

    /** Visto il 2026-12-21: gli occhiali partono con 2-3 °/s di errore e, indossati, lo schermo scivola e si inclina. */
    @Test
    fun gyroErrorWhileWornIsRemoved() {
        swayDeg = 0.6f
        bias[0] = 0.5f; bias[1] = 2.5f; bias[2] = -1.5f
        val h = HeadPose()
        still(h, 0.0, 3000)
        h.recenter()
        still(h, 0.0, 500)
        val a = yawDeg(head(h))
        still(h, 0.0, 5000)
        assertEquals(a, yawDeg(head(h)), 2.0) // 10 s: senza correzione sarebbero ~29°
        assertEquals(0.0, rollDeg(head(h)), 0.7)
    }

    /**
     * Visto nel Cinema il 2026-12-21: a metà uso l'errore salta di 2,6 °/s mentre la testa non sta mai ferma per 2 s
     * (qui gira di 8° e torna, con pause di 1,6 s). Prima restava per un minuto.
     */
    @Test
    fun gyroErrorJumpWhileLookingAroundIsRemoved() {
        val h = HeadPose()
        look(h, 6.0)
        h.recenter()
        look(h, 2.4)
        val a = yawDeg(head(h))
        for (e in h.biasDeg()) assertEquals(0.0, e.toDouble(), 0.1)
        bias[0] = 1.93f; bias[1] = 1.45f; bias[2] = 1.13f
        look(h, 9.6)
        assertEquals(1, h.jumps)
        assertEquals(1.93, h.biasDeg()[0].toDouble(), 0.3)
        assertEquals(1.45, h.biasDeg()[1].toDouble(), 0.3)
        assertEquals(1.13, h.biasDeg()[2].toDouble(), 0.3)
        // 9,6 s: senza correzione sarebbero ~17°
        assertEquals(a, yawDeg(head(h)), 5.0)
    }

    private var lookT = 0

    /** Guardarsi intorno: gira di 8° in 0,8 s, pausa di 1,6 s, torna, pausa. Sensore inclinato di 20°. */
    private fun look(h: HeadPose, secs: Double) {
        val m = Math.toRadians(20.0)
        repeat((secs * 500).toInt()) {
            val s = lookT++ / 500.0 % 4.8
            val turn = if (s % 2.4 < 0.8) 10 * (1 - cos(2 * Math.PI * (s % 2.4) / 0.8)) else 0.0
            val w = if (s < 2.4) turn else -turn
            h.onSample(
                0f, (9.81 * cos(m)).toFloat(), (9.81 * sin(m)).toFloat(),
                bias[0], bias[1] + (w * cos(m)).toFloat(), bias[2] + (w * sin(m)).toFloat(), t,
            )
            t += 2_000_000L
        }
    }

    @Test
    fun smallHeadMovementsAreNotTakenAsError() {
        swayDeg = 0.6f
        val h = HeadPose()
        still(h, 0.0, 10000)
        for (e in h.biasDeg()) assertEquals(0.0, e.toDouble(), 0.05)
    }

    private fun head(h: HeadPose) = FloatArray(9).also { assertTrue(h.computeHead(t, it)) }

    private fun rollDeg(m: FloatArray) = Math.toDegrees(asin(m[3].toDouble()))

    @Test
    fun recenterWithTiltedHeadKeepsHorizonLevel() {
        for (roll in listOf(-20.0, -7.0, 7.0, 20.0)) {
            val h = HeadPose()
            still(h, roll, 200)
            h.recenter()
            still(h, roll, 200)
            val tilted = head(h)
            // l'inclinazione della testa si vede, non viene assorbita
            assertEquals(Math.abs(roll), Math.abs(rollDeg(tilted)), 0.5)
            // e lo sguardo resta al centro
            assertEquals(1.0, tilted[8].toDouble(), 0.001)
            // raddrizzata la testa, l'orizzonte è dritto
            still(h, 0.0, 15000)
            assertEquals(0.0, rollDeg(head(h)), 0.5)
        }
    }

    /** Visto il 2026-12-21: aprendo il mouse aereo i dati si fermano 0,7 s e il ricentro prendeva 10° di errore. */
    @Test
    fun recenterRightAfterDataGapIsNotSkewed() {
        val h = HeadPose()
        still(h, 0.0, 200)
        t += 700_000_000L // la testa si è mossa di 12° mentre i dati erano fermi
        h.recenter()
        still(h, 0.0, 1000, sensorDeg = 32.0)
        val soon = head(h)
        assertEquals(1.0, soon[8].toDouble(), 0.001)
        // e non deve scivolare dopo
        still(h, 0.0, 10000, sensorDeg = 32.0)
        val later = head(h)
        assertEquals(0.0, Math.toDegrees(asin(later[5].toDouble().coerceIn(-1.0, 1.0))), 1.2)
        assertEquals(0.0, rollDeg(later), 0.5)
    }

    private fun pitchDeg(m: FloatArray) = Math.toDegrees(asin(-m[5].toDouble().coerceIn(-1.0, 1.0)))

    /** Facendo la V si guarda la mano: il centro non deve scendere. Chi insiste, o si sdraia, ottiene quello che vuole. */
    @Test
    fun ricentrandoGuardandoUnPoInBassoIlCentroNonScende() {
        val h = HeadPose()
        still(h, 0.0, 300, 22.0)
        h.recenter()
        still(h, 0.0, 6000, 22.0)
        assertEquals(0.0, pitchDeg(head(h)), 0.5)
        val sign = run { still(h, 0.0, 6000, 28.0); if (pitchDeg(head(h)) < 0) 1.0 else -1.0 }
        h.recenter()
        still(h, 0.0, 1000, 28.0)
        assertEquals(-6.0, sign * pitchDeg(head(h)), 1.0)
        assertEquals(0.0, rollDeg(head(h)), 0.5)
        h.recenter()
        still(h, 0.0, 1000, 28.0)
        assertEquals(0.0, pitchDeg(head(h)), 1.0)
        still(h, 0.0, 8000, 55.0)
        h.recenter()
        still(h, 0.0, 1000, 55.0)
        assertEquals(0.0, pitchDeg(head(h)), 1.0)
    }

    /** Alzando il centro o gli schermi, destra e sinistra e orizzonte restano dov'erano. */
    @Test
    fun alzareNonGira() {
        val h = HeadPose()
        still(h, 0.0, 300, 28.0)
        h.recenter()
        still(h, 0.0, 6000, 28.0)
        val down = run { still(h, 0.0, 6000, 22.0); pitchDeg(head(h)) }
        assertEquals(6.0, Math.abs(down), 1.0)
        assertEquals(6.0, h.liftDeg.toDouble(), 1.0)
        h.raise()
        still(h, 0.0, 200, 22.0)
        assertEquals(0.0, pitchDeg(head(h)), 1.0)
        assertEquals(0.0, yawDeg(head(h)), 0.3)
        try {
            Prefs.screenHeight = 5f
            still(h, 0.0, 200, 22.0)
            // schermi più in alto: guardando dritto si vede sotto al loro centro
            assertEquals(-5.0, pitchDeg(head(h)) * Math.signum(down), 1.0)
            assertEquals(0.0, yawDeg(head(h)), 0.3)
            assertEquals(0.0, rollDeg(head(h)), 0.3)
        } finally { Prefs.screenHeight = 0f }
    }

    @Test
    fun recenterWithLevelHeadIsIdentity() {
        val h = HeadPose()
        still(h, 0.0, 200)
        h.recenter()
        still(h, 0.0, 200)
        val m = head(h)
        for (i in 0..8) assertEquals(if (i % 4 == 0) 1.0 else 0.0, m[i].toDouble(), 0.002)
    }
}
