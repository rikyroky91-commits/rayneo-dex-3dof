package com.rayneodex.ui

import android.os.Build
import com.rayneodex.tr

/**
 * Che telefono è. Sui Samsung il desktop è il vero DeX e tutto resta com'è sempre stato: ogni differenza per gli altri telefoni
 * (desktop dell'app, riduzione a icona, impostazioni delle finestre) passa da [dex] e lì non si attiva mai.
 */
object Phone {
    fun isDex(maker: String?) = maker.equals("samsung", ignoreCase = true)

    val dex = isDex(Build.MANUFACTURER)

    fun pitch() = if (dex) tr("Samsung DeX su grandi schermi fermi nello spazio, comandati dal telefono.", "Samsung DeX on big screens fixed in space, controlled from your phone.")
        else tr("Un desktop su grandi schermi fermi nello spazio, comandati dal telefono.", "A desktop on big screens fixed in space, controlled from your phone.")
}
