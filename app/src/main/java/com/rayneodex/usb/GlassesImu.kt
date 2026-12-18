package com.rayneodex.usb

import android.content.Context
import android.hardware.usb.UsbConstants
import android.hardware.usb.UsbDevice
import android.hardware.usb.UsbDeviceConnection
import android.hardware.usb.UsbEndpoint
import android.hardware.usb.UsbInterface
import android.hardware.usb.UsbManager
import android.os.Process
import com.rayneodex.pose.HeadPose
import java.nio.ByteBuffer
import java.nio.ByteOrder

/**
 * Lettura dell'IMU dei RayNeo Air 4 Pro via USB HID (senza root).
 * Protocollo: comando 66 01 (avvio) / 66 02 (stop) con SET_REPORT; pacchetti da 64 byte
 * con intestazione 99 65 e 7 float little-endian dall'offset 4:
 * accelerometro X,Y,Z (m/s²), giroscopio X,Y,Z (gradi/s), temperatura (°C).
 */
object GlassesImu {
    const val VID = 0x1BBB
    const val PID = 0xAF50

    val pose = HeadPose()

    @Volatile var status = "occhiali non collegati"
    @Volatile var rateHz = 0f
    @Volatile var temperature = 0f
    @Volatile var packets = 0L
    @Volatile private var lastPacketNanos = 0L
    @Volatile private var running = false
    private var thread: Thread? = null

    fun isRunning() = running
    fun isStreaming() = running && System.nanoTime() - lastPacketNanos < 500_000_000L

    fun find(um: UsbManager): UsbDevice? =
        um.deviceList.values.firstOrNull { it.vendorId == VID && it.productId == PID }

    @Synchronized
    fun start(context: Context, device: UsbDevice) {
        if (running) return
        running = true
        val app = context.applicationContext
        thread = Thread({ loop(app, device) }, "rayneo-imu").also { it.start() }
    }

    @Synchronized
    fun stop() {
        running = false
        thread?.join(800)
        thread = null
        status = "occhiali fermi"
        rateHz = 0f
    }

    private fun loop(context: Context, device: UsbDevice) {
        try {
            Process.setThreadPriority(Process.THREAD_PRIORITY_URGENT_DISPLAY)
        } catch (_: Throwable) {
        }
        val um = context.getSystemService(UsbManager::class.java)
        val conn = um.openDevice(device)
        if (conn == null) {
            status = "impossibile aprire gli occhiali (permesso USB?)"
            running = false
            return
        }
        var iface: UsbInterface? = null
        var ep: UsbEndpoint? = null
        loop@ for (i in 0 until device.interfaceCount) {
            val itf = device.getInterface(i)
            for (e in 0 until itf.endpointCount) {
                val endpoint = itf.getEndpoint(e)
                val isIntIn = endpoint.type == UsbConstants.USB_ENDPOINT_XFER_INT &&
                    endpoint.direction == UsbConstants.USB_DIR_IN
                if (endpoint.address == 0x81 && isIntIn) {
                    iface = itf; ep = endpoint; break@loop
                }
                if (ep == null && isIntIn && itf.interfaceClass == UsbConstants.USB_CLASS_HID) {
                    iface = itf; ep = endpoint
                }
            }
        }
        if (iface == null || ep == null) {
            status = "endpoint IMU non trovato"
            conn.close()
            running = false
            return
        }
        if (!conn.claimInterface(iface, true)) {
            status = "impossibile riservare l'interfaccia USB"
            conn.close()
            running = false
            return
        }

        val buf = ByteArray(64)
        val bb = ByteBuffer.wrap(buf).order(ByteOrder.LITTLE_ENDIAN)
        var index = iface.id
        sendCommand(conn, index, 0x01)
        var lastEnable = System.nanoTime()
        var count = 0
        var rateStart = System.nanoTime()
        status = "in attesa dei dati IMU (interfaccia ${iface.id})"

        while (running) {
            val n = conn.bulkTransfer(ep, buf, buf.size, 200)
            val now = System.nanoTime()
            if (n >= 32 && buf[0] == 0x99.toByte() && buf[1] == 0x65.toByte()) {
                lastPacketNanos = now
                packets++
                count++
                pose.onSample(
                    bb.getFloat(4), bb.getFloat(8), bb.getFloat(12),
                    bb.getFloat(16), bb.getFloat(20), bb.getFloat(24),
                    now,
                )
                temperature = bb.getFloat(28)
                if (now - rateStart >= 1_000_000_000L) {
                    rateHz = count * 1e9f / (now - rateStart)
                    count = 0
                    rateStart = now
                }
                status = "occhiali collegati"
            } else if (now - lastPacketNanos > 1_500_000_000L && now - lastEnable > 1_500_000_000L) {
                // Nessun dato: riprova l'avvio, alternando l'indice dell'interfaccia e 0.
                index = if (index == iface.id) 0 else iface.id
                sendCommand(conn, index, 0x01)
                lastEnable = now
                status = "in attesa dei dati IMU (riprovo, indice $index)"
            }
        }

        try {
            sendCommand(conn, index, 0x02)
            conn.releaseInterface(iface)
        } catch (_: Throwable) {
        }
        conn.close()
    }

    private fun sendCommand(conn: UsbDeviceConnection, index: Int, cmd: Int) {
        val payload = byteArrayOf(0x66, cmd.toByte())
        // HID SET_REPORT, report di output con ID 0x01
        conn.controlTransfer(0x21, 0x09, 0x0301, index, payload, payload.size, 600)
    }
}
