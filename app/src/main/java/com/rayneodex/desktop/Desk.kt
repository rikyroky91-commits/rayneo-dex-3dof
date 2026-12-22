package com.rayneodex.desktop

import android.content.Context
import android.provider.Settings
import android.util.Log
import com.rayneodex.BuildConfig
import com.rayneodex.IDesktopService
import com.rayneodex.Prefs
import com.rayneodex.shizuku.ShizukuBridge
import com.rayneodex.ui.DeskActivity
import com.rayneodex.ui.Phone
import java.util.concurrent.ConcurrentHashMap

/**
 * Il desktop per i telefoni senza DeX: su uno schermo virtuale lì compare il nero, o una Home pensata per tutt'altro. L'app ci
 * mette sotto alle finestre una scrivania sua ([DeskActivity]): barra in basso, elenco delle app, sfondo. Sui Samsung ([Phone.dex])
 * niente di questo file viene mai usato.
 */
object Desk {
    private val opened = ConcurrentHashMap<Int, Long>()
    /** Android legge il permesso delle finestre solo accendendosi: la prima volta va riavviato. */
    @Volatile var needsReboot = false
        private set

    /** Le finestre libere, spente di serie su quasi tutti i telefoni senza DeX. Dal thread del desktop. */
    fun prepare(c: Context, svc: IDesktopService) {
        if (Phone.dex) return
        val boot = Settings.Global.getInt(c.contentResolver, Settings.Global.BOOT_COUNT, 0)
        val declared = c.packageManager.hasSystemFeature("android.software.freeform_window_management")
        if (!declared && svc.exec("settings get global $FREEFORM").trim() != "1") {
            svc.exec("settings put global $FREEFORM 1; settings put global force_resizable_activities 1")
            Prefs.freeformBoot = boot
            Prefs.save()
            Log.i("RayNeoDesk", "finestre libere accese: valgono dal prossimo riavvio del telefono")
        }
        needsReboot = !declared && Prefs.freeformBoot == boot
    }

    /** Apre la scrivania sullo schermo [id], sotto a tutto il resto. */
    fun open(svc: IDesktopService, id: Int) {
        if (Phone.dex || id < 0) return
        opened[id] = System.nanoTime()
        val r = svc.exec("am start --display $id --windowingMode 1 -f 0x18010000 -n ${BuildConfig.APPLICATION_ID}/${DeskActivity::class.java.name}")
        if (r.contains("rror")) Log.w("RayNeoDesk", "scrivania sullo schermo $id: ${r.trim()}")
    }

    /** A ogni lettura delle finestre: se la scrivania manca (chiusa da Android) si riapre. */
    fun check(id: Int, there: Boolean) {
        if (Phone.dex || there) return
        val at = opened[id] ?: return
        if (System.nanoTime() - at < 5_000_000_000L) return
        DesktopWindows.worker.execute { ShizukuBridge.service?.let { open(it, id) } }
    }

    fun forget(id: Int) {
        if (opened.remove(id) != null) DeskActivity.close(id)
    }

    /** Vero per la finestra della scrivania in un elenco di [IDesktopService.listWindows]. */
    fun isDesk(pkg: String) = !Phone.dex && pkg == BuildConfig.APPLICATION_ID

    /** Le ultime app aperte, poi quelle di tutti i giorni che ci sono sul telefono. */
    fun favourites(recent: List<String>, usual: List<String>, installed: Set<String>, max: Int): List<String> =
        (recent + usual).filter { it in installed }.distinct().take(max)

    const val FREEFORM = "enable_freeform_support"
}
