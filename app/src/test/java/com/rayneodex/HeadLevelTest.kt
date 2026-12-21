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
    private fun still(h: HeadPose, rollDeg: Double, n: Int) {
        val r = Math.toRadians(rollDeg)
        val m = Math.toRadians(20.0)
        val ax = (9.81 * sin(r)).toFloat()
        val ay = (9.81 * cos(r) * cos(m)).toFloat()
        val az = (9.81 * cos(r) * sin(m)).toFloat()
        repeat(n) { h.onSample(ax, ay, az, 0f, 0f, 0f, t); t += 2_000_000L }
    }

    private fun head(h: HeadPose) = FloatArray(9).also { assertTrue(h.computeHead(t, it)) }

    private fun rollDeg(m: FloatArray) = Math.toDegrees(asin(m[3].toDouble()))

    @Test
    fun recenterWithTiltedHeadKeepsHorizonLevel() {
        for (roll in listOf(-20.0, -7.0, 7.0, 20.0)) {
            val h = HeadPose()
            still(h, roll, 200)
            h.recenter()
            still(h, roll, 50)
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

    @Test
    fun recenterWithLevelHeadIsIdentity() {
        val h = HeadPose()
        still(h, 0.0, 200)
        h.recenter()
        still(h, 0.0, 50)
        val m = head(h)
        for (i in 0..8) assertEquals(if (i % 4 == 0) 1.0 else 0.0, m[i].toDouble(), 0.002)
    }
}
