package com.rayneodex

import android.content.Context
import android.content.SharedPreferences
import com.rayneodex.desktop.Cinema

/** Impostazioni salvate; i valori sono letti di continuo dal renderer, quindi stanno in campi volatili. */
object Prefs {
    const val COLORS_VIVID = 1
    const val COLORS_HDR = 2
    /** HDR senza correzione dei colori. */
    const val COLORS_HDR_FULL = 3
    /** I valori del telefono così come sono, senza adattarli al pannello degli occhiali. */
    const val COLORS_RAW = 4
    /** Valore di [ambient]: la stanza 3D. */
    const val ROOM_3D = 4
    const val PANEL_MIN = 12f // tre schermi interi nel campo visivo
    const val PANEL_MAX = 100f
    const val PANEL_NORMAL = 40f
    const val CINEMA_NORMAL = 33f

    private var sp: SharedPreferences? = null

    /** Lingua dell'app: un codice di [Languages.NAMES], vuoto = quella del telefono. */
    @Volatile var language = ""
    /** Tutorial già visto o saltato: non si apre più da solo. */
    @Volatile var tourDone = false

    @Volatile var curved = true
    /** Schermi oltre a quello centrale, in ordine di aggiunta (nomi di Place separati da virgola). */
    @Volatile var extras = ""
    /** Telefoni senza DeX: ultime app aperte dalla scrivania, e l'accensione in cui si sono attivate le finestre libere. */
    @Volatile var deskRecent = ""
    @Volatile var freeformBoot = -1
    @Volatile var panelDeg = 40f
    /**
     * Campo visivo ORIZZONTALE degli occhiali. Il produttore dà 201" a 6 m = 46° in diagonale, cioè 40,7° in
     * orizzontale. Se è sbagliato lo schermo scivola quando si gira la testa: troppo grande → la segue.
     */
    @Volatile var hfovDeg = 40.7f
    /** Anticipo del movimento: dal disegno allo schermo degli occhiali passano ~38 ms (misurati a 60 Hz). */
    @Volatile var predictionMs = 35f
    @Volatile var flipX = false
    @Volatile var flipUp = false
    @Volatile var invertGyro = false
    @Volatile var phoneFallback = true
    @Volatile var touchSensitivity = 1.6f
    /** Mouse e tastiera veri comandano il desktop negli occhiali, non il telefono. */
    @Volatile var pcInput = true
    @Volatile var mouseSpeed = 1f
    /** Mouse aereo: pixel del desktop per grado di rotazione del telefono (a velocità media). */
    @Volatile var airGain = 30f
    /** Risoluzione del desktop: 1600x900, 1080p, 2K, 4K. Barra, menu e icone di DeX sono in pixel fissi, quindi crescono con meno pixel. */
    const val SIZE_LARGE = 0
    const val SIZE_NORMAL = 1
    const val SIZE_2K = 2
    const val SIZE_4K = 3
    /** Non più «deskSize»: lì è rimasto salvato il 1600x900 che era di serie, e il 2K (2026-12-25) non sarebbe mai arrivato. */
    private const val DESK_KEY = "deskPixels"
    /** Come [deskDpi], vale dal prossimo avvio del desktop. */
    @Volatile var deskSize = SIZE_2K
    /** Densità delle finestre in percentuale: 75, 100, 125 o 150. */
    @Volatile var deskDpi = 100
    /** Joypad sul telefono (ui/JoypadView): mira col giroscopio, 0 = mai, 1 = tenendo LT, 2 = sempre. */
    @Volatile var padGyro = 1
    /** Larghezza della dashboard, in gradi. */
    @Volatile var menuDeg = 30f
    @Volatile var padGyroSpeed = 1f
    /** Mouse aereo: il cursore segue sempre il telefono; se falso, solo col pollice appoggiato. */
    @Volatile var airAlways = true
    /** Nel Cinema il cursore si muove col telefono (true) o col dito sul touchpad (false). */
    @Volatile var cinemaAir = true
    /** Clic con un colpetto sul retro del telefono: 0 = spento, 1 = leggero, 2 = medio, 3 = forte. */
    @Volatile var backTapLevel = 2
    /** Mouse aereo: col pollice appoggiato, un secondo dito fa clic (tenuto = trascina). */
    @Volatile var secondFingerClick = true
    /** Audio di video e app dagli occhiali invece che dalla cassa del telefono. */
    @Volatile var glassesAudio = true
    /** Cinema: il video resta fermo nello spazio invece che davanti agli occhi. */
    @Volatile var cinema3dof = true
    /** Segui la testa: lo schermo segue dolcemente lo sguardo invece di restare fisso. */
    @Volatile var smoothFollow = false
    /** Blocca rollio: mantiene lo schermo sempre orizzontale quando si inclina la testa. */
    @Volatile var lockRoll = false
    /** Profondità dal modello del collo (pose/PositionSource): 0 = spenta, 1 = naturale, 2 = accentuata. */
    @Volatile var neckLevel = 0
    /** Disegno ritardato (render/LateDraw): posa più fresca; spento = come prima, per confrontare. */
    @Volatile var lateDraw = true
    /** Colori del desktop: normali, vivaci (ritocco nello shader) o col collegamento in HDR (render/HdrVeil). */
    @Volatile var colors = 0
    /** Ritocco a occhio dei colori, sopra a [colors]: quello che gli occhiali ne fanno il telefono non lo sa. 0 = com'è, passi da -2 a 2 (saturazione, tinta calda). */
    @Volatile var colorSat = 0
    @Volatile var colorWarm = 0
    /** Un video a schermo intero sul desktop passa da solo nel Cinema. */
    @Volatile var autoCinema = true
    /** I giochi nel Cinema vedono uno schermo da 2560x1440 (i servizi in streaming scelgono la qualità da lì), ridotto agli occhiali. */
    @Volatile var game1440 = true
    /** Densità degli occhiali da rimettere dopo un gioco nel Cinema (0 = di serie, -1 = niente da rimettere). */
    @Volatile var glassesDpi = -1
    /** Stanza attorno al video: 0 = spenta, 1 = luce, 2 = sala con riflesso, 3 = stelle, 4 = la stanza 3D ([ROOM_3D]). */
    @Volatile var ambient = 1
    /** Stanza 3D attorno agli schermi del desktop (render/RoomScene); nel Cinema è [ambient] = 4. */
    @Volatile var vrRoom = false
        private set
    /** Luci della stanza: 0 = quasi spente, 1 = soffuse, 2 = accese. */
    @Volatile var roomLight = 2
    /** Grandezza degli schermi nell'altra modalità: nella stanza servono più piccoli, per vederla attorno. */
    private var otherDeg = 28f

    /** Accende o spegne la stanza; ognuna delle due modalità ricorda la sua grandezza degli schermi. */
    fun room(on: Boolean) {
        if (on == vrRoom) return
        panelDeg = otherDeg.also { otherDeg = panelDeg }
        vrRoom = on
        android.util.Log.i("RayNeoDesk", "salotto ${if (on) "acceso" else "spento"}: schermi da %.0f°".format(panelDeg))
    }

    /** Ci si trova nella stanza, sul desktop o nel Cinema. */
    val inRoom get() = (vrRoom || ambient == ROOM_3D) && (if (inCinema()) ambient == ROOM_3D else vrRoom)

    /** Larghezza dello schermo del Cinema in gradi: più stretta del campo visivo, così attorno si vede la luce. */
    @Volatile var cinemaDeg = CINEMA_NORMAL
    /** 6DoF da seduti con la camera frontale: 0 = spento, 1 = naturale, 2 = accentuato. */
    @Volatile var seatLevel = 0
    /** 6DoF col telefono in mano come trackpad, senza mani (pose/HandSplit); spento = telefono appoggiato. */
    @Volatile var phoneInHand = false
    /** Le mani muovono il puntatore come un mouse; spento = va dove punta il dito (serve l'allineamento). */
    @Volatile var handMouse = true
    /** La testa porta il puntatore, la mano lo ritocca e pizzica (hands/HeadAim); vale solo con [handMouse] e con gli occhiali collegati. Dal 2026-12-29 è il modo
     * di serie, anche per chi aggiorna: per questo la chiave salvata è nuova. */
    @Volatile var headAim = true
    /** Con [headAim]: mira la mano e la testa aiuta, invece del contrario. Chiesto dall'utente il 2026-12-29, di serie anche per chi aggiorna. */
    @Volatile var handFirst = true
    /** Il puntatore segue la mano anche nei pixel della camera ([com.rayneodex.hands.FlowMouse]). */
    @Volatile var handPixels = true
    /** Ferro degli occhiali imparato dalla bussola (pose/North). Non è una scelta di nessuno. La chiave salvata è nuova dal 2026-12-30: quello di prima poteva essere
     * stato imparato vicino a una calamita. */
    @Volatile var northIron: FloatArray? = null
    /** Di quanti gradi alzare gli schermi rispetto a dove si guarda ricentrando. */
    @Volatile var screenHeight = 0f
    /** Col telefono addosso e le mani spente il puntatore va dove si guarda. */
    @Volatile var headPointer = true
    /** Joypad collegato: puntatore con la testa e clic coi pulsanti, mani a riposo ([com.rayneodex.desktop.PadMouse]). */
    @Volatile var padMouse = true
    @Volatile var handGain = 1f
    /** Pizzico tenuto + polso piegato = rotella (hands/WristScroll). */
    @Volatile var wristScroll = true
    @Volatile var wristSpeed = 1f
    /** Scorrere col pugno ([com.rayneodex.hands.FistScroll]): 0 = no, 1 = la pagina segue la mano, 2 = al contrario. */
    @Volatile var fistScroll = 1
    /** Riceve i movimenti del polso da un Apple Watch (hands/WatchLink). */
    @Volatile var watchMotion = false
    /** Corona dell'orologio (hands/CrownZoom): 0 = niente, 1 = girandola in su gli schermi crescono, 2 = il contrario. */
    @Volatile var crownZoom = 1
    /** Mira assistita (desktop/SnapTargets): 0 = spenta, 1 = media, 2 = forte, 3 = morbida. */
    @Volatile var snapLevel = 1
    /** Con «6DoF camminando» al petto si accendono anche le mani. */
    @Volatile var walkHands = true
    /** Sagoma delle mani negli occhiali (render/HandGhost). */
    @Volatile var showHands = true
    /** Dove sta il telefono per mani e 6DoF (hands/CameraSpot); -1 = non ancora scelto. */
    @Volatile var cameraSpot = -1
    /** Video 3D a schermo intero (render/Stereo): 0 = no, 1 = affiancato, 2 = affiancato largo, 3 = sopra/sotto. */
    @Volatile var video3d = 0
    /** 3D dal 2D (render/DepthMap): 0 = no, 1 = morbido, 2 = naturale, 3 = forte. Vale solo con gli occhiali in 3D. */
    @Volatile var depth3d = 2
    /** Dove: 0 = ovunque, 1 = solo con un'app a schermo intero. */
    @Volatile var depthWhere = 0
    /** Montaggio del sensore trovato dal test guidato (righe destra, su, dietro); null = assi manuali. */
    @Volatile var autoMount: FloatArray? = null

    /**
     * Avvicina (> 1) o allontana (< 1) tutti gli schermi insieme. Col 3DoF la distanza vera non si può misurare:
     * ingrandire l'angolo di tutta la fila ha lo stesso effetto di fare un passo avanti.
     */
    fun zoomAll(factor: Float) {
        if (inCinema()) cinemaDeg = (cinemaDeg * factor).coerceIn(PANEL_MIN, PANEL_MAX)
        else panelDeg = (panelDeg * factor).coerceIn(PANEL_MIN, PANEL_MAX)
    }

    private fun inCinema() = Cinema.active && Cinema.onGlasses

    /** Come [zoomAll], ma dice quanto devono essere larghi. */
    fun zoomTo(deg: Float) {
        if (inCinema()) cinemaDeg = deg.coerceIn(PANEL_MIN, PANEL_MAX) else panelDeg = deg.coerceIn(PANEL_MIN, PANEL_MAX)
    }

    /** Larghezza di quello che si sta guardando: gli schermi del desktop o il Cinema. */
    val shownDeg get() = if (inCinema()) cinemaDeg else panelDeg

    /** Per leggere i file dell'app da dove non c'è una schermata. */
    var app: Context? = null
        private set

    fun init(context: Context) {
        if (sp != null) return
        app = context.applicationContext
        val p = context.applicationContext.getSharedPreferences("rayneo", Context.MODE_PRIVATE)
        sp = p
        language = p.getString("language", null).orEmpty().takeIf { it in Languages.NAMES }.orEmpty()
        tourDone = p.getBoolean("tourDone", tourDone)
        curved = p.getBoolean("curved", curved)
        // fino alla v0.1.44 c'era solo il numero: 2 = destra, 3 = destra e sinistra
        deskRecent = p.getString("deskRecent", null) ?: ""
        freeformBoot = p.getInt("freeformBoot", -1)
        extras = p.getString("extras", null) ?: when (p.getInt("screens", 1)) { 1 -> ""; 2 -> "RIGHT"; else -> "RIGHT,LEFT" }
        panelDeg = p.getFloat("panelDeg", panelDeg)
        hfovDeg = p.getFloat("hfovH", hfovDeg)
        predictionMs = p.getFloat("predMs", predictionMs)
        flipX = p.getBoolean("flipX", flipX)
        flipUp = p.getBoolean("flipUp", flipUp)
        invertGyro = p.getBoolean("invertGyro", invertGyro)
        phoneFallback = p.getBoolean("phoneFallback", phoneFallback)
        touchSensitivity = p.getFloat("touchSensitivity", touchSensitivity)
        pcInput = p.getBoolean("pcInput", pcInput)
        mouseSpeed = p.getFloat("mouseSpeed", mouseSpeed).coerceIn(0.2f, 5f)
        airGain = p.getFloat("airGain", airGain)
        menuDeg = p.getFloat("menuDeg", menuDeg).coerceIn(22f, 38f)
        padGyro = p.getInt("padGyro", padGyro).coerceIn(0, 2)
        padGyroSpeed = p.getFloat("padGyroSpeed", padGyroSpeed).coerceIn(0.3f, 4f)
        airAlways = p.getBoolean("airAlways", airAlways)
        deskSize = p.getInt(DESK_KEY, deskSize).coerceIn(SIZE_LARGE, SIZE_4K)
        deskDpi = p.getInt("deskDpi", deskDpi).coerceIn(75, 150)
        cinemaAir = p.getBoolean("cinemaAir", cinemaAir)
        backTapLevel = p.getInt("backTapLevel", backTapLevel)
        secondFingerClick = p.getBoolean("secondFingerClick", secondFingerClick)
        glassesAudio = p.getBoolean("glassesAudio", glassesAudio)
        cinema3dof = p.getBoolean("cinema3dof", cinema3dof)
        smoothFollow = p.getBoolean("smoothFollow", smoothFollow)
        lockRoll = p.getBoolean("lockRoll", lockRoll)
        neckLevel = p.getInt("neckLevel", neckLevel)
        lateDraw = p.getBoolean("lateDraw", lateDraw)
        colors = p.getInt("colors2", colors).coerceIn(0, COLORS_RAW)
        colorSat = p.getInt("colorSat", colorSat).coerceIn(-2, 2)
        colorWarm = p.getInt("colorWarm", colorWarm).coerceIn(-2, 2)
        autoCinema = p.getBoolean("autoCinema", autoCinema)
        game1440 = p.getBoolean("game1440", game1440)
        glassesDpi = p.getInt("glassesDpi", glassesDpi)
        ambient = p.getInt("ambient", ambient).coerceIn(0, ROOM_3D)
        vrRoom = p.getBoolean("vrRoom", vrRoom)
        roomLight = p.getInt("roomLight", roomLight).coerceIn(0, 2)
        otherDeg = p.getFloat("otherDeg", otherDeg)
        cinemaDeg = p.getFloat("cinemaDeg", cinemaDeg)
        // chiave nuova: dal 2026-12-30 si parte in 3DoF (deciso dall'utente), il 6DoF si riaccende solo volendo
        seatLevel = p.getInt("seatLevel2", seatLevel).coerceIn(0, 2)
        handMouse = p.getBoolean("handMouse", handMouse)
        headAim = p.getBoolean("headHand", headAim)
        handFirst = p.getBoolean("handFirst", handFirst)
        handPixels = p.getBoolean("handPixels", handPixels)
        northIron = p.getString("northIron2", null)?.split(' ')?.mapNotNull { it.toFloatOrNull() }?.takeIf { it.size == 3 && it.all { v -> v.isFinite() } }?.toFloatArray()
        screenHeight = p.getFloat("screenHeight", screenHeight).coerceIn(-10f, 15f)
        headPointer = p.getBoolean("headPointer", headPointer)
        padMouse = p.getBoolean("padMouse", padMouse)
        handGain = p.getFloat("handGain", handGain).coerceIn(0.3f, 3f)
        wristScroll = p.getBoolean("wristScroll", wristScroll)
        fistScroll = p.getInt("fistScroll", fistScroll).coerceIn(0, 2)
        wristSpeed = p.getFloat("wristSpeed", wristSpeed).coerceIn(0.3f, 3f)
        watchMotion = p.getBoolean("watchMotion", watchMotion)
        crownZoom = p.getInt("crownZoom", crownZoom).coerceIn(0, 2)
        snapLevel = p.getInt("snapLevel", snapLevel).coerceIn(0, 3)
        walkHands = p.getBoolean("walkHands", walkHands)
        showHands = p.getBoolean("showHands", showHands)
        phoneInHand = p.getBoolean("phoneInHand2", phoneInHand)
        cameraSpot = p.getInt("cameraSpot", cameraSpot).coerceIn(-1, 2)
        depth3d = p.getInt("depth3d", depth3d).coerceIn(0, 3)
        depthWhere = p.getInt("depthWhere", depthWhere).coerceIn(0, 1)
        video3d = p.getInt("video3d", video3d).coerceIn(0, 3)
        autoMount = p.getString("autoMount", null)?.split(',')?.mapNotNull { it.toFloatOrNull() }
            ?.takeIf { it.size == 9 }?.toFloatArray()
    }

    fun save() {
        sp?.edit()
            ?.putString("language", language)
            ?.putBoolean("tourDone", tourDone)
            ?.putBoolean("curved", curved)
            ?.putString("extras", extras)
            ?.putString("deskRecent", deskRecent)
            ?.putInt("freeformBoot", freeformBoot)
            ?.putFloat("panelDeg", panelDeg)
            ?.putInt("cameraSpot", cameraSpot)
            ?.putBoolean("phoneInHand2", phoneInHand)
            ?.putFloat("hfovH", hfovDeg)
            ?.putBoolean("cinema3dof", cinema3dof)
            ?.putFloat("predMs", predictionMs)
            ?.putBoolean("flipX", flipX)
            ?.putBoolean("flipUp", flipUp)
            ?.putBoolean("invertGyro", invertGyro)
            ?.putBoolean("phoneFallback", phoneFallback)
            ?.putFloat("touchSensitivity", touchSensitivity)
            ?.putBoolean("pcInput", pcInput)
            ?.putFloat("mouseSpeed", mouseSpeed)
            ?.putFloat("airGain", airGain)
            ?.putInt("padGyro", padGyro)
            ?.putFloat("menuDeg", menuDeg)
            ?.putFloat("padGyroSpeed", padGyroSpeed)
            ?.putBoolean("airAlways", airAlways)
            ?.putInt(DESK_KEY, deskSize)
            ?.putInt("deskDpi", deskDpi)
            ?.putBoolean("cinemaAir", cinemaAir)
            ?.putInt("backTapLevel", backTapLevel)
            ?.putBoolean("secondFingerClick", secondFingerClick)
            ?.putBoolean("glassesAudio", glassesAudio)
            ?.putBoolean("smoothFollow", smoothFollow)
            ?.putBoolean("lockRoll", lockRoll)
            ?.putInt("neckLevel", neckLevel)
            ?.putBoolean("lateDraw", lateDraw)
            ?.putInt("colors2", colors)
            ?.putInt("colorSat", colorSat)
            ?.putInt("colorWarm", colorWarm)
            ?.putBoolean("autoCinema", autoCinema)
            ?.putInt("glassesDpi", glassesDpi)
            ?.putBoolean("game1440", game1440)
            ?.putInt("ambient", ambient)
            ?.putBoolean("vrRoom", vrRoom)
            ?.putInt("roomLight", roomLight)
            ?.putFloat("otherDeg", otherDeg)
            ?.putFloat("cinemaDeg", cinemaDeg)
            ?.putInt("seatLevel2", seatLevel)
            ?.putBoolean("handMouse", handMouse)
            ?.putBoolean("headHand", headAim)
            ?.putBoolean("handFirst", handFirst)
            ?.putBoolean("handPixels", handPixels)
            ?.putString("northIron2", northIron?.joinToString(" "))
            ?.putFloat("screenHeight", screenHeight)
            ?.putBoolean("headPointer", headPointer)
            ?.putBoolean("padMouse", padMouse)
            ?.putFloat("handGain", handGain)
            ?.putBoolean("wristScroll", wristScroll)
            ?.putFloat("wristSpeed", wristSpeed)
            ?.putInt("fistScroll", fistScroll)
            ?.putBoolean("watchMotion", watchMotion)
            ?.putInt("crownZoom", crownZoom)
            ?.putInt("snapLevel", snapLevel)
            ?.putBoolean("walkHands", walkHands)
            ?.putBoolean("showHands", showHands)
            ?.putInt("video3d", video3d)
            ?.putInt("depth3d", depth3d)
            ?.putInt("depthWhere", depthWhere)
            ?.putString("autoMount", autoMount?.joinToString(","))
            ?.apply()
    }
}
