package com.rayneodex.render

import android.opengl.GLES30
import android.util.Log

/**
 * Quanto ci mette davvero la stanza, nel registro ogni 5 secondi: fotogrammi al secondo, processore, scheda grafica. Tutto sul thread OpenGL che disegna.
 * Chiedere più velocità ad Android (`PerformanceHintManager`) è stato provato e tolto: sull'S26 Plus la scheda grafica restava a 356 MHz (2026-12-29).
 */
internal class FrameMeter {
    private val timed = GLES30.glGetString(GLES30.GL_EXTENSIONS)?.contains("GL_EXT_disjoint_timer_query") == true
    private val queries = IntArray(if (timed) 4 else 0).also { if (it.isNotEmpty()) GLES30.glGenQueries(it.size, it, 0) }
    private val out = IntArray(1)
    private var asked = 0
    private var read = 0
    private var open = false
    private var started = 0L

    private var since = 0L
    private var frames = 0
    private var cpuSum = 0L
    private var gpuSum = 0L
    private var gpuMax = 0L
    private var gpuSeen = 0

    fun begin() {
        started = System.nanoTime()
        open = timed && asked - read < queries.size
        if (open) GLES30.glBeginQuery(TIME_ELAPSED, queries[asked % queries.size])
    }

    fun end() {
        if (open) { GLES30.glEndQuery(TIME_ELAPSED); asked++; open = false }
        cpuSum += System.nanoTime() - started
        frames++
        while (read < asked) {
            val q = queries[read % queries.size]
            GLES30.glGetQueryObjectuiv(q, GLES30.GL_QUERY_RESULT_AVAILABLE, out, 0)
            if (out[0] == 0) break
            GLES30.glGetQueryObjectuiv(q, GLES30.GL_QUERY_RESULT, out, 0)
            val gpu = out[0].toLong() and 0xFFFFFFFFL
            gpuSum += gpu; gpuSeen++; gpuMax = maxOf(gpuMax, gpu)
            read++
        }
        if (since == 0L) since = started
        val t = started - since
        if (t < EVERY) return
        fun ms(ns: Long) = "%.1f".format(java.util.Locale.ROOT, ns / 1e6)
        val card = if (gpuSeen > 0) "${ms(gpuSum / gpuSeen)} ms (massimo ${ms(gpuMax)})" else "non misurabile"
        Log.i("RayNeoDesk", "stanza: ${"%.1f".format(java.util.Locale.ROOT, (frames - 1) * 1e9 / t)} al secondo, processore ${ms(cpuSum / frames)} ms, grafica $card")
        since = started; frames = 1; cpuSum = 0; gpuSum = 0; gpuMax = 0; gpuSeen = 0
    }

    /** Solo a contesto OpenGL vivo; se è già sparito, le misure sono sparite con lui. */
    fun free() {
        if (queries.isNotEmpty()) GLES30.glDeleteQueries(queries.size, queries, 0)
    }

    private companion object {
        const val TIME_ELAPSED = 0x88BF // GL_TIME_ELAPSED_EXT
        const val EVERY = 5_000_000_000L
    }
}
