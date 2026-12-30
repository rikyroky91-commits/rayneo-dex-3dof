package com.rayneodex.desktop

import android.util.Log
import com.rayneodex.IDesktopService
import com.rayneodex.shizuku.ShizukuBridge
import com.rayneodex.tr
import com.rayneodex.ui.XrActivity

/**
 * Chrome entra in VR solo con un visore di cartone (Cardboard): premendo «Enter VR» apre la lettura di un codice QR e si prende la camera. Si chiude, si legge
 * l'indirizzo della pagina e la si apre nei nostri Siti XR.
 */
object PageJump {
    private const val CARDBOARD = "com.google.cardboard.sdk.QrCodeCaptureActivity"
    @Volatile private var at = 0L

    /** Dal thread delle finestre, a ogni lettura dell'elenco. */
    fun check(svc: IDesktopService, displayId: Int, list: List<DesktopWindows.Win>) {
        if (System.nanoTime() - at < 8_000_000_000L || list.none { it.visible && it.top == CARDBOARD }) return
        at = System.nanoTime()
        Log.i("RayNeoDesk", "siti XR: il browser cerca Cardboard sullo schermo $displayId")
        Thread {
            var url: String? = null
            // chiuso il codice il browser prova lo stesso a entrare e nasconde l'indirizzo: ancora indietro
            for (i in 0 until 3) {
                svc.exec("input -d $displayId keyevent 4")
                Thread.sleep(900)
                url = address(svc, displayId)
                if (url != null) break
            }
            if (url == null) Log.w("RayNeoDesk", "siti XR: indirizzo non letto") else open(displayId, url)
        }.start()
    }

    /** Indirizzo della pagina aperta nel browser in primo piano; null se non ce n'è uno. */
    fun address(svc: IDesktopService, displayId: Int): String? = try { clean(svc.pageAddress(displayId)) } catch (_: Throwable) { null }

    fun open(displayId: Int, url: String?) {
        XrActivity.next = url
        val r = try { ShizukuBridge.service?.launchComponent(displayId, "com.rayneodex/${XrActivity::class.java.name}", DesktopWindows.MODE_FREEFORM) } catch (t: Throwable) { "$t" }
        // niente indirizzo nel registro: è una cosa di chi naviga
        Log.i("RayNeoDesk", "siti XR sullo schermo $displayId${if (url != null) ", pagina dal browser" else ""}: ${r?.trim()}")
        if (url != null) {
            HoloDesk.note(tr("Apro la pagina nei Siti XR", "Opening the page in XR sites"))
            Thread.sleep(3500)
            HoloDesk.note(null)
        }
        DesktopWindows.refreshSoon()
    }

    /** Quello che c'è scritto nella barra → indirizzo intero, o null se è una ricerca o una pagina interna. */
    fun clean(text: String?): String? {
        val s = text?.trim().orEmpty()
        if (s.isEmpty() || s.any { it.isWhitespace() } || !s.contains('.')) return null
        if (s.startsWith("https://") || s.startsWith("http://")) return s
        if (Regex("^[a-zA-Z][a-zA-Z0-9+-]*:(?!\\d)").containsMatchIn(s)) return null
        return "https://$s"
    }
}
