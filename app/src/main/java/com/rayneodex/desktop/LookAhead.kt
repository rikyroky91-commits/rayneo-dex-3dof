package com.rayneodex.desktop

import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.util.Log
import com.rayneodex.pose.FaceCamera
import com.rayneodex.pose.PoseHub
import com.rayneodex.tr
import com.rayneodex.usb.GlassesImu
import kotlin.math.abs

/**
 * Ricentro quando si guarda davvero dritto. «Ricentra» sta in fondo al menu, quindi premendolo si guarda in basso: quella direzione diventava il centro e
 * schermi e salotto finivano sotto, fino a vedere il soffitto (6,7 e 9,7 gradi letti il 2026-12-30). Lo stesso accendendo mouse e mani, con gli occhi sul telefono.
 */
object LookAhead {
    /** Decide il momento: solo conti. Angoli in gradi, tempi in ms. [patient] = adesso si sta guardando in basso, bisogna aspettare che la testa si rialzi. */
    class Calm(private val patient: Boolean) {
        private val t = ArrayDeque<Long>()
        private val yaw = ArrayDeque<Float>()
        private val pitch = ArrayDeque<Float>()
        private var from = -1L
        private var low = 0f

        fun ready(ms: Long, y: Float, p: Float): Boolean {
            if (from < 0) { from = ms; low = p }
            low = minOf(low, p)
            t.addLast(ms); yaw.addLast(y); pitch.addLast(p)
            while (ms - t.first() > QUIET_MS) { t.removeFirst(); yaw.removeFirst(); pitch.removeFirst() }
            val past = ms - from
            if (past >= if (patient) 6000 else 2500) return true
            val quiet = past >= QUIET_MS && yaw.max() - yaw.min() < 1.5f && pitch.max() - pitch.min() < 1.5f
            return quiet && (!patient || p - low > 3f || past >= 3000)
        }
    }

    private const val QUIET_MS = 500L
    private val main = Handler(Looper.getMainLooper())
    private var turn = 0

    /** Chiede di guardare dritto, aspetta che la testa sia ferma e ricentra. */
    fun recenter(from: String, patient: Boolean = true, done: () -> Unit = {}) {
        main.post {
            val mine = ++turn
            Log.i("RayNeoDesk", "ricentro da $from")
            if (PoseHub.angles() == null) { PoseHub.recenter(); done(); return@post }
            val calm = Calm(patient)
            val text = tr("Guarda dritto davanti a te", "Look straight ahead")
            main.post(object : Runnable {
                override fun run() {
                    if (mine != turn) return
                    val a = PoseHub.angles()
                    if (a == null || calm.ready(SystemClock.uptimeMillis(), a[0], a[1])) {
                        HoloDesk.note(null)
                        Log.i("RayNeoDesk", "ricentro: sguardo a ${a?.joinToString(" ") { "%.1f".format(it) }}")
                        PoseHub.recenter()
                        done()
                        return
                    }
                    HoloDesk.note(text, 0f)
                    main.postDelayed(this, 50)
                }
            })
        }
    }

    /** Ricentra subito; se poi, entro poco, la testa si rialza e sta ferma, il centro era il telefono: si rifà una volta sola. */
    fun now() {
        val before = GlassesImu.pose.recenters
        PoseHub.recenter()
        main.post {
            val mine = ++turn
            val start = SystemClock.uptimeMillis()
            var since = 0L
            var y = 0f
            var p = 0f
            main.postDelayed(object : Runnable {
                override fun run() {
                    val t = SystemClock.uptimeMillis()
                    val done = GlassesImu.pose.recenters - before
                    if (mine != turn || t - start > 12_000 || done > 1 || FaceCamera.walking) return
                    val a = PoseHub.angles()
                    if (a != null && done == 1) {
                        if (a[1] < 5f || abs(a[0]) > 25f || abs(a[0] - y) > 3f || abs(a[1] - p) > 1.2f) { // di lato di più: può esserci deriva
                            since = t; y = a[0]; p = a[1] }
                        else if (t - since > 1200) {
                            Log.i("RayNeoDesk", "ricentro: testa rialzata di %.1f gradi".format(a[1]))
                            return PoseHub.recenter()
                        }
                    }
                    main.postDelayed(this, 50)
                }
            }, 300)
        }
    }
}
