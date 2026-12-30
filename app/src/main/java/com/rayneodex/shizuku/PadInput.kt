package com.rayneodex.shizuku

import android.system.Os
import android.system.OsConstants
import android.system.StructPollfd
import android.util.Log
import com.rayneodex.IPadListener
import java.io.FileDescriptor
import java.nio.ByteBuffer
import java.nio.ByteOrder

/**
 * Joypad veri letti da /dev/input. Leggere non toglie niente a nessuno; [hold] invece li tiene solo per noi (EVIOCGRAB), e allora fanno da mouse del
 * desktop. Si passa da un modo all'altro soltanto a tasti alzati: preso a metà pressione, Android crederebbe il tasto giù per sempre.
 */
internal class PadInput(private val listener: IPadListener, val devices: List<PadDevice>, layouts: List<String>) {
    @Volatile var hold = false
    @Volatile private var stopped = false
    private val wake = Os.pipe()
    private val readers = devices.mapIndexed { i, d -> Reader(d, PadDecoder(layouts[i], d.axes)) }

    init { readers.forEach { it.start() } }

    val alive get() = !stopped && readers.all { it.isAlive }

    fun stop() {
        stopped = true
        try { Os.close(wake[1]) } catch (_: Throwable) {}
        for (r in readers) if (r !== Thread.currentThread()) r.join(400)
        try { Os.close(wake[0]) } catch (_: Throwable) {}
    }

    private inner class Reader(val dev: PadDevice, val pad: PadDecoder) : Thread("pad-${dev.name}") {
        init { isDaemon = true }

        private var held = false

        private fun open(grab: Boolean): FileDescriptor {
            val f = Os.open(dev.path, OsConstants.O_RDONLY or OsConstants.O_CLOEXEC, 0)
            if (grab) PcInput.grab(f)
            held = grab
            return f
        }

        override fun run() {
            var fd: FileDescriptor? = null
            try {
                fd = open(false)
                val buf = ByteArray(PcInput.EVENT * 64)
                val b = ByteBuffer.wrap(buf).order(ByteOrder.nativeOrder())
                val end = StructPollfd().apply { this.fd = wake[0]; events = OsConstants.POLLIN.toShort() }
                val key = { k: PadKey, down: Boolean -> listener.onKey(k.ordinal, down) }
                while (!stopped) {
                    if (hold != held && pad.idle) {
                        // per lasciarlo non basta un ioctl (Os.ioctlInt non sa passare zero): si chiude e si riapre
                        Os.close(fd)
                        fd = null
                        fd = open(hold)
                        Log.i("RayNeoDesk", "${dev.name}: ${if (held) "comanda il desktop" else "tasti alle app"}")
                    }
                    val poll = StructPollfd().apply { this.fd = fd; events = OsConstants.POLLIN.toShort() }
                    if (Os.poll(arrayOf(poll, end), 200) <= 0) continue
                    if (stopped) break
                    val n = Os.read(fd, buf, 0, buf.size)
                    if (n < PcInput.EVENT) break
                    var moved = false
                    for (i in 0 until n / PcInput.EVENT) {
                        val type = b.getShort(i * PcInput.EVENT + 16).toInt()
                        val code = b.getShort(i * PcInput.EVENT + 18).toInt() and 0xffff
                        val value = b.getInt(i * PcInput.EVENT + 20)
                        if (type == 1 && value != 2) pad.key(code, value == 1, key)
                        else if (type == 3 && pad.axis(code, value, key)) moved = true
                    }
                    if (moved && held) pad.sticks.let { listener.onSticks(it[0], it[1], it[2], it[3]) }
                }
            } catch (t: Throwable) {
                if (!stopped) Log.i("RayNeoDesk", "${dev.name} non si legge più: $t")
            }
            try { fd?.let { Os.close(it) } } catch (_: Throwable) {}
        }
    }
}
