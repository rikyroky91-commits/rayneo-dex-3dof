package com.rayneodex.ui

import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import android.util.Log
import com.rayneodex.Prefs

/**
 * Tiene viva l'app finché il desktop è acceso. Senza, aprendo un'altra app sul telefono Android congelava questa dopo
 * pochi secondi: il 3DoF si fermava e agli occhiali restava il DeX normale. La notifica è quella di «Ricentra».
 */
class DesktopRunService : Service() {
    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        Prefs.init(this)
        val n = Recenter.notification(this)
        if (Build.VERSION.SDK_INT >= 34) startForeground(Recenter.ID, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE)
        else startForeground(Recenter.ID, n)
        live = this
        // desktop spento prima che il servizio partisse: va comunque mostrato un attimo, poi si chiude
        if (!wanted) stopSelf()
        return START_NOT_STICKY
    }

    override fun onDestroy() {
        if (live === this) live = null
        super.onDestroy()
    }

    companion object {
        private var live: DesktopRunService? = null
        private var wanted = false

        // tutto sul thread dell'interfaccia
        fun start(c: Context) = try {
            wanted = true
            c.startForegroundService(Intent(c, DesktopRunService::class.java))
            Unit
        } catch (t: Throwable) {
            Log.w("RayNeoDesk", "servizio in primo piano: $t")
            Unit
        }

        fun stop() {
            wanted = false
            live?.stopSelf()
        }
    }
}
