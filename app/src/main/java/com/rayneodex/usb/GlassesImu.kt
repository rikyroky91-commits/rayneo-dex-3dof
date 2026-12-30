package com.rayneodex.usb

import android.content.Context
import android.hardware.usb.UsbConstants
import android.hardware.usb.UsbDevice
import android.hardware.usb.UsbDeviceConnection
import android.hardware.usb.UsbEndpoint
import android.hardware.usb.UsbInterface
import android.hardware.usb.UsbManager
import android.hardware.usb.UsbRequest
import android.os.Process
import android.util.Log
import com.rayneodex.pose.DeviceClock
import com.rayneodex.pose.HeadPose
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.concurrent.TimeoutException

/**
 * Lettura dell'IMU dei RayNeo Air 4 Pro via USB HID (senza root).
 * Protocollo: comando 66 01 (avvio / polling) e 66 02 (stop) con SET_REPORT; pacchetti da 64 byte
 * con intestazione 99 65 e 7 float little-endian dall'offset 4:
 * accelerometro X,Y,Z (m/s²), giroscopio X,Y,Z (gradi/s), temperatura (°C).
 *
 * Usa trasferimento interrupt nativo (UsbRequest) con ripiego su bulkTransfer, e riconosce da solo
 * se il firmware invia i dati in streaming continuo oppure richiede il comando 66 01 a ogni campione.
 * Con gli XREAL cambiano solo comandi e pacchetti ([XrealImu]); lettura, orologio e posa sono gli stessi.
 */
object GlassesImu {
    /** Occhiali dell'ultima connessione. */
    @Volatile var model = GlassesModel.RAYNEO_AIR_4_PRO
        private set

    val pose = HeadPose()
    val clock = DeviceClock()

    @Volatile var status = "occhiali non collegati"
    @Volatile var transportMode = "-"
    @Volatile var rateHz = 0f
    @Volatile var temperature = 0f
    @Volatile var packets = 0L
    /** Quando è partita l'ultima connessione (System.nanoTime). */
    @Volatile var startedAt = 0L
        private set

    /** Campioni grezzi per il test guidato (acc m/s², giro gradi/s, t ns); chiamato dal thread USB. */
    @Volatile var probe: ((Float, Float, Float, Float, Float, Float, Long) -> Unit)? = null
    @Volatile private var lastPacketNanos = 0L
    @Volatile private var running = false
    @Volatile private var thread: Thread? = null
    private const val TAG = "RayNeoDesk"
    private const val RAW = 8

    fun isRunning() = running
    fun isStreaming() = running && lastPacketNanos != 0L && System.nanoTime() - lastPacketNanos < 500_000_000L

    fun find(um: UsbManager): UsbDevice? =
        um.deviceList.values.firstOrNull { GlassesModel.of(it) != null }

    @Synchronized
    fun start(context: Context, device: UsbDevice) {
        if (running) return
        running = true
        model = GlassesModel.of(device) ?: GlassesModel.RAYNEO_AIR_4_PRO
        temperature = 0f
        lastPacketNanos = 0L
        startedAt = System.nanoTime()
        rateHz = 0f
        transportMode = "-"
        pose.recalibrate()
        clock.reset()
        val app = context.applicationContext
        val t = Thread({ loop(app, device) }, "rayneo-imu")
        thread = t
        t.start()
    }

    @Synchronized
    fun stop() {
        running = false
        thread?.join(800)
        thread = null
        lastPacketNanos = 0L
        rateHz = 0f
        transportMode = "-"
        status = "occhiali fermi"
    }

    /** Registrazione dei campioni grezzi per la messa a punto (vedi MainActivity.recordReceiver). */
    private class Recorder(val file: File, val max: Int) {
        val t = LongArray(max)
        val v = FloatArray(max * 6)
        val raw = IntArray(max * RAW)
        @Volatile var n = 0
    }
    @Volatile private var recorder: Recorder? = null

    fun record(file: File, seconds: Int) {
        recorder = Recorder(file, seconds.coerceIn(1, 180) * 520)
        Log.i(TAG, "registro $seconds s in $file")
    }

    private fun recordSample(ax: Float, ay: Float, az: Float, gx: Float, gy: Float, gz: Float, t: Long, raw: ByteBuffer) {
        val r = recorder ?: return
        val i = r.n
        r.t[i] = t
        val k = i * 6
        r.v[k] = ax; r.v[k + 1] = ay; r.v[k + 2] = az
        r.v[k + 3] = gx; r.v[k + 4] = gy; r.v[k + 5] = gz
        // il resto del pacchetto com'è: serve a capire il contatore degli occhiali
        for (j in 0 until RAW) r.raw[i * RAW + j] = if (raw.limit() >= 36 + j * 4) raw.getInt(32 + j * 4) else 0
        r.n = i + 1
        if (r.n < r.max) return
        recorder = null
        Thread {
            try {
                r.file.bufferedWriter().use { w ->
                    for (j in 0 until r.max) {
                        w.write(r.t[j].toString())
                        for (c in 0 until 6) { w.write(","); w.write(r.v[j * 6 + c].toString()) }
                        for (c in 0 until RAW) { w.write(","); w.write(Integer.toHexString(r.raw[j * RAW + c])) }
                        w.write("\n")
                    }
                }
                Log.i(TAG, "registrazione finita: ${r.max} campioni")
            } catch (t: Throwable) {
                Log.w(TAG, "registrazione", t)
            }
        }.start()
    }

    private fun alive() = running && Thread.currentThread() === thread

    /** Fine del thread per un errore: MainActivity vede che non gira più e riprova ogni secondo. */
    private fun fail(message: String) {
        Log.w(TAG, "IMU: $message")
        if (Thread.currentThread() === thread) {
            status = message
            running = false
        }
    }

    private fun loop(context: Context, device: UsbDevice) {
        try {
            // davanti a tutti: se aspetta un nucleo libero gli occhiali buttano campioni, e con loro un pezzo di movimento
            Process.setThreadPriority(Process.THREAD_PRIORITY_URGENT_AUDIO)
        } catch (_: Throwable) {
        }
        val um = context.getSystemService(UsbManager::class.java)
        val conn = try {
            um.openDevice(device)
        } catch (t: Throwable) {
            Log.w(TAG, "openDevice", t)
            null
        }
        if (conn == null) {
            fail("impossibile aprire gli occhiali, riprovo")
            return
        }
        val xreal = model.xreal
        var iface: UsbInterface? = null
        var ep: UsbEndpoint? = null
        loop@ for (i in 0 until device.interfaceCount) {
            val itf = device.getInterface(i)
            if (xreal && itf.id != model.imu) continue
            for (e in 0 until itf.endpointCount) {
                val endpoint = itf.getEndpoint(e)
                val isIntIn = endpoint.type == UsbConstants.USB_ENDPOINT_XFER_INT &&
                    endpoint.direction == UsbConstants.USB_DIR_IN
                if ((xreal || endpoint.address == 0x81) && isIntIn) {
                    iface = itf; ep = endpoint; break@loop
                }
                if (ep == null && isIntIn && itf.interfaceClass == UsbConstants.USB_CLASS_HID) {
                    iface = itf; ep = endpoint
                }
            }
        }
        if (iface == null || ep == null) {
            conn.close()
            fail("endpoint IMU non trovato")
            return
        }
        // Appena collegati gli occhiali la connessione può fallire (visto il 2026-12-21): qualche tentativo.
        var claimed = false
        for (attempt in 1..5) {
            if (!alive()) break
            claimed = conn.claimInterface(iface, true)
            if (claimed) break
            Log.w(TAG, "IMU: claimInterface fallita, tentativo $attempt")
            Thread.sleep(200)
        }
        if (!claimed) {
            conn.close()
            fail("impossibile riservare l'interfaccia USB, riprovo")
            return
        }

        val face: UsbInterface = iface
        val input: UsbEndpoint = ep
        // Prima delle UsbRequest: la taratura si legge a domanda e risposta.
        val out = (0 until face.endpointCount).map { face.getEndpoint(it) }.firstOrNull { it.direction == UsbConstants.USB_DIR_OUT }
        val xrealBias = if (!xreal) FloatArray(3) else
            XrealImu.begin({ xrealSend(conn, out, face.id, it) }, { b -> if (alive()) conn.bulkTransfer(input, b, b.size, 250) else -1 })
        if (xreal) Log.i(TAG, "${model.label}: errore di fabbrica del giroscopio ${xrealBias.joinToString(" ")} gradi/s")
        val sample = XrealImu.Sample()

        // Trasferimento interrupt nativo con UsbRequest; ripiego su bulkTransfer se non supportato.
        // Tante richieste in coda insieme: con una sola, ogni ritardo del thread era un campione perso (da 495 a 465 al
        // secondo con le mani accese e il telefono caldo, 2026-12-22).
        reqBroken = false
        slots = List(if (xreal) QUEUE * 2 else QUEUE) { Slot(UsbRequest(), ByteBuffer.allocateDirect(64).order(ByteOrder.LITTLE_ENDIAN)) }
            .filter { s -> s.req.initialize(conn, ep).also { ok -> if (!ok) try { s.req.close() } catch (_: Throwable) {} } }

        val bulkBuf = ByteArray(64)
        val bulkBb = ByteBuffer.wrap(bulkBuf).order(ByteOrder.LITTLE_ENDIAN)

        var index = face.id
        var pollEachFrame = false
        var modeDetected = xreal // trasmettono sempre da soli
        var gotFirst = false
        var misses = 0
        var lastEnable = 0L
        var count = 0
        var rateStart = System.nanoTime()

        fun enable() = if (xreal) (if (xrealSend(conn, out, face.id, XrealImu.command(XrealImu.STREAM, 1))) 64 else -1)
            else sendCommand(conn, index, 0x01)
        val sent = if (xreal) 64 else enable()
        if (xreal) transportMode = if (native()) "streaming (interrupt)" else "streaming (bulk)"
        Log.i(TAG, "IMU: interfaccia ${face.id}, comando di avvio $sent")
        val opened = System.nanoTime()
        var stalled = false
        lastEnable = opened
        status = "in attesa dei dati IMU (interfaccia ${face.id})"

        while (alive()) {
            if (pollEachFrame) enable()

            val timeoutMs = when {
                gotFirst && !modeDetected -> 100 // arriva un secondo pacchetto da solo?
                pollEachFrame -> 100
                else -> 150
            }

            val bb = readPacket(conn, ep, bulkBuf, bulkBb, timeoutMs)
            val now = System.nanoTime()

            val good = bb != null && if (xreal) XrealImu.parse(bb, xrealBias, sample)
                else bb.get(0) == 0x99.toByte() && bb.get(1) == 0x65.toByte()
            if (bb != null && good) {
                if (!gotFirst) {
                    gotFirst = true
                    Log.i(TAG, "IMU: primi dati dopo ${(now - opened) / 1_000_000} ms")
                } else if (!modeDetected) {
                    modeDetected = true
                    pollEachFrame = false
                    transportMode = if (native()) "streaming (interrupt)" else "streaming (bulk)"
                }
                lastPacketNanos = now
                packets++
                count++
                if (!xreal) for (i in 0..2) {
                    sample.acc[i] = bb.getFloat(4 + i * 4)
                    sample.gyro[i] = bb.getFloat(16 + i * 4)
                }
                val (ax, ay, az) = sample.acc
                val (gx, gy, gz) = sample.gyro
                // contatore degli occhiali: toglie l'irregolarità degli arrivi
                val before = clock.status
                val at = if (xreal) clock.stamp(sample.micros, now) else if (bb.limit() >= 44) clock.stamp(bb.getInt(40).toLong(), now) else now
                if (clock.status !== before) Log.i(TAG, "orologio occhiali: ${clock.status} ${clock.reason}")
                val drifts = pose.drifts
                val back = pose.returnedS
                // campo magnetico: 100 letture al secondo, trovate nella registrazione del 2026-12-22 (a 44 e 48 ci sono prossimità e luce)
                if (!xreal && bb.limit() >= 56) {
                    pose.onField(bb.getFloat(32), bb.getFloat(36), bb.getFloat(52))
                    com.rayneodex.pose.PoseLog.near = bb.getFloat(44)
                    com.rayneodex.pose.PoseLog.light = bb.getFloat(48)
                }
                val seen = pose.north.on
                pose.onSample(ax, ay, az, gx, gy, gz, at)
                if (pose.north.on != seen) Log.i(TAG, if (seen) "bussola: campo disturbato, non la uso" else "bussola: tiene ferma l'immagine")
                if (pose.drifts != drifts) Log.i(TAG, "deriva attorno alla verticale: %.1f gradi al secondo, corretta".format(pose.driftDeg))
                if (pose.returnedS != back) Log.i(TAG, "errore del giroscopio tornato com'era: corretto dopo %.1f s".format(pose.returnedS))
                recordSample(ax, ay, az, gx, gy, gz, now, bb)
                probe?.invoke(ax, ay, az, gx, gy, gz, now)
                if (!xreal) temperature = bb.getFloat(28)
                if (now - rateStart >= 1_000_000_000L) {
                    rateHz = count * 1e9f / (now - rateStart)
                    count = 0
                    rateStart = now
                }
                status = "occhiali collegati"
            } else if (now - maxOf(lastPacketNanos, opened) > 7_000_000_000L) {
                stalled = true
                break
            } else if (gotFirst && !modeDetected && ++misses < 12) {
                // Gli Air 4 Pro trasmettono da soli a ~500 Hz, ma il primo pacchetto può essere un residuo e lo
                // streaming partire dopo qualche decimo di secondo: a metà attesa ripete l'avvio.
                // (Con 35 ms di attesa finiva in polling a 25 Hz: visto il 2026-12-21.)
                if (misses == 6) enable()
            } else if (gotFirst && !modeDetected) {
                // Nessun secondo pacchetto per oltre un secondo → firmware a polling per-frame.
                modeDetected = true
                pollEachFrame = true
                transportMode = if (native()) "polling (interrupt)" else "polling (bulk)"
            } else if (!pollEachFrame && now - lastPacketNanos > 600_000_000L && now - lastEnable > 600_000_000L) {
                // Nessun dato: riprova l'avvio, alternando l'indice dell'interfaccia e 0.
                index = if (index == face.id) 0 else face.id
                gotFirst = false
                misses = 0
                modeDetected = xreal
                enable()
                lastEnable = now
                status = "in attesa dei dati IMU (riprovo, indice $index)"
            } else if (pollEachFrame && lastPacketNanos != 0L && now - lastPacketNanos > 1_200_000_000L) {
                // In polling ma non arrivano più pacchetti: prova l'altro indice di interfaccia.
                index = if (index == face.id) 0 else face.id
                lastEnable = now
                status = "in attesa dei dati IMU (polling, indice $index)"
            }
        }

        cancelPending(conn)
        for (s in slots) try { s.req.close() } catch (_: Throwable) {}
        slots = emptyList()
        try {
            if (xreal) xrealSend(conn, out, face.id, XrealImu.command(XrealImu.STREAM, 0)) else sendCommand(conn, index, 0x02)
            conn.releaseInterface(face)
        } catch (_: Throwable) {
        }
        conn.close()
        if (stalled) fail("nessun dato dagli occhiali, riapro la connessione")
    }

    /** Lettura con UsbRequest: le richieste restano in coda finché non arriva un pacchetto (anche dopo un timeout). */
    private class Slot(val req: UsbRequest, val buf: ByteBuffer) { var queued = false }
    private const val QUEUE = 16
    private var slots: List<Slot> = emptyList()
    private fun native() = slots.isNotEmpty() && !reqBroken
    /** UsbRequest inutilizzabile su questo dispositivo: si passa a bulkTransfer. */
    private var reqBroken = false

    private fun readPacket(
        conn: UsbDeviceConnection,
        ep: UsbEndpoint,
        bulkBuf: ByteArray,
        bulkBb: ByteBuffer,
        timeoutMs: Int,
    ): ByteBuffer? {
        if (native()) {
            try {
                // Non rimettere in coda una richiesta ancora in sospeso: queue() lancerebbe IllegalStateException
                // ("this request is currently queued") e la lettura resterebbe bloccata per sempre.
                for (s in slots) if (!s.queued) {
                    s.buf.clear()
                    if (!s.req.queue(s.buf)) {
                        cancelPending(conn)
                        reqBroken = true
                        return null
                    }
                    s.queued = true
                }
                val done = try {
                    conn.requestWait(timeoutMs.toLong())
                } catch (_: TimeoutException) {
                    return null // le richieste restano in coda: si riprendono al giro dopo
                }
                val s = slots.firstOrNull { it.req === done } ?: return null
                s.queued = false
                return if (s.buf.position() >= 32) s.buf else null
            } catch (_: Throwable) {
                // stato incoerente: libera la richiesta e passa a bulkTransfer
                cancelPending(conn)
                reqBroken = true
                return null
            }
        }
        val n = conn.bulkTransfer(ep, bulkBuf, bulkBuf.size, timeoutMs)
        return if (n >= 32) bulkBb else null
    }

    private fun cancelPending(conn: UsbDeviceConnection) {
        val left = slots.filter { it.queued }
        try {
            for (s in left) s.req.cancel()
            repeat(left.size) { conn.requestWait(100) } // raccoglie le richieste annullate
        } catch (_: Throwable) {
        }
        for (s in left) s.queued = false
    }

    private fun xrealSend(conn: UsbDeviceConnection, out: UsbEndpoint?, index: Int, packet: ByteArray) =
        (if (out != null) conn.bulkTransfer(out, packet, packet.size, 600)
        else conn.controlTransfer(0x21, 0x09, 0x0200, index, packet, packet.size, 600)) == packet.size

    private fun sendCommand(conn: UsbDeviceConnection, index: Int, cmd: Int): Int {
        val payload = byteArrayOf(0x66, cmd.toByte())
        // HID SET_REPORT, report feature/output con ID 0x01
        return conn.controlTransfer(0x21, 0x09, 0x0301, index, payload, payload.size, 600)
    }
}
