package com.rayneodex

import java.util.Locale

/**
 * Lingue dell'app. Nel codice ogni testo è scritto in italiano e in inglese; le altre lingue stanno in
 * `resources/lingue/<codice>.txt`, una riga per testo: inglese, tabulazione, traduzione. Un testo nuovo va aggiunto anche lì:
 * `LanguagesTest` controlla che non ne manchi nessuno. Per una lingua nuova bastano il file e una riga in [NAMES].
 */
object Languages {
    /** Codice e nome, scritto nella lingua stessa. */
    val NAMES = linkedMapOf(
        "en" to "English", "it" to "Italiano", "es" to "Español", "fr" to "Français", "de" to "Deutsch", "pt" to "Português (Brasil)",
    )

    private val tables = java.util.concurrent.ConcurrentHashMap<String, Map<String, String>>()

    /** Quella scelta nelle Impostazioni, o quella del telefono; inglese se non c'è. */
    val current: String get() = Prefs.language.ifEmpty { Locale.getDefault().language }.let { if (it in NAMES) it else "en" }

    /** Per la voce del test guidato. */
    val locale: Locale get() = Locale.forLanguageTag(if (current == "pt") "pt-BR" else current)

    fun table(code: String): Map<String, String> = tables.getOrPut(code) {
        // non dagli assets: serve anche prima che ci sia una schermata, e nei test
        val s = Languages::class.java.getResourceAsStream("/lingue/$code.txt") ?: return@getOrPut emptyMap()
        s.bufferedReader().useLines { all ->
            all.filter { '\t' in it }.associate { l -> l.substringBefore('\t').unescape() to l.substringAfter('\t').unescape() }
        }
    }

    private fun String.unescape() = replace("\\n", "\n")

    /**
     * Stati interni che finiscono sullo schermo. Restano in italiano dentro all'app (registro, confronti, rapporti) e si traducono
     * solo mostrandoli, con [shown].
     */
    internal val STATES = mapOf(
        // servizio e associazione
        "non associato" to "not paired",
        "associato" to "paired",
        "attivo" to "on",
        "scrivi il codice nella notifica" to "type the code into the notification",
        "apri a mano Opzioni sviluppatore → Debug wireless" to "open Developer options → Wireless debugging yourself",
        "associazione" to "pairing",
        "associazione non riuscita" to "pairing failed",
        "la finestra del codice non è aperta" to "the window with the code is not open",
        "da associare di nuovo" to "needs pairing again",
        "accendo il debug wireless" to "turning on wireless debugging",
        "accendi il debug wireless (serve il Wi-Fi)" to "turn on wireless debugging (needs Wi-Fi)",
        "mi collego al telefono" to "connecting to the phone",
        "debug wireless non trovato: sei collegato al Wi-Fi?" to "wireless debugging not found: are you on Wi-Fi?",
        "collegamento rifiutato" to "connection refused",
        "avvio il servizio" to "starting the service",
        "il servizio non risponde" to "the service does not answer",
        "Shizuku non controllato" to "Shizuku not checked yet",
        "servizio Shizuku non valido" to "Shizuku service not valid",
        "servizio Shizuku chiuso" to "Shizuku service closed",
        "collegato con Shizuku" to "connected through Shizuku",
        "collegato senza Shizuku" to "connected without Shizuku",
        "servizio chiuso" to "service closed",
        "Shizuku si è fermato" to "Shizuku has stopped",
        "permesso Shizuku negato" to "Shizuku permission denied",
        "non avviato: tocca «Associa» in Avvio, oppure avvia Shizuku" to "not started: tap “Pair” in Startup, or start Shizuku",
        "Shizuku troppo vecchio: aggiornalo" to "Shizuku is too old: update it",
        "serve il permesso Shizuku" to "Shizuku permission needed",
        "avvio del servizio..." to "starting the service...",
        "errore Shizuku" to "Shizuku error",
        "scollegato" to "disconnected",
        // desktop, Cinema, audio
        "fermo" to "stopped",
        "errore" to "error",
        "servizio perso" to "service lost",
        "in attesa di Shizuku" to "waiting for the service",
        "Shizuku non collegato" to "service not connected",
        "spento" to "off",
        "dagli occhiali" to "from the glasses",
        "dal telefono" to "from the phone",
        "dalle cuffie o da un altro dispositivo" to "from headphones or another device",
        // occhiali
        "occhiali non collegati" to "glasses not connected",
        "occhiali fermi" to "glasses stopped",
        "occhiali collegati" to "glasses connected",
        "occhiali scollegati" to "glasses unplugged",
        "occhiali non trovati su USB" to "glasses not found on USB",
        "in attesa del permesso USB" to "waiting for USB permission",
        "permesso USB negato" to "USB permission denied",
        "impossibile aprire gli occhiali, riprovo" to "cannot open the glasses, retrying",
        "endpoint IMU non trovato" to "motion sensor not found",
        "impossibile riservare l'interfaccia USB, riprovo" to "cannot claim the USB interface, retrying",
        "nessun dato dagli occhiali, riapro la connessione" to "no data from the glasses, reopening the connection",
        "in attesa dei dati" to "waiting for data",
        "avvio" to "starting",
        "pronto" to "ready",
        "nessuno (schermo fisso)" to "none (fixed screen)",
        "occhiali" to "glasses",
        "sensori del telefono" to "phone sensors",
        // camera e mani
        "spenta" to "off",
        "spente" to "off",
        "apertura" to "opening",
        "camera accesa" to "camera on",
        "cerco il viso" to "looking for your face",
        "viso visto" to "face found",
        "viso visto (riconoscimento di riserva)" to "face found (backup detection)",
        "viso non visto: gira la camera verso di te" to "face not seen: turn the camera towards you",
        "parte quando indossi il telefono" to "starts once you wear the phone",
        "installa «Google Play Services per AR» dal telefono" to "install “Google Play Services for AR” from the phone",
        "questo telefono non ha ARCore" to "this phone does not support ARCore",
        "controllo ARCore" to "checking ARCore",
        "ARCore si è fermato" to "ARCore has stopped",
        "ti seguo nella stanza" to "following you around the room",
        "guardo la stanza, muoviti un po'" to "looking at the room, move a little",
        "troppo buio per capire dove sei" to "too dark to tell where you are",
        "movimento troppo veloce per la camera" to "moving too fast for the camera",
        "la camera è coperta o vede solo una parete vuota" to "the camera is covered or only sees a blank wall",
        "camera presa da un'altra app" to "camera in use by another app",
        "questa camera non riconosce i visi" to "this camera cannot detect faces",
        "cerco le mani" to "looking for your hands",
        "da allineare" to "to be aligned",
    )
}

/** Testo per chi usa l'app, nella sua lingua: chi manca nei file resta in inglese. */
fun tr(it: String, en: String): String = when (val l = Languages.current) {
    "it" -> it
    "en" -> en
    else -> Languages.table(l)[en] ?: en
}

/** Uno stato interno come lo legge chi usa l'app; «errore: dettaglio» si traduce per pezzi. */
fun shown(s: String): String {
    Languages.STATES[s]?.let { return tr(s, it) }
    val at = s.indexOf(": ")
    return if (at < 0) s else shown(s.substring(0, at)) + ": " + shown(s.substring(at + 2))
}

/** Un valore in mezzo a una frase: minuscolo, tranne in tedesco, dove i nomi vogliono la maiuscola, e per le sigle. */
fun lower(s: String): String = if (Languages.current == "de" || s.startsWith("HDR")) s else s.replaceFirstChar { it.lowercase() }
