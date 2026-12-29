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

/** Nel Cinema la testa deve portare il puntatore: il 2026-12-29 non lo faceva, e nessun test lo diceva. */
@RunWith(RobolectricTestRunner::class)
@org.robolectric.annotation.ConscryptMode(org.robolectric.annotation.ConscryptMode.Mode.OFF)
@Config(sdk = [34], application = android.app.Application::class)
class CinemaPointerTest {
    private fun set(on: Any, name: String, v: Any?) = on.javaClass.getDeclaredField(name).run { isAccessible = true; set(on, v) }
    private val head = FloatArray(9)
    private val eye = FloatArray(3)

    @Before
    fun film() {
        set(Cinema, "displayId", 9); set(Cinema, "onGlasses", true); set(CinemaSpatial, "active", true)
        Cursor.setArea(1920, 1080); HandInput.rest(0f, 0f)
        HandInput.javaClass.getDeclaredField("hands").run { isAccessible = true; (get(HandInput) as MutableMap<*, *>).clear() } // come fa start()
        Prefs.cinemaDeg = 33f; Prefs.headAim = true; Prefs.handFirst = false; Prefs.handMouse = true; Prefs.ambient = 0
        set(HandInput, "enabled", true); set(HandInput, "calibrating", false)
        FaceCamera.javaClass.getDeclaredField("latest").run { isAccessible = true; set(FaceCamera, floatArrayOf(1f, 0f, 0f, 0f, 0f, -1f, 0f, 1f, 0f)) }
    }

    @After
    fun end() {
        HandInput.stop(); PoseHub.tour = null; HoloDesk.leaveCinema()
        set(Cinema, "displayId", -1); set(Cinema, "onGlasses", false); set(CinemaSpatial, "active", false)
    }

    private fun look(yaw: Float, pitch: Float) { PoseHub.tour = HeadTour("0:$yaw:$pitch,600:$yaw:$pitch", System.nanoTime()) }

    private fun frames(n: Int, hand: Boolean = false, shift: (Int) -> Float = { 0f }) = repeat(n) {
        if (hand) HandInput.onHands(listOf(hand(shift(it))), 600f, 0, true, System.nanoTime())
        CinemaSpatial.frame(0L, head, eye)
        Thread.sleep(8)
    }

    /** Mano aperta a circa 35 cm, spostata di [dx] punti nell'immagine. */
    private fun hand(dx: Float, shut: Float = 0f): HandTracker.Hand {
        val w = FloatArray(63); val px = FloatArray(42)
        fun put(i: Int, x: Float, y: Float) { w[i * 3] = x; w[i * 3 + 1] = y; px[i * 2] = x * 600 / .35f + dx; px[i * 2 + 1] = y * 600 / .35f }
        put(0, 0f, .09f)
        for ((k, b) in listOf(5, 9, 13, 17).withIndex()) { val x = -.03f + k * .02f; for (j in 0..3) put(b + j, x, -.025f * j) }
        for (j in 1..4) put(j, -.03f - .015f * j, .07f - .015f * j)
        // il pollice va verso la punta dell'indice
        for (c in 0..2) w[12 + c] += (w[24 + c] - w[12 + c]) * shut
        for (c in 0..1) px[8 + c] += (px[16 + c] - px[8 + c]) * shut
        return HandTracker.Hand("Right", w, px)
    }

    @Test
    fun laTestaPortaIlPuntatoreAncheSenzaMano() {
        look(0f, 0f)
        set(HandInput, "seenAt", System.nanoTime() - 500_000_000L)
        frames(10)
        look(10f, 0f)
        frames(60)
        assertEquals(.797f * 1919, Cursor.x, 45f)
        // mano abbassata da un pezzo: si guarda il film, il puntatore non segue più
        set(HandInput, "seenAt", System.nanoTime() - 5_000_000_000L)
        val was = Cursor.x
        look(-10f, 0f); frames(20)
        assertEquals(was, Cursor.x, .01f)
    }

    /** Accese le mani, prima ancora di alzarne una, il puntatore va già dove si guarda. */
    @Test
    fun laTestaPortaIlPuntatoreDaSubito() {
        set(HandInput, "calibrating", true)
        set(HandInput, "seenAt", System.nanoTime() - 500_000_000L)
        look(0f, 0f); frames(10)
        look(10f, 0f); frames(60)
        assertEquals(.797f * 1919, Cursor.x, 45f)
    }

    /** La mano esce dall'immagine con le dita chiuse: è un clic solo se era in vista da un po'. Appena comparsa aveva aperto la Fotocamera. */
    private fun leavesPinching(seen: Int): Boolean {
        org.robolectric.shadows.ShadowLog.clear()
        look(0f, 0f)
        fun step(h: List<HandTracker.Hand>) { HandInput.onHands(h, 600f, 0, true, System.nanoTime()); CinemaSpatial.frame(0L, head, eye); Thread.sleep(16) }
        val until = System.nanoTime() + seen * 1_000_000L
        while (System.nanoTime() < until) step(listOf(hand(0f)))
        for (k in 1..4) step(listOf(hand(0f, k / 4f)))
        repeat(2) { step(listOf(hand(0f, 1f))) }
        repeat(40) { step(emptyList()) }
        val log = org.robolectric.shadows.ShadowLog.getLogsForTag("RayNeoDesk").map { it.msg }
        return log.any { "uscita pizzicando" in it }
    }

    @Test
    fun uscendoAppenaComparsaNonClicca() {
        // prima la mano nuova: chi ricompare poco dopo essere sparito vale come la stessa di prima
        set(HandInput, "goneAt", 0L)
        assertTrue("appena comparsa", !leavesPinching(800))
        assertTrue("dopo due secondi e mezzo", leavesPinching(2500))
    }

    /** Dopo Invio il campo sparisce e Android chiude la sua tastiera: anche la nostra, subito. Dopo una lettera invece resta. */
    @Test
    fun dopoInvioLaTastieraSiChiude() {
        HoloDesk.leaveCinema(); HoloDesk.visible = true
        fun press(kind: HoloKeys.Kind) {
            val k = HoloKeys.layout(HoloKeys.LETTERS, false).first { it.key.kind == kind }
            HoloDesk.move(-5000f, -5000f); HoloDesk.move((k.l + k.r) / 2, (k.t + k.b) / 2)
            HoloDesk.click()
        }
        HoloDesk.showKeyboard()
        press(HoloKeys.Kind.TEXT); HoloDesk.hideKeyboard(); assertTrue("dopo una lettera", HoloDesk.keyboard && HoloDesk.open)
        press(HoloKeys.Kind.ENTER); HoloDesk.hideKeyboard(); assertTrue("dopo Invio", !HoloDesk.open)
        HoloDesk.visible = false
    }

    @Test
    fun laCameraRicominciaDa60() {
        fun get(n: String) = FaceCamera.javaClass.getDeclaredField(n).run { isAccessible = true; get(FaceCamera) }
        val seen = get("faceAt60") as IntArray
        // riaprendo per il ritmo, ciò che si è scoperto resta
        set(FaceCamera, "running", true); set(FaceCamera, "probing", true); set(FaceCamera, "retuning", true); seen[0] = -1
        FaceCamera.stop(); assertEquals(true, get("probing")); assertEquals(-1, seen[0])
        // spenta davvero: si dimentica
        set(FaceCamera, "running", true)
        FaceCamera.stop(); assertEquals(false, get("probing")); assertEquals(0, seen[0])
    }

    /** Cambiando camera per cercare chi c'è, il suggerimento ricominciava ogni volta. */
    @Test
    fun ilSuggerimentoNonRicomincia() {
        set(HandInput, "tipUntil", 0L); set(HandInput, "calibrating", true)
        look(0f, 0f); frames(3)
        val first = HandInput.javaClass.getDeclaredField("tipUntil").run { isAccessible = true; getLong(HandInput) }
        assertTrue(first > 0L)
        HandInput.recalibrate(); frames(3)
        assertEquals(first, HandInput.javaClass.getDeclaredField("tipUntil").run { isAccessible = true; getLong(HandInput) })
    }

    @Test
    fun laTastieraSiApreSottoALoSguardo() {
        // mezza vista in verticale 11,7 gradi, mezza tastiera 6,4: si vede quasi tutta, ovunque si guardi
        for (p in listOf(-12f, 0f, 6f)) {
            val c = HoloDesk.keysTilt(p)
            assertTrue("$p: copre", c + 6.4f <= p)
            assertTrue("$p: fuori", c - 6.4f > p - 11.7f - 2f)
        }
    }

    @Test
    fun ancheConLaManoInVista() {
        look(0f, 0f); frames(80, hand = true)
        assertTrue("al centro: ${Cursor.x}", abs(Cursor.x - 960) < 120)
        look(-9f, 3f); frames(80, hand = true)
        assertEquals((.5f - .267f) * 1919, Cursor.x, 130f)
    }

    /** Il menu sta attaccato alla testa: girandola il puntatore resta sullo stesso pulsante, e la mano arriva fino ai lati. */
    @Test
    fun nelMenuFaTuttoLaMano() {
        look(0f, 0f); frames(80, hand = true)
        HoloDesk.enterCinema(9, 1920, 1080); set(HoloDesk, "open", true)
        assertTrue(HandInput.headLocked)
        fun yaw() = HandInput.javaClass.getDeclaredField("lastYaw").run { isAccessible = true; getFloat(HandInput) }
        frames(20, hand = true)
        val a = yaw()
        look(8f, 0f); frames(20, hand = true)
        assertEquals(a + 8f, yaw(), 1f)
        val b = yaw()
        frames(80, hand = true) { minOf(it, 60) * 2.5f }
        println("nel menu la mano sposta di ${yaw() - b} gradi")
        assertTrue("${yaw() - b}", abs(yaw() - b) > 8f)
    }
}
