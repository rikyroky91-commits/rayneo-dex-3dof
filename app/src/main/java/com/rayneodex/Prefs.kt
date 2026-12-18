package com.rayneodex

import android.content.Context
import android.content.SharedPreferences

/** Impostazioni salvate; i valori sono letti di continuo dal renderer, quindi stanno in campi volatili. */
object Prefs {
    private var sp: SharedPreferences? = null

    @Volatile var curved = true
    @Volatile var panelDeg = 40f
    @Volatile var hfovDeg = 46f
    @Volatile var predictionMs = 12f
    @Volatile var flipX = false
    @Volatile var flipUp = false
    @Volatile var invertGyro = false
    @Volatile var phoneFallback = true
    @Volatile var touchSensitivity = 1.6f

    fun init(context: Context) {
        if (sp != null) return
        val p = context.applicationContext.getSharedPreferences("rayneo", Context.MODE_PRIVATE)
        sp = p
        curved = p.getBoolean("curved", curved)
        panelDeg = p.getFloat("panelDeg", panelDeg)
        hfovDeg = p.getFloat("hfovDeg", hfovDeg)
        predictionMs = p.getFloat("predictionMs", predictionMs)
        flipX = p.getBoolean("flipX", flipX)
        flipUp = p.getBoolean("flipUp", flipUp)
        invertGyro = p.getBoolean("invertGyro", invertGyro)
        phoneFallback = p.getBoolean("phoneFallback", phoneFallback)
        touchSensitivity = p.getFloat("touchSensitivity", touchSensitivity)
    }

    fun save() {
        sp?.edit()
            ?.putBoolean("curved", curved)
            ?.putFloat("panelDeg", panelDeg)
            ?.putFloat("hfovDeg", hfovDeg)
            ?.putFloat("predictionMs", predictionMs)
            ?.putBoolean("flipX", flipX)
            ?.putBoolean("flipUp", flipUp)
            ?.putBoolean("invertGyro", invertGyro)
            ?.putBoolean("phoneFallback", phoneFallback)
            ?.putFloat("touchSensitivity", touchSensitivity)
            ?.apply()
    }
}
