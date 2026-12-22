package com.rayneodex.desktop

import android.util.Log
import com.rayneodex.IDesktopService
import com.rayneodex.Prefs

/**
 * Misure degli occhiali uguali a quelle del desktop, solo mentre un gioco sta nel Cinema. Passando a uno schermo con un'altra densità
 * Android riavvia l'attività che non dichiara di reggerla, e nei giochi in streaming vuol dire perdere la partita.
 * Il valore di prima resta in [Prefs.glassesDpi], così si rimette a posto anche se l'app si chiude a metà.
 */
object GlassesSize {
    /** Vero se ora le misure sono quelle chieste. */
    fun match(svc: IDesktopService, display: Int, width: Int, height: Int, dpi: Int): Boolean {
        if (Prefs.glassesDpi < 0) {
            Prefs.glassesDpi = override(svc.exec("wm density -d $display")) ?: 0
            Prefs.save()
        }
        svc.exec("wm size ${width}x$height -d $display; wm density $dpi -d $display")
        val now = svc.exec("wm size -d $display; wm density -d $display")
        val ok = Regex("""size: ${width}x$height\b""").containsMatchIn(now) && Regex("""density: $dpi\b""").containsMatchIn(now)
        Log.i("RayNeoDesk", "occhiali a ${width}x$height, $dpi dpi per il gioco: ${if (ok) "ok" else now.trim()}")
        return ok
    }

    fun restore(svc: IDesktopService, display: Int) {
        val old = Prefs.glassesDpi
        if (old < 0) return
        svc.exec("wm size reset -d $display; wm density ${if (old == 0) "reset" else old.toString()} -d $display")
        val now = svc.exec("wm size -d $display")
        if ("Physical size" !in now || "Override size" in now) {
            Log.w("RayNeoDesk", "misure degli occhiali non rimesse: ${now.trim()}")
            return
        }
        Prefs.glassesDpi = -1
        Prefs.save()
        Log.i("RayNeoDesk", "misure degli occhiali rimesse (${if (old == 0) "di serie" else "$old dpi"})")
    }

    /** Densità già cambiata da altri (Samsung lo fa), o null. */
    fun override(text: String): Int? = Regex("""Override density: (\d+)""").find(text)?.groupValues?.get(1)?.toIntOrNull()
}
