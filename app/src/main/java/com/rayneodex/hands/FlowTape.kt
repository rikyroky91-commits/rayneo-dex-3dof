package com.rayneodex.hands

import android.util.Log
import java.io.BufferedInputStream
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.EOFException
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.nio.ByteBuffer
import java.util.concurrent.ArrayBlockingQueue
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.atomic.AtomicInteger

/**
 * Registrazione per confrontare MediaPipe da sola e col flusso ottico ([FlowLab]): qualche decina di secondi di immagini in bianco e nero della camera, più le
 * letture di MediaPipe con l'ora dello scatto e quella di arrivo. **È l'unico posto in cui l'app salva immagini**: solo durante la prova chiesta da chi la usa, nella
 * memoria privata dell'app, fuori dalle copie di sicurezza, mai mandate da nessuna parte, e si cancellano dalle Impostazioni.
 */
class FlowTape(private val file: File) {
    /** Cosa si sta facendo ([FlowLab.Phase]); -1 = in questo momento non si registra. */
    @Volatile var phase = -1
    val images = AtomicInteger()
    /** Immagini saltate perché la memoria del telefono non stava dietro. */
    val skipped = AtomicInteger()
    @Volatile var failed: String? = null
        private set

    private class Shot(val luma: ByteArray, val phase: Int, val t: Long, val born: Long)
    private class Head(val w: Int, val h: Int, val focal: Float)
    private class Read(val phase: Int, val turn: Int, val t: Long, val born: Long, val px: FloatArray, val world: FloatArray)

    private val queue = LinkedBlockingQueue<Any>()
    private val spare = ArrayBlockingQueue<ByteArray>(POOL)
    private var made = 0
    private var w = 0
    private var h = 0
    private val writer = Thread({ write() }, "prova-flusso").apply { start() }

    /** Dal thread della camera: copia e basta. */
    fun image(y: ByteBuffer, stride: Int, w: Int, h: Int, focal: Float, t: Long, born: Long) {
        val p = phase
        if (p < 0 || failed != null) return
        if (this.w == 0) {
            this.w = w; this.h = h
            queue += Head(w, h, focal)
        }
        if (w != this.w || h != this.h) return
        val b = spare.poll() ?: if (made < POOL) { made++; ByteArray(w * h) } else { skipped.incrementAndGet(); return }
        for (j in 0 until h) {
            y.position(j * stride)
            y.get(b, j * w, w)
        }
        images.incrementAndGet()
        queue += Shot(b, p, t, born)
    }

    /** [turn] = quanto è girata l'immagine in cui stanno i punti [px], rispetto a com'è uscita dalla camera. */
    fun hand(turn: Int, px: FloatArray, world: FloatArray, t: Long, born: Long) {
        val p = phase
        if (p >= 0 && failed == null) queue += Read(p, turn, t, born, px.copyOf(), world.copyOf())
    }

    /** Aspetta che sia tutto scritto: non dal thread della schermata. */
    fun close() {
        phase = -1
        queue += END
        writer.join(20_000)
    }

    private fun write() {
        try {
            DataOutputStream(FileOutputStream(file).buffered(1 shl 16)).use { o ->
                while (true) when (val a = queue.take()) {
                    is Head -> { o.writeInt(MAGIC); o.writeInt(a.w); o.writeInt(a.h); o.writeFloat(a.focal) }
                    is Shot -> {
                        o.writeByte(1); o.writeByte(a.phase); o.writeLong(a.t); o.writeLong(a.born); o.write(a.luma)
                        spare.offer(a.luma)
                    }
                    is Read -> {
                        o.writeByte(2); o.writeByte(a.phase); o.writeLong(a.t); o.writeLong(a.born); o.writeInt(a.turn)
                        a.px.forEach(o::writeFloat); a.world.forEach(o::writeFloat)
                    }
                    else -> return
                }
            }
        } catch (t: Throwable) {
            failed = t.message ?: t.toString()
            Log.w("RayNeoDesk", "prova del flusso: registrazione", t)
        }
    }

    /** Un pezzo della registrazione: immagine ([luma]) o lettura di MediaPipe ([px], già riportata nell'immagine della camera). */
    class Piece(val phase: Int, val t: Long, val born: Long, val luma: ByteArray?, val px: FloatArray?, val world: FloatArray?, val upright: FloatArray?)

    class Player(file: File) : AutoCloseable {
        private val i = DataInputStream(BufferedInputStream(FileInputStream(file), 1 shl 16))
        val w: Int
        val h: Int
        val focal: Float
        private val luma: ByteArray

        init {
            if (i.readInt() != MAGIC) throw java.io.IOException("registrazione non valida")
            w = i.readInt(); h = i.readInt(); focal = i.readFloat()
            if (w !in 128..8192 || h !in 128..8192) throw java.io.IOException("registrazione non valida")
            luma = ByteArray(w * h)
        }

        /** Il prossimo pezzo, o null alla fine (anche se è stata interrotta a metà). [Piece.luma] vale fino alla prossima chiamata. */
        fun next(): Piece? = try {
            val kind = i.read()
            if (kind < 0) null else {
                val p = i.readByte().toInt(); val t = i.readLong(); val born = i.readLong()
                if (kind == 1) { i.readFully(luma); Piece(p, t, born, luma, null, null, null) } else {
                    val turn = i.readInt()
                    val up = FloatArray(42) { i.readFloat() }
                    val world = FloatArray(63) { i.readFloat() }
                    Piece(p, t, born, null, raw(up, turn, w, h), world, up)
                }
            }
        } catch (_: EOFException) { null }

        override fun close() = i.close()
    }

    companion object {
        private const val MAGIC = 0x464C5831
        private const val POOL = 24
        private val END = Any()

        /** Punti dal centro dell'immagine raddrizzata ([Yuv.upright], girata di [turn]) → punti dell'immagine della camera. */
        fun raw(up: FloatArray, turn: Int, w: Int, h: Int) = FloatArray(up.size) {
            val x = up[it and 1.inv()]; val y = up[it or 1]
            if (it % 2 == 0) (when (turn) { 90 -> y; 180 -> -x; 270 -> -y; else -> x }) + w / 2f - 0.5f
            else (when (turn) { 90 -> -x; 180 -> -y; 270 -> x; else -> y }) + h / 2f - 0.5f
        }
    }
}
