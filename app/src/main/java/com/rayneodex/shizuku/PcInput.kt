package com.rayneodex.shizuku

import android.system.Os
import android.system.OsConstants
import android.system.StructPollfd
import android.util.Log
import com.rayneodex.IPcListener
import java.io.FileDescriptor
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.concurrent.locks.LockSupport

/** Un mouse o una tastiera collegati al telefono, dall'uscita di `getevent -pil`. */
class PcDevice(val path: String, val id: HidId, val mouse: Boolean, val keyboard: Boolean, val extra: Boolean = false, val wide: Int = 0, val tall: Int = 0) {
    val key get() = "$path|${id.vendor}|${id.product}|${id.name}|$mouse|$keyboard|$extra"
    /** Lo stesso, ma solo per quello che serve. */
    fun only(mice: Boolean, keyboards: Boolean) = PcDevice(path, id, mouse && mice, keyboard && keyboards, extra && mice, wide, tall)

    private fun like(o: PcDevice) = id.bus == o.id.bus && id.vendor == o.id.vendor && id.product == o.id.product

    companion object {
        /** Solo USB e Bluetooth: mai i tasti del telefono, mai i dispositivi creati da noi. */
        fun parse(getevent: String): List<PcDevice> {
            val out = ArrayList<PcDevice>()
            for (block in getevent.split("add device ").drop(1)) {
                fun hex(name: String) = Regex("""^\s+$name:?\s+([0-9a-f]{4})\s*$""", RegexOption.MULTILINE).find(block)?.groupValues?.get(1)?.toInt(16) ?: 0
                fun text(name: String) = Regex("""^\s+$name:\s+"(.*)"\s*$""", RegexOption.MULTILINE).find(block)?.groupValues?.get(1) ?: ""
                val path = block.lineSequence().first().substringAfter(": ", "").trim()
                val bus = hex("bus")
                if (path.isEmpty() || (bus != USB && bus != BLUETOOTH) || text("location").startsWith(PORT)) continue
                val words = block.substringAfter("events:", "").split(Regex("""[\s:,]+""")).toHashSet()
                val mouse = "REL_X" in words && "REL_Y" in words && ("BTN_MOUSE" in words || "BTN_LEFT" in words)
                val keyboard = ("KEY_Q" in words && "KEY_M" in words && "KEY_ENTER" in words) || ("KEY_KP1" in words && "KEY_KPENTER" in words)
                fun most(vararg names: String) = names.firstNotNullOfOrNull { Regex("$it\\b.*?\\bmax (\\d+)").find(block)?.groupValues?.get(1)?.toIntOrNull() } ?: 0
                val touch = "ABS_MT_POSITION_X" in words || ("ABS_X" in words && "BTN_TOUCH" in words)
                val extra = !mouse && !keyboard && (touch || "KEY_BACK" in words || "KEY_VOLUMEUP" in words)
                if (mouse || keyboard || extra) out += PcDevice(
                    path, HidId(bus, hex("vendor"), hex("product"), text("name")), mouse, keyboard, extra,
                    if (touch) most("ABS_MT_POSITION_X", "ABS_X") else 0, if (touch) most("ABS_MT_POSITION_Y", "ABS_Y") else 0,
                )
            }
            // gli altri pezzi valgono solo se sono dello stesso anello: cuffie e joypad restano ad Android, e così i tasti
            // multimediali di chi è anche una tastiera
            return out.filter { d -> !d.extra || d.id.vendor != 0 && out.any { it.mouse && it.like(d) } && out.none { it.keyboard && it.like(d) } }
        }

        const val USB = 3
        const val BLUETOOTH = 5
        /** Inizio della «porta» dei nostri dispositivi finti. */
        const val PORT = "realdex-"
        /** Inizio del loro nome: così li riconosce anche l'app. */
        const val OURS = "Real Dex"
    }
}

/**
 * Mouse e tastiera veri. Android li darebbe al telefono: una freccia sullo schermo nero, e il testo perso quando il fuoco ci
 * torna. Qui si leggono da /dev/input tenendoli solo per noi (EVIOCGRAB): il mouse diventa il puntatore del desktop, i tasti
 * passano dalle scorciatoie e poi a una tastiera finta uguale a quella vera (stessa marca e modello, quindi stessa
 * disposizione dei tasti), legata allo schermo in uso. Se l'app muore il file si chiude e tutto torna come prima.
 */
internal class PcInput(private val listener: IPcListener, private val devices: List<PcDevice>, displayId: Int) {
    @Volatile private var stopped = false
    @Volatile private var target = displayId
    @Volatile var game: GameMouse? = null
    private val readers = ArrayList<Reader>()
    /** Chiudendone un capo i lettori in attesa si svegliano subito. */
    private val wake = Os.pipe()
    var mice = 0
        private set
    var keyboards = 0
        private set
    /** Perché le tastiere non sono state prese; vuoto se è tutto a posto. */
    var problem = ""
        private set

    /** Modificatori tenuti giù, per gli eventi del mouse. */
    val meta: Int get() = readers.fold(0) { m, r -> m or (r.keys?.meta ?: 0) }

    @Volatile var gameKeys = false
        set(value) {
            field = value
            for (r in readers) r.keys?.game = value
        }

    init {
        for ((i, d) in devices.withIndex()) try {
            val r = Reader(d, i)
            if (r.keys == null && !d.mouse && !d.extra) { r.close(); continue }
            readers += r
            if (d.mouse) mice++
            if (r.keys != null) keyboards++
        } catch (t: Throwable) {
            problem = "${d.id.name}: ${t.cause ?: t}"
        }
        readers.forEach { it.start() }
    }

    /** Dove si scrive: lo schermo dell'ultimo clic. */
    fun aim(displayId: Int): String {
        if (displayId == target) return "ok"
        target = displayId
        var result = "ok"
        for (r in readers) r.port?.let { val s = DisplayLink.set(it, displayId); if (s != "ok") result = s }
        return result
    }

    /** Vero se è già tutto così: riaprire farebbe perdere i tasti tenuti giù. */
    fun same(l: IPcListener, found: List<PcDevice>) = !stopped && l.asBinder() == listener.asBinder() && problem.isEmpty() &&
        readers.all { it.isAlive } && found.map { it.key } == devices.map { it.key }

    /** Torna quando i dispositivi sono liberi: chiuderli mentre un lettore li aspetta li lasciava occupati, e riaprirli falliva. */
    fun stop() {
        stopped = true
        try { Os.close(wake[1]) } catch (_: Throwable) {}
        for (r in readers) if (r !== Thread.currentThread()) r.join(400)
        readers.forEach { it.close() }
        try { Os.close(wake[0]) } catch (_: Throwable) {}
    }

    private inner class Reader(val dev: PcDevice, index: Int) : Thread("pc-${dev.id.name}") {
        private val fd: FileDescriptor = Os.open(dev.path, OsConstants.O_RDONLY or OsConstants.O_CLOEXEC, 0) // scriverci la shell non può: niente spie dei blocchi
        private val lock = Any()
        private var open = true
        private var relay: Uhid? = null
        private val report = HidKeyboard()
        var port: String? = null
            private set
        var keys: Shortcuts? = null
            private set
        private val ring = if (dev.keyboard) null else RingKeys(dev.wide, dev.tall, object : RingKeys.Out {
            override fun wheel(v: Float, h: Float) { wheel += v; hWheel += h }
            override fun click() { press(0, true); press(0, false) }
            override fun act(a: PcAct) = listener.onAct(a.ordinal)
        })
        private var told = 0

        init {
            isDaemon = true
            if (dev.keyboard) try {
                val p = "${PcDevice.PORT}tasti$index"
                val link = DisplayLink.set(p, target)
                if (link != "ok") throw IllegalStateException(link)
                // stessa marca e modello: Android usa la disposizione dei tasti scelta per quella vera
                relay = Uhid(HidId(dev.id.bus, dev.id.vendor, dev.id.product, "${PcDevice.OURS} ${dev.id.name}"), p, HidKeyboard.DESCRIPTOR)
                port = p
                keys = Shortcuts(::type) { a -> listener.onAct(a.ordinal) }
            } catch (t: Throwable) {
                // senza il legame con lo schermo la tastiera resta di Android: l'app le lascia il fuoco
                problem = "${t.cause ?: t}"
                Log.w("RayNeoDesk", "tastiera ${dev.id.name}: $problem")
            }
            // un dispositivo solo per mouse e tasti, senza poterli scrivere: meglio lasciarlo ad Android
            if (keys != null || !dev.keyboard) grab(fd)
        }

        private fun type(code: Int, down: Boolean) {
            val r = report.key(code, down)
            if (r != null) relay?.send(r) else if (down) Log.i("RayNeoDesk", "tasto $code senza corrispondente")
        }

        fun close() = synchronized(lock) {
            if (!open) return@synchronized
            open = false
            try { Os.close(fd) } catch (_: Throwable) {}
            relay?.close()
            port?.let { DisplayLink.clear(it) }
        }

        private var dx = 0f
        private var dy = 0f
        private var wheel = 0f
        private var hWheel = 0f
        /** Rotella fine: i kernel nuovi mandano sia quella sia gli scatti interi. */
        private var fine = false
        private var sentAt = 0L

        private fun flush() {
            if (dx == 0f && dy == 0f && wheel == 0f && hWheel == 0f) return
            val g = game
            if (g != null) g.move(dx, dy, wheel, hWheel) else listener.onMouse(dx, dy, wheel, hWheel)
            dx = 0f; dy = 0f; wheel = 0f; hWheel = 0f
            sentAt = System.nanoTime()
        }

        override fun run() {
            val buf = ByteArray(EVENT * 64)
            val b = ByteBuffer.wrap(buf).order(ByteOrder.nativeOrder())
            val poll = StructPollfd().apply { fd = this@Reader.fd; events = OsConstants.POLLIN.toShort() }
            val end = StructPollfd().apply { fd = wake[0]; events = OsConstants.POLLIN.toShort() }
            try {
                android.os.Process.setThreadPriority(android.os.Process.THREAD_PRIORITY_URGENT_DISPLAY)
                while (!stopped) {
                    if (Os.poll(arrayOf(poll, end), 1000) <= 0) continue
                    if (stopped) break
                    // un mouse da gioco manda 1000 movimenti al secondo: bastano quelli di ogni 2 ms, sommati
                    val wait = MIN_GAP - (System.nanoTime() - sentAt)
                    if (dev.mouse && wait > 0) LockSupport.parkNanos(wait)
                    val n = synchronized(lock) { if (open) Os.read(fd, buf, 0, buf.size) else 0 }
                    if (n < EVENT) break
                    for (i in 0 until n / EVENT) on(b.getShort(i * EVENT + 16).toInt(), b.getShort(i * EVENT + 18).toInt() and 0xffff, b.getInt(i * EVENT + 20))
                    flush()
                }
            } catch (t: Throwable) {
                if (!stopped) Log.i("RayNeoDesk", "${dev.id.name} non si legge più: $t")
            }
            close()
        }

        private fun on(type: Int, code: Int, value: Int) {
            if (type == EV_REL) when (code) {
                0 -> dx += value
                1 -> dy += value
                WHEEL_FINE -> { fine = true; wheel += value / 120f }
                H_WHEEL_FINE -> { fine = true; hWheel += value / 120f }
                WHEEL -> if (!fine) wheel += value
                H_WHEEL -> if (!fine) hWheel += value
            } else if (type == EV_KEY && value != REPEAT) {
                if (code in BTN_FIRST..BTN_LAST) press(code - BTN_FIRST, value == 1)
                else if (ring == null) keys?.on(code, value == 1)
                // la prima volta che arriva un anello sconosciuto si vuole sapere cosa manda
                else if (!ring.key(code, value == 1) && told < 40) { told++; Log.i("RayNeoDesk", "${dev.id.name}: tasto $code sconosciuto") }
            } else if (type == EV_ABS) ring?.abs(code, value)
            else if (type == 0 && code == 0) ring?.sync()
        }

        private fun press(b: Int, down: Boolean) {
            flush() // il clic deve cadere dove il puntatore è adesso
            val g = game
            if (g != null) g.button(b, down) else listener.onButton(b, down)
        }
    }

    companion object {
        internal const val EVENT = 24 // struct input_event a 64 bit
        private const val EV_KEY = 1
        private const val EV_REL = 2
        private const val EV_ABS = 3
        private const val REPEAT = 2
        private const val H_WHEEL = 6
        private const val WHEEL = 8
        private const val WHEEL_FINE = 11
        private const val H_WHEEL_FINE = 12
        private const val BTN_FIRST = 0x110
        private const val BTN_LAST = 0x116
        private const val MIN_GAP = 2_000_000L
        private const val EVIOCGRAB = 0x40044590

        /**
         * Tiene il dispositivo solo per noi finché [fd] è aperto. Il kernel guarda soltanto se l'argomento è zero, e
         * Os.ioctlInt ne passa uno che non lo è mai: niente codice nativo.
         */
        internal fun grab(fd: FileDescriptor) {
            val two = Os::class.java.methods.firstOrNull { it.name == "ioctlInt" && it.parameterTypes.size == 2 }
            if (two != null) {
                two.invoke(null, fd, EVIOCGRAB)
                return
            }
            val three = Os::class.java.methods.first { it.name == "ioctlInt" && it.parameterTypes.size == 3 }
            three.invoke(null, fd, EVIOCGRAB, three.parameterTypes[2].getConstructor(Int::class.java).newInstance(1))
        }
    }
}

/**
 * Mouse finto per i giochi che «catturano» il puntatore (girare la visuale): a loro Android dà solo i movimenti di un mouse vero, quelli
 * iniettati si perdono. Lo muovono il mouse vero, il touchpad e il telefono in mano.
 */
internal class GameMouse(displayId: Int) {
    private val steps = HidMouse.Steps()
    private val turns = HidMouse.Steps()
    private var buttons = 0
    val link = DisplayLink.set(PORT, displayId)
    private val hid = Uhid(HidId(PcDevice.USB, 0x1209, 0x5244, "${PcDevice.OURS} Mouse"), PORT, HidMouse.DESCRIPTOR)

    @Synchronized
    fun move(dx: Float, dy: Float, wheel: Float, hWheel: Float) {
        steps.add(dx, dy)
        turns.add(hWheel, wheel)
        if (steps.x != 0 || steps.y != 0 || turns.x != 0 || turns.y != 0) hid.send(HidMouse.report(buttons, steps.x, steps.y, turns.y, turns.x))
    }

    /** 0 = sinistro, 1 = destro, 2 = centrale, 3 e 4 = laterali. */
    @Synchronized
    fun button(b: Int, down: Boolean) {
        val bit = 1 shl b
        buttons = if (down) buttons or bit else buttons and bit.inv()
        hid.send(HidMouse.report(buttons, 0, 0, 0, 0))
    }

    fun close() {
        hid.close()
        DisplayLink.clear(PORT)
    }

    private companion object {
        const val PORT = "${PcDevice.PORT}mouse"
    }
}
