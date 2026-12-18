package com.rayneodex.math

import kotlin.math.sqrt
import kotlin.math.sin
import kotlin.math.cos

/** Quaternione (w, x, y, z). Usato come rotazione corpo -> mondo. */
class Quat(
    @JvmField var w: Float = 1f,
    @JvmField var x: Float = 0f,
    @JvmField var y: Float = 0f,
    @JvmField var z: Float = 0f,
) {
    fun copy() = Quat(w, x, y, z)

    fun set(o: Quat): Quat {
        w = o.w; x = o.x; y = o.y; z = o.z
        return this
    }

    fun normalize(): Quat {
        val n = sqrt(w * w + x * x + y * y + z * z)
        if (n > 1e-9f) {
            w /= n; x /= n; y /= n; z /= n
        }
        return this
    }

    operator fun times(b: Quat) = Quat(
        w * b.w - x * b.x - y * b.y - z * b.z,
        w * b.x + x * b.w + y * b.z - z * b.y,
        w * b.y - x * b.z + y * b.w + z * b.x,
        w * b.z + x * b.y - y * b.x + z * b.w,
    )

    /** Matrice di rotazione 3x3 (righe) corpo -> mondo. */
    fun toMatrix(out: FloatArray) {
        val xx = x * x; val yy = y * y; val zz = z * z
        val xy = x * y; val xz = x * z; val yz = y * z
        val wx = w * x; val wy = w * y; val wz = w * z
        out[0] = 1f - 2f * (yy + zz); out[1] = 2f * (xy - wz); out[2] = 2f * (xz + wy)
        out[3] = 2f * (xy + wz); out[4] = 1f - 2f * (xx + zz); out[5] = 2f * (yz - wx)
        out[6] = 2f * (xz - wy); out[7] = 2f * (yz + wx); out[8] = 1f - 2f * (xx + yy)
    }

    companion object {
        /** Rotazione di |r| radianti attorno all'asse r. */
        fun fromRotationVector(rx: Float, ry: Float, rz: Float): Quat {
            val angle = sqrt(rx * rx + ry * ry + rz * rz)
            if (angle < 1e-6f) return Quat(1f, rx * 0.5f, ry * 0.5f, rz * 0.5f).normalize()
            val s = sin(angle * 0.5f) / angle
            return Quat(cos(angle * 0.5f), rx * s, ry * s, rz * s)
        }

        /** Rotazione minima che porta il vettore a sul vettore b. */
        fun fromTwoVectors(a: FloatArray, b: FloatArray): Quat {
            val an = Vec3.normalized(a)
            val bn = Vec3.normalized(b)
            val d = Vec3.dot(an, bn)
            if (d < -0.9999f) {
                // 180 gradi: asse qualsiasi perpendicolare ad a
                var axis = Vec3.cross(floatArrayOf(1f, 0f, 0f), an)
                if (Vec3.length(axis) < 1e-3f) axis = Vec3.cross(floatArrayOf(0f, 1f, 0f), an)
                axis = Vec3.normalized(axis)
                return Quat(0f, axis[0], axis[1], axis[2])
            }
            val c = Vec3.cross(an, bn)
            return Quat(1f + d, c[0], c[1], c[2]).normalize()
        }
    }
}

object Vec3 {
    fun dot(a: FloatArray, b: FloatArray) = a[0] * b[0] + a[1] * b[1] + a[2] * b[2]
    fun cross(a: FloatArray, b: FloatArray) = floatArrayOf(
        a[1] * b[2] - a[2] * b[1],
        a[2] * b[0] - a[0] * b[2],
        a[0] * b[1] - a[1] * b[0],
    )
    fun length(a: FloatArray) = sqrt(dot(a, a))
    fun normalized(a: FloatArray): FloatArray {
        val l = length(a)
        return if (l < 1e-9f) floatArrayOf(0f, 0f, 1f) else floatArrayOf(a[0] / l, a[1] / l, a[2] / l)
    }
}

/** Matrici 3x3 memorizzate per righe. */
object Mat3 {
    /** out = a * b */
    fun mul(a: FloatArray, b: FloatArray, out: FloatArray) {
        for (r in 0..2) for (c in 0..2) {
            out[r * 3 + c] = a[r * 3] * b[c] + a[r * 3 + 1] * b[3 + c] + a[r * 3 + 2] * b[6 + c]
        }
    }

    /** out = a^T * b */
    fun mulAtB(a: FloatArray, b: FloatArray, out: FloatArray) {
        for (r in 0..2) for (c in 0..2) {
            out[r * 3 + c] = a[r] * b[c] + a[3 + r] * b[3 + c] + a[6 + r] * b[6 + c]
        }
    }

    /** out = a * b^T */
    fun mulABt(a: FloatArray, b: FloatArray, out: FloatArray) {
        for (r in 0..2) for (c in 0..2) {
            out[r * 3 + c] = a[r * 3] * b[c * 3] + a[r * 3 + 1] * b[c * 3 + 1] + a[r * 3 + 2] * b[c * 3 + 2]
        }
    }

    /**
     * Matrice di vista OpenGL (colonne) da M = orientamento della testa nel riferimento.
     * Vista = M^T.
     */
    fun toView(m: FloatArray, out: FloatArray) {
        for (r in 0..2) for (c in 0..2) out[c * 4 + r] = m[c * 3 + r]
        out[3] = 0f; out[7] = 0f; out[11] = 0f
        out[12] = 0f; out[13] = 0f; out[14] = 0f; out[15] = 1f
    }
}
