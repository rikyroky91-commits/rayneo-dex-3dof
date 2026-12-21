package com.rayneodex.desktop

import android.util.Log
import android.view.KeyEvent
import android.view.Surface
import com.rayneodex.BuildConfig
import com.rayneodex.IDesktopService
import com.rayneodex.shizuku.ShizukuBridge
import java.util.concurrent.Executors

/**
 * Il desktop virtuale: lo crea (tramite Shizuku) sulla superficie del renderer,
 * dove Samsung avvia DeX, e manda la tastiera di sistema sullo schermo del telefono.
 */
object DesktopSession {
    const val WIDTH = 1920
    const val HEIGHT = 1080
    const val DPI = 240
    const val NAME = "RayNeoDesk"

    /** DISPLAY_IME_POLICY_FALLBACK_DISPLAY: la tastiera compare sul display principale (il telefono). */
    private const val IME_POLICY_FALLBACK = 1

    /** Posizione degli schermi, nell'ordine in cui si aggiungono: centro, destra, sinistra. */
    private val SLOTS = intArrayOf(0, 1, -1)
    val MAX_SCREENS get() = SLOTS.size

    /** Uno schermo virtuale. [slot] = posto nell'arco davanti agli occhi: 0 centro, 1 destra, -1 sinistra. */
    class Screen(val slot: Int) {
        @Volatile var displayId = -1
            internal set
        @Volatile internal var surface: Surface? = null
    }

    /** Lista sostituita per intero a ogni modifica: il renderer la confronta a ogni fotogramma. */
    @Volatile var screens: List<Screen> = listOf(Screen(0))
        private set
    /** Lo schermo in cui si trova il cursore: riceve clic, tasti e rotella. */
    @Volatile var active: Screen = screens[0]
    val activeId get() = active.displayId
    /** Il desktop principale (schermo centrale). */
    val displayId get() = screens[0].displayId
    @Volatile var status = "fermo"
        private set

    private val worker = Executors.newSingleThreadExecutor { r -> Thread(r, "desktop-session") }
    @Volatile private var wanted = false

    /** Schermo in quella posizione, se esiste ed è pronto. */
    fun screenAt(slot: Int): Screen? = screens.firstOrNull { it.slot == slot && it.displayId >= 0 }

    /** Lo schermo successivo verso destra, poi si ricomincia da sinistra. */
    fun nextScreen(id: Int): Screen? {
        val ready = screens.filter { it.displayId >= 0 }.sortedBy { it.slot }
        val i = ready.indexOfFirst { it.displayId == id }
        return if (i < 0 || ready.size < 2) null else ready[(i + 1) % ready.size]
    }

    @Synchronized
    fun setCount(count: Int) {
        val n = count.coerceIn(1, MAX_SCREENS)
        while (screens.size < n) screens = screens + Screen(SLOTS[screens.size]) // il renderer gli darà una superficie
        while (screens.size > n) {
            val gone = screens.last()
            screens = screens.dropLast(1)
            if (active === gone) Cursor.center()
            worker.execute { close(gone) }
        }
    }

    /** Chiude uno schermo aggiunto; le sue finestre passano sul desktop principale (altrimenti finirebbero sul telefono). */
    private fun close(s: Screen) {
        val id = s.displayId
        s.displayId = -1
        s.surface = null
        if (id < 0) return
        DesktopWindows.stop(id)
        try {
            val svc = ShizukuBridge.service ?: return
            val main = displayId
            if (main >= 0) {
                val tasks = svc.listWindows(id).lineSequence().map { it.split('|') }
                    .filter { it.size >= 6 && it[2] == "1" }.mapNotNull { it[0].toIntOrNull() }.toList()
                for (t in tasks) svc.moveTask(t, main)
                if (tasks.isNotEmpty()) Thread.sleep(300)
            }
            svc.releaseScreen(id)
        } catch (t: Throwable) {
            status = "errore: $t"
        }
    }

    fun onRendererSurface(screen: Screen, s: Surface) {
        screen.surface = s
        wanted = true
        worker.execute { attach() }
    }

    fun onServiceReady() {
        worker.execute { attach() }
    }

    fun onServiceLost() {
        DesktopWindows.stop()
        for (s in screens) s.displayId = -1
        status = "servizio perso"
    }

    private fun attach() {
        if (!wanted) return
        val svc = ShizukuBridge.service ?: run { status = "in attesa di Shizuku"; return }
        try {
            // residui di un avvio precedente
            if (screens.all { it.displayId < 0 }) svc.releaseDesktop()
            for ((i, screen) in screens.withIndex()) {
                val s = screen.surface ?: continue
                if (screen.displayId >= 0) svc.setSurface(screen.displayId, s)
                else if (!create(svc, screen, s, if (i == 0) NAME else "$NAME ${i + 1}")) return
            }
        } catch (t: Throwable) {
            status = "errore: $t"
        }
    }

    private fun create(svc: IDesktopService, screen: Screen, s: Surface, name: String): Boolean {
        val id = svc.createDesktop(s, WIDTH, HEIGHT, DPI, name)
        if (id < 0) {
            status = "errore: ${svc.lastError()}"
            return false
        }
        screen.displayId = id
        val ime = svc.setImePolicy(id, IME_POLICY_FALLBACK)
        val warn = svc.lastError()
        // Le app si aprono in finestra, come in DeX.
        val win = svc.setDisplayWindowingMode(id, DesktopWindows.MODE_FREEFORM)
        // Permesso per le barre del titolo (finestre overlay dell'app sul desktop).
        svc.exec("appops set ${BuildConfig.APPLICATION_ID} SYSTEM_ALERT_WINDOW allow")
        status = "desktop $id attivo (tastiera: $ime, finestre: $win)" + if (warn.isNotEmpty()) " — $warn" else ""
        Log.i("RayNeoDesk", "$name: $status")
        DesktopWindows.start(id)
        return true
    }

    fun stop() {
        wanted = false
        DesktopWindows.stop()
        Cursor.center()
        for (s in screens) s.surface = null
        worker.execute {
            try {
                ShizukuBridge.service?.releaseDesktop()
            } catch (_: Throwable) {
            }
            for (s in screens) s.displayId = -1
            status = "fermo"
        }
    }

    fun launch(component: String) {
        worker.execute {
            val id = activeId
            if (id < 0) return@execute
            ShizukuBridge.service?.launchComponent(id, component, DesktopWindows.MODE_FREEFORM)
        }
    }

    fun key(keyCode: Int, metaState: Int = 0) {
        worker.execute {
            val id = activeId
            val svc = ShizukuBridge.service ?: return@execute
            if (id < 0) return@execute
            svc.injectKey(id, KeyEvent.ACTION_DOWN, keyCode, metaState)
            svc.injectKey(id, KeyEvent.ACTION_UP, keyCode, metaState)
        }
    }
}
