package com.rayneodex.hands

import android.content.Context
import android.os.Build
import android.os.PerformanceHintManager
import android.util.Log
import java.io.File

/**
 * Dice ad Android che il calcolo delle mani ha fretta ([PerformanceHintManager]). Senza, i nuclei restavano a un terzo della
 * loro velocità perché il lavoro è a piccoli scatti: 50 ms a immagine (2026-12-22). Va creato prima delle reti: i loro thread
 * sono quelli comparsi dopo.
 */
internal class HandBoost(context: Context) {
    private val manager = context.getSystemService(PerformanceHintManager::class.java)
    private val before = tasks().toSet()
    private var session: PerformanceHintManager.Session? = null
    private var results = 0
    private var closed = false

    @Synchronized
    fun worked(ns: Long) {
        if (closed || manager == null || ns <= 0) return
        // qualche thread nasce solo dopo le prime immagini
        if (++results == 5 || results == 60 || results == 600) gather()
        try { session?.reportActualWorkDuration(ns) } catch (t: Throwable) { Log.w(TAG, "mani, fretta: $t"); session = null }
    }

    private fun gather() {
        val busy = tasks().filter { it !in before }.map { it to ticks(it) }.filter { it.second > 0 }
            .sortedByDescending { it.second }.take(MAX).map { it.first }.toIntArray()
        if (busy.isEmpty()) return
        try {
            val s = session
            if (s != null && Build.VERSION.SDK_INT >= 34) s.setThreads(busy)
            else {
                s?.close()
                session = manager?.createHintSession(busy, TARGET_NS)
            }
            Log.i(TAG, "mani: ${busy.size} thread ${if (session != null) "con la fretta" else "senza fretta (non disponibile)"}")
        } catch (t: Throwable) {
            Log.w(TAG, "mani, fretta: $t")
        }
    }

    @Synchronized
    fun close() {
        closed = true
        try { session?.close() } catch (_: Throwable) {}
        session = null
    }

    private fun tasks() = File("/proc/self/task").list()?.mapNotNull { it.toIntOrNull() } ?: emptyList()

    /** Tempo di processore usato finora dal thread. */
    private fun ticks(tid: Int): Long = try {
        val f = File("/proc/self/task/$tid/stat").readText().substringAfterLast(')').trim().split(' ')
        f[11].toLong() + f[12].toLong()
    } catch (_: Throwable) {
        0L
    }

    private companion object {
        const val TAG = "RayNeoDesk"
        /** Con 14 ms, irraggiungibili, i nuclei stavano sempre al massimo e il telefono si scaldava. */
        const val TARGET_NS = 26_000_000L
        const val MAX = 24
    }
}
