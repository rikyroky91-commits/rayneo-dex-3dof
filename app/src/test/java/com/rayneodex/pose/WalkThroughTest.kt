package com.rayneodex.pose

import android.content.Context
import com.rayneodex.Prefs
import com.rayneodex.hands.CameraSpot
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.ConscryptMode

/**
 * Una camminata finta dentro al codice vero della camera, non solo nei conti: il 2026-12-26 una riga di registro sbagliata fermava ARCore
 * alla prima immagine, e i test dei soli conti erano tutti verdi.
 */
@RunWith(RobolectricTestRunner::class)
@ConscryptMode(ConscryptMode.Mode.OFF)
@Config(sdk = [34], application = android.app.Application::class)
class WalkThroughTest {
    private val c: Context get() = RuntimeEnvironment.getApplication()

    @After
    fun chiudi() {
        FaceCamera.stop(); FaceCamera.fake = null; FaceCamera.onWorn = null
        PocketSense.stop()
        WalkLog.stop()
        Prefs.cameraSpot = -1; Prefs.seatLevel = 0
    }

    private fun wait(what: String, ok: () -> Boolean) {
        val end = System.nanoTime() + 8_000_000_000L
        while (!ok()) { assertTrue("$what (${FaceCamera.status})", System.nanoTime() < end); pass(20) }
    }

    /** L'orologio dei test sta fermo: lo si porta avanti, e gli altri thread hanno un attimo per accorgersene. */
    private fun pass(ms: Long) { android.os.SystemClock.sleep(ms); Thread.sleep(3) }

    @Test
    fun dallaPrimaImmagineAiPassi() {
        Prefs.cameraSpot = CameraSpot.BODY; Prefs.seatLevel = 1
        var worn = 0
        FaceCamera.onWorn = { worn++ }
        FaceCamera.fake = FakePath("0:0:0,2:0:0,3:0:1,60:0:1")
        FaceCamera.freshWalk()
        WalkLog.start(c, "prova")
        FaceCamera.start(c, seat = true, withHands = false, worn = true)
        assertTrue(FaceCamera.walking)
        wait("a posto") { FaceCamera.walkPlaced }
        val out = FloatArray(3)
        wait("un metro") { FaceCamera.walk.offset(System.nanoTime(), out, FloatArray(3), 0f) && kotlin.math.hypot(out[0], out[2]) > 0.95f }
        assertEquals("ti seguo nella stanza", FaceCamera.status)
        assertEquals(1, worn)
        // la camera si riapre (mani accese, telefonata): si resta dov'era, senza ricentrare
        FaceCamera.stop()
        FaceCamera.fake = FakePath("0:0:0,60:0:0")
        FaceCamera.start(c, seat = true, withHands = false, worn = true)
        wait("riprende") { FaceCamera.walk.live(System.nanoTime()) }
        repeat(15) { pass(20) }
        FaceCamera.walk.offset(System.nanoTime(), out, FloatArray(3), 0f)
        assertEquals(1f, kotlin.math.hypot(out[0], out[2]), 0.06f)
        assertEquals(1, worn)
    }

    /** Il diario scritto dall'app, riletto sul PC, deve dare gli spostamenti che l'app ha mostrato: anche dopo un ricentro e una ripartenza. */
    @Test
    fun ilDiarioRidaLaStessaCamminata() {
        Prefs.cameraSpot = CameraSpot.BODY; Prefs.seatLevel = 1
        FaceCamera.onWorn = { FaceCamera.recenter() }
        FaceCamera.fake = FakePath("0:0:0,2:0:0,3.5:0:1,4:0:1r,5.5:0.6:1,60:0.6:1")
        FaceCamera.freshWalk()
        val m = com.rayneodex.usb.GlassesImu.pose.motion
        m.on = true
        WalkLog.start(c, "prova")
        val out = FloatArray(3); val t0 = System.nanoTime()
        FaceCamera.start(c, seat = true, withHands = false, worn = true)
        while (System.nanoTime() - t0 < 6_500_000_000L) {
            val t = System.nanoTime()
            m.add(t, 0f, 0f, 0f)
            if (FaceCamera.walk.offset(t, out, FloatArray(3), Prefs.predictionMs / 1000f)) WalkLog.shown(t, out)
            pass(8)
        }
        FaceCamera.stop(); WalkLog.stop()
        val f = java.io.File(c.getExternalFilesDir(null), "camminata.csv")
        wait("scritto") { f.exists() && f.readLines().lastOrNull()?.endsWith("fine") == true }
        val r = WalkReplay.of(f); val a = r.run(); val (mean, most) = r.apart()!!
        val said = r.rows.filter { it.kind == 'e' }.map { it.text }
        for (s in listOf("camera", "zona 0", "a posto", "ricentro", "camera di nuovo")) assertTrue("$s in $said", s in said)
        assertTrue(r.rows.count { it.kind == 'a' } > 300)
        assertEquals(0.6f, a.last()[1], 0.05f); assertEquals(-1f, a.last()[3], 0.05f)
        assertTrue("media ${mean * 100} cm, massimo ${most * 100}", mean < 0.005f && most < 0.02f)
    }

    @Test
    fun inTascaSiAccendeESiSpegne() {
        PocketSense.start(c) {}
        assertTrue(PocketSense.on); assertFalse(PocketSense.placed)
        PocketSense.stop()
        assertFalse(PocketSense.on)
    }
}
