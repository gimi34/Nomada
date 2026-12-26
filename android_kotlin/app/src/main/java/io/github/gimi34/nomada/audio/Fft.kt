package io.github.gimi34.nomada.audio

import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

/**
 * FFT compleja de base 2, en el sitio. `n` tiene que ser potencia de 2.
 *
 * Hay dos: en Double para diseñar filtros (una vez, fuera del hilo de audio) y en Float para el audio.
 * La inversa no divide entre `n`: lo hace quien la usa, si lo necesita.
 */
class FftD(val n: Int) {
    private val cosT = DoubleArray(n / 2) { cos(2 * PI * it / n) }
    private val sinT = DoubleArray(n / 2) { sin(2 * PI * it / n) }
    private val rev = bitReversal(n)

    fun forward(re: DoubleArray, im: DoubleArray) = run(re, im, -1.0)
    fun inverse(re: DoubleArray, im: DoubleArray) = run(re, im, 1.0)

    private fun run(re: DoubleArray, im: DoubleArray, sign: Double) {
        for (i in 0 until n) {
            val j = rev[i]
            if (j > i) {
                var t = re[i]; re[i] = re[j]; re[j] = t
                t = im[i]; im[i] = im[j]; im[j] = t
            }
        }
        var size = 2
        while (size <= n) {
            val half = size / 2
            val step = n / size
            var start = 0
            while (start < n) {
                var k = 0
                for (j in start until start + half) {
                    val wr = cosT[k]
                    val wi = sign * sinT[k]
                    val l = j + half
                    val xr = re[l] * wr - im[l] * wi
                    val xi = re[l] * wi + im[l] * wr
                    re[l] = re[j] - xr; im[l] = im[j] - xi
                    re[j] += xr; im[j] += xi
                    k += step
                }
                start += size
            }
            size *= 2
        }
    }
}

class FftF(val n: Int) {
    private val cosT = FloatArray(n / 2) { cos(2 * PI * it / n).toFloat() }
    private val sinT = FloatArray(n / 2) { sin(2 * PI * it / n).toFloat() }
    private val rev = bitReversal(n)

    fun forward(re: FloatArray, im: FloatArray) = run(re, im, -1f)
    fun inverse(re: FloatArray, im: FloatArray) = run(re, im, 1f)

    private fun run(re: FloatArray, im: FloatArray, sign: Float) {
        for (i in 0 until n) {
            val j = rev[i]
            if (j > i) {
                var t = re[i]; re[i] = re[j]; re[j] = t
                t = im[i]; im[i] = im[j]; im[j] = t
            }
        }
        var size = 2
        while (size <= n) {
            val half = size / 2
            val step = n / size
            var start = 0
            while (start < n) {
                var k = 0
                for (j in start until start + half) {
                    val wr = cosT[k]
                    val wi = sign * sinT[k]
                    val l = j + half
                    val xr = re[l] * wr - im[l] * wi
                    val xi = re[l] * wi + im[l] * wr
                    re[l] = re[j] - xr; im[l] = im[j] - xi
                    re[j] += xr; im[j] += xi
                    k += step
                }
                start += size
            }
            size *= 2
        }
    }
}

private fun bitReversal(n: Int): IntArray {
    require(n >= 2 && n and (n - 1) == 0) { "La FFT necesita una potencia de 2: $n" }
    val bits = Integer.numberOfTrailingZeros(n)
    return IntArray(n) { Integer.reverse(it) ushr (32 - bits) }
}
