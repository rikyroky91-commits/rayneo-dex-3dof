package com.rayneodex

import android.content.Context
import android.os.PowerManager
import android.util.Log

/**
 * Telefono caldo: Android rallenta i processori (visti a 1,3-1,5 GHz invece di 2,8-3,8 con la superficie a 44°, 2026-12-22) e
 * mani, 3DoF e 6DoF peggiorano piano piano tutti insieme. Appena succede si fa meno lavoro, prima che manchi a tutti.
 */
object Heat {
    /** Android sta già rallentando. */
    @Volatile var hot = false
        private set
    private var started = false

    @Synchronized
    fun start(context: Context) {
        if (started) return
        val pm = context.applicationContext.getSystemService(PowerManager::class.java) ?: return
        started = true
        pm.addThermalStatusListener { s ->
            hot = s >= PowerManager.THERMAL_STATUS_MODERATE
            Log.i("RayNeoDesk", "calore: livello $s${if (hot) ", mani e camera a 30 al secondo" else ""}")
        }
    }
}
