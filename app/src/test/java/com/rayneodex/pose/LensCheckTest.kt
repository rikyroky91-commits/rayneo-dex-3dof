package com.rayneodex.pose

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.sin

class LensCheckTest {
    /** Una scena inventata, vista da due obiettivi: [k] = quanto è piccola rispetto all'obiettivo normale. */
    private fun view(k: Float, dx: Float) = LensCheck.Gray(160, 120, FloatArray(160 * 120) {
        val x = (it % 160 - 80 - dx) / k; val y = (it / 160 - 60) / k
        120 + 50 * sin(x * .11f + y * .03f) + 40 * sin(y * .13f - x * .05f) + 30 * sin(x * .023f * y * .02f)
    })

    @Test
    fun siCapisceSeIlGrandangoloERitagliato() {
        for (k in listOf(0.59f, 1f)) {
            val (s, r) = LensCheck.scale(view(1f, 0f), view(k, 3f))
            assertEquals("combacia $r", k, s, 0.03f)
            assertTrue("$r", r > 0.9f)
        }
    }
}
