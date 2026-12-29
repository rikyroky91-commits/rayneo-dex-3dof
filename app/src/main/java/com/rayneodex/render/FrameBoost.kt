package com.rayneodex.render

import android.content.Context
import android.opengl.GLES30
import android.os.Build
import android.os.PerformanceHintManager
import android.os.Process
import android.os.WorkDuration
import android.util.Log

/**
 * Dice ad Android entro quando il disegno della stanza dev'essere pronto, e quanto ci ha messo davvero ([PerformanceHintManager]). Senza, sull'S26 Plus
 * la scheda grafica restava a 356 MHz su 980 e i fotogrammi arrivavano tardi (2026-12-29). Solo a stanza accesa: più velocità è più calore.
 * Tutto sul thread OpenGL che disegna.
 */
internal class FrameBoost(context: Context, refreshHz: Float) {
    /** Non tutto il fotogramma: il resto serve al compositore e a chi legge la posa della testa più tardi possibile ([LateDraw]). */
    private val target = (1e9 / refreshHz.coerceIn(24f, 240f) * SHARE).toLong()
    private var session: PerformanceHintManager.Session? = try {
        context.getSystemService(PerformanceHintManager::class.java)?.createHintSession(intArrayOf(Process.myTid()), target)
    } catch (t: Throwable) { Log.w(TAG, "stanza, fretta: $t"); null }

    private val timed = GLES30.glGetString(GLES30.GL_EXTENSIONS)?.contains("GL_EXT_disjoint_timer_query") == true
    private val queries = IntArray(if (timed) 4 else 0).also { if (it.isNotEmpty()) GLES30.glGenQueries(it.size, it, 0) }
    private val out = IntArray(1)
    private var asked = 0
    private var read = 0
    private var open = false
    private var started = 0L
    private var gpu = 0L

    private var since = 0L
    private var frames = 0
    private var cpuSum = 0L
    private var gpuSum = 0L
    private var gpuMax = 0L

    fun begin() {
        started = System.nanoTime()
        open = timed && asked - read < queries.size
        if (open) GLES30.glBeginQuery(TIME_ELAPSED, queries[asked % queries.size])
    }

    /** [wait] = chi disegna vuole l'immagine finita davvero prima di andare avanti. */
    fun end(wait: Boolean) {
        if (open) { GLES30.glEndQuery(TIME_ELAPSED); asked++; open = false }
        val cpu = System.nanoTime() - started
        if (wait) GLES30.glFinish()
        val total = System.nanoTime() - started
        while (read < asked) {
            val q = queries[read % queries.size]
            GLES30.glGetQueryObjectuiv(q, GLES30.GL_QUERY_RESULT_AVAILABLE, out, 0)
            if (out[0] == 0) break
            GLES30.glGetQueryObjectuiv(q, GLES30.GL_QUERY_RESULT, out, 0)
            gpu = out[0].toLong() and 0xFFFFFFFFL
            read++
        }
        report(cpu, if (wait) total else cpu + gpu)
        note(cpu)
    }

    private fun report(cpu: Long, total: Long) {
        val s = session ?: return
        try {
            if (Build.VERSION.SDK_INT >= 35) s.reportActualWorkDuration(WorkDuration().apply {
                setWorkPeriodStartTimestampNanos(started)
                setActualTotalDurationNanos(total.coerceAtLeast(1))
                setActualCpuDurationNanos(cpu.coerceAtLeast(1))
                setActualGpuDurationNanos(gpu)
            }) else s.reportActualWorkDuration(total.coerceAtLeast(1))
        } catch (t: Throwable) {
            Log.w(TAG, "stanza, fretta: $t")
            session = null
        }
    }

    private fun note(cpu: Long) {
        if (since == 0L) since = started
        frames++; cpuSum += cpu; gpuSum += gpu; gpuMax = maxOf(gpuMax, gpu)
        val t = started - since
        if (t < EVERY) return
        fun ms(ns: Long) = "%.1f".format(java.util.Locale.ROOT, ns / 1e6)
        Log.i(TAG, "stanza: ${"%.1f".format(java.util.Locale.ROOT, (frames - 1) * 1e9 / t)} al secondo, processore ${ms(cpuSum / frames)} ms, grafica ${ms(gpuSum / frames)} ms (massimo ${ms(gpuMax)}), " +
            "obiettivo ${ms(target)}${if (session == null) ", senza fretta" else ""}")
        since = started; frames = 1; cpuSum = 0; gpuSum = 0; gpuMax = 0
    }

    /** Contesto ancora vivo: si restituiscono anche le misure. */
    fun free() {
        if (queries.isNotEmpty()) GLES30.glDeleteQueries(queries.size, queries, 0)
        close()
    }

    /** Le misure OpenGL spariscono col contesto. */
    fun close() {
        try { session?.close() } catch (_: Throwable) {}
        session = null
    }

    private companion object {
        const val TAG = "RayNeoDesk"
        const val TIME_ELAPSED = 0x88BF // GL_TIME_ELAPSED_EXT
        const val SHARE = 0.55
        const val EVERY = 5_000_000_000L
    }
}
