package com.rayneodex.ui

import android.annotation.SuppressLint
import android.app.Activity
import android.content.Context
import android.content.Intent
import android.content.res.Configuration
import android.graphics.BitmapFactory
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.StateListDrawable
import android.hardware.display.DisplayManager
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.text.TextUtils
import android.util.Log
import android.util.TypedValue
import android.view.Display
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.widget.BaseAdapter
import android.widget.FrameLayout
import android.widget.GridView
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextClock
import android.widget.TextView
import com.rayneodex.BuildConfig
import com.rayneodex.Prefs
import com.rayneodex.R
import com.rayneodex.desktop.Desk
import com.rayneodex.desktop.DesktopSession
import com.rayneodex.desktop.DesktopWindows
import com.rayneodex.tr

/**
 * La scrivania sugli schermi virtuali dei telefoni senza DeX ([Desk]). Non prende mai il fuoco: toccandola Android la porterebbe
 * davanti alle finestre. Le misure sono in pixel logici del desktop, come le barre del titolo; i posti da [PLUS_X] in poi, nella
 * barra, sono di «＋ Schermo» e ☰ (desktop/ScreenButtons).
 */
class DeskActivity : Activity() {
    private class App(val pkg: String, val component: String, val name: String, val icon: Drawable)

    private val ui = Handler(Looper.getMainLooper())
    private var screen = -1
    private var apps: List<App> = emptyList()
    private lateinit var icons: LinearLayout
    private lateinit var running: LinearLayout
    private lateinit var notice: TextView
    private var menu: View? = null
    private var menuWm: WindowManager? = null
    private var shown = ""
    /** In 4K la barra è la metà. */
    private val tiny get() = DesktopSession.scale >= 2f

    private val displays = object : DisplayManager.DisplayListener {
        override fun onDisplayAdded(id: Int) {}
        override fun onDisplayChanged(id: Int) {}
        override fun onDisplayRemoved(id: Int) { if (id == screen) leave() }
    }

    private val poll = object : Runnable {
        override fun run() {
            showRunning()
            ui.postDelayed(this, 500)
        }
    }

    override fun onCreate(b: Bundle?) {
        super.onCreate(b)
        screen = if (drawing) Display.DEFAULT_DISPLAY else display?.displayId ?: Display.DEFAULT_DISPLAY
        // sul telefono non serve: ci finirebbe chiudendo uno schermo
        if ((screen == Display.DEFAULT_DISPLAY && !drawing) || Phone.dex) return leave()
        all += this
        window.addFlags(WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS)
        window.setDecorFitsSystemWindows(false)
        setContentView(build())
        getSystemService(DisplayManager::class.java).registerDisplayListener(displays, ui)
        Thread({ loadApps() }, "scrivania").start()
        ui.post(poll)
    }

    override fun onConfigurationChanged(c: Configuration) {
        super.onConfigurationChanged(c)
        if ((display?.displayId ?: Display.DEFAULT_DISPLAY) == Display.DEFAULT_DISPLAY) leave()
    }

    override fun onDestroy() {
        all -= this
        ui.removeCallbacksAndMessages(null)
        closeMenu()
        getSystemService(DisplayManager::class.java).unregisterDisplayListener(displays)
        super.onDestroy()
    }

    private fun leave() {
        closeMenu()
        if (!isFinishing) finishAndRemoveTask()
    }

    // ------------------------------------------------------------------ aspetto

    private fun px(v: Int) = DesktopSession.px(v)

    private fun text(s: String, size: Int, bold: Boolean = false) = TextView(this).apply {
        text = s
        setTextSize(TypedValue.COMPLEX_UNIT_PX, px(size).toFloat())
        setTextColor(Kit.TEXT)
        typeface = resources.getFont(if (bold) R.font.familjen_bold else R.font.familjen)
    }

    private fun box(color: Int, edge: Int = 0) = GradientDrawable().apply {
        setColor(color)
        cornerRadius = px(6).toFloat()
        if (edge != 0) setStroke(px(1), edge)
    }

    /** Si illumina quando ci passa sopra il puntatore. */
    private fun hover(idle: Drawable? = null) = StateListDrawable().apply {
        addState(intArrayOf(android.R.attr.state_pressed), box(Color.argb(110, 255, 200, 130)))
        addState(intArrayOf(android.R.attr.state_hovered), box(Color.argb(60, 255, 200, 130)))
        addState(intArrayOf(), idle ?: ColorDrawable(Color.TRANSPARENT))
    }

    private fun button(icon: Int, name: String, action: () -> Unit) = ImageView(this).apply {
        setImageResource(icon)
        imageTintList = android.content.res.ColorStateList.valueOf(Kit.TEXT)
        contentDescription = name
        tooltipText = name
        background = hover()
        val p = px(if (tiny) 5 else 13)
        setPadding(p, p, p, p)
        setOnClickListener { action() }
    }

    private fun build(): View = FrameLayout(this).apply {
        background = ColorDrawable(Kit.BACK)
        // il lago fuori dalla finestra del salotto
        addView(ImageView(context).apply {
            scaleType = ImageView.ScaleType.CENTER_CROP
            try {
                setImageBitmap(assets.open("stanza/fuori.webp").use { BitmapFactory.decodeStream(it, null, BitmapFactory.Options().apply { inSampleSize = 2 }) })
            } catch (t: Throwable) { Log.w("RayNeoDesk", "sfondo", t) }
            setColorFilter(Color.argb(70, 20, 11, 7))
        }, FrameLayout.LayoutParams(-1, -1))

        icons = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL }
        addView(icons, FrameLayout.LayoutParams(-2, -2).apply { leftMargin = px(28); topMargin = px(28) })

        notice = text(tr("Riavvia il telefono una volta sola: da allora le app si aprono in finestra. Per ora si aprono a tutto schermo.", "Restart the phone just once: from then on apps open in windows. For now they open full screen."), 22).apply {
            background = box(Color.argb(235, 33, 23, 18), Kit.ACCENT_EDGE)
            setPadding(px(22), px(14), px(22), px(14))
            maxWidth = px(760)
            visibility = if (Desk.needsReboot) View.VISIBLE else View.GONE
        }
        addView(notice, FrameLayout.LayoutParams(-2, -2, Gravity.CENTER))

        val h = DesktopWindows.TASKBAR_H
        val bar = FrameLayout(context).apply { setBackgroundColor(Color.argb(235, 20, 11, 7)) }
        val w = px(if (tiny) 32 else 58)
        bar.addView(LinearLayout(context).apply {
            addView(button(R.drawable.ic_apps, tr("Tutte le app", "All apps")) { toggleMenu() }, LinearLayout.LayoutParams(w, -1))
            addView(button(R.drawable.ic_home, tr("Mostra la scrivania", "Show the desktop")) { DesktopWindows.showDesktop(screen) }, LinearLayout.LayoutParams(w, -1))
            addView(button(R.drawable.ic_back, tr("Indietro", "Back")) { DesktopSession.key(android.view.KeyEvent.KEYCODE_BACK) }, LinearLayout.LayoutParams(w, -1))
        }, FrameLayout.LayoutParams(-2, -1).apply { leftMargin = px(4) })
        running = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL }
        bar.addView(running, FrameLayout.LayoutParams(-2, -1).apply { leftMargin = px(if (tiny) 390 else 600) })
        bar.addView(TextClock(context).apply {
            setTextColor(Kit.TEXT)
            typeface = resources.getFont(R.font.familjen_semi)
            setTextSize(TypedValue.COMPLEX_UNIT_PX, px(if (tiny) 13 else 22).toFloat())
            gravity = Gravity.CENTER
        }, FrameLayout.LayoutParams(-2, -1, Gravity.END).apply { rightMargin = px(22) })
        addView(bar, FrameLayout.LayoutParams(-1, px(h), Gravity.BOTTOM))
        setOnClickListener { closeMenu() }
    }

    private fun tile(a: App, side: Int) = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        gravity = Gravity.CENTER_HORIZONTAL
        background = hover()
        setPadding(px(6), px(10), px(6), px(8))
        contentDescription = a.name
        addView(ImageView(context).apply { setImageDrawable(a.icon.constantState?.newDrawable(resources) ?: a.icon) }, LinearLayout.LayoutParams(px(side), px(side)))
        addView(text(a.name, 18).apply {
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
            gravity = Gravity.CENTER
            setShadowLayer(px(3).toFloat(), 0f, px(1).toFloat(), Color.BLACK)
        }, LinearLayout.LayoutParams(-1, -2).apply { topMargin = px(6) })
    }

    // ------------------------------------------------------------------ app

    private fun loadApps() {
        val pm = packageManager
        val list = pm.queryIntentActivities(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER), 0)
            .filter { it.activityInfo.packageName != BuildConfig.APPLICATION_ID }
            .mapNotNull {
                try {
                    App(it.activityInfo.packageName, it.activityInfo.packageName + "/" + it.activityInfo.name, it.loadLabel(pm).toString(), it.loadIcon(pm))
                } catch (_: Throwable) { null }
            }.sortedBy { it.name.lowercase() }
        fun of(i: Intent) = pm.resolveActivity(i, 0)?.activityInfo?.packageName
        val usual = listOfNotNull(
            of(Intent(Intent.ACTION_VIEW, android.net.Uri.parse("https://example.com"))), "com.google.android.youtube",
            of(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_APP_FILES)), of(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_APP_GALLERY)),
            of(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_APP_EMAIL)), of(Intent(android.provider.Settings.ACTION_SETTINGS)), "com.android.vending",
        )
        ui.post {
            if (isDestroyed) return@post
            apps = list
            this.usual = usual
            showIcons()
        }
    }

    private var usual: List<String> = emptyList()

    private fun showIcons() {
        icons.removeAllViews()
        val byPkg = apps.associateBy { it.pkg }
        for (p in Desk.favourites(Prefs.deskRecent.split(','), usual, byPkg.keys, 8)) {
            val a = byPkg.getValue(p)
            icons.addView(tile(a, 64).apply { setOnClickListener { open(a) } }, LinearLayout.LayoutParams(px(124), -2))
        }
    }

    private fun open(a: App) {
        closeMenu()
        Prefs.deskRecent = (listOf(a.pkg) + Prefs.deskRecent.split(',').filter { it.isNotEmpty() && it != a.pkg }).take(8).joinToString(",")
        Prefs.save()
        DesktopSession.launch(a.component)
        showIcons()
    }

    /** Le app aperte su questo schermo, anche ridotte a icona. */
    private fun showRunning() {
        val list = DesktopWindows.tasks(screen)
        val top = list.firstOrNull { it.visible }?.taskId
        val spec = list.sortedBy { it.taskId }.joinToString { "${it.taskId}${it.pkg}${it.visible}${it.taskId == top}" } + apps.size
        if (spec == shown) return
        shown = spec
        running.removeAllViews()
        for (t in list.sortedBy { it.taskId }) {
            val a = apps.firstOrNull { it.pkg == t.pkg }
            val here = t.taskId == top
            running.addView(FrameLayout(this).apply {
                background = hover(if (here) box(Color.argb(70, 255, 200, 130)) else null)
                contentDescription = a?.name ?: t.pkg
                tooltipText = contentDescription
                val p = px(if (tiny) 4 else 9)
                addView(ImageView(context).apply {
                    if (a != null) setImageDrawable(a.icon.constantState?.newDrawable(resources) ?: a.icon) else setImageResource(R.drawable.ic_windows)
                    setPadding(p, p, p, p)
                    alpha = if (t.visible) 1f else 0.6f
                }, FrameLayout.LayoutParams(-1, -1))
                addView(View(context).apply { setBackgroundColor(if (here) Kit.GLOW else Kit.OFF) }, FrameLayout.LayoutParams(px(if (here) 24 else 10), px(if (tiny) 2 else 3), Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL))
                setOnClickListener { if (here) DesktopWindows.minimize(screen, t.taskId) else DesktopWindows.raise(screen, t.taskId) }
            }, LinearLayout.LayoutParams(px(if (tiny) 32 else 58), -1))
        }
    }

    // ------------------------------------------------------------------ elenco delle app

    private fun toggleMenu() = if (menu != null) closeMenu() else openMenu()

    /** Sta sopra alle finestre, quindi è una finestra a parte come le barre del titolo. */
    @SuppressLint("ClickableViewAccessibility")
    private fun menuView(c: Context): View {
        val grid = GridView(c).apply {
            numColumns = 6
            verticalSpacing = px(4)
            selector = ColorDrawable(Color.TRANSPARENT)
            setPadding(px(16), px(16), px(16), px(16))
            clipToPadding = false
            adapter = object : BaseAdapter() {
                override fun getCount() = apps.size
                override fun getItem(i: Int) = apps[i]
                override fun getItemId(i: Int) = i.toLong()
                override fun getView(i: Int, old: View?, parent: ViewGroup): View = tile(apps[i], 60).apply { setOnClickListener { open(apps[i]) } }
            }
        }
        return FrameLayout(c).apply {
            background = box(Color.argb(250, 30, 19, 13), Kit.ACCENT_EDGE)
            addView(grid, FrameLayout.LayoutParams(-1, -1))
            setOnTouchListener { _, e -> if (e.actionMasked == MotionEvent.ACTION_OUTSIDE) { ui.postDelayed({ closeMenu() }, 150); true } else false }
        }
    }

    private fun openMenu() {
        val c: Context = createWindowContext(display ?: return, WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY, null)
        val wm = c.getSystemService(WindowManager::class.java)
        val v = menuView(c)
        val h = DesktopSession.HEIGHT
        val lp = WindowManager.LayoutParams(
            px(800), px(minOf(680, h - DesktopWindows.TASKBAR_H - 40)), WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_WATCH_OUTSIDE_TOUCH or WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
            PixelFormat.TRANSLUCENT,
        ).apply {
            gravity = Gravity.BOTTOM or Gravity.START
            x = px(10)
            y = px(DesktopWindows.TASKBAR_H + 10)
            fitInsetsTypes = 0
        }
        try {
            wm.addView(v, lp)
            menu = v
            menuWm = wm
        } catch (t: Throwable) { Log.w("RayNeoDesk", "elenco delle app", t) }
    }

    private fun closeMenu() {
        val v = menu ?: return
        menu = null
        try { menuWm?.removeViewImmediate(v) } catch (_: Throwable) {}
    }

    /** Per disegnarla nei test, con l'elenco delle app aperto. */
    internal fun menuForTest() = menuView(this)

    companion object {
        /** Solo nei test: si disegna anche sullo schermo principale. */
        internal var drawing = false
        private val all = java.util.concurrent.CopyOnWriteArraySet<DeskActivity>()

        /** Lo schermo [id] sta per chiudersi. */
        fun close(id: Int) {
            for (a in all) if (a.screen == id) a.ui.post { a.leave() }
        }
    }
}
