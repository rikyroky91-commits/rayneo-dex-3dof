package com.rayneodex.shizuku

import android.content.ComponentName
import android.content.ServiceConnection
import android.content.pm.PackageManager
import android.os.IBinder
import com.rayneodex.BuildConfig
import com.rayneodex.IDesktopService
import com.rayneodex.desktop.DesktopSession
import com.rayneodex.render.GlassesCover
import rikka.shizuku.Shizuku

/** Collegamento dell'app al servizio che gira dentro Shizuku. */
object ShizukuBridge {
    private const val REQUEST_CODE = 4242

    @Volatile var service: IDesktopService? = null
        private set
    @Volatile var status = "Shizuku non controllato"
        private set

    /** Avvisa la schermata quando il servizio è (di nuovo) pronto. */
    @Volatile var onReady: (() -> Unit)? = null

    private var initialized = false
    private var bound = false

    private val args by lazy {
        Shizuku.UserServiceArgs(ComponentName(BuildConfig.APPLICATION_ID, DesktopService::class.java.name))
            .daemon(false)
            .processNameSuffix("desktop")
            .debuggable(BuildConfig.DEBUG)
            .version(BuildConfig.VERSION_CODE)
    }

    private val connection = object : ServiceConnection {
        override fun onServiceConnected(name: ComponentName?, binder: IBinder?) {
            if (binder == null || !binder.pingBinder()) {
                status = "servizio Shizuku non valido"
                return
            }
            val svc = IDesktopService.Stub.asInterface(binder)
            service = svc
            val uid = try { svc.uid } catch (_: Throwable) { -1 }
            status = "collegato (uid $uid${if (uid == 2000) ", shell" else ""})"
            DesktopSession.onServiceReady()
            GlassesCover.onServiceReady()
            onReady?.invoke()
        }

        override fun onServiceDisconnected(name: ComponentName?) {
            service = null
            bound = false
            status = "servizio Shizuku chiuso"
            DesktopSession.onServiceLost()
        }
    }

    fun init() {
        if (initialized) return
        initialized = true
        Shizuku.addBinderReceivedListenerSticky { connect() }
        Shizuku.addBinderDeadListener {
            service = null
            bound = false
            status = "Shizuku si è fermato"
            DesktopSession.onServiceLost()
        }
        Shizuku.addRequestPermissionResultListener { requestCode, grantResult ->
            if (requestCode == REQUEST_CODE) {
                if (grantResult == PackageManager.PERMISSION_GRANTED) connect()
                else status = "permesso Shizuku negato"
            }
        }
    }

    fun connect() {
        if (!Shizuku.pingBinder()) {
            status = "Shizuku non attivo: aprilo e avvialo (debug wireless)"
            return
        }
        if (Shizuku.isPreV11()) {
            status = "Shizuku troppo vecchio: aggiornalo"
            return
        }
        if (Shizuku.checkSelfPermission() != PackageManager.PERMISSION_GRANTED) {
            status = "serve il permesso Shizuku"
            Shizuku.requestPermission(REQUEST_CODE)
            return
        }
        if (service != null) return
        if (!bound) {
            bound = true
            status = "avvio del servizio..."
            try {
                Shizuku.bindUserService(args, connection)
            } catch (t: Throwable) {
                bound = false
                status = "errore Shizuku: $t"
            }
        }
    }

    fun disconnect() {
        if (!bound) return
        try {
            Shizuku.unbindUserService(args, connection, true)
        } catch (_: Throwable) {
        }
        bound = false
        service = null
        status = "scollegato"
    }
}
