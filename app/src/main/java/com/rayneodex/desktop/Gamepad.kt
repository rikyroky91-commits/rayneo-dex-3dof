package com.rayneodex.desktop

import android.util.Log
import android.view.InputDevice
import android.view.InputEvent
import android.view.KeyEvent
import com.rayneodex.shizuku.ShizukuBridge
import java.util.concurrent.Executors

/**
 * Joypad collegato al telefono. Android ne manda i tasti alla finestra che ha il fuoco: se è la nostra, B vale
 * «Indietro» e A/Start «OK», e il desktop si chiudeva da solo. Qui i tasti si trattengono e il fuoco va al gioco.
 * Iniettarli non basta: gli eventi iniettati perdono l'identità del joypad e i giochi li ignorano.
 */
object Gamepad {
    private val worker = Executors.newSingleThreadExecutor { r -> Thread(r, "gamepad") }
    private var lastHandOver = 0L

    /** Avvisa la schermata che un tasto del joypad è arrivato a noi e non al gioco. */
    @Volatile var onStray: (() -> Unit)? = null

    fun isFrom(e: InputEvent): Boolean =
        isPad(e.source) || (e is KeyEvent && KeyEvent.isGamepadButton(e.keyCode))

    fun isPad(sources: Int) = has(sources, InputDevice.SOURCE_GAMEPAD) || has(sources, InputDevice.SOURCE_JOYSTICK)

    private fun has(sources: Int, s: Int) = sources and s == s

    fun connected(): Boolean = InputDevice.getDeviceIds().any { id ->
        InputDevice.getDevice(id)?.let { !it.isVirtual && it.isExternal && isPad(it.sources) } == true
    }

    /** La finestra che deve ricevere il joypad: l'app del Cinema, o quella più in alto sullo schermo col cursore. */
    fun target(): Int? = if (Cinema.active) Cinema.taskId.takeIf { it >= 0 } ?: DesktopWindows.topTask()
    else DesktopWindows.topTask()

    /** Dà il fuoco al gioco. Falso se non c'è nessuna finestra. Dal thread dell'interfaccia. */
    fun handOver(why: String): Boolean {
        val task = target() ?: return false
        val now = System.nanoTime()
        if (now - lastHandOver < 700_000_000L) return true
        lastHandOver = now
        worker.execute {
            try {
                val svc = ShizukuBridge.service ?: return@execute
                svc.focusTask(task)
                // al primo cambio di fuoco Samsung riporta davanti il display degli occhiali: il secondo resta
                Thread.sleep(200)
                svc.focusTask(task)
                Log.i("RayNeoDesk", "joypad alla finestra $task ($why)")
            } catch (t: Throwable) {
                Log.w("RayNeoDesk", "joypad: $t")
            }
        }
        return true
    }
}
