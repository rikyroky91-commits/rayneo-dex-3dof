package com.rayneodex.shizuku

import android.system.Os
import android.system.OsConstants
import android.system.StructPollfd
import java.io.Closeable
import java.io.FileDescriptor
import java.nio.ByteBuffer
import java.nio.ByteOrder

/** Chi è un dispositivo di ingresso: bus, marca, modello e nome, come li dà il kernel. */
class HidId(val bus: Int, val vendor: Int, val product: Int, val name: String)

/**
 * Un dispositivo HID che per Android è vero: tastiera, mouse o joypad collegati a un cavo che non c'è. Gli eventi iniettati
 * perdono l'identità del dispositivo e i giochi li ignorano; questi no. Si scrive su /dev/uhid, che la shell può aprire.
 * [port] è la «porta» a cui risulta attaccato: serve a legarlo a uno schermo ([DisplayLink]).
 */
internal class Uhid(id: HidId, port: String, descriptor: ByteArray) : Closeable {
    private val fd: FileDescriptor = Os.open("/dev/uhid", OsConstants.O_RDWR or OsConstants.O_CLOEXEC, 0)
    @Volatile private var open = true

    init {
        try {
            write(create(id, port, descriptor))
        } catch (t: Throwable) {
            Os.close(fd)
            throw t
        }
        // il kernel mette in coda avvisi (aperto, spie dei blocchi) che non servono: vanno tolti lo stesso
        Thread({ listen() }, "uhid").apply { isDaemon = true }.start()
    }

    @Synchronized
    fun send(report: ByteArray) {
        if (open) write(input(report))
    }

    private fun write(b: ByteArray) {
        Os.write(fd, b, 0, b.size)
    }

    private fun listen() {
        val buf = ByteArray(EVENT_MAX)
        val poll = StructPollfd().apply { fd = this@Uhid.fd; events = OsConstants.POLLIN.toShort() }
        try {
            while (open) {
                if (Os.poll(arrayOf(poll), 1000) <= 0) continue
                synchronized(this) { if (!open || Os.read(fd, buf, 0, buf.size) < 4) return }
            }
        } catch (_: Throwable) {
        }
    }

    @Synchronized
    override fun close() {
        if (!open) return
        open = false
        // chiudendo il file il kernel toglie il dispositivo e rilascia i tasti rimasti giù
        try { Os.close(fd) } catch (_: Throwable) {}
    }

    companion object {
        private const val CREATE2 = 11
        private const val INPUT2 = 12
        private const val EVENT_MAX = 4380

        /** struct uhid_event con uhid_create2_req. */
        fun create(id: HidId, port: String, descriptor: ByteArray): ByteArray {
            val b = ByteBuffer.allocate(280 + descriptor.size).order(ByteOrder.nativeOrder())
            fun text(s: String, max: Int) {
                val t = s.toByteArray()
                var n = minOf(t.size, max - 1)
                // mai a metà di un carattere
                while (n in 1 until t.size && t[n].toInt() and 0xC0 == 0x80) n--
                b.put(t, 0, n)
                b.position(b.position() + max - n)
            }
            b.putInt(CREATE2)
            text(id.name, 128)
            text(port, 64)
            text("", 64)
            b.putShort(descriptor.size.toShort())
            b.putShort(id.bus.toShort())
            b.putInt(id.vendor)
            b.putInt(id.product)
            b.putInt(1) // versione
            b.putInt(0) // paese
            b.put(descriptor)
            return b.array()
        }

        fun input(report: ByteArray): ByteArray {
            val b = ByteBuffer.allocate(6 + report.size).order(ByteOrder.nativeOrder())
            b.putInt(INPUT2)
            b.putShort(report.size.toShort())
            b.put(report)
            return b.array()
        }
    }
}
