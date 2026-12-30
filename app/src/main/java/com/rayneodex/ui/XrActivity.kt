package com.rayneodex.ui

import android.annotation.SuppressLint
import android.app.Activity
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.util.Log
import android.view.Display
import android.view.KeyEvent
import android.view.View
import android.view.WindowInsets
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.webkit.ConsoleMessage
import android.webkit.JavascriptInterface
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.EditText
import android.widget.LinearLayout
import androidx.webkit.WebViewCompat
import androidx.webkit.WebViewFeature
import com.rayneodex.R
import com.rayneodex.desktop.DesktopSession
import com.rayneodex.desktop.DesktopWindows
import com.rayneodex.shizuku.ShizukuBridge
import com.rayneodex.tr
import com.rayneodex.vr.WebXr

/**
 * Browser per i siti XR, in una finestra del desktop. Quello di Android (WebView) non conosce WebXR: glielo aggiunge webxr.js prima degli script della pagina.
 * Premuto «Enter VR» la finestra va a tutto schermo e [WebXr] la porta attorno a chi guarda.
 */
class XrActivity : Activity() {
    private val ui = Handler(Looper.getMainLooper())
    private lateinit var web: WebView
    private lateinit var bar: LinearLayout
    private lateinit var address: EditText
    private var errors = 0
    private val screen get() = display?.displayId ?: Display.DEFAULT_DISPLAY

    @SuppressLint("SetJavaScriptEnabled")
    override fun onCreate(b: Bundle?) {
        super.onCreate(b)
        if (screen == Display.DEFAULT_DISPLAY) return finishAndRemoveTask()
        val kit = Kit(this)
        web = WebView(this).apply {
            settings.javaScriptEnabled = true
            settings.domStorageEnabled = true
            settings.useWideViewPort = true
            settings.loadWithOverviewMode = true
            settings.mediaPlaybackRequiresUserGesture = false
            // un pizzico dentro la VR per la pagina non è un tocco: senza, il gioco scelto in un portale non si aprirebbe
            settings.javaScriptCanOpenWindowsAutomatically = true
            // i siti riconoscono un visore dal nome del browser: da «Mobile» offrono la pagina per il telefono, senza ingresso in VR
            settings.userAgentString = headset(settings.userAgentString)
            settings.allowFileAccess = false
            settings.allowContentAccess = false
            setBackgroundColor(Kit.BACK)
            addJavascriptInterface(Bridge(), "RealDexXr")
            webChromeClient = object : WebChromeClient() {
                override fun onConsoleMessage(m: ConsoleMessage): Boolean {
                    if (m.messageLevel() == ConsoleMessage.MessageLevel.ERROR && errors++ < 40) Log.w(TAG, "sito XR, errore della pagina: ${m.message().take(200)}")
                    return true
                }
            }
            webViewClient = object : WebViewClient() {
                override fun shouldOverrideUrlLoading(v: WebView, r: WebResourceRequest) = r.url.scheme != "https" && r.url.scheme != "http"
                override fun doUpdateVisitedHistory(v: WebView, url: String?, again: Boolean) { if (!address.hasFocus()) address.setText(if (url.orEmpty().startsWith("http")) url else "") }
            }
        }
        if (WebViewFeature.isFeatureSupported(WebViewFeature.DOCUMENT_START_SCRIPT))
            WebViewCompat.addDocumentStartJavaScript(web, assets.open("xr/webxr.js").bufferedReader().readText(), setOf("*"))
        else Log.w(TAG, "XR: il WebView di questo telefono è troppo vecchio")
        address = EditText(this).apply {
            setTextColor(Kit.TEXT)
            setHintTextColor(Kit.MUTED)
            hint = tr("Indirizzo o ricerca", "Address or search")
            textSize = 15f
            isSingleLine = true
            imeOptions = EditorInfo.IME_ACTION_GO
            inputType = android.text.InputType.TYPE_CLASS_TEXT or android.text.InputType.TYPE_TEXT_VARIATION_URI
            background = kit.shape(Kit.SOFT, 16)
            setPadding(kit.dp(14), kit.dp(8), kit.dp(14), kit.dp(8))
            setOnEditorActionListener { _, action, e ->
                if (action == EditorInfo.IME_ACTION_GO || (e?.keyCode == KeyEvent.KEYCODE_ENTER && e.action == KeyEvent.ACTION_DOWN)) { go(text.toString()); true } else false
            }
        }
        fun button(icon: Int, name: String, act: () -> Unit) = kit.clickable(kit.icon(icon, 22).apply {
            setPadding(kit.dp(9), kit.dp(9), kit.dp(9), kit.dp(9))
            contentDescription = name
        }) { act() }
        bar = kit.row().apply {
            setPadding(kit.dp(8), kit.dp(6), kit.dp(8), kit.dp(6))
            val side = kit.dp(40)
            addView(button(R.drawable.ic_back, tr("Indietro", "Back")) { onBackPressed() }, LinearLayout.LayoutParams(side, side))
            addView(button(R.drawable.ic_home, "Home") { home() }, LinearLayout.LayoutParams(side, side))
            addView(address, LinearLayout.LayoutParams(0, Kit.WRAP, 1f).apply { marginStart = kit.dp(8); marginEnd = kit.dp(8) })
            addView(button(R.drawable.ic_recenter, tr("Ricarica", "Reload")) { web.reload() }, LinearLayout.LayoutParams(side, side))
        }
        setContentView(kit.column().apply {
            setBackgroundColor(Kit.BACK)
            addView(bar, LinearLayout.LayoutParams(Kit.MATCH, Kit.WRAP))
            addView(web, LinearLayout.LayoutParams(Kit.MATCH, 0, 1f))
        })
        web.addOnLayoutChangeListener { _, _, _, _, _, _, _, _, _ -> if (WebXr.session) ui.post { place() } }
        if (!openNext()) home()
    }

    override fun onNewIntent(i: android.content.Intent?) {
        super.onNewIntent(i)
        openNext()
    }

    /** La pagina che era aperta in un altro browser. */
    private fun openNext(): Boolean {
        val url = next ?: return false
        next = null
        if (WebXr.session) leave()
        errors = 0
        go(url)
        return true
    }

    private fun go(what: String) {
        val s = what.trim()
        if (s.isEmpty()) return
        val url = when {
            s.startsWith("http://") || s.startsWith("https://") -> s
            ' ' in s || '.' !in s -> "https://duckduckgo.com/?q=" + java.net.URLEncoder.encode(s, "UTF-8")
            else -> "https://$s"
        }
        address.clearFocus()
        getSystemService(InputMethodManager::class.java).hideSoftInputFromWindow(address.windowToken, 0)
        web.requestFocus()
        web.loadUrl(url)
    }

    private fun home() {
        fun hex(c: Int) = "#%06x".format(c and 0xffffff)
        val links = SITES.joinToString("") { (url, name) -> "<a href='$url'><b>${name()}</b><span>${url.removePrefix("https://")}</span></a>" }
        val page = """<!doctype html><meta name=viewport content="width=device-width"><style>
body{background:${hex(Kit.BACK)};color:${hex(Kit.TEXT)};font:17px sans-serif;margin:0;padding:28px;max-width:760px}h1{font-size:26px;margin:0 0 8px}p{color:${hex(Kit.MUTED)};line-height:1.45;margin:0 0 20px}
a{display:block;color:inherit;text-decoration:none;background:${hex(Kit.CARD)};border-radius:18px;padding:16px 20px;margin:10px 0}a:hover{background:${hex(Kit.SOFT)}}span{display:block;color:${hex(Kit.MUTED)};font-size:14px;margin-top:4px}</style>
<h1>${tr("Siti XR", "XR sites")}</h1><p>${tr("Apri un sito e premi il suo pulsante «Enter VR». Si punta con la mano o con lo sguardo, si preme pizzicando o con A; pugno o R1 per afferrare. Per uscire: tre dita, B, o Indietro.",
            "Open a site and press its “Enter VR” button. Point with your hand or your gaze, press with a pinch or A; make a fist or use R1 to grab. To leave: three fingers, B, or Back.")}</p>$links"""
        web.loadDataWithBaseURL(null, page, "text/html", "utf-8", null)
    }

    // ------------------------------------------------------------------ sessione

    /** Chiamato dalle pagine, da un altro thread. Dà solo dove guarda la testa e i comandi, come farebbe un visore. */
    private inner class Bridge {
        @JavascriptInterface
        fun begin(pressed: Boolean): String {
            if (!pressed && System.nanoTime() - leftAt < 4_000_000_000L) return ""
            val s = DesktopSession.screens.firstOrNull { it.displayId == screen } ?: return ""
            WebXr.leave = { ui.post { leave() } }
            entered.incrementAndGet()
            val setup = WebXr.begin()
            Log.i(TAG, "sito XR: si entra, $setup")
            ui.post { enter(s) }
            return setup
        }

        @JavascriptInterface
        fun frame(id: Int): String = WebXr.frame(id)

        @JavascriptInterface
        fun end() {
            if (WebXr.session && System.nanoTime() - leftAt > 2_000_000_000L) endedAt = System.nanoTime()
            // un portale esce e il gioco entra subito dopo: questa chiusura non deve spegnere la sessione nuova
            val which = entered.get()
            ui.post { if (which == entered.get()) closed() }
        }

        /** Vero, una volta sola, se la pagina di prima è uscita dalla VR da sé per passare a questa. */
        @JavascriptInterface
        fun granted(): Boolean {
            val yes = endedAt != 0L && System.nanoTime() - endedAt < 20_000_000_000L
            endedAt = 0L
            return yes
        }
    }

    private fun enter(s: DesktopSession.Screen) {
        if (!WebXr.session) return
        DesktopSession.active = s
        bar.visibility = View.GONE
        window.setDecorFitsSystemWindows(false)
        window.insetsController?.hide(WindowInsets.Type.systemBars())
        mode(true)
        // finché la finestra non è a tutto schermo si vede ancora il desktop
        ui.postDelayed({ place() }, 900)
        ui.removeCallbacks(watch)
        ui.postDelayed(watch, 1500)
    }

    private val watch = object : Runnable {
        override fun run() {
            if (!WebXr.session) return
            place()
            Log.i(TAG, "sito XR: ritardo ${WebXr.log.lag / 1_000_000} ms")
            ui.postDelayed(this, 5000)
        }
    }

    private fun place() {
        if (!WebXr.session || web.width == 0) return
        val at = IntArray(2)
        web.getLocationOnScreen(at)
        val w = DesktopSession.px(DesktopSession.WIDTH).toFloat()
        val h = DesktopSession.px(DesktopSession.HEIGHT).toFloat()
        WebXr.view = WebXr.View(screen, at[0] / w, 1f - (at[1] + web.height) / h, web.width / w, web.height / h, WebXr.eyes)
    }

    @Volatile private var leftAt = 0L
    private val entered = java.util.concurrent.atomic.AtomicInteger()
    /** Uno alla volta: grande e piccola in fretta non devono scambiarsi. */
    private val modes = java.util.concurrent.Executors.newSingleThreadExecutor()
    @Volatile private var endedAt = 0L

    private fun leave() {
        leftAt = System.nanoTime()
        web.evaluateJavascript("window.__realDexXr && __realDexXr.end()", null)
        closed() // se la sessione è in un riquadro della pagina, finisce al prossimo fotogramma
    }

    private fun closed() {
        if (!WebXr.session) return
        WebXr.end()
        ui.removeCallbacks(watch)
        Log.i(TAG, "sito XR: si esce")
        if (isDestroyed) return
        bar.visibility = View.VISIBLE
        window.setDecorFitsSystemWindows(true)
        window.insetsController?.show(WindowInsets.Type.systemBars())
        mode(false)
    }

    private fun mode(full: Boolean) {
        val task = taskId
        val w = DesktopSession.px(DesktopSession.WIDTH)
        val h = DesktopSession.px(DesktopSession.HEIGHT)
        modes.execute {
            try {
                if (full) ShizukuBridge.service?.setTaskMode(task, DesktopWindows.MODE_FULLSCREEN, 0, 0, 0, 0)
                else ShizukuBridge.service?.setTaskMode(task, DesktopWindows.MODE_FREEFORM, w / 8, h / 9, w * 7 / 8, h * 5 / 6)
            } catch (t: Throwable) {
                Log.w(TAG, "sito XR, finestra: $t")
            }
            DesktopWindows.refreshSoon()
        }
    }

    @Deprecated("Deprecated in Java")
    override fun onBackPressed() {
        if (WebXr.session) leave() else if (web.canGoBack()) web.goBack() else @Suppress("DEPRECATION") super.onBackPressed()
    }

    override fun onStop() {
        super.onStop()
        if (::web.isInitialized && WebXr.session) leave()
    }

    override fun onDestroy() {
        if (::web.isInitialized) { closed(); web.destroy() }
        modes.shutdown()
        super.onDestroy()
    }

    companion object {
        /** Pagina da aprire appena la finestra compare. */
        @Volatile var next: String? = null

        fun headset(agent: String) = agent.replace("; wv)", ")").replace(Regex(" Version/[\\d.]+"), "").replace(" Mobile Safari/", " VR Safari/")

        private const val TAG = "RayNeoDesk"
        private val SITES = listOf<Pair<String, () -> String>>(
            "https://immersive-web.github.io/webxr-samples/" to { tr("Esempi ufficiali di WebXR", "Official WebXR samples") },
            "https://www.nxtwebxr.com/" to { tr("Giochi VR gratis", "Free VR games") },
            "https://threejs.org/examples/webxr_xr_ballshooter.html" to { tr("Lancia le palline", "Shoot the balls") },
            "https://threejs.org/examples/webxr_vr_rollercoaster.html" to { tr("Montagne russe", "Roller coaster") },
            "https://aframe.io/" to { tr("Scene di A-Frame", "A-Frame scenes") },
        )
    }
}
