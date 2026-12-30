package com.rayneodex.ui

import kotlin.math.ln
import kotlin.math.pow
import kotlin.math.roundToInt
import android.view.KeyEvent
import com.rayneodex.Languages
import com.rayneodex.Prefs
import com.rayneodex.desktop.Cinema
import com.rayneodex.desktop.DesktopSession
import com.rayneodex.desktop.DesktopWindows
import com.rayneodex.desktop.HoloDesk
import com.rayneodex.desktop.LookAhead
import com.rayneodex.desktop.HoloDesk.Tile
import com.rayneodex.desktop.Slide
import com.rayneodex.desktop.PcControl
import com.rayneodex.desktop.Place
import com.rayneodex.hands.HandInput
import com.rayneodex.hands.WatchLink
import com.rayneodex.render.HdrVeil
import com.rayneodex.pose.FaceCamera
import com.rayneodex.pose.PocketSense
import com.rayneodex.pose.PoseHub
import com.rayneodex.lower
import com.rayneodex.R
import com.rayneodex.tr
import com.rayneodex.usb.GlassesImu

/** Quello che i menu chiedono alla schermata principale. */
interface MenuHost {
    /** Le pagine vanno riscritte da capo: i testi si leggono costruendole. */
    fun languageChanged() {}
    fun cameraChanged()
    fun phonePoseChanged()
    fun roomChanged()
    fun audio(on: Boolean)
    fun guidedTest()
    fun pair()
    fun reconnect()
    fun startHands()
    /** Browser per i siti XR, sullo schermo in uso. */
    fun xrSites()
    fun startInHand()
    /** Prova dei pizzichi, a voce ([com.rayneodex.hands.PinchDrill]). */
    fun pinchDrill() {}
    /** Prova del movimento della mano, a voce ([FlowCoach]). */
    fun flowTest() {}
    fun flowAgain() {}
    fun flowForget() {}
    fun flowWords() = ""
    /** 6DoF camminando: [walk] spiega e chiede dal telefono, [startWalk] parte subito e vale anche dagli occhiali. */
    fun walk() {}
    fun startWalk() {}
    /** Coi soli sensori, telefono in tasca. */
    fun startPocket() {}
    val walkReady: Boolean get() = false
    /** Il telefono fa da joypad. */
    fun joypad() {}
    fun spotChanged()
    fun watchChanged() {}
    fun leaveCinema()
    fun cinema3dof(on: Boolean)
    fun chooseCinema()
    /** App video installate: pacchetto e nome. */
    fun videoApps(): List<Pair<String, String>>
    fun watch(pkg: String, name: String)
    fun toggleScreen(p: Place)
    fun hasScreen(p: Place): Boolean
    fun volume(up: Boolean)
    /** Da 0 a 1. */
    val volumeLevel: Float get() = 0f
    fun setVolume(v: Float) {}
    fun appIcon(pkg: String): android.graphics.Bitmap? = null
    /** Per esempio «11/15»: con gli occhiali era rimasto a 5 e il video sembrava muto (2026-12-22). */
    val volumeNow: String get() = ""
    fun stopDesktop()
    fun statusText(): CharSequence
    fun detailsText(): CharSequence
}

/** Avviso chiesto da Google a chi usa ARCore: dev'essere ben visibile. */
fun arNotice() = tr("Questa applicazione usa Google Play Services per AR (ARCore), fornito da Google e regolato dalle Norme sulla privacy di Google (policies.google.com/privacy).", "This application runs on Google Play Services for AR (ARCore), which is provided by Google and governed by the Google Privacy Policy (policies.google.com/privacy).")

/** Tutte le voci dell'app, in un posto solo: pagina Impostazioni e Holo Desk usano le stesse [Prefs]. */
class Menus(private val host: MenuHost) {
    private val size = listOf("900p", "1080p", "2K", "4K")
    private val colors = listOf(tr("Normali", "Normal"), tr("Vivaci", "Vivid"), "HDR", tr("HDR forte", "Strong HDR"), tr("Senza correzione", "Uncorrected"))
    /** Nell'ordine di [Prefs.snapLevel], che non è quello di forza: nelle Impostazioni si usa [snapOrder]. */
    private val snap = listOf(tr("Spento", "Off"), tr("Medio", "Medium"), tr("Forte", "Strong"), tr("Morbido", "Soft"))
    private val steps = listOf("−2", "−1", "0", "+1", "+2")
    private val tints = listOf(tr("Molto fredda", "Very cool"), tr("Fredda", "Cool"), tr("Normale", "Normal"), tr("Calda", "Warmer"), tr("Molto calda", "Very warm"))
    private val snapOrder = listOf(0, 3, 1, 2)
    private val room = listOf(tr("Spento", "Off"), tr("Luce", "Glow"), tr("Sala", "Theatre"), tr("Stelle", "Stars"), tr("Salotto VR", "VR lounge"))
    private val lights = listOf(tr("Spente", "Off"), tr("Soffuse", "Dim"), tr("Accese", "On"))
    private val depth = listOf(tr("Spento", "Off"), tr("Morbido", "Soft"), tr("Naturale", "Natural"), tr("Forte", "Strong"))
    private val seat = listOf(tr("Spento", "Off"), tr("Naturale", "Natural"), tr("Ampio", "Wide"))
    private val spots = listOf(tr("Davanti a me, frontale", "Facing me, front camera"), tr("Davanti a me, posteriore", "Facing me, rear camera"), tr("Addosso, posteriore", "On my chest, rear camera"))
    private val spotNames = listOf(tr("Camera: frontale", "Camera: front"), tr("Camera: posteriore", "Camera: rear"), tr("Camera: addosso", "Camera: on chest"))
    private val aims = listOf(tr("Mano", "Hand"), tr("Testa e mano", "Head and hand"), tr("Dito", "Finger"), tr("Mano e testa", "Hand and head"))
    /** Come si mira, nell'ordine mostrato: il primo è quello di serie. */
    private val aimOrder = listOf(3, 1, 0, 2)
    private fun aim() = if (!Prefs.handMouse) 2 else if (!Prefs.headAim) 0 else if (Prefs.handFirst) 3 else 1
    private val byHead = tr("Gira la testa verso quello che vuoi: il puntatore ti segue. Con la mano lo ritocchi, e si aggancia alle icone", "Turn your head towards what you want: the pointer follows. Fine-tune it with your hand; it snaps to icons")
    private val byHand = tr("Gira la testa: il puntatore si avvicina da solo a dove guardi, poi miri con la mano", "Turn your head: the pointer comes closer to where you look, then you aim with your hand")
    private val gestures = listOf(
        tr("Muovi la mano: il puntatore si sposta come con un mouse e si aggancia alle icone", "Move your hand: the pointer moves like with a mouse and snaps to icons"),
        tr("Pugno che va su o giù: scorre la pagina", "Fist moving up or down: scrolls the page"),
        tr("Chiudi e riapri le dita: clic. Chiudi e muovi: trascina e scorre", "Close and open your fingers: click. Close and move: drags and scrolls"),
        tr("Due pizzichi: ingrandisce", "Two pinches: zooms"),
        tr("V con indice e medio, breve: menu contestuale", "Short V sign: context menu"),
        tr("V tenuta ferma: ricentra la visuale", "V sign held still: recenters the view"),
        tr("Tre dita: indietro", "Three fingers: back"),
        tr("Pugno fermo per poco più di un secondo: Holo Desk", "Still fist for just over a second: Holo Desk"),
        tr("Due pugni fermi: riallinea la mira", "Two still fists: realign the aim"),
        tr("Due pugni che si allontanano o si avvicinano: schermi più grandi o più piccoli", "Two fists moving apart or together: bigger or smaller screens"),
        tr("Tocchi un campo di testo: compare la tastiera", "Touch a text field: the keyboard appears"),
    )
    private val shortcuts = listOf(
        tr("Win + frecce: aggancia la finestra a metà o a un quarto dello schermo, ingrandisce, riduce", "Win + arrows: snap the window to half or a quarter of the screen, maximise, minimise"),
        tr("Win + Maiusc + frecce: sposta la finestra sullo schermo accanto", "Win + Shift + arrows: move the window to the next screen"),
        tr("Win + Ctrl + frecce: passa allo schermo accanto", "Win + Ctrl + arrows: go to the next screen"),
        tr("Alt + Tab: cambia finestra · Alt + F4: chiude · Alt + Invio: schermo intero", "Alt + Tab: switch window · Alt + F4: close · Alt + Enter: full screen"),
        tr("Win: app · Win + D: desktop · Win + E: file · Win + Tab: app aperte", "Win: apps · Win + D: desktop · Win + E: files · Win + Tab: open apps"),
        tr("Win + più o meno: schermi più vicini o lontani · Win + R: ricentra · Win + H: Holo Desk", "Win + plus or minus: screens closer or farther · Win + R: recenter · Win + H: Holo Desk"),
        tr("In un gioco a schermo intero le combinazioni con Alt vanno al gioco", "In a full screen game the Alt combinations go to the game"),
    ).joinToString("\n") { "• $it" }
    private val neck = listOf(tr("Spento", "Off"), tr("Naturale", "Natural"), tr("Accentuato", "Strong"))
    private val tap = listOf(tr("Spento", "Off"), tr("Leggero", "Light"), tr("Medio", "Medium"), tr("Forte", "Hard"))
    private val restart = tr(" Vale dal prossimo avvio del desktop.", " Applies the next time you start the desktop.")
    private fun deg(v: Float) = "${v.toInt()}°"

    fun settings(): List<Group> = listOf(
        Group(R.drawable.ic_screen, tr("Schermi", "Screens"), tr("Grandezza, forma e comportamento", "Size, shape and behaviour"), listOf(
            Item.Slide(tr("Grandezza degli schermi", "Screen size"), tr("Come avvicinarsi o allontanarsi. Anche con tre dita sul telefono, tirando due pugni davanti alla camera, con + e − nel menu o con la corona dell'orologio.", "Like stepping closer or back. Also with three fingers on the phone, by pulling two fists in front of the camera, with + and − in the menu or with the watch crown."),
                min = Prefs.PANEL_MIN, max = Prefs.PANEL_MAX, normal = Prefs.PANEL_NORMAL, show = ::deg, curve = true, get = { Prefs.panelDeg }) { Prefs.panelDeg = it },
            Item.Slide(tr("Altezza degli schermi", "Screen height"), tr("Se ricentrando restano troppo in basso, alzali di qualche grado. Vale subito e resta così.", "If they stay too low after recentering, raise them a few degrees. It applies at once and stays that way."),
                min = -10f, max = 15f, normal = 0f, show = ::deg, get = { Prefs.screenHeight }) { Prefs.screenHeight = Math.round(it).toFloat() },
            Item.Toggle(tr("Schermi curvi", "Curved screens"), tr("I bordi vengono verso di te, come un monitor curvo.", "The edges come towards you, like a curved monitor."), get = { Prefs.curved }) { Prefs.curved = it },
            Item.Pick(tr("Colori del desktop", "Desktop colours"), tr("Normali: adattati al pannello degli occhiali, che da solo li mostra troppo carichi e caldi. Vivaci: più contrasto e colore. HDR e HDR forte (in prova): tengono gli occhiali in modalità HDR anche fuori dai video, ma i colori non sono fedeli. Senza correzione: come li manda il telefono, per confrontare.", "Normal: matched to the glasses panel, which on its own shows them too strong and too warm. Vivid: more contrast and colour. HDR and Strong HDR (experimental): keep the glasses in HDR mode outside videos too, but colours are not accurate. Uncorrected: as the phone sends them, to compare."), options = colors, get = { Prefs.colors }) { Prefs.colors = it; HdrVeil.refresh() },
            Item.Pick(tr("Saturazione", "Saturation"), tr("Se negli occhiali i colori sono troppo carichi, scendi. Vale per desktop e salotto, non per i film del Cinema.", "If colours look too strong in the glasses, go lower. Applies to the desktop and lounge, not to films in Cinema."), options = steps, get = { Prefs.colorSat + 2 }) { Prefs.colorSat = it - 2; HdrVeil.refresh() },
            Item.Pick(tr("Tinta", "Tint"), tr("Se il bianco tira al giallo o al rosso scegli una tinta fredda, se tira al blu una calda.", "If white looks yellow or red choose a cooler tint, if it looks blue a warmer one."), options = tints, get = { Prefs.colorWarm + 2 }) { Prefs.colorWarm = it - 2; HdrVeil.refresh() },
            Item.Toggle(tr("Lo schermo mi segue", "Screen follows me"), tr("Segue piano lo sguardo invece di restare fermo. Comodo camminando o in treno. Con le mani o il 6DoF accesi si mette in pausa.", "Slowly follows your gaze instead of staying put. Handy when walking or on a train. Pauses while hands or 6DoF are on."), get = { Prefs.smoothFollow }) { Prefs.smoothFollow = it; PoseHub.recenter() },
            Item.Pick(tr("Risoluzione del desktop", "Desktop resolution"), tr("Più è alta, più i testi sono nitidi.", "The higher it is, the sharper the text.") + (if (Phone.dex) " " + tr("Barra e icone di DeX però diventano più piccole: Samsung le disegna in pixel fissi.", "But the DeX taskbar and icons get smaller: Samsung draws them in fixed pixels.") else "") + restart, options = size, get = { Prefs.deskSize }) { Prefs.deskSize = it },
            Item.Pick(tr("Testi nelle finestre", "Text in windows"), tr("Grandezza del contenuto delle app. Al 75% ce ne sta di più.", "Size of the content of apps. At 75% more of it fits.") + restart, options = listOf("75%", "100%", "125%", "150%"), get = { (Prefs.deskDpi - 75) / 25 }) { Prefs.deskDpi = 75 + it * 25 },
            Item.Slide(tr("Grandezza del menu", "Menu size"), tr("Il menu negli occhiali, quello che si apre col pugno.", "The menu in the glasses, the one a fist opens."), min = 22f, max = 38f, normal = 30f, show = ::deg, get = { Prefs.menuDeg }) { Prefs.menuDeg = it },
            Item.Toggle(tr("Tieni l'orizzonte dritto", "Keep the horizon level"), tr("Lo schermo resta orizzontale anche se inclini la testa.", "The screen stays level even when you tilt your head."), true, { Prefs.lockRoll }) { Prefs.lockRoll = it },
            Item.Slide(tr("Campo visivo degli occhiali", "Glasses field of view"), tr("Se girando la testa lo schermo ti segue un po', abbassa. Se scappa dalla parte opposta, alza.", "If the screen drifts along when you turn your head, lower it. If it runs the other way, raise it."), true,
                34f, 50f, 40.7f, { "%.1f°".format(it) }, get = { Prefs.hfovDeg }) { Prefs.hfovDeg = it },
        )),
        Group(R.drawable.ic_sofa, tr("Salotto VR", "VR lounge"), tr("Una stanza vera attorno agli schermi", "A real room around the screens"), listOf(
            Item.Toggle(tr("Sei in salotto", "Sit in the lounge"), tr("Lo schermo sta davanti al divano e illumina la stanza con i suoi colori. Con le mani prendi e lanci gli oggetti sul tavolino. Per il Cinema: Ambiente attorno al video, Salotto VR.", "The screen hangs in front of the sofa and lights the room with its colours. With your hands you can pick up and throw the things on the table. For Cinema: Room around the video, VR lounge."), get = { Prefs.vrRoom }) { Prefs.room(it) },
            Item.Pick(tr("Luci", "Lights"), tr("Soffuse o spente: i colori dello schermo si vedono di più in tutta la stanza.", "Dim or off: the colours of the screen show more across the room."), options = lights, get = { Prefs.roomLight }) { Prefs.roomLight = it },
        ), R.drawable.room_vr),
        Group(R.drawable.ic_cinema, tr("Video e Cinema", "Video and Cinema"), tr("HDR, stanza buia, luce dai colori del film", "HDR, dark room, light from the film's colours"), listOf(
            Item.Toggle(tr("Cinema automatico", "Automatic Cinema"), tr("Un video o un gioco a schermo intero sul desktop passa da solo nel Cinema; i video in HDR.", "A video or game that goes full screen on the desktop moves to Cinema by itself; videos in HDR."), get = { Prefs.autoCinema }) { Prefs.autoCinema = it },
            Item.Pick(tr("Ambiente attorno al video", "Room around the video"), tr("La luce prende i colori del film. Spegnilo se l'HDR sembra meno brillante.", "The light takes the colours of the film. Turn it off if HDR looks less bright."), options = room, get = { Prefs.ambient }) { Prefs.ambient = it; host.roomChanged() },
            Item.Slide(tr("Grandezza dello schermo del Cinema", "Cinema screen size"), tr("Più piccolo lascia vedere la stanza attorno. Durante il film: pizzica con due mani, o con due dita sul telefono, e allarga.", "Smaller lets you see the room around it. During the film: pinch with both hands, or two fingers on the phone, and spread."), min = Prefs.PANEL_MIN, max = Prefs.PANEL_MAX, curve = true, normal = Prefs.CINEMA_NORMAL, show = ::deg, get = { Prefs.cinemaDeg }) { Prefs.cinemaDeg = it },
            Item.Act(tr("Apri il Cinema", "Open Cinema"), tr("Scegli l'app: YouTube, Netflix, Prime Video...", "Pick an app: YouTube, Netflix, Prime Video..."), { tr("Scegli cosa guardare", "Choose what to watch") }) { host.chooseCinema() },
        )),
        Group(R.drawable.ic_gamepad, tr("Giochi", "Games"), tr("Joypad sul telefono, giochi a 1440p", "Phone as a gamepad, games at 1440p"), listOf(
            Item.Act(tr("Siti XR (in prova)", "XR sites (experimental)"), tr("Un browser sul desktop per i siti WebXR: premi «Enter VR» e ci sei dentro, come con un visore. Con gli occhiali in 3D ogni occhio ha la sua immagine. Si apre anche dall'Holo Desk.", "A browser on the desktop for WebXR sites: press “Enter VR” and you are inside, like with a headset. With the glasses in 3D each eye gets its own picture. Also opens from the Holo Desk."), { tr("Apri", "Open") }) { host.xrSites() },
            Item.Toggle(tr("Joypad al posto delle mani", "Gamepad instead of hands"), tr("Acceso un joypad vero, le mani riposano: il puntatore va dove guardi e A clicca (tenuto trascina), X clic destro, B indietro, Y menu, Select ricentra. Levetta destra scorre, sinistra ritocca il puntatore, L1 e R1 volume, L2 e R2 grandezza. In un gioco a schermo intero i tasti vanno al gioco; le due levette premute insieme scambiano. Spento il joypad tornano le mani.", "When you turn on a real gamepad, hands take a break: the pointer goes where you look and A clicks (hold to drag), X right click, B back, Y menu, Select recenters. Right stick scrolls, left stick nudges the pointer, L1 and R1 volume, L2 and R2 size. In a full-screen game the buttons go to the game; press both sticks together to switch. Turn the gamepad off and hands come back."), get = { Prefs.padMouse }) { Prefs.padMouse = it; com.rayneodex.desktop.PadMouse.refresh() },
            Item.Act(tr("Joypad sul telefono", "Phone as a gamepad"), tr("Tieni il telefono di traverso: levette, pulsanti e grilletti, senza doverlo guardare. Le levette nascono dove appoggi i pollici; due tocchi la premono. Si apre anche dall'Holo Desk.", "Hold the phone sideways: sticks, buttons and triggers, without looking at it. The sticks appear where you put your thumbs; tap twice to press one. Also opens from the Holo Desk."), { tr("Apri", "Open") }) { host.joypad() },
            Item.Pick(tr("Mira col giroscopio", "Gyro aiming"), tr("Girando il telefono si muove la visuale, più preciso della levetta.", "Turning the phone moves the view, more precise than the stick."), options = listOf(tr("Spenta", "Off"), tr("Con LT", "With LT"), tr("Sempre", "Always")), get = { Prefs.padGyro }) { Prefs.padGyro = it },
            Item.Slide(tr("Velocità del giroscopio", "Gyro speed"), "", min = 0.3f, max = 4f, normal = 1f, show = { "×%.1f".format(it) }, curve = true, get = { Prefs.padGyroSpeed }) { Prefs.padGyroSpeed = it },
            Item.Toggle(tr("Giochi a 1440p nel Cinema", "Games at 1440p in Cinema"), tr("Il gioco vede uno schermo da 2560x1440 e l'immagine viene ridotta agli occhiali: più pulita, ma scalda di più. Vale dal prossimo avvio del gioco.", "The game sees a 2560x1440 screen and the picture is scaled down for the glasses: cleaner, but warmer. Applies the next time the game starts."), get = { Prefs.game1440 }) { Prefs.game1440 = it },
        )),
        Group(R.drawable.ic_cube, "3D", tr("Profondità su tutto il desktop", "Depth on the whole desktop"), listOf(
            Item.Live(tr("Come si accende", "How to turn it on")) { tr("Negli occhiali tieni premuti insieme volume sinistro e luminosità destra. L'app se ne accorge da sola. Se restano neri, il telefono non accetta il 3D: ripremi gli stessi tasti.", "On the glasses hold left volume and right brightness together. The app notices by itself.") },
            Item.Pick(tr("3D dal 2D", "2D to 3D"), tr("Dà profondità a video, foto e giochi normali. Più è forte, prima si stancano gli occhi.", "Adds depth to ordinary videos, photos and games. The stronger, the sooner your eyes tire."), options = depth, get = { Prefs.depth3d }) { Prefs.depth3d = it },
            Item.Pick(tr("Dove", "Where"), tr("Ovunque, o solo quando un'app è a schermo intero.", "Everywhere, or only when an app is full screen."), options = listOf(tr("Ovunque", "Everywhere"), tr("Schermo intero", "Full screen")), get = { Prefs.depthWhere }) { Prefs.depthWhere = it },
            Item.Pick(tr("Film già in 3D", "Films already in 3D"), tr("Se il file ha due immagini, scegli come sono messe e aprilo a schermo intero.", "If the file holds two pictures, choose their layout and open it full screen."),
                options = listOf(tr("No", "No"), tr("Affiancate", "Side by side"), tr("Affiancate, 32:9", "Side by side, 32:9"), tr("Sopra e sotto", "Top and bottom")), get = { Prefs.video3d }) { Prefs.video3d = it },
        )),
        Group(R.drawable.ic_head, tr("Movimento della testa", "Head movement"), tr("Sporgersi, avvicinarsi, fluidità", "Leaning, getting closer, smoothness"), listOf(
            Item.Pick(tr("6DoF da seduti", "Seated 6DoF"), tr("In prova: ti sporgi e gli schermi restano dove sono, ma la camera misura male la distanza del viso e l'immagine può muoversi da sola. Spento = 3DoF, il più stabile. La camera guarda solo dov'è il viso: niente viene salvato.", "Experimental: lean and the screens stay where they are, but the camera measures your face's distance poorly and the picture may move by itself. Off = 3DoF, the steadiest. The camera only looks at where your face is: nothing is saved."), options = seat, get = { Prefs.seatLevel }) { Prefs.seatLevel = it; host.cameraChanged() },
            Item.Act(tr("6DoF camminando", "Walk-around 6DoF"), tr("Fai dei passi e gli schermi restano nella stanza; se ti allontani troppo ti vengono dietro. Telefono al petto con la camera in avanti, oppure in tasca senza camera, meno preciso. Al petto scalda e consuma di più. ", "Walk and the screens stay in the room; if you go too far they come along. Phone on your chest with the camera facing forward, or in your pocket without it, less precise. On your chest it uses more battery and heat. ") + arNotice(), { tr("Comincia", "Start") }) { host.walk() },
            Item.Toggle(tr("Telefono in mano", "Phone in hand"), tr("Per il 6DoF col telefono usato come trackpad o mouse: distingue i movimenti del telefono da quelli della testa. Spento: telefono appoggiato davanti a te. Con le mani accese non vale.", "For 6DoF while the phone is your trackpad or mouse: tells the phone's movements from your head's. Off: phone resting in front of you. Not used while hands are on."), get = { Prefs.phoneInHand }) { Prefs.phoneInHand = it; host.cameraChanged() },
            Item.Pick(tr("Profondità girando la testa", "Depth when turning your head"), tr("Imita lo spostamento degli occhi attorno al collo. Non usa la camera.", "Mimics how your eyes move around your neck. Does not use the camera."), options = neck, get = { Prefs.neckLevel }) { Prefs.neckLevel = it },
            Item.Toggle(tr("Risposta più pronta", "Quicker response"), tr("Disegna ogni immagine all'ultimo momento utile. Spegnila solo se vedi scatti.", "Draws each picture at the last possible moment. Turn off only if you see stutter."), true, { Prefs.lateDraw }) { Prefs.lateDraw = it },
            Item.Slide(tr("Anticipo del movimento", "Motion prediction"), tr("Se girando la testa lo schermo resta indietro, alza. Se trema o scappa avanti, abbassa.", "If the screen lags when you turn, raise it. If it shakes or runs ahead, lower it."), true, 0f, 60f, 35f, { "${it.toInt()} ms" }, get = { Prefs.predictionMs }) { Prefs.predictionMs = it },
        )),
        Group(R.drawable.ic_touch, tr("Mouse e touchpad", "Mouse and touchpad"), tr("Velocità e modi di cliccare", "Speed and ways to click"), listOf(
            Item.Slide(tr("Velocità del mouse aereo", "Air mouse speed"), "", min = 8f, max = 120f, normal = 30f, show = { "×%.1f".format(it / 30f) }, curve = true, get = { Prefs.airGain }) { Prefs.airGain = it },
            Item.Slide(tr("Velocità del touchpad", "Touchpad speed"), "", min = 0.5f, max = 6f, normal = 1.6f, show = { "×%.1f".format(it / 1.6f) }, curve = true, get = { Prefs.touchSensitivity }) { Prefs.touchSensitivity = it },
            Item.Toggle(tr("Il puntatore segue sempre", "Pointer always follows"), tr("Spento: si muove solo col pollice appoggiato.", "Off: it moves only while your thumb is on the screen."), get = { Prefs.airAlways }) { Prefs.airAlways = it },
            Item.Pick(tr("Colpetto sul retro = clic", "Tap on the back = click"), tr("Quanto forte deve essere il colpetto.", "How hard the tap must be."), options = tap, get = { Prefs.backTapLevel }) { Prefs.backTapLevel = it },
            Item.Toggle(tr("Puntatore con la testa", "Head pointer"), tr("Col telefono addosso o in tasca e le mani spente il puntatore va dove guardi: Volume − clicca, Volume + è il clic destro, tenuto apre il menu. Se muovi un mouse vero comanda lui.", "With the phone on you or in your pocket and hands off, the pointer goes where you look: Volume − clicks, Volume + is the right click, held it opens the menu. If you move a real mouse, the mouse takes over."), get = { Prefs.headPointer }) { Prefs.headPointer = it },
            Item.Toggle(tr("Secondo dito = clic", "Second finger = click"), tr("Solo se il puntatore non segue sempre.", "Only when the pointer does not always follow."), true, { Prefs.secondFingerClick }) { Prefs.secondFingerClick = it },
        )),
        Group(R.drawable.ic_keyboard, tr("Mouse e tastiera veri", "Real mouse and keyboard"), tr("Collegati al telefono, via Bluetooth o USB", "Connected to the phone by Bluetooth or USB"), listOf(
            Item.Toggle(tr("Usali negli occhiali", "Use them in the glasses"), tr("Comandano il desktop come su un PC, mentre il telefono resta libero. Spento: li usa il telefono.", "They control the desktop as on a PC, while the phone stays free. Off: the phone uses them."), get = { Prefs.pcInput }) { Prefs.pcInput = it; PcControl.refresh() },
            Item.Slide(tr("Velocità del mouse vero", "Real mouse speed"), "", min = 0.3f, max = 4f, normal = 1f, show = { "×%.1f".format(it) }, curve = true, get = { Prefs.mouseSpeed }) { Prefs.mouseSpeed = it },
            Item.Live(tr("Scorciatoie da tastiera", "Keyboard shortcuts")) { shortcuts },
        )),
        Group(R.drawable.ic_hand, tr("Mani e camera", "Hands and camera"), tr("Tutto con le mani, senza toccare altro", "Everything with your hands, nothing to touch"), listOf(
            Item.Pick(tr("Dove sta il telefono", "Where the phone is"), tr("In verticale o in orizzontale se ne accorge da solo. Vale anche per il 6DoF: davanti a te vede quanto ti sporgi, addosso vede dove cammini.", "Upright or sideways, it works that out by itself. Also applies to 6DoF: in front of you it sees how you lean, on your chest it sees where you walk."),
                options = spots, get = { Prefs.cameraSpot.coerceAtLeast(0) }) { Prefs.cameraSpot = it; host.spotChanged() },
            Item.Act(tr("Usa le mani", "Use your hands"), tr("Col telefono addosso la camera guarda solo le mani; per seguire anche i passi usa «6DoF camminando». Le immagini restano sul telefono e non vengono salvate. Unica eccezione: la prova del movimento della mano, se la fai.", "With the phone on you, the camera only watches your hands; to follow your steps too, use “Walk-around 6DoF”. Images stay on the phone and are never saved. The one exception is the hand movement test, if you run it."), { tr("Comincia", "Start") }) { host.startHands() },
            Item.Toggle(tr("Mani mentre cammini", "Hands while walking"), tr("Con «6DoF camminando» al petto le mani si accendono da sole. Spento: il puntatore va dove guardi e si clicca con Volume −.", "With “Walk-around 6DoF” on your chest, hands turn on by themselves. Off: the pointer goes where you look and Volume − clicks."), get = { Prefs.walkHands }) { Prefs.walkHands = it },
            Item.Pick(tr("Come si mira", "How you aim"), tr("Mano e testa: miri con la mano, e girando la testa il puntatore si avvicina da solo a dove guardi. Testa e mano: lo porta la testa, la mano lo ritocca. Mano: fa tutto lei, come un mouse. Dito: va dove punta l'indice, ma va allineato e trema di più. Le prime due vogliono gli occhiali collegati.", "Hand and head: you aim with your hand, and when you turn your head the pointer comes closer to where you look. Head and hand: your head carries it, your hand fine-tunes. Hand: the hand does it all, like a mouse. Finger: it goes where your index finger points, but it needs aligning and shakes more. The first two need the glasses connected."),
                options = aimOrder.map { aims[it] }, get = { aimOrder.indexOf(aim()) }) { val k = aimOrder[it]; Prefs.headAim = k == 1 || k == 3; if (Prefs.headAim) Prefs.handFirst = k == 3; val mouse = k != 2; if (Prefs.handMouse != mouse) { Prefs.handMouse = mouse; host.spotChanged() } },
            Item.Slide(tr("Velocità del puntatore con la mano", "Hand pointer speed"), tr("Più alta: basta muovere meno la mano.", "Higher: smaller hand movements are enough."), min = 0.4f, max = 2.5f, normal = 1f, show = { "×%.1f".format(it) }, curve = true, get = { Prefs.handGain }) { Prefs.handGain = it },
            Item.Pick(tr("Aggancio alle icone", "Snap to icons"), tr("Quanto il puntatore si attacca a icone e pulsanti vicini. Forte trema meno, ma ti sposta di più.", "How much the pointer sticks to nearby icons and buttons. Strong shakes less but pulls you more."), options = snapOrder.map { snap[it] }, get = { snapOrder.indexOf(Prefs.snapLevel) }) { Prefs.snapLevel = snapOrder[it] },
            Item.Toggle(tr("Puntatore più pronto", "Quicker pointer"), tr("In prova: segue la mano anche nei pixel della camera, con molto meno ritardo. Vale quando mira la mano e la testa aiuta. Se va peggio spegnilo e torna come prima.", "Experimental: also follows your hand in the camera pixels, with much less delay. Works when your hand aims and your head helps. If it feels worse, turn it off to go back."), get = { Prefs.handPixels }) { Prefs.handPixels = it },
            Item.Toggle(tr("Mostra le mani", "Show your hands"), tr("Disegna negli occhiali la sagoma della mano attorno al puntatore: vedi le dita chiudersi. Nel Cinema non compare.", "Draws the outline of your hand around the pointer in the glasses, so you see your fingers close. Not shown in Cinema."), get = { Prefs.showHands }) { Prefs.showHands = it },
            Item.Pick(tr("Scorri col pugno", "Scroll with your fist"), tr("Chiudi la mano e muovila in su o in giù, anche solo col polso: la pagina la segue, e se la tieni lontana continua. Per fermarla riapri la mano. Il pugno tenuto fermo apre il menu.", "Close your hand and move it up or down, even just with your wrist: the page follows, and keeps going while you hold it away. Open your hand to stop. A fist held still opens the menu."), options = listOf(tr("Spento", "Off"), tr("La pagina segue la mano", "The page follows your hand"), tr("Al contrario", "The other way round")), get = { Prefs.fistScroll }) { Prefs.fistScroll = it },
            Item.Toggle(tr("Scorri piegando il polso", "Scroll by bending your wrist"), tr("Tieni chiusi pollice e indice e piega la mano in su o in giù: la pagina scorre finché resti piegato. Per trascinare muovi tutta la mano.", "Keep thumb and index closed and bend your hand up or down: the page scrolls while it stays bent. To drag, move your whole hand."), get = { Prefs.wristScroll }) { Prefs.wristScroll = it },
            Item.Slide(tr("Velocità dello scorrimento", "Scroll speed"), tr("Vale per il pugno e per il polso. Più alta: basta muoversi meno.", "For both fist and wrist. Higher: a smaller movement is enough."), min = 0.4f, max = 2.5f, normal = 1f, show = { "×%.1f".format(it) }, curve = true, get = { Prefs.wristSpeed }) { Prefs.wristSpeed = it },
            Item.Toggle(tr("Apple Watch al polso", "Apple Watch on your wrist"), tr("In prova: la corona cambia la grandezza degli schermi. I movimenti del polso per ora si registrano soltanto, non muovono il puntatore. Serve l'app TDInput aperta su iPhone e orologio, sullo stesso Wi-Fi: scrivici l'indirizzo qui sotto. Il battito non viene letto.", "Experimental: the crown changes the size of the screens. Your wrist movements are only recorded for now, they don't move the pointer. You need the TDInput app open on your iPhone and watch, on the same Wi-Fi: enter the address below in it. Your heart rate is not read."), get = { Prefs.watchMotion }) { Prefs.watchMotion = it; host.watchChanged() },
            Item.Pick(tr("Corona dell'orologio", "Watch crown"), tr("Girandola gli schermi si avvicinano o si allontanano, nel Cinema cresce il video.", "Turning it brings the screens closer or farther; in Cinema it resizes the video."), options = listOf(tr("Spenta", "Off"), tr("In su ingrandisce", "Up makes them bigger"), tr("In su rimpicciolisce", "Up makes them smaller")), get = { Prefs.crownZoom }) { Prefs.crownZoom = it },
            Item.Live(tr("Collegamento con l'orologio", "Watch connection")) { WatchLink.words() },
            Item.Act(tr("Prova dei pizzichi", "Pinch test"), tr("Un minuto e mezzo a voce, anche senza occhiali: ti dice quando pizzicare e conta quanti ne prende. Intanto sul desktop non si clicca niente.", "A minute and a half by voice, even without glasses: it tells you when to pinch and counts how many it catches. Meanwhile nothing gets clicked on the desktop."), { tr("Comincia", "Start") }) { host.pinchDrill() },
            Item.Live(tr("Ultima prova dei pizzichi", "Last pinch test")) { DrillCoach.words(DrillCoach.last) },
            Item.Act(tr("Prova del movimento della mano", "Hand movement test"), tr("Un minuto a voce. Per circa 25 secondi salva le immagini della camera, solo sul telefono, e misura se seguire la mano anche nei pixel darebbe un puntatore più pronto. Non cambia come funziona ora.", "One minute by voice. For about 25 seconds it saves the camera pictures, only on the phone, and measures whether following your hand in the pixels too would make the pointer quicker. It doesn't change how things work now."), { tr("Comincia", "Start") }) { host.flowTest() },
            Item.Live(tr("Ultima prova del movimento", "Last movement test")) { host.flowWords() },
            Item.Act(tr("Rifai i conti", "Work it out again"), tr("Sulle immagini dell'ultima prova del movimento, senza ripeterla.", "On the pictures from the last movement test, without repeating it."), { tr("Rifai", "Redo") }) { host.flowAgain() },
            Item.Act(tr("Cancella le immagini della prova", "Delete the test pictures"), tr("I numeri restano.", "The numbers stay."), { tr("Cancella", "Delete") }) { host.flowForget() },
            Item.Live(tr("I gesti", "The gestures")) { (when (aim()) { 3 -> listOf(byHand) + gestures; 1 -> listOf(byHead) + gestures.drop(2); else -> gestures }).joinToString("\n") { "• $it" } },
            Item.Act(tr("Allinea", "Align"), tr("Se la mira è spostata: punta il cerchio e pizzica. Con gli occhiali addosso basta aprire tutte e due le mani.", "If the aim is off: point at the circle and pinch. With the glasses on, just open both hands."), { tr("Allinea di nuovo", "Align again") }) { HandInput.recalibrate() },
        )),
        Group(R.drawable.ic_sound, tr("Audio", "Sound"), tr("Da dove esce il suono", "Where the sound comes from"), listOf(
            Item.Toggle(tr("Suono dagli occhiali", "Sound from the glasses"), tr("Spento: resta sul telefono. Le cuffie hanno sempre la precedenza.", "Off: it stays on the phone. Headphones always come first."), get = { Prefs.glassesAudio }) { host.audio(it) },
        )),
        Group(R.drawable.ic_glasses, tr("Occhiali", "Glasses"), tr("Sensori e orientamento", "Sensors and orientation"), listOf(
            Item.Act(tr("Test guidato", "Guided test"), tr("Un minuto, con istruzioni a voce. Mette a posto da solo gli assi.", "One minute, with spoken instructions. Sets the axes by itself."), { tr("Fai il test", "Run the test") }) { host.guidedTest() },
            Item.Act(tr("Ricalibra il sensore", "Recalibrate the sensor"), tr("Con gli occhiali fermi su un tavolo, se lo schermo scivola.", "With the glasses still on a table, if the screen drifts."), { tr("Ricalibra", "Recalibrate") }) { GlassesImu.pose.recalibrate() },
            Item.Toggle(tr("Inverti su e giù", "Flip up and down"), "", true, { Prefs.flipX }) { Prefs.autoMount = null; Prefs.flipX = it; GlassesImu.pose.rebuildMount() },
            Item.Toggle(tr("Inverti destra e sinistra", "Flip left and right"), "", true, { Prefs.flipUp }) { Prefs.autoMount = null; Prefs.flipUp = it; GlassesImu.pose.rebuildMount() },
            Item.Toggle(tr("Inverti la rotazione", "Flip rotation"), tr("Se lo schermo gira dalla parte sbagliata.", "If the screen turns the wrong way."), true, { Prefs.invertGyro }) { Prefs.autoMount = null; Prefs.invertGyro = it; GlassesImu.pose.recalibrate() },
            Item.Toggle(tr("Anteprima mossa dal telefono", "Phone moves the preview"), tr("Senza occhiali, l'anteprima segue i movimenti del telefono.", "Without glasses, the preview follows the phone's movement."), true, { Prefs.phoneFallback }) { Prefs.phoneFallback = it; host.phonePoseChanged() },
        )),
        Group(R.drawable.ic_power, tr("Avvio", "Startup"), tr("Servizio e associazione", "Service and pairing"), listOf(
            Item.Act(tr("Attiva senza altre app", "Turn on with no other app"), tr("Associa l'app al debug wireless del telefono. Si fa una volta sola.", "Pairs the app with the phone's wireless debugging. Only once."), { tr("Associa", "Pair") }) { host.pair() },
            Item.Act(tr("Ricollega", "Reconnect"), tr("Dopo un riavvio, o se il servizio si è fermato. Serve il Wi-Fi. Funziona anche con Shizuku.", "After a reboot, or if the service stopped. Needs Wi-Fi. Works with Shizuku too."), { tr("Ricollega adesso", "Reconnect now") }) { host.reconnect() },
        )),
        // il titolo anche in inglese: chi non capisce la lingua attuale deve poterlo trovare
        Group(R.drawable.ic_language, if (Languages.current == "en") "Language" else tr("Lingua", "Language") + " · Language", (listOf("en", "it", "es").map { Languages.NAMES[it] }).joinToString(", ") + "…", listOf(
            Item.Pick(tr("Lingua dell'app", "App language"), tr("Automatica: quella del telefono, o inglese se non c'è.", "Automatic: the phone's language, or English if it is not available."),
                options = listOf(tr("Automatica", "Automatic")) + Languages.NAMES.values, get = { Languages.NAMES.keys.indexOf(Prefs.language) + 1 }) {
                Prefs.language = Languages.NAMES.keys.elementAtOrElse(it - 1) { "" }
                host.languageChanged()
            },
        )),
        Group(R.drawable.ic_tools, tr("Diagnostica", "Diagnostics"), tr("Stato e dettagli tecnici", "Status and technical details"), listOf(
            Item.Live(tr("Stato", "Status")) { host.statusText() },
            Item.Live(tr("Dettagli tecnici", "Technical details"), mono = true) { host.detailsText() },
        )),
    )

    /** La pagina del salotto. */
    val lounge get() = settings().indexOfFirst { it.scene != 0 }
    val diagnostics get() = settings().size - 1

    private fun key(icon: Int, name: String, code: Int) = Tile(icon, { name }, close = true) { DesktopSession.key(code) }
    private fun next(v: Int, list: List<String>) = (v + 1) % list.size
    private fun save(f: () -> Unit) { f(); Prefs.save() }
    private fun handsTile() = Tile(R.drawable.ic_hand, { if (HandInput.enabled) tr("Allinea le mani", "Align hands") else tr("Usa le mani", "Use hands") }, { HandInput.enabled }, close = true) {
        if (HandInput.enabled) HandInput.recalibrate() else host.startHands()
    }

    /** Sezioni della dashboard: le stesse cose della pagina Impostazioni, a portata di puntatore dentro gli occhiali. */
    fun holo(): List<HoloDesk.Page> {
        fun ctrl(icon: Int, name: String, code: Int) = Tile(icon, { name }, close = true) { DesktopSession.key(code, KeyEvent.META_CTRL_ON or KeyEvent.META_CTRL_LEFT_ON) }
        fun win(icon: Int, name: String, act: DesktopWindows.Act) = Tile(icon, { name }, close = true) { DesktopWindows.act(act) }
        val arrows = mapOf(Place.RIGHT to R.drawable.ic_place_right, Place.LEFT to R.drawable.ic_place_left, Place.UP to R.drawable.ic_place_up, Place.DOWN to R.drawable.ic_place_down)
        return listOf(
            HoloDesk.Page(tr("App", "Apps"), R.drawable.ic_apps, emptyList(), apps = true),
            HoloDesk.Page(tr("Finestra", "Window"), R.drawable.ic_windows, listOf(
                Tile(R.drawable.ic_apps, { tr("Affianca tutte", "Tile all") }, close = true) { DesktopWindows.tileAll() },
                win(R.drawable.ic_maximize, tr("Ingrandisci o ripristina", "Maximise or restore"), DesktopWindows.Act.MAXIMIZE),
                win(R.drawable.ic_full, tr("Schermo intero", "Full screen"), DesktopWindows.Act.FULLSCREEN),
                win(R.drawable.ic_minus, tr("Riduci a icona", "Minimise"), DesktopWindows.Act.MINIMIZE),
                win(R.drawable.ic_next, tr("Schermo accanto", "Next screen"), DesktopWindows.Act.NEXT),
                key(R.drawable.ic_windows, tr("App aperte", "Open apps"), KeyEvent.KEYCODE_APP_SWITCH),
                win(R.drawable.ic_close, tr("Chiudi finestra", "Close window"), DesktopWindows.Act.CLOSE),
            )),
            HoloDesk.Page(tr("Modifica", "Edit"), R.drawable.ic_edit, listOf(
                ctrl(R.drawable.ic_copy, tr("Copia", "Copy"), KeyEvent.KEYCODE_C),
                ctrl(R.drawable.ic_paste, tr("Incolla", "Paste"), KeyEvent.KEYCODE_V),
                ctrl(R.drawable.ic_cut, tr("Taglia", "Cut"), KeyEvent.KEYCODE_X),
                ctrl(R.drawable.ic_all, tr("Seleziona tutto", "Select all"), KeyEvent.KEYCODE_A),
                ctrl(R.drawable.ic_undo, tr("Annulla", "Undo"), KeyEvent.KEYCODE_Z),
                key(R.drawable.ic_esc, "Esc", KeyEvent.KEYCODE_ESCAPE),
                key(R.drawable.ic_delete, tr("Cancella", "Delete"), KeyEvent.KEYCODE_FORWARD_DEL),
            )),
            HoloDesk.Page(tr("Schermi", "Screens"), R.drawable.ic_screen, Place.EXTRA.map { p ->
                Tile(arrows.getValue(p), { HomePage.place(p) }, { host.hasScreen(p) }) { host.toggleScreen(p) }
            } + listOf(
                Tile(R.drawable.ic_curved, { if (Prefs.curved) tr("Curvi", "Curved") else tr("Piatti", "Flat") }, { Prefs.curved }) { save { Prefs.curved = !Prefs.curved } },
                Tile(R.drawable.ic_magnet, { tr("Aggancio: ", "Snap: ") + lower(snap[Prefs.snapLevel]) }, { Prefs.snapLevel > 0 }) { save { Prefs.snapLevel = snapOrder[next(snapOrder.indexOf(Prefs.snapLevel), snap)] } },
                Tile(R.drawable.ic_target, { tr("Mira: ", "Aim: ") + lower(aims[aim()]) }, { Prefs.headAim }) { save { when (aim()) { 3 -> Prefs.handFirst = false; 1 -> Prefs.headAim = false; else -> { Prefs.headAim = true; Prefs.handFirst = true } }; Prefs.handMouse = true } },
                Tile(R.drawable.ic_hand, { tr("Mostra le mani", "Show hands") }, { Prefs.showHands }) { save { Prefs.showHands = !Prefs.showHands } },
                Tile(R.drawable.ic_walk, { if (host.walkReady) tr("6DoF camminando", "Walk-around 6DoF") else tr("6DoF camminando: dal telefono", "Walk-around 6DoF: from the phone") }, { FaceCamera.walking }, close = host.walkReady) { if (host.walkReady) host.startWalk() },
                Tile(R.drawable.ic_walk, { tr("6DoF in tasca", "Pocket 6DoF") }, { PocketSense.on }, close = true) { host.startPocket() },
                Tile(R.drawable.ic_camera, { spotNames[Prefs.cameraSpot.coerceAtLeast(0)] }) {
                    // «addosso» si sceglie solo dal telefono: preso per sbaglio qui, le mani non si vedrebbero più
                    save { Prefs.cameraSpot = if (Prefs.cameraSpot > 0) 0 else 1 }
                    host.spotChanged()
                },
            )),
            HoloDesk.Page(tr("Salotto VR", "VR lounge"), R.drawable.ic_sofa, listOf(
                Tile(R.drawable.ic_sofa, { tr("Salotto", "Lounge") }, { Prefs.vrRoom }, close = true) { save { Prefs.room(!Prefs.vrRoom) } },
                lightTile(),
                Tile(R.drawable.ic_tidy, { tr("Riordina il tavolino", "Tidy the table") }, close = true) { HandInput.toys?.tidy() },
            )),
            // l'elenco sta negli occhiali: sul telefono, nero, non si vedrebbe
            HoloDesk.Page(tr("Cinema", "Cinema"), R.drawable.ic_cinema, host.videoApps().take(12).map { (pkg, name) -> Tile(R.drawable.ic_play, { name }, close = true, image = { host.appIcon(pkg) }) { host.watch(pkg, name) } }),
            HoloDesk.Page(tr("Video e 3D", "Video and 3D"), R.drawable.ic_cube, listOf(
                Tile(R.drawable.ic_glasses, { tr("Siti XR", "XR sites") }, close = true) { host.xrSites() },
                Tile(R.drawable.ic_cinema, { tr("Cinema automatico", "Automatic Cinema") }, { Prefs.autoCinema }) { save { Prefs.autoCinema = !Prefs.autoCinema } },
                Tile(R.drawable.ic_glow, { tr("Ambiente: ", "Room: ") + lower(room[Prefs.ambient]) }, { Prefs.ambient > 0 }) { save { Prefs.ambient = next(Prefs.ambient, room) }; host.roomChanged() },
                Tile(R.drawable.ic_cube, { tr("3D dal 2D: ", "2D to 3D: ") + lower(depth[Prefs.depth3d]) }, { Prefs.depth3d > 0 }) { save { Prefs.depth3d = next(Prefs.depth3d, depth) } },
                Tile(R.drawable.ic_full, { if (Prefs.depthWhere == 0) tr("3D ovunque", "3D everywhere") else tr("3D a schermo intero", "3D full screen only") }) { save { Prefs.depthWhere = 1 - Prefs.depthWhere } },
                Tile(R.drawable.ic_glasses, { if (Prefs.video3d == 0) tr("Film in 3D: no", "3D films: off") else tr("Film in 3D: tipo ", "3D films: type ") + Prefs.video3d }, { Prefs.video3d > 0 }) { save { Prefs.video3d = (Prefs.video3d + 1) % 4 } },
                Tile(R.drawable.ic_colors, { tr("Saturazione: ", "Saturation: ") + steps[Prefs.colorSat + 2] }, { Prefs.colorSat != 0 }) { save { Prefs.colorSat = next(Prefs.colorSat + 2, steps) - 2 } },
                Tile(R.drawable.ic_colors, { tr("Tinta: ", "Tint: ") + lower(tints[Prefs.colorWarm + 2]) }, { Prefs.colorWarm != 0 }) { save { Prefs.colorWarm = next(Prefs.colorWarm + 2, tints) - 2 } },
                Tile(R.drawable.ic_seated, { if (!FaceCamera.following || FaceCamera.seen > 0.2f) tr("6DoF (in prova)", "6DoF (experimental)") else if (FaceCamera.walking) tr("Stanza?", "Room?") else tr("Viso?", "Face?") }, { Prefs.seatLevel > 0 }) { save { Prefs.seatLevel = next(Prefs.seatLevel, seat) }; host.cameraChanged() },
                Tile(R.drawable.ic_touch, { tr("Touchpad con 6DoF", "Touchpad with 6DoF") }, { FaceCamera.running && FaceCamera.inHand }, close = true) { host.startInHand() },
            )),
        )
    }

    /** Impostazioni rapide, sempre in vista a destra: nove al massimo. Il 6DoF non c'è: acceso per sbaglio fa tremare tutto. */
    fun quick(): List<Tile> = listOf(
        Tile(R.drawable.ic_hand, { tr("Mani", "Hands") }, { HandInput.enabled }, close = true) { if (HandInput.enabled) HandInput.recalibrate() else host.startHands() },
        Tile(R.drawable.ic_follow, { tr("Mi seguono", "Follow me") }, { Prefs.smoothFollow }) { save { Prefs.smoothFollow = !Prefs.smoothFollow }; PoseHub.recenter() },
        Tile(R.drawable.ic_sofa, { tr("Salotto", "Lounge") }, { Prefs.vrRoom }) { save { Prefs.room(!Prefs.vrRoom) } },
        Tile(R.drawable.ic_colors, { if (Prefs.colors == 0) tr("Colori", "Colours") else colors[Prefs.colors] }, { Prefs.colors > 0 }) { save { Prefs.colors = if (Prefs.colors == 0) Prefs.COLORS_VIVID else 0 }; HdrVeil.refresh() }, // gli altri modi solo dalle Impostazioni: toccandolo per sbaglio si finiva in HDR
        Tile(R.drawable.ic_glasses, { tr("Audio", "Audio") }, { Prefs.glassesAudio }) { host.audio(!Prefs.glassesAudio) },
        Tile(R.drawable.ic_play, { tr("Pausa", "Pause") }) { DesktopSession.key(KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE) },
        Tile(R.drawable.ic_keyboard, { tr("Tastiera", "Keyboard") }) { HoloDesk.showKeyboard() },
        Tile(R.drawable.ic_gamepad, { "Joypad" }, close = true) { host.joypad() },
    )

    fun slides(): List<Slide> = listOf(
        Slide(R.drawable.ic_sound, { tr("Volume", "Volume") }, { host.volumeLevel }, { "${(host.volumeLevel * 100).roundToInt()}%" }) { host.setVolume(it) },
        Slide(R.drawable.ic_screen, { tr("Schermi", "Screens") }, { zoomed(Prefs.panelDeg) }, { deg(Prefs.panelDeg) }) {
            Prefs.panelDeg = Prefs.PANEL_MIN * (Prefs.PANEL_MAX / Prefs.PANEL_MIN).pow(it)
        },
    )
    private fun zoomed(v: Float) = ln(v / Prefs.PANEL_MIN) / ln(Prefs.PANEL_MAX / Prefs.PANEL_MIN)

    /** Ai due capi della barra, attorno alle finestre aperte. */
    fun dockStart(): List<Tile> = listOf(
        key(R.drawable.ic_home, "Home", KeyEvent.KEYCODE_HOME),
        key(R.drawable.ic_back, tr("Indietro", "Back"), KeyEvent.KEYCODE_BACK),
        Tile(R.drawable.ic_target, { tr("Ricentra", "Recenter") }, close = true) { LookAhead.recenter("menu") },
        Tile(R.drawable.ic_closer, { tr("Schermi più grandi", "Bigger screens") }) { Prefs.zoomAll(1.15f); Prefs.save() },
        Tile(R.drawable.ic_farther, { tr("Schermi più piccoli", "Smaller screens") }) { Prefs.zoomAll(1 / 1.15f); Prefs.save() },
    )
    fun dockEnd(): List<Tile> = listOf(
        Tile(R.drawable.ic_power, { tr("Ferma", "Stop") }, close = true, sure = true) { host.stopDesktop() },
        Tile(R.drawable.ic_close, { tr("Chiudi", "Close") }, close = true) {},
    )

    private fun lightTile() = Tile(R.drawable.ic_lamp, { tr("Luci: ", "Lights: ") + lower(lights[Prefs.roomLight]) }, { Prefs.roomLight > 0 }) { Prefs.roomLight = (Prefs.roomLight + 2) % 3; Prefs.save() }

    /** Durante un film: si comanda e si esce senza telefono. */
    fun holoCinema(): List<HoloDesk.Page> {
        fun key(icon: Int, name: String, code: Int, close: Boolean = false) = Tile(icon, { name }, close = close) { Cinema.key(code) }
        return listOf(
            HoloDesk.Page(tr("Film", "Film"), R.drawable.ic_cinema, listOf(
                key(R.drawable.ic_play, tr("Play e pausa", "Play and pause"), KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE),
                key(R.drawable.ic_rewind, tr("Indietro di 10 s", "Back 10 s"), KeyEvent.KEYCODE_DPAD_LEFT),
                key(R.drawable.ic_forward, tr("Avanti di 10 s", "Forward 10 s"), KeyEvent.KEYCODE_DPAD_RIGHT),
                key(R.drawable.ic_back, tr("Indietro", "Back"), KeyEvent.KEYCODE_BACK, true),
                Tile(R.drawable.ic_minus, { tr("Volume giù", "Volume down") }) { host.volume(false) },
                Tile(R.drawable.ic_plus, { tr("Volume su", "Volume up") + " · " + host.volumeNow }) { host.volume(true) },
                Tile(R.drawable.ic_closer, { tr("Schermo più grande", "Bigger screen") }) { Prefs.zoomAll(1.15f); Prefs.save() },
                Tile(R.drawable.ic_farther, { tr("Schermo più piccolo", "Smaller screen") }) { Prefs.zoomAll(1 / 1.15f); Prefs.save() },
                Tile(R.drawable.ic_keyboard, { tr("Tastiera", "Keyboard") }) { HoloDesk.showKeyboard() },
                Tile(R.drawable.ic_gamepad, { "Joypad" }, close = true) { host.joypad() },
                Tile(R.drawable.ic_close, { tr("Esci dal Cinema", "Leave Cinema") }, close = true) { host.leaveCinema() },
            )),
            HoloDesk.Page(tr("Vista", "View"), R.drawable.ic_screen, listOf(
                Tile(R.drawable.ic_target, { tr("Ricentra", "Recenter") }, close = true) { LookAhead.recenter("menu") },
                Tile(R.drawable.ic_head, { if (Prefs.cinema3dof) tr("Fermo nello spazio", "Fixed in space") else tr("Segue la testa", "Follows your head") }, { Prefs.cinema3dof }) { host.cinema3dof(!Prefs.cinema3dof) },
                Tile(R.drawable.ic_glow, { tr("Ambiente: ", "Room: ") + lower(room[Prefs.ambient]) }, { Prefs.ambient > 0 }) { Prefs.ambient = (Prefs.ambient + 1) % room.size; Prefs.save(); host.roomChanged() },
                lightTile(),
                Tile(R.drawable.ic_tidy, { tr("Riordina il tavolino", "Tidy the table") }, close = true) { HandInput.toys?.tidy() },
                handsTile(),
            )),
        )
    }
}
