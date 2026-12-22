package com.rayneodex.ui

import android.graphics.Color
import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import com.rayneodex.pose.PoseHub
import com.rayneodex.Languages
import com.rayneodex.Prefs
import com.rayneodex.BuildConfig
import com.rayneodex.desktop.Place
import com.rayneodex.tr

/**
 * Prima pagina: in alto un solo passo alla volta finché manca qualcosa, poi il pulsante per partire e i modi per comandare
 * il desktop. Non sa niente di occhiali e servizi: riceve uno [State] e mostra quello.
 */
class HomePage(private val k: Kit, private val act: Actions) {
    interface Actions {
        fun startStop()
        fun pair()
        fun useShizuku()
        fun air()
        fun touch()
        fun hands()
        fun startInHand()
        fun cinema()
        fun recenter()
        fun menu()
        fun tile()
        fun home()
        fun back()
        fun screen(p: Place)
        fun diagnostics()
        fun language() {}
        fun feedback() {}
    }

    class Dot(val name: String, val value: String, val color: Int)
    data class State(
        val service: Boolean, val serviceText: String, val glasses: Boolean, val running: Boolean, val screens: List<Place>,
        val dots: List<Dot> = emptyList(),
    )

    private lateinit var guide: LinearLayout
    private lateinit var guideStep: TextView
    private lateinit var guideTitle: TextView
    private lateinit var guideText: TextView
    private lateinit var guideMain: TextView
    private lateinit var guideOther: TextView
    private lateinit var start: TextView
    private lateinit var follow: TextView
    private lateinit var lounge: TextView
    private lateinit var controls: LinearLayout
    private lateinit var status: View
    private lateinit var modes: Array<View>
    private lateinit var quick: Array<View>
    private lateinit var places: View
    /** Durante il tutorial si vede tutto, anche quello che di solito aspetta il servizio. */
    var touring = false
    private val dotViews = ArrayList<Triple<View, TextView, TextView>>()
    private val around = HashMap<Place, TextView>()
    lateinit var preview: FrameLayout
        private set
    lateinit var previewNote: TextView
        private set

    val view: View = k.column(16).apply {
        addView(k.row().apply {
            addView(k.text("RayNeo Desk", 28f, bold = true), LinearLayout.LayoutParams(0, Kit.WRAP, 1f))
            addView(k.text(BuildConfig.VERSION_NAME, 12f, Kit.OFF))
            // qui e non solo nelle Impostazioni: chi non capisce la lingua deve vederlo subito
            addView(k.flat(k.text("🌐 " + Languages.current.uppercase(), 14f, Kit.ACCENT_TEXT, true).apply {
                contentDescription = "Language"
                gravity = Gravity.CENTER
                minHeight = k.dp(44)
                setPadding(k.dp(12), 0, k.dp(8), 0)
            }) { act.language() })
            setPadding(k.dp(4), k.dp(4), k.dp(4), 0)
        })
        addView(k.text(tr("Samsung DeX su schermi fermi nello spazio", "Samsung DeX on screens fixed in space"), 14f, Kit.MUTED).apply { setPadding(k.dp(4), 0, 0, k.dp(16)) })

        // un passo alla volta
        guide = k.card(18)
        guide.background = k.shape(Color.rgb(22, 34, 66), 20, Color.rgb(47, 82, 160))
        guideStep = k.text("", 12.5f, Kit.ACCENT_TEXT, true)
        guideTitle = k.text("", 20f, Color.WHITE, true).apply { setPadding(0, k.dp(4), 0, k.dp(4)) }
        guideText = k.text("", 14.5f, Kit.TEXT)
        guideMain = k.button("") {}
        guideOther = k.text("", 14f, Kit.ACCENT_TEXT, true).apply { gravity = Gravity.CENTER; setPadding(0, k.dp(12), 0, k.dp(2)) }
        guide.addView(guideStep); guide.addView(guideTitle); guide.addView(guideText)
        guide.addView(guideMain, LinearLayout.LayoutParams(Kit.MATCH, Kit.WRAP).apply { topMargin = k.dp(14) })
        guide.addView(guideOther)
        addView(guide, LinearLayout.LayoutParams(Kit.MATCH, Kit.WRAP).apply { bottomMargin = k.dp(12) })

        start = k.button("", Kit.ACCENT, 20f) { act.startStop() }
        addView(start, LinearLayout.LayoutParams(Kit.MATCH, k.dp(68)))

        // stato in quattro pallini
        val dots = List(4) {
            val dot = View(k.c).apply { background = k.shape(Kit.OFF, 5) }
            val name = k.text("", 12f, Kit.MUTED)
            val value = k.text("", 14f, bold = true).apply { maxLines = 1; ellipsize = android.text.TextUtils.TruncateAt.END }
            dotViews += Triple(dot, name, value)
            k.row().apply {
                setPadding(k.dp(12), k.dp(10), k.dp(8), k.dp(10))
                addView(dot, LinearLayout.LayoutParams(k.dp(10), k.dp(10)).apply { marginEnd = k.dp(10) })
                addView(k.column().apply { addView(name); addView(value) }, LinearLayout.LayoutParams(0, Kit.WRAP, 1f))
            }
        }
        status = k.clickable(k.column(4).apply {
            addView(k.side(dots[0], dots[1], space = 0))
            addView(k.side(dots[2], dots[3], space = 0))
        }) { act.diagnostics() }
        addView(status, LinearLayout.LayoutParams(Kit.MATCH, Kit.WRAP).apply { topMargin = k.dp(12) })

        previewNote = k.text("", 14f, Kit.MUTED).apply { gravity = Gravity.CENTER; setPadding(k.dp(20), 0, k.dp(20), 0) }
        preview = object : FrameLayout(k.c) {
            override fun onMeasure(w: Int, h: Int) =
                super.onMeasure(w, MeasureSpec.makeMeasureSpec(MeasureSpec.getSize(w) * 9 / 16, MeasureSpec.EXACTLY))
        }.apply { background = k.shape(Kit.CARD, 20); clipToOutline = true; visibility = View.GONE }
        preview.addView(previewNote, FrameLayout.LayoutParams(Kit.MATCH, Kit.MATCH))
        addView(preview, LinearLayout.LayoutParams(Kit.MATCH, Kit.WRAP).apply { topMargin = k.dp(12) })

        controls = k.column().apply {
            addView(k.title(tr("COME VUOI COMANDARLO?", "HOW DO YOU WANT TO CONTROL IT?")))
            val first = k.side(
                k.tile("📱", tr("Mouse aereo", "Air mouse"), tr("Muovi il telefono, tocca per cliccare", "Move the phone, tap to click"), Color.rgb(30, 58, 128)) { act.air() },
                k.tile("👆", "Touchpad", tr("Il telefono come quello di un portatile", "The phone as a laptop trackpad")) { act.touch() },
            )
            addView(first)
            addView(k.gap(10))
            addView(k.side(
                k.tile("🤏", tr("Mani", "Hands"), tr("Fai tutto indicando e pizzicando, senza toccare altro", "Do everything by pointing and pinching")) { act.hands() },
                k.tile("🎬", tr("Cinema", "Cinema"), tr("Un film in HDR, in una stanza buia", "A film in HDR, in a dark room"), Color.rgb(72, 40, 118)) { act.cinema() },
            ))
            addView(k.gap(10))
            val seated = k.tile("🧍", tr("Touchpad con 6DoF", "Touchpad with 6DoF"), tr("Telefono in mano, senza gesti: ti sporgi e gli schermi restano fermi. La camera guarda solo dov'è il viso", "Phone in hand, no gestures: lean and the screens stay put. The camera only looks for where your face is")) { act.startInHand() }
            modes = arrayOf(first, seated)
            addView(seated, LinearLayout.LayoutParams(Kit.MATCH, Kit.WRAP))
            addView(k.title(tr("COMANDI RAPIDI", "QUICK ACTIONS")))
            val actions = k.side(
                k.button(tr("Ricentra", "Recenter"), Kit.SOFT, 14f) { act.recenter() },
                k.button("☰ Menu", Kit.SOFT, 14f) { act.menu() },
                k.button(tr("Affianca", "Tile"), Kit.SOFT, 14f) { act.tile() }, space = 8,
            )
            addView(actions)
            addView(k.gap(8))
            addView(k.side(
                k.button("Home", Kit.SOFT, 14f) { act.home() },
                k.button(tr("Indietro", "Back"), Kit.SOFT, 14f) { act.back() }, space = 8,
            ))
            addView(k.gap(8))
            // nelle impostazioni non si trovava (2026-12-22)
            follow = k.button("", Kit.SOFT, 14f) {
                Prefs.smoothFollow = !Prefs.smoothFollow
                Prefs.save()
                PoseHub.recenter()
                showFollow()
            }
            addView(follow, LinearLayout.LayoutParams(Kit.MATCH, Kit.WRAP))
            addView(k.gap(8))
            lounge = k.button("", Kit.SOFT, 14f) {
                Prefs.room(!Prefs.vrRoom)
                Prefs.save()
                showFollow()
            }
            quick = arrayOf(actions, lounge)
            addView(lounge, LinearLayout.LayoutParams(Kit.MATCH, Kit.WRAP))
            addView(k.title(tr("SCHERMI ATTORNO A TE", "SCREENS AROUND YOU")))
            places = k.card().apply {
                addView(k.text(tr("Tocca un posto per aggiungere o togliere uno schermo", "Tap a spot to add or remove a screen"), 13.5f, Kit.MUTED).apply { setPadding(0, 0, 0, k.dp(12)) })
                fun spot(p: Place) = k.button("", Kit.SOFT, 13.5f) { act.screen(p) }.also { around[p] = it }
                fun line(vararg v: View) = addView(k.side(*v, space = 8), LinearLayout.LayoutParams(Kit.MATCH, k.dp(58)).apply { bottomMargin = k.dp(8) })
                line(View(k.c), spot(Place.UP), View(k.c))
                line(spot(Place.LEFT), k.button(tr("Centro", "Center"), Kit.ACCENT, 13.5f) {}, spot(Place.RIGHT))
                line(View(k.c), spot(Place.DOWN), View(k.c))
            }
            addView(places)
        }
        addView(controls)
        addView(k.flat(k.text("💬  " + tr("Idee o problemi? Scrivimi", "Ideas or problems? Write to me"), 14.5f, Kit.ACCENT_TEXT, true).apply {
            gravity = Gravity.CENTER
            minHeight = k.dp(52)
        }) { act.feedback() }, LinearLayout.LayoutParams(Kit.MATCH, Kit.WRAP).apply { topMargin = k.dp(14) })
    }

    /** Le tappe del tutorial su questa pagina, dall'alto in basso; [nav] = la barra in fondo. */
    fun spots(nav: View) = listOf(
        Tour.Spot(tr("Si parte da qui", "It starts here"), tr("Questo pulsante accende e spegne il desktop. Se manca qualcosa, qui sopra compare il passo da fare.", "This button turns the desktop on and off. If something is missing, the step to take appears above it."), start),
        Tour.Spot(tr("Tutto a posto?", "All good?"), tr("Verde vuol dire pronto. Tocca qui se qualcosa non va: trovi i dettagli.", "Green means ready. Tap here if something is wrong: you will find the details."), status),
        Tour.Spot(tr("Scegli come comandarlo", "Choose how to control it"), tr("Mouse aereo: punti col telefono. Touchpad: come ti sei appena allenato. Mani: solo con i gesti. Cinema: per i film.", "Air mouse: point with the phone. Touchpad: as you just practised. Hands: gestures only. Cinema: for films."), *modes),
        Tour.Spot(tr("Comandi rapidi", "Quick actions"), tr("Ricentra se lo schermo è finito di lato, Affianca per ordinare le finestre. Più sotto scegli se gli schermi stanno fermi o ti seguono.", "Recenter if the screen has drifted, Tile to arrange the windows. Below, choose whether the screens stay put or follow you."), *quick),
        Tour.Spot(tr("Aggiungi schermi", "Add screens"), tr("Fino a cinque: tocca un posto e lo schermo compare lì, attorno a te.", "Up to five: tap a spot and the screen appears there, around you."), places),
        Tour.Spot(tr("Impostazioni e Guida", "Settings and Guide"), tr("Nelle Impostazioni regoli grandezza, velocità e lingua. La Guida spiega ogni gesto, anche quelli con le mani.", "In Settings you adjust size, speed and language. The Guide explains every gesture, hands included."), nav),
    )

    private fun showFollow() {
        lounge.text = if (Prefs.vrRoom) tr("Sei nel salotto 3D: torna allo sfondo nero", "You are in the 3D lounge: back to black") else tr("🛋️  Entra nel salotto 3D", "🛋️  Enter the 3D lounge")
        follow.text = when {
            !Prefs.smoothFollow -> tr("Schermi fermi nello spazio  ⇄", "Screens fixed in space  ⇄")
            PoseHub.follows -> tr("Schermi che seguono lo sguardo  ⇄", "Screens follow your gaze  ⇄")
            else -> tr("Fermi finché usi mani o 6DoF  ⇄", "Fixed while using hands or 6DoF  ⇄")
        }
    }

    fun update(s: State) {
        showFollow()
        val step: Array<String>? = when {
            !s.service -> arrayOf(
                tr("PASSO 1 DI 2", "STEP 1 OF 2"), tr("Attiva il servizio", "Turn on the service"),
                tr("Serve una volta sola: dà all'app il permesso di creare gli schermi. Niente root e niente altre app.",
                    "Only once: it lets the app create the screens. No root, no other apps."),
            )
            !s.glasses && !s.running -> arrayOf(
                tr("PASSO 2 DI 2", "STEP 2 OF 2"), tr("Collega gli occhiali", "Plug in the glasses"),
                tr("Usa il cavo USB-C e consenti l'accesso quando il telefono lo chiede. Puoi anche partire senza, con un'anteprima qui.",
                    "Use the USB-C cable and allow access when the phone asks. You can also start without them and see a preview here."),
            )
            else -> null
        }
        guide.visibility = if (step == null) View.GONE else View.VISIBLE
        if (step != null) {
            guideStep.text = step[0]; guideTitle.text = step[1]; guideText.text = step[2]
            guideMain.visibility = if (s.service) View.GONE else View.VISIBLE
            guideOther.visibility = guideMain.visibility
            guideMain.text = tr("Attiva adesso", "Turn on now")
            guideMain.setOnClickListener { act.pair() }
            guideOther.text = tr("Uso già Shizuku", "I already use Shizuku")
            guideOther.setOnClickListener { act.useShizuku() }
            if (!s.service && s.serviceText.isNotEmpty()) guideText.text = "${step[2]}\n\n${s.serviceText}"
        }
        start.text = if (s.running) tr("Ferma", "Stop") else tr("Avvia il desktop", "Start the desktop")
        start.background = k.shape(if (s.running) Kit.STOP else if (s.service) Kit.ACCENT else Kit.SOFT, 18)
        for ((i, d) in dotViews.withIndex()) {
            val v = s.dots.getOrNull(i) ?: continue
            d.first.background = k.shape(v.color, 5)
            d.second.text = v.name
            d.third.text = v.value
        }
        preview.visibility = if (s.running && !s.glasses) View.VISIBLE else View.GONE
        controls.visibility = if (s.service || s.running || touring) View.VISIBLE else View.GONE
        for ((p, b) in around) {
            val on = p in s.screens
            b.text = if (on) "✓ ${place(p)}" else "＋ ${place(p)}"
            b.background = k.shape(if (on) Kit.ACCENT else Kit.SOFT, 16)
        }
    }

    companion object {
        fun place(p: Place) = when (p) {
            Place.CENTER -> tr("Centro", "Center")
            Place.LEFT -> tr("Sinistra", "Left")
            Place.RIGHT -> tr("Destra", "Right")
            Place.UP -> tr("Sopra", "Above")
            Place.DOWN -> tr("Sotto", "Below")
        }
    }
}
