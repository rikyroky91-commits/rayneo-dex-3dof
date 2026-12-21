package com.rayneodex.ui

import android.view.View
import android.widget.LinearLayout
import com.rayneodex.tr

/** Istruzioni brevi, un argomento per scheda: si apre quella che serve. */
class GuidePage(private val k: Kit, private val test: () -> Unit) {
    private class Topic(val icon: String, val title: String, val lines: List<Pair<String, String>>)

    private val topics = listOf(
        Topic("🚀", tr("Per iniziare", "Getting started"), listOf(
            "1" to tr("Attiva il servizio dalla pagina Inizio: si apre «Debug wireless», tocchi «Associa dispositivo con codice» e scrivi le 6 cifre nella notifica dell'app.", "Turn on the service from Home: Wireless debugging opens, tap “Pair device with pairing code” and type the 6 digits into the app's notification."),
            "2" to tr("Collega gli occhiali e tocca «Avvia il desktop».", "Plug in the glasses and tap “Start the desktop”."),
            "3" to tr("Guarda dritto davanti a te e ricentra: due dita ferme sul telefono.", "Look straight ahead and recenter: hold two fingers still on the phone."),
        )),
        Topic("📱", tr("Mouse aereo e touchpad", "Air mouse and touchpad"), listOf(
            tr("1 dito", "1 finger") to tr("tocco = clic · doppio tocco e tieni = trascina", "tap = click · double tap and hold = drag"),
            tr("2 dita", "2 fingers") to tr("scorri · pizzica per lo zoom · tocco = clic destro · ferme = ricentra", "scroll · pinch to zoom · tap = right click · hold still = recenter"),
            tr("3 dita", "3 fingers") to tr("su o giù = schermi più vicini o lontani · tocco = esci", "up or down = screens closer or farther · tap = exit"),
            tr("4 dita", "4 fingers") to tr("tocco = Holo Desk, il menu negli occhiali", "tap = Holo Desk, the menu in the glasses"),
            tr("Volume", "Volume") to tr("− = clic · + = clic destro", "− = click · + = right click"),
        )),
        Topic("🤏", tr("Mani", "Hands"), listOf(
            tr("Prima", "First") to tr("Appoggia il telefono in piedi davanti a te, a mezzo metro. Punta il cerchio che vedi negli occhiali e pizzica.", "Stand the phone in front of you, half a metre away. Point at the circle you see in the glasses and pinch."),
            tr("Punta", "Point") to tr("Il puntatore va dove vedi il tuo dito.", "The pointer goes where you see your finger."),
            tr("Pizzica", "Pinch") to tr("Pollice e indice = un tocco. Tieni e muovi = trascina o scorri.", "Thumb and index = a touch. Hold and move = drag or scroll."),
            tr("Due mani", "Two hands") to tr("Pizzica con entrambe e allargale = ingrandisci.", "Pinch with both and spread = zoom."),
            tr("Palmo", "Palm") to tr("Mano aperta per un attimo = apre o chiude l'Holo Desk.", "Open hand for a moment = opens or closes the Holo Desk."),
        )),
        Topic("🗂️", tr("Finestre e schermi", "Windows and screens"), listOf(
            tr("Barra", "Title bar") to tr("Trascinala per spostare; contro un bordo si aggancia a metà o a un quarto.", "Drag it to move; against an edge it snaps to a half or a quarter."),
            tr("Freccia", "Arrow") to tr("Manda la finestra sullo schermo accanto.", "Sends the window to the next screen."),
            tr("Angoli", "Corners") to tr("Schermo intero. Per uscire porta il puntatore in alto.", "Full screen. To leave, move the pointer to the top."),
            "＋ ☰" to tr("Nella barra di DeX: aggiungi uno schermo, apri l'Holo Desk.", "In the DeX taskbar: add a screen, open the Holo Desk."),
        )),
        Topic("🎬", tr("Video, HDR e 3D", "Video, HDR and 3D"), listOf(
            "HDR" to tr("Metti un video a schermo intero: passa da solo nel Cinema. Nel menu degli occhiali scegli HDR10.", "Put a video in full screen: it moves to Cinema by itself. Choose HDR10 in the glasses' menu."),
            "3D" to tr("Negli occhiali premi insieme volume sinistro e luminosità destra. Tutto il desktop prende profondità.", "On the glasses press left volume and right brightness together. The whole desktop gets depth."),
            "Netflix" to tr("I video protetti si vedono solo nel Cinema. Per averli in 3D usa la conversione degli occhiali.", "Protected videos only show in Cinema. For 3D use the glasses' own conversion."),
        )),
        Topic("❓", tr("Se qualcosa non va", "If something is wrong"), listOf(
            tr("Schermo storto o di lato", "Screen tilted or off to the side") to tr("Guarda dritto e ricentra. Se si muove al contrario, fai il test guidato.", "Look straight ahead and recenter. If it moves the wrong way, run the guided test."),
            tr("Le mani puntano male", "Hands point wrong") to tr("Hai spostato il telefono: Impostazioni → Mani → Allinea.", "You moved the phone: Settings → Hands → Align."),
            tr("Dopo un riavvio", "After a reboot") to tr("Apri l'app col Wi-Fi acceso e aspetta qualche secondo.", "Open the app with Wi-Fi on and wait a few seconds."),
            tr("Schermo nero in un'app video", "Black screen in a video app") to tr("È protetta: aprila dal Cinema.", "It is protected: open it from Cinema."),
        )),
    )
    private var openTopic = 0

    fun view(refresh: () -> Unit): View = k.column(16).apply {
        addView(k.text(tr("Guida", "Guide"), 28f, bold = true).apply { setPadding(k.dp(4), k.dp(4), 0, k.dp(14)) })
        for ((i, t) in topics.withIndex()) {
            val on = i == openTopic
            val box = k.column(16)
            box.addView(k.row().apply {
                addView(k.text(t.icon, 22f).apply { minWidth = k.dp(40) })
                addView(k.text(t.title, 17f, bold = true), LinearLayout.LayoutParams(0, Kit.WRAP, 1f))
                addView(k.text(if (on) "▴" else "▾", 16f, Kit.MUTED))
            })
            if (on) for ((a, b) in t.lines) box.addView(k.column().apply {
                setPadding(0, k.dp(12), 0, 0)
                addView(k.text(a, 14f, Kit.ACCENT_TEXT, true))
                addView(k.text(b, 14.5f))
            })
            addView(k.clickable(box) { openTopic = if (on) -1 else i; refresh() }, LinearLayout.LayoutParams(Kit.MATCH, Kit.WRAP).apply { bottomMargin = k.dp(10) })
        }
        addView(k.button(tr("Test guidato degli occhiali", "Guided glasses test"), Kit.SOFT) { test() }, LinearLayout.LayoutParams(Kit.MATCH, Kit.WRAP).apply { topMargin = k.dp(6) })
    }
}
