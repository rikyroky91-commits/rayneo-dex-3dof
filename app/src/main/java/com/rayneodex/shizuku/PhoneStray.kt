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
}
