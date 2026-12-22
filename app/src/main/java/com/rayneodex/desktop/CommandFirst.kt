package com.rayneodex.desktop

import java.util.concurrent.PriorityBlockingQueue
import java.util.concurrent.ThreadPoolExecutor
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicLong

/** Un solo thread, due file: i comandi dell'utente passano davanti alle letture periodiche; dentro ogni fila vale l'ordine di arrivo. */
class CommandFirst(name: String) {
    private class Job(val rank: Int, val turn: Long, val run: Runnable) : Runnable, Comparable<Job> {
        override fun run() = run.run()
        override fun compareTo(other: Job) = if (rank != other.rank) rank.compareTo(other.rank) else turn.compareTo(other.turn)
    }

    private val turns = AtomicLong()
    private val pool = ThreadPoolExecutor(1, 1, 0L, TimeUnit.MILLISECONDS, PriorityBlockingQueue<Runnable>()) { r -> Thread(r, name) }

    fun command(r: Runnable) = pool.execute(Job(0, turns.getAndIncrement(), r))

    fun read(r: Runnable) = pool.execute(Job(1, turns.getAndIncrement(), r))
}
