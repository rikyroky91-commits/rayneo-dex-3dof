package com.rayneodex.hands

import android.os.SystemClock
import com.rayneodex.Prefs
import com.rayneodex.desktop.Cinema
import com.rayneodex.desktop.Cursor
import com.rayneodex.desktop.DesktopSession
import com.rayneodex.desktop.DesktopWindows
import com.rayneodex.desktop.GameLook
import com.rayneodex.desktop.HoloDesk
import com.rayneodex.desktop.InputSender
import com.rayneodex.pose.EyePosition
import com.rayneodex.pose.PoseHub
import kotlin.math.abs
import kotlin.math.hypot

/**
 * Telefono addosso o in tasca e mani spente: il puntatore va dove si guarda e i tasti volume cliccano, senza tirare fuori niente. Un mouse
 * vero, anche un anello, ha la precedenza: finché si muove comanda lui, poi la testa riprende da lì ([HeadAim]). Con le mani accese lo fa
 * finché nessuna mano è in vista ([HandInput.headAlone]).
 */
object HeadPointer {
    /** Il telefono è addosso: lo dice la schermata principale. */
    @Volatile var worn = false
    val on get() = worn && Prefs.headPointer && !HandInput.enabled

    private val aim = HeadAim()
    private val spot = FloatArray(2)
    private val eye = FloatArray(3)
    private var inMenu = false
    @Volatile private var othersUntil = 0L
    @Volatile private var awakeUntil = 0L

    /** Si è mosso un mouse vero. */
    fun nudge() { othersUntil = SystemClock.uptimeMillis() + 1000 }

    /** Guardando un video a schermo intero la testa farebbe comparire i comandi di continuo: lì il puntatore dorme. */
    private fun asleep(now: Long) = now > awakeUntil && DesktopWindows.isFullscreen(DesktopSession.activeId)

    /** Premuto un tasto volume. Vero = ha solo svegliato il puntatore, non è un clic. */
    fun wake(): Boolean {
        val now = SystemClock.uptimeMillis()
        val slept = on && !HoloDesk.modal && asleep(now)
        awakeUntil = now + 5000
        return slept
    }

    /** A ogni fotogramma, dal thread del disegno, dopo aver calcolato dove sono gli occhi. */
    fun onFrame(head: FloatArray) {
        val now = SystemClock.uptimeMillis()
        val menu = HoloDesk.modal
        if (!(on || HandInput.headAlone) || Cinema.active || GameLook.active || now < othersUntil || (!menu && asleep(now))) return aim.hold()
        val gaze = PoseHub.angles() ?: return aim.hold()
        if (menu != inMenu) { inMenu = menu; aim.hold() }
        if (menu) {
            // il menu si apre davanti agli occhi: il puntatore è il centro della vista
            aim.start(gaze[0], gaze[1])
            aim.follow(gaze[0], gaze[1], System.nanoTime(), spot)
            HandInput.rest(spot[0], spot[1])
            HoloDesk.point(spot[0], spot[1], head)
            return
        }
        EyePosition.last(eye)
        val wall = HandAim.Wall(
            DesktopSession.screens.filter { it.displayId >= 0 }.map { it.place }.ifEmpty { return },
            Prefs.panelDeg, Prefs.curved, DesktopSession.WIDTH.toFloat() / DesktopSession.HEIGHT,
        )
        if (aim.held) {
            HandAim.toward(DesktopSession.active.place, Cursor.x / (Cursor.width - 1), Cursor.y / (Cursor.height - 1), eye, wall, spot)
            // rimasto fuori vista: meglio ritrovarselo davanti
            if (hypot(spot[0] - gaze[0], spot[1] - gaze[1]) > FAR) aim.start(gaze[0], gaze[1]) else aim.start(spot[0], spot[1])
        }
        aim.follow(gaze[0], gaze[1], System.nanoTime(), spot)
        HandInput.rest(spot[0], spot[1])
        val hit = HandAim.hit(spot[0], spot[1], eye, wall) ?: return
        val screen = DesktopSession.screens.firstOrNull { it.place == hit.place } ?: return
        val x = hit.u * (Cursor.width - 1)
        val y = hit.v * (Cursor.height - 1)
        if (screen === DesktopSession.active && abs(x - Cursor.x) < 0.5f && abs(y - Cursor.y) < 0.5f) return
        Cursor.glide(screen, x, y)
        InputSender.hover()
    }

    private const val FAR = 14f
}
