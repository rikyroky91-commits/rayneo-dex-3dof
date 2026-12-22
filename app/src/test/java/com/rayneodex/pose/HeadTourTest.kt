package com.rayneodex.pose

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class HeadTourTest {
    private val m = FloatArray(9)

    @Test fun looksRightAndUpThenEnds() {
        val tour = HeadTour("0:0:0,2:30:0,4:30:12,5:30:12", 0L)
        assertTrue(tour.head(2_000_000_000L, m))
        val yaw = Math.toDegrees(kotlin.math.atan2(-m[2], m[8]).toDouble())
        assertEquals(30.0, yaw, 0.5) // positivo = a destra
        assertTrue(tour.head(4_500_000_000L, m))
        assertEquals(12.0, Math.toDegrees(kotlin.math.asin(-m[5]).toDouble()), 0.5) // positivo = in alto
        assertFalse(tour.head(5_100_000_000L, m))
    }

    @Test fun startsAndArrivesSlowly() {
        val tour = HeadTour("0:0:0,4:40:0", 0L)
        fun yawAt(ms: Long): Double { tour.head(ms * 1_000_000L, m); return Math.toDegrees(kotlin.math.atan2(-m[2], m[8]).toDouble()) }
        assertTrue(yawAt(200) - yawAt(0) < 0.3)
        assertTrue(yawAt(2100) - yawAt(1900) > 2.5)
        assertTrue(yawAt(4000) - yawAt(3800) < 0.3)
    }
}
