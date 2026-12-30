package com.rayneodex.shizuku

/**
 * L'app finita sul telefono invece che negli occhiali. Certe app (visto il 2026-12-22 con un gioco in streaming), se hanno già una finestra aperta sul
 * telefono, richiamano quella anche quando si aprono dal desktop: negli occhiali non succedeva niente.
 */
internal object PhoneStray {
    class Row(val task: Int, val type: Int, val visible: Boolean, val pkg: String)

    private const val STANDARD = 1
    /** Finestre di conferma e di sistema: restano dove Android le ha messe. */
    private val system = setOf("android", "com.android.systemui", "com.android.permissioncontroller", "com.google.android.permissioncontroller")

    /** [rows] = finestre del telefono, dalla più in alto. La finestra da portare negli occhiali, o null. */
    fun pick(rows: List<Row>, own: Int): Row? {
        val top = rows.firstOrNull { it.visible } ?: return null
        val ok = top.type == STANDARD && top.task != own && top.pkg.isNotEmpty() && top.pkg !in system && !top.pkg.endsWith(".packageinstaller")
        return if (ok) top else null
    }

    /** Com'è fatta l'app davanti in una finestra: pacchetto, utente Linux, e se è rimasta impaginata per lo schermo da cui veniva. */
    class Shape(val pkg: String, val uid: Int, val old: Boolean)

    /**
     * [dump] = `dumpsys activity activities`. Portata negli occhiali, la finestra ha le misure giuste ma Android non fa ripartire le app che non dicono di
     * sapersi adattare («display compat mode»): restano coi caratteri e i riquadri del telefono, 600 punti per pollice invece di 320 (2026-12-30, un gioco
     * in streaming in cui non si riusciva a cliccare niente).
     */
    fun shape(dump: String, task: Int): Shape? {
        val block = dump.split("* Hist ").drop(1).firstOrNull { it.lineSequence().first().trimEnd().endsWith(" t$task}") }?.substringBefore("* Task{") ?: return null
        val pkg = Regex("""packageName=(\S+)""").find(block)?.groupValues?.get(1) ?: return null
        val uid = Regex("""ProcessRecord\{\S+ \d+:\S+/u(\d+)a(\d+)\}""").find(block)?.let { it.groupValues[1].toInt() * 100_000 + 10_000 + it.groupValues[2].toInt() } ?: -1
        return Shape(pkg, uid, "isInDisplayCompatMode=true" in block && "displayChangedWithoutRestart=true" in block)
    }

    /** [dump] = `dumpsys audio`: l'app sta suonando, quindi c'è qualcosa in corso (una partita, un film) che ripartendo si perderebbe. */
    fun playing(dump: String, uid: Int) = dump.lineSequence().any { "state:started" in it && "u/pid:$uid/" in it }
}
