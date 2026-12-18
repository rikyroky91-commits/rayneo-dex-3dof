package com.rayneodex.desktop

import android.view.KeyEvent
import android.view.Surface
import com.rayneodex.BuildConfig
import com.rayneodex.Prefs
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

    @Volatile var displayId = -1
        private set
    @Volatile var status = "fermo"
        private set

    private val worker = Executors.newSingleThreadExecutor { r -> Thread(r, "desktop-session") }
    @Volatile private var surface: Surface? = null
    @Volatile private var wanted = false

    fun onRendererSurface(s: Surface) {
        surface = s
        wanted = true
        worker.execute { attach() }
    }

    fun onServiceReady() {
        worker.execute { attach() }
    }

    fun onServiceLost() {
        DesktopWindows.stop()
        displayId = -1
        status = "servizio perso"
    }

    /** Esito dell'ultima richiesta HDR. */
    @Volatile var hdrStatus = ""
        private set

    /** HDR sperimentale: il desktop dichiara (o smette di dichiarare) HDR alle app. */
    fun applyHdr() {
        worker.execute {
            val svc = ShizukuBridge.service ?: return@execute
            val id = displayId
            if (id < 0) return@execute
            hdrStatus = try {
                svc.overrideHdrTypes(id, if (Prefs.hdrToApps) HDR_TYPES else IntArray(0))
            } catch (t: Throwable) {
                t.toString()
            }
        }
    }

    private val HDR_TYPES = intArrayOf(2, 3, 4) // HDR10, HLG, HDR10+

    private fun attach() {
        if (!wanted) return
        val s = surface ?: run { status = "in attesa del renderer"; return }
        val svc = ShizukuBridge.service ?: run { status = "in attesa di Shizuku"; return }
        try {
            if (displayId >= 0) {
                svc.setSurface(s)
                status = "desktop $displayId attivo"
                return
            }
            val id = svc.createDesktop(s, WIDTH, HEIGHT, DPI, NAME)
            if (id < 0) {
                status = "errore: ${svc.lastError()}"
                return
            }
            displayId = id
            val ime = svc.setImePolicy(id, IME_POLICY_FALLBACK)
            val warn = svc.lastError()
            // Le app si aprono in finestra, come in DeX.
            val win = svc.setDisplayWindowingMode(id, DesktopWindows.MODE_FREEFORM)
            // Permesso per le barre del titolo (finestre overlay dell'app sul desktop).
            svc.exec("appops set ${BuildConfig.APPLICATION_ID} SYSTEM_ALERT_WINDOW allow")
            if (Prefs.hdrToApps) hdrStatus = svc.overrideHdrTypes(id, HDR_TYPES)
            status = "desktop $id attivo (tastiera: $ime, finestre: $win)" + if (warn.isNotEmpty()) " — $warn" else ""
            DesktopWindows.start(id)
        } catch (t: Throwable) {
            status = "errore: $t"
        }
    }

    fun stop() {
        wanted = false
        surface = null
        DesktopWindows.stop()
        worker.execute {
            try {
                ShizukuBridge.service?.releaseDesktop()
            } catch (_: Throwable) {
            }
            displayId = -1
            status = "fermo"
        }
    }

    fun launch(component: String) {
        worker.execute {
            val id = displayId
            if (id < 0) return@execute
            ShizukuBridge.service?.exec("am start --display $id --windowingMode 5 -n $component")
        }
    }

    fun key(keyCode: Int) {
        worker.execute {
            val id = displayId
            val svc = ShizukuBridge.service ?: return@execute
            if (id < 0) return@execute
            svc.injectKey(id, KeyEvent.ACTION_DOWN, keyCode, 0)
            svc.injectKey(id, KeyEvent.ACTION_UP, keyCode, 0)
        }
    }
}
