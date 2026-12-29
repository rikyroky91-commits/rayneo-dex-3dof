package com.rayneodex.hands

import com.rayneodex.Prefs
import com.rayneodex.desktop.Cursor
import com.rayneodex.desktop.DesktopSession
import com.rayneodex.desktop.Place
import com.rayneodex.desktop.SnapTargets
import com.rayneodex.pose.FaceCamera
import com.rayneodex.pose.HeadTour
import com.rayneodex.pose.PoseHub
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.ConscryptMode
import org.robolectric.shadows.ShadowLog
import java.io.File
import java.util.concurrent.locks.LockSupport

/**
 * Una mano vera, registrata con la prova dei pizzichi, in tutta la catena dell'app e in tempo reale, mentre una testa finta guarda un'icona:
 * `-Ppizzichi=prova-pizzichi.csv -i` (con MIRA=testa nell'ambiente mira la testa, se no la mano). Dice quanti pizzichi chiesti sono diventati clic, dove sono caduti e quanti sono partiti da soli.
 */
@RunWith(RobolectricTestRunner::class)
@ConscryptMode(ConscryptMode.Mode.OFF)
@Config(sdk = [34], application = android.app.Application::class)
class RealHandTest {
    private fun set(on: Any, name: String, v: Any?) = on.javaClass.getDeclaredField(name).run { isAccessible = true; set(on, v) }

    private class Row(val t: Long, val hand: HandTracker.Hand, val phase: String, val since: Long)

    @Test
    fun laManoVeraSulDesktop() {
        val f = System.getProperty("pizzichi")?.takeIf { it.isNotEmpty() } ?: return
        val half = 295f
        val rows = File(f).readLines().drop(1).map { it.split(',') }.filter { it.size == 113 }.map { p ->
            val px = FloatArray(42) { p[68 + it].toFloat() }
            // le dita fuori dall'immagine, come le segna HandTracker
            val cut = listOf(4, 8, 12).any { kotlin.math.abs(px[it * 2]) > half || kotlin.math.abs(px[it * 2 + 1]) > half }
            Row(p[0].toLong(), HandTracker.Hand(p[1], FloatArray(63) { p[5 + it].toFloat() }, px, p[110] == "1", cut), p[111], p[112].toLong())
        }.filter { it.phase != "RAISE" }

        Prefs.headAim = true; Prefs.handFirst = System.getenv("MIRA") != "testa"; Prefs.handMouse = true; Prefs.snapLevel = SnapTargets.MEDIUM; Prefs.room(false); Prefs.curved = true
        Prefs.cameraSpot = CameraSpot.BODY
        val screen = DesktopSession.screens[0]
        set(screen, "displayId", 5)
        Cursor.setArea(1920, 1080)
        val icons = (0 until 14).flatMap { x -> (0 until 8).map { y -> SnapTargets.Box(200f + x * 110, 150f + y * 110, 264f + x * 110, 214f + y * 110) } }
        set(SnapTargets, "boxes", mapOf(5 to icons))
        FaceCamera.javaClass.getDeclaredField("latest").run { isAccessible = true; set(FaceCamera, floatArrayOf(1f, 0f, 0f, 0f, 0f, -1f, 0f, 1f, 0f)) }
        set(HandInput, "enabled", true); set(HandInput, "calibrating", false)

        val want = icons[14 / 2 * 8 + 3]
        val wall = HandAim.Wall(listOf(Place.CENTER), Prefs.panelDeg, true, 16f / 9)
        val look = FloatArray(2)
        // si mira mezzo grado fuori dal centro
        HandAim.toward(Place.CENTER, (want.l + 32 + 24) / 1919, (want.t + 32 - 12) / 1079, FloatArray(3), wall, look)
        PoseHub.tour = HeadTour("0:${look[0]}:${look[1]},900:${look[0]}:${look[1]}", System.nanoTime())
        HandInput.rest(look[0], look[1])

        val t0 = System.nanoTime()
        var on = 0; var lit = 0; var reads = 0
        val cues = ArrayList<Pair<Long, String>>()
        val seen = ArrayList<Triple<Long, String, String>>()
        ShadowLog.clear()
        var logs = 0
        for ((i, r) in rows.withIndex()) {
            val at = t0 + (r.t - rows[0].t) * 1_000_000
            // fra una lettura e l'altra il disegno va avanti
            while (at - System.nanoTime() > 9_000_000L) { HandInput.onHead(); LockSupport.parkNanos(8_000_000L) }
            (at - System.nanoTime()).takeIf { it > 0 }?.let { LockSupport.parkNanos(it) }
            if (r.since in 0..60 && (cues.isEmpty() || r.t - cues.last().first > 400)) cues += r.t - r.since to r.phase
            HandInput.onHands(listOf(r.hand), 421f, 0, false, System.nanoTime())
            HandInput.onHead()
            reads++
            if (HandInput.target != null) lit++
            if (HandInput.target?.same(want) == true) on++
            val all = ShadowLog.getLogsForTag("RayNeoDesk")
            while (logs < all.size) all[logs++].msg.takeIf { it.startsWith("mani: ") && " immagini/s" !in it }?.let { seen += Triple(r.t, r.phase, it) }
        }
        HandInput.stop(); PoseHub.tour = null
        val s0 = rows[0].t
        println("illuminata ${lit * 100 / reads}%, quella giusta ${on * 100 / reads}%, letture $reads")
        println("suoni: " + cues.joinToString(" ") { "%.1f%s".format((it.first - s0) / 1000f, it.second[0]) })
        for ((t, p, m) in seen) println("  %5.1f %-4s %s".format((t - s0) / 1000f, p, m.removePrefix("mani: ")))
        val clicks = seen.filter { "clic " in it.third }
        println("clic ${clicks.size}, sull'icona giusta ${clicks.count { val (x, y) = Regex("clic (\\d+),(\\d+)").find(it.third)!!.destructured; want.far(x.toFloat(), y.toFloat()) == 0f }}")
    }
}
