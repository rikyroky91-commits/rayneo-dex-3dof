package com.rayneodex.desktop

import com.rayneodex.IDesktopService
import com.rayneodex.Prefs

/**
 * Riconosce quando un video va a schermo intero sul desktop, per portarlo da solo nel Cinema (HDR, ambiente scuro).
 * Segnali: l'app ha chiesto di nascondere le barre di sistema (il pulsante a schermo intero del lettore), oppure è un'app
 * video messa a schermo intero dalla barra del titolo. Vale anche per i giochi: finestra a schermo intero che nasconde
 * la barra di stato.
 */
object VideoWatch {
    /** App in cui anche lo schermo intero della finestra basta. */
    private val VIDEO = setOf(
        "com.google.android.youtube", "com.netflix.mediaclient", "com.amazon.avod.thirdpartyclient", "com.disney.disneyplus",
        "com.apple.atve.androidtv.appletv", "it.rainet.playrai", "it.mediaset.lab.player.mediasetplay", "com.dazn",
        "it.sky.anywhere", "com.plexapp.android", "org.videolan.vlc", "com.mxtech.videoplayer.ad", "com.mxtech.videoplayer.pro",
        "is.xyz.mpv", "com.samsung.android.video", "com.crunchyroll.crunchyroid", "tv.twitch.android.app",
    )
    /** Qui solo se è il video a chiedere lo schermo intero. */
    private val BROWSERS = setOf(
        "com.android.chrome", "com.sec.android.app.sbrowser", "org.mozilla.firefox", "com.microsoft.emmx", "com.brave.browser",
        "com.opera.browser",
    )

    fun isVideo(pkg: String) = pkg in VIDEO

    /** Né app video né browser: un gioco. Le sue misure non devono cambiare ([GlassesSize]). */
    fun isGame(pkg: String) = pkg !in VIDEO && pkg !in BROWSERS && pkg != OWN

    /** Le nostre finestre (siti XR, scrivania): né giochi né video. */
    private const val OWN = "com.rayneodex"

    /** (pacchetto, finestra, schermo da cui arriva). */
    @Volatile var onVideo: ((String, Int, Int) -> Unit)? = null

    private var candidate = -1
    private var hits = 0
    /** Finestra già portata nel Cinema: riparte solo dopo essere uscita dallo schermo intero. */
    @Volatile private var done = -1

    fun disarm(taskId: Int) {
        done = taskId
    }

    /** Il Cinema non poteva partire (occhiali staccati, 3D, tastiera aperta): si riprova finché il video è a schermo intero. */
    fun rearm(taskId: Int) {
        if (done == taskId) done = -1
    }

    /** Dal thread delle finestre, a ogni lettura dell'elenco. */
    fun check(svc: IDesktopService, displayId: Int, list: List<DesktopWindows.Win>) {
        if (!Prefs.autoCinema || onVideo == null || Cinema.active) return
        val top = list.firstOrNull { it.visible && it.type == 1 } ?: return
        if (top.pkg == OWN) return
        // Non avviare il Cinema mentre c'è una richiesta di permesso davanti (altrimenti il cambio display riavvia l'app).
        if (CinemaSafety.isPermissionDialog(top.pkg, DesktopWindows.concealed)) return
        val video = top.pkg in VIDEO
        val game = isGame(top.pkg)
        // un gioco in finestra resta dov'è: si evita anche di leggere l'elenco lungo per ogni app
        val full = if (game) top.mode == DesktopWindows.MODE_FULLSCREEN && top.pkg in hidingBars(svc, displayId)
            else (video && top.mode == DesktopWindows.MODE_FULLSCREEN) || top.pkg in hidingBars(svc, displayId)
        if (!full) {
            if (done == top.taskId) done = -1
            if (candidate == top.taskId) hits = 0
            return
        }
        if (done == top.taskId) return
        hits = if (candidate == top.taskId) hits + 1 else 1
        candidate = top.taskId
        // due letture di fila: le barre spariscono un attimo anche aprendo un'app
        if (hits < 2) return
        hits = 0
        done = top.taskId
        onVideo?.invoke(top.pkg, top.taskId, displayId)
    }

    /** App che in quel momento tengono nascosta la barra di stato su quello schermo; [both] = anche quella di navigazione. */
    fun hidingBars(svc: IDesktopService, displayId: Int, both: Boolean = false): Set<String> = try {
        parse(svc.exec("dumpsys window windows | grep -E 'Window #|mDisplayId=|Requested (non-default-)?visib|isOnScreen='"), displayId, both)
    } catch (_: Throwable) {
        emptySet()
    }

    private val WINDOW = Regex("""Window #\d+ Window\{\S+ u\d+ ([\w.]+)/""")
    private val DISPLAY = Regex("""mDisplayId=(\d+)""")

    fun parse(text: String, displayId: Int, both: Boolean = false): Set<String> {
        val out = HashSet<String>()
        var pkg = ""
        var here = false
        var hides = false
        fun close(onScreen: Boolean) {
            if (pkg.isNotEmpty() && here && hides && onScreen) out += pkg
            pkg = ""; here = false; hides = false
        }
        for (line in text.lineSequence()) {
            if ("Window #" in line) {
                close(true)
                pkg = WINDOW.find(line)?.groupValues?.get(1) ?: ""
                continue
            }
            DISPLAY.find(line)?.let { here = it.groupValues[1].toInt() == displayId }
            // Android 14+: «Requested non-default-visibility types: statusBars navigationBars»; prima «!ITYPE_STATUS_BAR»
            if ("Requested" in line && ("statusBars" in line || "STATUS_BAR" in line) &&
                (!both || "navigationBars" in line || "NAVIGATION_BAR" in line)) hides = true
            if ("isOnScreen=false" in line) close(false)
        }
        close(true)
        return out
    }

    /** Chiude da solo il Cinema partito da solo, quando il video lascia lo schermo intero. */
    class Leave {
        private var on = 0
        private var off = 0

        /** Una volta al secondo. Vero = si torna al desktop. */
        fun tick(hiding: Boolean): Boolean {
            if (hiding) {
                on++
                off = 0
                return false
            }
            if (on < 3) return false // appena spostata l'app può mostrare le barre per un attimo
            return ++off >= 2
        }
    }
}
