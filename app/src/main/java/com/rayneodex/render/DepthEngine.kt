package com.rayneodex.render

import android.content.Context
import android.os.Process
import android.util.Log
import com.rayneodex.Temps
import org.tensorflow.lite.Interpreter
import org.tensorflow.lite.gpu.CompatibilityList
import org.tensorflow.lite.gpu.GpuDelegate
import java.io.FileInputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.channels.FileChannel

/**
 * Stima della profondità da una sola immagine, sul telefono (MiDaS v2.1 small, licenza MIT; l'APK la contiene).
 * Il renderer consegna un'immagine alla volta e riprende la mappa quando è pronta: il 3DoF non aspetta mai.
 */
internal class DepthEngine(context: Context) {
    class Result(val key: Any, val map: ByteArray, val soft: ByteArray)

    private class Job(val key: Any, val rgba: ByteArray)

    private val app = context.applicationContext
    private val lock = Object()
    private var job: Job? = null
    @Volatile private var result: Result? = null
    @Volatile private var running = true
    @Volatile var busy = false
        private set
    /** Millisecondi per una stima. */
    @Volatile var costMs = 0f
        private set

    private val thread = Thread({ loop() }, "profondita").apply { start() }

    fun submit(key: Any, rgba: ByteArray) = synchronized(lock) {
        busy = true
        job = Job(key, rgba)
        lock.notifyAll()
    }

    fun take(): Result? {
        val r = result ?: return null
        result = null
        return r
    }

    /** Pausa tra una stima e l'altra: non oltre 30 al secondo, metà del tempo libera, e piano col telefono caldo. */
    fun intervalNs(): Long {
        val ms = maxOf(33f, costMs * 1.6f)
        return ((if (Temps.level() >= 2) maxOf(ms, 100f) else ms) * 1e6f).toLong()
    }

    fun stop() {
        running = false
        synchronized(lock) { lock.notifyAll() }
    }

    private class Memory {
        val map = DepthMap(SIZE)
        var last: ByteArray? = null
    }

    private fun loop() {
        Process.setThreadPriority(Process.THREAD_PRIORITY_DISPLAY)
        var gpu: GpuDelegate? = null
        var net: Interpreter? = null
        try {
            val model = app.assets.openFd(MODEL).use { fd ->
                FileInputStream(fd.fileDescriptor).channel.map(FileChannel.MapMode.READ_ONLY, fd.startOffset, fd.declaredLength)
            }
            val input = ByteBuffer.allocateDirect(SIZE * SIZE * 3 * 4).order(ByteOrder.nativeOrder())
            val output = ByteBuffer.allocateDirect(SIZE * SIZE * 4).order(ByteOrder.nativeOrder())
            val raw = FloatArray(SIZE * SIZE)
            fun cpu() = Interpreter(model, Interpreter.Options().setNumThreads(4)).also { status = "processore" }
            try {
                val list = CompatibilityList()
                gpu = if (list.isDelegateSupportedOnThisDevice) GpuDelegate(list.bestOptionsForThisDevice) else GpuDelegate()
                net = Interpreter(model, Interpreter.Options().addDelegate(gpu))
                status = "scheda grafica"
            } catch (t: Throwable) {
                Log.w(TAG, "profondità sulla scheda grafica: $t")
                gpu?.close()
                gpu = null
                net = cpu()
            }
            val memory = java.util.WeakHashMap<Any, Memory>()
            var wrong = 0
            while (running) {
                val j = synchronized(lock) {
                    while (running && job == null) lock.wait()
                    job.also { job = null }
                } ?: break
                val t0 = System.nanoTime()
                input.rewind()
                var i = 0
                while (i < j.rgba.size) {
                    for (c in 0..2) input.putFloat(((j.rgba[i + c].toInt() and 255) / 255f - MEAN[c]) / STD[c])
                    i += 4
                }
                input.rewind()
                output.rewind()
                val m = memory.getOrPut(j.key) { Memory() }
                val out = ByteArray(SIZE * SIZE)
                val ok = try {
                    net!!.run(input, output)
                    output.rewind()
                    output.asFloatBuffer().get(raw)
                    val cut = m.last?.let { DepthMap.difference(it, j.rgba) > DepthMap.CUT } ?: true
                    m.last = j.rgba
                    m.map.update(raw, cut, out)
                } catch (t: Throwable) {
                    Log.w(TAG, "profondità: $t")
                    false
                }
                if (ok) {
                    wrong = 0
                    result = Result(j.key, out, DepthMap.soften(out, SIZE))
                    val ms = (System.nanoTime() - t0) / 1e6f
                    costMs = if (costMs == 0f) ms else costMs + (ms - costMs) * 0.1f
                    lastMs = costMs
                } else if (++wrong == 5 && gpu != null) {
                    // la scheda grafica dà numeri senza senso: si passa al processore
                    net?.close(); gpu.close()
                    gpu = null
                    net = cpu()
                    costMs = 0f
                }
                busy = false
            }
        } catch (t: Throwable) {
            Log.w(TAG, "profondità", t)
            status = "errore: ${t.message}"
        } finally {
            net?.close()
            gpu?.close()
        }
    }

    companion object {
        const val SIZE = 256
        private const val MODEL = "midas_small.tflite"
        private const val TAG = "RayNeoDesk"
        private val MEAN = floatArrayOf(0.485f, 0.456f, 0.406f)
        private val STD = floatArrayOf(0.229f, 0.224f, 0.225f)
        @Volatile var lastMs = 0f
            private set
        @Volatile var status = "spenta"
            private set
    }
}
