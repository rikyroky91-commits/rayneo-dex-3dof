package com.rayneodex.pose

import android.os.Handler
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

/**
 * Una camminata finta al posto di ARCore, per provare tutta l'app senza telefono né stanza. Tappe «secondi:destra:avanti» in metri, separate
 * da virgole; una tappa che finisce con «b» vuol dire camera coperta fino alla successiva, «r» = ARCore riparte lì con un mondo nuovo.
 * Parte solo da adb: `am broadcast -a com.rayneodex.RECORD --es passi 0:0:0,6:0:0,9:0:1,12:0.6:1`.
 */
class FakePath(text: String) {
    private class Stop(val t: Float, val x: Float, val y: Float, val mark: Char)
    private val stops = text.split(',').map { s ->
        val p = s.trim().split(':')
        require(p.size == 3) { "tappe non valide" }
        val last = p[2].last()
        Stop(p[0].toFloat(), p[1].toFloat(), p[2].trimEnd('b', 'r').toFloat(), if (last.isLetter()) last else ' ')
    }.sortedBy { it.t }

    val end = stops.last().t

    fun blind(t: Float) = stops.lastOrNull { it.t <= t }?.mark == 'b'
    /** Quante volte è ripartito fino a [t]. */
    fun worlds(t: Float) = stops.count { it.mark == 'r' && it.t <= t }

    /** Telefono in piedi al petto: [rot] = telefono → mondo a righe, [pos] in metri, Z in alto; ogni mondo è girato e spostato a modo suo. */
    fun at(t: Float, rot: FloatArray, pos: FloatArray) {
        val i = stops.indexOfLast { it.t <= t }.coerceAtLeast(0)
        val a = stops[i]
        val b = stops.getOrElse(i + 1) { a }
        val u = if (b.t > a.t) ((t - a.t) / (b.t - a.t)).coerceIn(0f, 1f) else 0f
        val s = u * u * (3 - 2 * u)
        val x = a.x + (b.x - a.x) * s
        val y = a.y + (b.y - a.y) * s
        val n = worlds(t)
        val turn = (0.6 + 1.9 * n).toFloat()
        val c = cos(turn); val d = sin(turn)
        // schermo verso il petto, camera posteriore in avanti: X del telefono a destra di chi lo porta, Y in alto, Z verso il petto
        rot[0] = c; rot[1] = 0f; rot[2] = d
        rot[3] = d; rot[4] = 0f; rot[5] = -c
        rot[6] = 0f; rot[7] = 1f; rot[8] = 0f
        pos[0] = x * c - y * d + n * 1.3f
        pos[1] = x * d + y * c - n * 0.7f
        pos[2] = 1.3f + if (a.x != b.x || a.y != b.y) 0.015f * sin(t * 2 * PI.toFloat() / 0.55f) * (4 * u * (1 - u)) else 0f
    }
}

class FakeBody(private val path: FakePath, private val on: Handler, private val listen: ArBody.Listener, private val reborn: () -> Unit) : RoomBody {
    @Volatile private var alive = true

    override fun start() {
        val began = System.nanoTime()
        on.post { if (alive) listen.opened(90, 500f, false) }
        Thread({
            val rot = FloatArray(9); val pos = FloatArray(3)
            var world = 0
            while (alive) {
                val now = System.nanoTime()
                val t = (now - began) / 1e9f
                if (path.worlds(t) != world) { world = path.worlds(t); reborn() }
                if (path.blind(t)) listen.blind("la camera è coperta o vede solo una parete vuota") else {
                    path.at(t.coerceAtMost(path.end), rot, pos)
                    listen.moved(rot, pos, now)
                }
                // si guarda l'orologio, non SystemClock.sleep: nei test il tempo lo porta avanti solo la prova
                while (alive && System.nanoTime() - now < 33_000_000L) Thread.sleep(1)
            }
        }, "camminata-finta").start()
    }

    override fun stop() { alive = false }
}

/** Cosa dire negli occhiali a chi ha addosso il telefono e non lo vede: prima di partire e quando la camera non capisce più. Solo conti. */
class WalkCoach {
    enum class Say { NOTHING, WAIT, MOVE, STILL, LOST, OFF }

    private var began = 0L
    private var lostAt = 0L

    fun reset(now: Long) { began = now; lostAt = 0L; offAt = 0L }

    private var offAt = 0L

    /** [open] = la camera va, [live] = sa dov'è il telefono, [placed] = il centro è già stato preso. */
    fun say(now: Long, open: Boolean, live: Boolean, placed: Boolean): Say {
        if (open) offAt = 0L else {
            if (offAt == 0L) offAt = now
            return if (now - offAt in 6_000_000_000L..16_000_000_000L) Say.OFF else Say.WAIT
        }
        if (!placed) return when {
            live -> Say.STILL
            now - began < 3_000_000_000L -> Say.WAIT
            else -> Say.MOVE
        }
        if (live) { lostAt = 0L; return Say.NOTHING }
        if (lostAt == 0L) lostAt = now
        // un attimo capita di continuo; e dopo un po' il messaggio darebbe solo fastidio a chi guarda lo schermo
        return if (now - lostAt in 4_000_000_000L..12_000_000_000L) Say.LOST else Say.NOTHING
    }
}
