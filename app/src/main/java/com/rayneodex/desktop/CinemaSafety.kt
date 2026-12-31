package com.rayneodex.desktop

import android.content.ComponentName
import android.content.Context
import android.content.pm.ActivityInfo
import android.content.res.Configuration
import android.view.Display
import kotlin.math.abs

/**
 * Controlla se spostare un'app dal desktop virtuale allo schermo fisico degli occhiali farebbe riavviare la sua
 * attività da Android (`wm_relaunch`), perdendo uno streaming o una partita (es. CloudGear su `fontScale`/`screenLayout`).
 * Logica pura separata dalle API di sistema per essere coperta da test unitari.
 */
object CinemaSafety {
    private val PERMISSION_PKGS = setOf(
        "com.google.android.permissioncontroller",
        "com.android.permissioncontroller",
        "com.android.packageinstaller",
        "com.google.android.packageinstaller",
        "com.samsung.android.permissioncontroller",
    )

    /** Vero se davanti c'è una finestra di permesso o il sistema ha nascosto le barre sovrapposte. */
    fun isPermissionDialog(topPkg: String?, concealed: Boolean): Boolean =
        concealed || (topPkg != null && topPkg in PERMISSION_PKGS)

    /**
     * Bit di [ActivityInfo.configChanges] che cambieranno spostando il task dal display desktop agli occhiali.
     * [sizeMatched] = true se [GlassesSize.match] pareggerà larghezza, altezza e densità prima dello spostamento.
     */
    fun neededChanges(
        deskFontScale: Float,
        glassesFontScale: Float,
        deskDpi: Int,
        glassesDpi: Int,
        deskW: Int,
        deskH: Int,
        glassesW: Int,
        glassesH: Int,
        deskScreenLayout: Int,
        glassesScreenLayout: Int,
        deskColorMode: Int,
        glassesColorMode: Int,
        sizeMatched: Boolean,
    ): Int {
        var mask = 0
        if (abs(deskFontScale - glassesFontScale) > 0.005f) mask = mask or ActivityInfo.CONFIG_FONT_SCALE
        if (!sizeMatched && deskDpi != glassesDpi) mask = mask or ActivityInfo.CONFIG_DENSITY
        if (!sizeMatched && (deskW != glassesW || deskH != glassesH)) {
            mask = mask or ActivityInfo.CONFIG_SCREEN_SIZE or ActivityInfo.CONFIG_SMALLEST_SCREEN_SIZE
        }
        if ((deskScreenLayout and Configuration.SCREENLAYOUT_SIZE_MASK) != (glassesScreenLayout and Configuration.SCREENLAYOUT_SIZE_MASK) ||
            (deskScreenLayout and Configuration.SCREENLAYOUT_LONG_MASK) != (glassesScreenLayout and Configuration.SCREENLAYOUT_LONG_MASK)
        ) {
            mask = mask or ActivityInfo.CONFIG_SCREEN_LAYOUT
        }
        if (deskColorMode != glassesColorMode) mask = mask or ActivityInfo.CONFIG_COLOR_MODE
        return mask
    }

    /** Bit di [needed] che l'attività NON dichiara di gestire da sola: se diverso da 0 Android la riavvia. */
    fun missingChanges(declaredConfigChanges: Int, needed: Int): Int = needed and declaredConfigChanges.inv()

    /** Descrizione leggibile della maschera per il registro. */
    fun describe(mask: Int): String {
        if (mask == 0) return "nessuno"
        val parts = ArrayList<String>()
        if (mask and ActivityInfo.CONFIG_FONT_SCALE != 0) parts += "fontScale"
        if (mask and ActivityInfo.CONFIG_DENSITY != 0) parts += "density"
        if (mask and ActivityInfo.CONFIG_SCREEN_SIZE != 0) parts += "screenSize"
        if (mask and ActivityInfo.CONFIG_SMALLEST_SCREEN_SIZE != 0) parts += "smallestScreenSize"
        if (mask and ActivityInfo.CONFIG_SCREEN_LAYOUT != 0) parts += "screenLayout"
        if (mask and ActivityInfo.CONFIG_COLOR_MODE != 0) parts += "colorMode"
        return parts.joinToString(", ").ifEmpty { "0x${mask.toString(16)}" }
    }

    /**
     * Valuta sul dispositivo reale se l'attività [topComponent] (o quella di avvio di [pkg]) regge lo spostamento
     * da [deskDisplay] a [glassesDisplay]. Ritorna la maschera dei cambi mancanti (0 = sicuro spostare).
     */
    fun checkMove(
        context: Context,
        pkg: String,
        topComponent: String,
        deskDisplay: Display?,
        glassesDisplay: Display,
        sizeMatched: Boolean,
    ): Int {
        if (deskDisplay == null) return 0
        val pm = context.packageManager
        val cn = ComponentName.unflattenFromString(topComponent)
            ?: pm.getLaunchIntentForPackage(pkg)?.component
            ?: return 0
        val declared = try {
            pm.getActivityInfo(cn, 0).configChanges
        } catch (_: Throwable) {
            return 0
        }
        val deskCfg = context.createDisplayContext(deskDisplay).resources.configuration
        val glassCfg = context.createDisplayContext(glassesDisplay).resources.configuration
        val needed = neededChanges(
            deskFontScale = deskCfg.fontScale,
            glassesFontScale = glassCfg.fontScale,
            deskDpi = deskCfg.densityDpi,
            glassesDpi = glassCfg.densityDpi,
            deskW = deskCfg.screenWidthDp,
            deskH = deskCfg.screenHeightDp,
            glassesW = glassCfg.screenWidthDp,
            glassesH = glassCfg.screenHeightDp,
            deskScreenLayout = deskCfg.screenLayout,
            glassesScreenLayout = glassCfg.screenLayout,
            deskColorMode = deskCfg.colorMode,
            glassesColorMode = glassCfg.colorMode,
            sizeMatched = sizeMatched,
        )
        return missingChanges(declared, needed)
    }
}
