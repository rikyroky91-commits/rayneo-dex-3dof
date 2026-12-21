package com.rayneodex.ui

import android.app.Activity
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.graphics.drawable.Icon
import android.os.Bundle
import android.util.Log
import com.rayneodex.R
import com.rayneodex.Temps
import com.rayneodex.desktop.Cursor
import com.rayneodex.pose.PoseHub

/** Rimettere la visuale dritta davanti senza passare dall'app: notifica e icona «Ricentra» (anche su DeX). */
object Recenter {
    private const val CHANNEL = "desktop"
    private const val ID = 1
    private var shown: String? = null

    fun now(from: String) {
        Log.i("RayNeoDesk", "ricentro da $from")
        PoseHub.recenter()
        Cursor.center()
    }

    /** Notifica fissa finché il desktop è acceso; senza permesso il sistema la ignora. */
    fun showNotification(c: Context) {
        val temps = Temps.text()
        if (temps == shown) return
        shown = temps
        val nm = c.getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(
            NotificationChannel(CHANNEL, "Desktop acceso", NotificationManager.IMPORTANCE_LOW).apply {
                setShowBadge(false)
            },
        )
        val tap = PendingIntent.getBroadcast(
            c, 0, Intent(c, RecenterReceiver::class.java),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val icon = Icon.createWithResource(c, R.drawable.ic_recenter)
        nm.notify(
            ID,
            Notification.Builder(c, CHANNEL)
                .setSmallIcon(icon)
                .setContentTitle("Ricentra la visuale")
                .setContentText(temps.ifEmpty { "Guarda dritto davanti e tocca qui" })
                .setOnlyAlertOnce(true)
                .setContentIntent(tap)
                .addAction(Notification.Action.Builder(icon, "Ricentra", tap).build())
                .setOngoing(true)
                .setShowWhen(false)
                .setVisibility(Notification.VISIBILITY_PUBLIC)
                .build(),
        )
    }

    fun hideNotification(c: Context) {
        shown = null
        c.getSystemService(NotificationManager::class.java).cancel(ID)
    }
}

class RecenterReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) = Recenter.now("notifica")
}

/** Icona «Ricentra» tra le app: non mostra niente, ricentra e si chiude. Si può fissare nella barra di DeX. */
class RecenterActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        Recenter.now("icona")
        finish()
    }
}
