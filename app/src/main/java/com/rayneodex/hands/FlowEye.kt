package com.rayneodex.hands

/** Segue dei punti da un'immagine alla successiva. Staccato da [PalmFlow] per poterlo provare senza immagini. */
interface PointEye {
    fun feed(luma: ByteArray, stride: Int)
    /** Sposta [points] (x, y uno dopo l'altro) dove sono finiti; [ok] = 1 se il punto si è ritrovato. */
    fun track(points: FloatArray, n: Int, guessX: Float, guessY: Float, ok: ByteArray): Int
    fun pick(poly: FloatArray, corners: Int, have: FloatArray, n: Int, gap: Float, out: FloatArray, max: Int): Int
}

/** Il flusso ottico in C (`cpp/flow.c`): solo la parte di OpenCV che serve, senza OpenCV. Da un thread alla volta. */
class FlowEye(width: Int, height: Int) : PointEye, AutoCloseable {
    private var flow = create(width, height).also { check(it != 0L) { "flusso ottico: ${width}x$height" } }

    override fun feed(luma: ByteArray, stride: Int) = feed(flow, luma, stride)
    override fun track(points: FloatArray, n: Int, guessX: Float, guessY: Float, ok: ByteArray) = track(flow, points, n, guessX, guessY, ok)
    override fun pick(poly: FloatArray, corners: Int, have: FloatArray, n: Int, gap: Float, out: FloatArray, max: Int) = pick(flow, poly, corners, have, n, gap, out, max)

    override fun close() {
        if (flow != 0L) destroy(flow)
        flow = 0L
    }

    private companion object {
        init { System.loadLibrary("rayneoflow") }

        @JvmStatic external fun create(w: Int, h: Int): Long
        @JvmStatic external fun destroy(f: Long)
        @JvmStatic external fun feed(f: Long, y: ByteArray, stride: Int)
        @JvmStatic external fun track(f: Long, pts: FloatArray, n: Int, gx: Float, gy: Float, ok: ByteArray): Int
        @JvmStatic external fun pick(f: Long, poly: FloatArray, k: Int, have: FloatArray, n: Int, gap: Float, out: FloatArray, max: Int): Int
    }
}
