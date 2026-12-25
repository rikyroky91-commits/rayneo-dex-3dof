package com.rayneodex.ui

import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.drawable.Drawable
import com.rayneodex.BuildConfig
import com.rayneodex.Prefs
import com.rayneodex.desktop.Desk
import com.rayneodex.desktop.DeskApp
import com.rayneodex.desktop.DesktopSession
import com.rayneodex.desktop.DesktopWindows
import com.rayneodex.desktop.HoloDesk
import com.rayneodex.desktop.OpenWindow
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors

/** Le app del telefono per la dashboard: elenco, icone, usate di recente, finestre aperte. */
class AppShelf(context: Context) {
    private val app = context.applicationContext
    private val pm = app.packageManager
    private val worker = Executors.newSingleThreadExecutor { r -> Thread(r, "app") }
    private val icons = ConcurrentHashMap<String, Bitmap>()
    @Volatile private var all: List<DeskApp> = emptyList()

    /** Le icone si rileggono solo se le app sono cambiate: tutte insieme prendono quasi un secondo. */
    fun refresh() = worker.execute {
        try {
            val found = pm.queryIntentActivities(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER), 0)
                .filter { it.activityInfo.packageName != BuildConfig.APPLICATION_ID }
            val names = found.map { it.activityInfo.packageName + "/" + it.activityInfo.name }
            if (names.toSet() != all.map { it.component }.toSet()) all = found.zip(names) { r, component ->
                val pkg = r.activityInfo.packageName
                val icon = try { draw(r.loadIcon(pm)) } catch (_: Throwable) { null }
                if (icon != null) icons.putIfAbsent(pkg, icon)
                DeskApp(pkg, component, r.loadLabel(pm).toString(), icon)
            }.sortedBy { it.name.lowercase() }
            show()
        } catch (t: Throwable) { android.util.Log.w("RayNeoDesk", "app della dashboard: $t") }
    }

    private fun show() {
        val by = all.associateBy { it.pkg }
        val recent = Desk.favourites(Prefs.deskRecent.split(','), usual, by.keys, ROW)
        HoloDesk.setApps(all, recent.map { by.getValue(it) })
    }

    /** Finché non si è aperto niente da qui, quelle di tutti i giorni. */
    private val usual by lazy {
        fun of(i: Intent) = pm.resolveActivity(i, 0)?.activityInfo?.packageName
        listOfNotNull(
            of(Intent(Intent.ACTION_VIEW, android.net.Uri.parse("https://example.com"))), "com.google.android.youtube",
            of(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_APP_FILES)), of(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_APP_GALLERY)),
            of(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_APP_EMAIL)), of(Intent(android.provider.Settings.ACTION_SETTINGS)), "com.android.vending",
        )
    }

    fun icon(pkg: String): Bitmap? = icons[pkg] ?: try { draw(pm.getApplicationIcon(pkg)).also { icons[pkg] = it } } catch (_: Throwable) { null }

    private fun draw(d: Drawable): Bitmap = Bitmap.createBitmap(SIDE, SIDE, Bitmap.Config.ARGB_8888).also {
        d.setBounds(0, 0, SIDE, SIDE)
        d.draw(Canvas(it))
    }

    /** Come sulla barra di Windows: se è già aperta si porta davanti, se no si apre sullo schermo in uso. */
    fun launch(a: DeskApp) {
        Prefs.deskRecent = (listOf(a.pkg) + Prefs.deskRecent.split(',').filter { it.isNotEmpty() && it != a.pkg }).take(8).joinToString(",")
        Prefs.save()
        for (s in DesktopSession.screens) DesktopWindows.tasks(s.displayId).firstOrNull { it.pkg == a.pkg }?.let { return front(s, it.taskId) }
        DesktopSession.launch(a.component)
    }

    private fun front(s: DesktopSession.Screen, task: Int) {
        DesktopWindows.raise(s.displayId, task)
        if (s !== DesktopSession.active) DesktopWindows.go(s)
    }

    /** Finestre di tutti gli schermi, prima quelle dello schermo in uso. */
    fun open(): List<OpenWindow> {
        val top = DesktopWindows.tasks(DesktopSession.activeId).firstOrNull { it.visible }?.taskId
        return DesktopSession.screens.sortedBy { it !== DesktopSession.active }.flatMap { s ->
            DesktopWindows.tasks(s.displayId).sortedBy { it.taskId }.map { w ->
                OpenWindow(names.getOrPut(w.pkg) { com.rayneodex.desktop.appLabel(app, w.pkg) }, icon(w.pkg), w.taskId == top) { front(s, w.taskId) }
            }
        }
    }

    private val names = ConcurrentHashMap<String, String>()

    private companion object {
        const val SIDE = 144
        const val ROW = 6
    }
}
