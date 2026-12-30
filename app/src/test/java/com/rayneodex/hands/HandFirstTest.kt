package com.rayneodex.hands

import com.rayneodex.Prefs
import com.rayneodex.desktop.Cinema
import com.rayneodex.desktop.Cursor
import com.rayneodex.desktop.HoloDesk
import com.rayneodex.pose.FaceCamera
import com.rayneodex.pose.HeadTour
import com.rayneodex.pose.PoseHub
import com.rayneodex.render.CinemaSpatial
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import kotlin.math.abs

/** Mira la mano, la testa aiuta («preferisco mira con l'hand tracking e la testa fa l'assist», 2026-12-29). In tutta la catena, col Cinema come parete. */
@RunWith(RobolectricTestRunner::class)
@org.robolectric.annotation.ConscryptMode(org.robolectric.annotation.ConscryptMode.Mode.OFF)
@Config(sdk = [34], application = android.app.Application::class)
class HandFirstTest {
    private fun set(on: Any, name: String, v: Any?) = on.javaClass.getDeclaredField(name).run { isAccessible = true; set(on, v) }
    private val head = FloatArray(9)
    private val eye = FloatArray(3)
    /** Pixel per grado al centro del video. */
    private val deg = 1920f / 33

    @Before
    fun film() {
        set(Cinema, "displayId", 9); set(Cinema, "onGlasses", true); set(CinemaSpatial, "active", true)
        Cursor.setArea(1920, 1080); HandInput.rest(0f, 0f)
        HandInput.javaClass.getDeclaredField("hands").run { isAccessible = true; (get(HandInput) as MutableMap<*, *>).clear() }
        Prefs.cinemaDeg = 33f; Prefs.headAim = true; Prefs.handFirst = true; Prefs.handMouse = true; Prefs.ambient = 0; Prefs.handGain = 1f
        set(HandInput, "enabled", true); set(HandInput, "calibrating", false)
        FaceCamera.javaClass.getDeclaredField("latest").run { isAccessible = true; set(FaceCamera, floatArrayOf(1f, 0f, 0f, 0f, 0f, -1f, 0f, 1f, 0f)) }
        tour("0:0:0,600:0:0")
    }

    @After
    fun end() {
        HandInput.stop(); PoseHub.tour = null; HoloDesk.leaveCinema()
        set(Cinema, "displayId", -1); set(Cinema, "onGlasses", false); set(CinemaSpatial, "active", false)
    }

    private fun tour(s: String) { PoseHub.tour = HeadTour(s, System.nanoTime()) }

    private fun hand(dx: Float, shut: Float = 0f): HandTracker.Hand {
        val w = FloatArray(63); val px = FloatArray(42)
        fun put(i: Int, x: Float, y: Float) { w[i * 3] = x; w[i * 3 + 1] = y; px[i * 2] = x * 600 / .35f + dx; px[i * 2 + 1] = y * 600 / .35f }
        put(0, 0f, .09f)
        for ((k, b) in listOf(5, 9, 13, 17).withIndex()) { val x = -.03f + k * .02f; for (j in 0..3) put(b + j, x, -.025f * j) }
        for (j in 1..4) put(j, -.03f - .015f * j, .07f - .015f * j)
        for (c in 0..2) w[12 + c] += (w[24 + c] - w[12 + c]) * shut
        for (c in 0..1) px[8 + c] += (px[16 + c] - px[8 + c]) * shut
        return HandTracker.Hand("Right", w, px)
    }

    /** [secs] secondi: una lettura della mano ogni 24 ms, un fotogramma ogni 8. Ritorna le posizioni disegnate. */
    private fun go(secs: Float, dx: (Float) -> Float, shut: (Float) -> Float = { 0f }): List<Float> {
        val out = ArrayList<Float>()
        val t0 = System.nanoTime(); var n = 0
        while (true) {
            val s = (System.nanoTime() - t0) / 1e9f
            if (s > secs) return out
            if (n++ % 3 == 0) HandInput.onHands(listOf(hand(dx(s), shut(s))), 600f, 0, true, System.nanoTime())
            CinemaSpatial.frame(0L, head, eye)
            out += Cursor.x
            Thread.sleep(8)
        }
    }

    /** Come [go], coi ritardi veri: immagini pronte dopo 55 ms, letture dopo 105. Ritorna quanto il puntatore sta indietro alla mano, in gradi. */
    private fun late(): Float {
        var from = Cursor.x
        fun dx(s: Float) = ((s - 0.6f) / 0.8f).coerceIn(0f, 1f) * 60f
        val t0 = System.nanoTime(); var n = 0
        val seen = ArrayList<Pair<Float, Float>>()
        while (true) {
            val now = System.nanoTime(); val s = (now - t0) / 1e9f
            if (s > 2.2f) break
            if (n % 2 == 0 && HandInput.pixels) HandInput.flow.image(ToldEye.picture(dx(s - 0.055f)), 8, 640, 480, 0, now - 55_000_000L, FaceCamera.rotation())
            if (n % 3 == 0) HandInput.onHands(listOf(hand(dx(s - 0.105f))), 600f, 0, true, now - 105_000_000L)
            CinemaSpatial.frame(0L, head, eye)
            if (s < 0.55f) from = Cursor.x
            seen += s to abs(Cursor.x - from) / deg
            n++
            Thread.sleep(7)
        }
        val end = seen.last().second
        assertTrue("$end", end in 5f..16f)
        // quando ha fatto metà strada, rispetto alla mano
        return seen.first { it.second > end / 2 }.first - 1f
    }

    @Test
    fun colFlussoArrivaPrima() {
        val f = HandInput.flow
        f.javaClass.getDeclaredField("make").run { isAccessible = true; set(f, { _: Int, _: Int -> ToldEye() }) }
        f.close()
        Prefs.handPixels = false
        val slow = late()
        end(); film()
        Prefs.handPixels = true
        val quick = late()
        println("metà strada: senza flusso %.0f ms dopo la mano, col flusso %.0f".format(slow * 1000, quick * 1000))
        assertTrue("$slow $quick", quick < slow - 0.05f)
    }

    @Test
    fun laManoPortaIlPuntatore() {
        go(0.4f, { 0f })
        val from = Cursor.x
        // 3 cm in mezzo secondo, a testa ferma
        val path = go(1f, { minOf(it / 0.5f, 1f) * 51f })
        val moved = abs(path.last() - from) / deg
        val steps = path.zipWithNext { a, b -> abs(b - a) / deg }
        println("3 cm di mano: %.1f gradi, passo più lungo %.2f".format(moved, steps.max()))
        assertTrue("$moved", moved in 5f..14f)
        assertTrue("scatti ${steps.max()}", steps.max() < 0.9f)
    }

    @Test
    fun ilTremitoDellaManoEIlRespiroNonLoMuovono() {
        go(0.4f, { 0f })
        val from = Cursor.x
        tour("0:0:0,1:1.5:0,2:0:0,600:0:0")
        var n = 0
        val path = go(2f, { if (n++ % 2 == 0) 1.2f else -1.2f }) // 1,4 mm avanti e indietro
        val worst = path.maxOf { abs(it - from) } / deg
        println("fermo: si sposta al massimo di %.2f gradi".format(worst))
        assertTrue("$worst", worst < 0.4f)
    }

    @Test
    fun girandoLaTestaSiAvvicinaDaSolo() {
        go(0.4f, { 0f })
        tour("0:0:0,0.6:13:0,600:13:0")
        go(1.2f, { 0f })
        val at = (Cursor.x - 960) / deg
        println("testa girata di 13 gradi: puntatore a %.1f".format(at))
        assertTrue("$at", at in 9f..15f)
    }

    /** Chiudendo le dita la mano si sposta di 1 cm: dopo il clic il puntatore dev'essere dov'era. */
    @Test
    fun dopoUnClicRestaDovEra() {
        go(1.6f, { 0f })
        val from = Cursor.x
        org.robolectric.shadows.ShadowLog.clear()
        go(1.2f, { if (it < 0.2f) 0f else if (it < 0.45f) (it - 0.2f) / 0.25f * 17f else 17f }, { if (it < 0.2f) 0f else if (it < 0.35f) (it - 0.2f) / 0.15f else if (it < 0.5f) 1f else maxOf(0f, 1f - (it - 0.5f) / 0.15f) })
        val off = abs(Cursor.x - from) / deg
        println("dopo il clic: a %.2f gradi da prima".format(off))
        assertTrue("nessun clic", org.robolectric.shadows.ShadowLog.getLogsForTag("RayNeoDesk").any { "mani: clic" in it.msg })
        assertTrue("$off", off < 1f)
    }

    /** Girandosi la mano va insieme alla testa: il puntatore non deve passare oltre (prova del 2026-12-30). */
    @Test
    fun manoETestaInsiemeNonPassanoOltre() {
        go(0.4f, { 0f })
        // da che parte va il puntatore quando la mano si sposta così
        val from = Cursor.x
        val right = go(0.5f, { minOf(it / 0.2f, 1f) * 12f }).last() > from
        go(0.4f, { 12f - minOf(it / 0.2f, 1f) * 12f })
        val start = (Cursor.x - 960) / deg
        assertTrue("$start", abs(start) < 1.5f)
        tour("0:0:0,0.6:10:0,600:10:0")
        go(1.4f, { minOf(it / 0.6f, 1f) * if (right) 60f else -60f })
        val at = (Cursor.x - 960) / deg
        println("testa girata di 10 gradi e mano di 3,5 cm: puntatore a %.1f".format(at))
        assertTrue("$at", at in 7f..15f)
    }
}
