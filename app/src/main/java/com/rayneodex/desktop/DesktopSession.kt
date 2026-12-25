package com.rayneodex.desktop

import android.graphics.Rect
import android.util.Log
import android.view.KeyEvent
import android.view.Surface
import com.rayneodex.BuildConfig
import com.rayneodex.IDesktopService
import com.rayneodex.Prefs
import com.rayneodex.shizuku.ShizukuBridge
import com.rayneodex.ui.Phone
import java.util.concurrent.Executors
import kotlin.math.ceil
import kotlin.math.roundToInt

/**
 * Il desktop virtuale: lo crea (tramite Shizuku) sulla superficie del renderer,
 * dove Samsung avvia DeX, e manda la tastiera di sistema sullo schermo del telefono.
 */
object DesktopSession {
    /**
     * Misure «logiche» del desktop: tutta l'app ragiona in queste ([prepare]). Gli schermi veri sono [scale] volte più grandi, con
     * la densità in proporzione (stesse grandezze, più nitide): si converte solo parlando col sistema, con [px], [span] e [logical].
     */
    @Volatile var WIDTH = 1920
        private set
    @Volatile var HEIGHT = 1080
        private set
    /** 1,33 = schermi in 2K, 2 = in 4K. */
    @Volatile var scale = 1f
        private set
    /** Il pixel vero di una coordinata logica: andata e ritorno danno lo stesso numero. */
    fun px(v: Int) = (v * scale).roundToInt()
    fun px(r: Rect) = Rect(px(r.left), px(r.top), px(r.right), px(r.bottom))
    /** Quanto è largo o alto un disegno in pixel veri: per eccesso, così tra una barra e la sua finestra non resta una riga vuota. */
    fun span(v: Int) = ceil(v * scale - 0.01f).toInt()
    fun logical(px: Int) = (px / scale).roundToInt()
    /** Densità logica: ingrandisce finestre e testi, non la barra e le icone di DeX. */
    @Volatile var dpi = DPI
        private set
    /** Le scelte ([Prefs.deskSize], [Prefs.deskDpi]) con cui è partito il desktop. */
    @Volatile var started = 0 to 0
        private set
    private const val DPI = 240

    /**
     * Prima di avviare il desktop: legge le misure scelte; a desktop acceso non cambia niente.
     * Barra, menu e icone di DeX sono in pixel fissi a qualsiasi densità: si ingrandiscono solo dando meno pixel allo
     * schermo. Sotto 1600x900 il menu delle app esce dallo schermo.
     */
    fun prepare() {
        if (screens.any { it.displayId >= 0 || it.surface != null }) return
        val large = Prefs.deskSize == Prefs.SIZE_LARGE
        WIDTH = if (large) 1600 else 1920
        HEIGHT = if (large) 900 else 1080
        scale = when (Prefs.deskSize) {
            Prefs.SIZE_2K -> 4f / 3
            Prefs.SIZE_4K -> 2f
            else -> 1f
        }
        dpi = DPI * Prefs.deskDpi / 100
        started = Prefs.deskSize to Prefs.deskDpi
        if (!Cinema.active) Cursor.setArea(WIDTH, HEIGHT)
    }

    const val NAME = "RayNeoDesk"

    /** DISPLAY_IME_POLICY_FALLBACK_DISPLAY: la tastiera compare sul display principale (il telefono). */
    private const val IME_POLICY_FALLBACK = 1

    /** Uno schermo virtuale. [place] = posto attorno a quello centrale. */
    class Screen(val place: Place) {
        @Volatile var displayId = -1
            internal set
        @Volatile internal var surface: Surface? = null
    }

    /** Lista sostituita per intero a ogni modifica: il renderer la confronta a ogni fotogramma. */
    @Volatile var screens: List<Screen> = listOf(Screen(Place.CENTER))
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

    /** Lo schermo accanto a [from] in quella direzione, se esiste ed è pronto. */
    fun neighbor(from: Screen, dCol: Int, dRow: Int): Screen? = screens.firstOrNull {
        it.displayId >= 0 && it.place.col == from.place.col + dCol && it.place.row == from.place.row + dRow
    }

    /** Lo schermo successivo nel giro della freccia. */
    fun nextScreen(id: Int): Screen? {
        val ready = screens.filter { it.displayId >= 0 }.sortedBy { Place.TOUR.indexOf(it.place) }
        val i = ready.indexOfFirst { it.displayId == id }
        return if (i < 0 || ready.size < 2) null else ready[(i + 1) % ready.size]
    }

    /** Schermi oltre a quello centrale: quelli nuovi si aprono, quelli tolti si chiudono. */
    @Synchronized
    fun setExtras(places: List<Place>) {
        val old = screens
        val want = listOf(Place.CENTER) + places.filter { it != Place.CENTER }.distinct()
        if (old.map { it.place } == want) return
        // il renderer darà una superficie a quelli nuovi
        screens = want.map { p -> old.firstOrNull { it.place == p } ?: Screen(p) }
        for (gone in old - screens.toSet()) {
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
                    .filter { it.size >= 6 && it[2] == "1" && !Desk.isDesk(it[5].trim()) }.mapNotNull { it[0].toIntOrNull() }.toList()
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
            for (screen in screens) {
                val s = screen.surface ?: continue
                if (screen.displayId >= 0) svc.setSurface(screen.displayId, s)
                else if (!create(svc, screen, s, if (screen.place == Place.CENTER) NAME else "$NAME ${screen.place.ordinal + 1}")) return
            }
        } catch (t: Throwable) {
            status = "errore: $t"
        }
    }

    private fun create(svc: IDesktopService, screen: Screen, s: Surface, name: String): Boolean {
        val id = svc.createDesktop(s, px(WIDTH), px(HEIGHT), px(dpi), name)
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
        // solo sui telefoni senza DeX: la scrivania la mette l'app
        if (!Phone.dex) DesktopWindows.context?.let { Desk.prepare(it, svc); Desk.open(svc, id) }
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
        // senza DeX quei due tasti li serve la scrivania dell'app
        if (!Phone.dex && keyCode == KeyEvent.KEYCODE_HOME) return DesktopWindows.showDesktop(activeId)
        if (!Phone.dex && keyCode == KeyEvent.KEYCODE_APP_SWITCH) return DesktopWindows.tileAll()
        worker.execute {
            val id = activeId
            val svc = ShizukuBridge.service ?: return@execute
            if (id < 0) return@execute
            svc.injectKey(id, KeyEvent.ACTION_DOWN, keyCode, metaState)
            svc.injectKey(id, KeyEvent.ACTION_UP, keyCode, metaState)
        }
    }
}
