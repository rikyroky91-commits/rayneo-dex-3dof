package com.rayneodex.vr

import com.rayneodex.hands.CameraSpot
import com.rayneodex.math.Quat
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

/** Telefono in piedi davanti a chi gioca, schermo verso di lui: nell'immagine (non a specchio) la sua destra sta a sinistra. */
class XrHandsTest {
    // colonne: X, Y, Z del telefono nel mondo (est, nord, alto). Chi gioca guarda a nord
    private val rot = floatArrayOf(1f, 0f, 0f, 0f, 0f, -1f, 0f, 1f, 0f)
    private val focal = 500f
    private val ms = 1_000_000L
    /** Zero vuol dire «mai vista». */
    private val START = 1_000_000_000L
    private val head = FloatArray(3)
    private val back = floatArrayOf(0f, 0f, 1f)
    private var hands = XrHands()

    /** Mano aperta con le dita in su, centro in [x] (destra di chi gioca), [y] (alto), a [z] metri dalla camera. [flip] = pollice dall'altra parte. */
    private fun hand(key: String, label: String, x: Float, y: Float, z: Float, t: Long, pinched: Boolean = false, curl: Float = 1.8f, flip: Int = 1, tilt: Float = 0f) {
        val w = FloatArray(63)
        fun put(i: Int, a: Float, b: Float) {
            // b = verso la punta delle dita; tilt la piega a destra di chi gioca
            val c = kotlin.math.cos(tilt); val s = kotlin.math.sin(tilt)
            w[i * 3] = -(a * c + b * s); w[i * 3 + 1] = -(b * c - a * s)
        }
        put(0, 0f, -0.06f)
        put(1, -0.03f * flip, -0.03f)
        for ((n, i) in intArrayOf(5, 9, 13, 17).withIndex()) put(i, (-0.03f + n * 0.02f) * flip, 0.03f)
        val px = FloatArray(42)
        for (i in 0 until 21) { px[i * 2] = (w[i * 3] - x) / z * focal; px[i * 2 + 1] = (w[i * 3 + 1] - y) / z * focal }
        hands.see(key, label, w, px, focal, 0, true, rot, CameraSpot.FRONT, pinched, curl, START + t, head, back)
    }

    private fun ahead(q: Quat): FloatArray { val m = FloatArray(9); q.toMatrix(m); return floatArrayOf(-m[2], -m[5], -m[8]) }

    @Test
    fun laDestraParteADestraEPuntaAvanti() {
        hand("a", "Left", 0.05f, 0f, 0.3f, 0)
        assertTrue(hands.right.tracked(START + 0))
        assertFalse(hands.left.tracked(START + 0))
        hands.right.aim(START + 0, head, back, null)
        assertEquals(0.17f, hands.right.at[0], 0.01f)
        assertEquals(-0.42f, hands.right.at[2], 0.01f)
        val d = ahead(hands.right.ray)
        assertTrue("${d.toList()}", d[2] < -0.99f)
    }

    @Test
    fun siMuoveConLaMano() {
        for (i in 0..60) hand("a", "Left", 0.05f + i * 0.001f, i * 0.0005f, 0.3f - i * 0.0005f, i * 33 * ms)
        val p = hands.right.pos
        assertEquals("destra", 0.17f + 0.09f, p[0], 0.02f)
        assertEquals("alto", -0.25f + 0.045f, p[1], 0.02f)
        // più vicina al telefono, che sta davanti: si è allungata in avanti
        assertEquals("avanti", -0.42f - 0.045f, p[2], 0.02f)
        hands.right.aim(START + 2000 * ms, head, back, null)
        val d = ahead(hands.right.ray)
        assertTrue("alzata e a destra, punta lì: ${d.toList()}", d[0] > 0.1f && d[1] > 0.05f)
    }

    @Test
    fun conDueManiDecideLaPosizioneEIncrociateRestanoQuelle() {
        // MediaPipe sbaglia il nome della prima: quando arriva l'altra si scambiano
        hand("a", "Right", 0.08f, 0f, 0.3f, 0)
        assertTrue(hands.left.tracked(START + 0))
        hand("a", "Right", 0.08f, 0f, 0.3f, 33 * ms)
        hand("b", "Left", -0.08f, 0f, 0.3f, 33 * ms, pinched = true)
        assertTrue(hands.left.trigger)
        assertFalse(hands.right.trigger)
        assertEquals("ognuna dal suo lato", 0.12f, hands.right.pos[0], 0.02f)
        assertEquals(-0.12f, hands.left.pos[0], 0.02f)
        for (i in 2..30) {
            hand("a", "Right", 0.08f - i * 0.006f, 0f, 0.3f, i * 33 * ms)
            hand("b", "Left", -0.08f + i * 0.006f, 0f, 0.3f, i * 33 * ms, pinched = true)
        }
        assertTrue(hands.left.trigger)
        assertTrue(hands.left.pos[0] > hands.right.pos[0])
        assertTrue(hands.two(START + 30 * 33 * ms))
    }

    @Test
    fun pugnoPrendePizzicoPreme() {
        hand("a", "Left", 0f, 0f, 0.3f, 0, pinched = true)
        assertTrue(hands.right.trigger && !hands.right.squeeze)
        hand("a", "Left", 0f, 0f, 0.3f, 33 * ms, pinched = true, curl = 1f)
        assertTrue(hands.right.squeeze && !hands.right.trigger)
        hand("a", "Left", 0f, 0f, 0.3f, 66 * ms, curl = 1.3f)
        assertTrue("non balla sulla soglia", hands.right.squeeze)
        hand("a", "Left", 0f, 0f, 0.3f, 99 * ms)
        assertFalse(hands.right.squeeze)
        assertFalse("persa", hands.right.tracked(START + 700 * ms))
    }

    @Test
    fun piegandoIlPolsoSiInclinaSoloLImpugnatura() {
        for (i in 0..20) hand("a", "Left", 0f, 0f, 0.3f, i * 33 * ms)
        hands.right.aim(START + 660 * ms, head, back, null)
        assertEquals(ahead(hands.right.ray)[0], ahead(hands.right.grip)[0], 0.01f)
        for (i in 21..30) hand("a", "Left", 0f, 0f, 0.3f, i * 33 * ms, tilt = 1.2f)
        hands.right.aim(START + 990 * ms, head, back, null)
        val r = hands.right
        val a = FloatArray(9).also { r.ray.toMatrix(it) }; val b = FloatArray(9).also { r.grip.toMatrix(it) }
        assertTrue((0..8).maxOf { abs(a[it] - b[it]) } > 0.3f)
        assertTrue("il raggio non segue il polso", abs(ahead(r.ray)[0]) < 0.15f)
    }

    /** Il braccio finisce: oltre non si va, e tornando indietro la mano risponde subito. */
    @Test
    fun nonSiAllontanaOltreIlBraccio() {
        for (i in 0..60) hand("a", "Left", i * 0.02f, 0f, 0.5f, i * 33 * ms)
        val p = hands.right.pos.copyOf()
        assertTrue(p.map { it * it }.sum() < 0.9f * 0.9f)
        for (i in 61..70) hand("a", "Left", 1.2f - (i - 60) * 0.02f, 0f, 0.5f, i * 33 * ms)
        assertTrue(hands.right.pos[0] < p[0] - 0.15f)
    }
}
