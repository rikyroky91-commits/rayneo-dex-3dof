package com.rayneodex.ui

import com.rayneodex.tr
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
import com.rayneodex.Prefs
import com.rayneodex.R
import com.rayneodex.Temps
import com.rayneodex.desktop.Cursor
import com.rayneodex.desktop.DesktopSession
import com.rayneodex.desktop.Place
import com.rayneodex.pose.PoseHub

/** Rimettere la visuale dritta davanti senza passare dall'app: notifica e icona «Ricentra» (anche su DeX). */
object Recenter {
    private const val CHANNEL = "desktop"
    const val ID = 1
    const val RECENTER = "com.rayneodex.RECENTER"
    const val ADD = "com.rayneodex.ADD_SCREEN"
    const val REMOVE = "com.rayneodex.REMOVE_SCREEN"
    private var shown: String? = null

    fun now(from: String) {
        Log.i("RayNeoDesk", "ricentro da $from")
        PoseHub.recenter()
        Cursor.center()
    }

    private val added get() = Place.parse(Prefs.extras)

    /** Aggiunge uno schermo in quel posto; null = il primo libero. */
    fun addScreen(c: Context, place: Place? = null) {
        val now = added
        val p = place ?: Place.EXTRA.firstOrNull { it !in now } ?: return
        if (p !in now) setScreens(c, now + p)
    }

    /** Toglie lo schermo in quel posto; null = l'ultimo aggiunto. */
    fun removeScreen(c: Context, place: Place? = null) {
        val now = added
        setScreens(c, if (place == null) now.dropLast(1) else now - place)
    }

    fun hasScreen(place: Place) = place in added

    private fun setScreens(c: Context, places: List<Place>) {
        Prefs.extras = places.joinToString(",") { it.name }
        Prefs.save()
        DesktopSession.setExtras(places)
        Log.i("RayNeoDesk", "schermi: ${places.size + 1} (${Prefs.extras})")
        if (shown != null) showNotification(c)
    }

    /** Notifica fissa finché il desktop è acceso; senza permesso il sistema la ignora. */
    fun showNotification(c: Context) {
        val temps = Temps.text()
        val key = "$temps|${Prefs.extras}"
        if (key == shown) return
        val first = shown == null
        shown = key
        if (first) DesktopRunService.start(c) // mostra lui la notifica
        c.getSystemService(NotificationManager::class.java).notify(ID, notification(c))
    }

    fun notification(c: Context): Notification {
        val temps = Temps.text()
        val nm = c.getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(
            NotificationChannel(CHANNEL, tr("Desktop acceso", "Desktop running"), NotificationManager.IMPORTANCE_LOW).apply {
                setShowBadge(false)
            },
        )
        fun send(action: String) = PendingIntent.getBroadcast(
            c, 0, Intent(c, RecenterReceiver::class.java).setAction(action),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val tap = send(RECENTER)
        val icon = Icon.createWithResource(c, R.drawable.ic_recenter)
        return Notification.Builder(c, CHANNEL)
                .setSmallIcon(icon)
                .setContentTitle(tr("Ricentra la visuale", "Recenter the view"))
                .setContentText(temps.ifEmpty { tr("Guarda dritto davanti e tocca qui", "Look straight ahead and tap here") })
                .setOnlyAlertOnce(true)
                .setContentIntent(tap)
                .addAction(Notification.Action.Builder(icon, tr("Ricentra", "Recenter"), tap).build())
                .apply {
                    if (added.size < Place.EXTRA.size)
                        addAction(Notification.Action.Builder(icon, tr("＋ Schermo", "＋ Screen"), send(ADD)).build())
                    if (added.isNotEmpty())
                        addAction(Notification.Action.Builder(icon, tr("－ Schermo", "－ Screen"), send(REMOVE)).build())
                }
                .setOngoing(true)
                .setShowWhen(false)
                .setVisibility(Notification.VISIBILITY_PUBLIC)
                .setForegroundServiceBehavior(Notification.FOREGROUND_SERVICE_IMMEDIATE)
                .build()
    }

    fun hideNotification(c: Context) {
        shown = null
        DesktopRunService.stop()
        c.getSystemService(NotificationManager::class.java).cancel(ID)
    }
}

class RecenterReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        Prefs.init(context)
        when (intent.action) {
            Recenter.ADD -> Recenter.addScreen(context)
            Recenter.REMOVE -> Recenter.removeScreen(context)
            else -> Recenter.now("notifica")
        }
    }
}

/** Icona «Ricentra» tra le app: non mostra niente, ricentra e si chiude. Si può fissare nella barra di DeX. */
class RecenterActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        Recenter.now("icona")
        finish()
    }
}
