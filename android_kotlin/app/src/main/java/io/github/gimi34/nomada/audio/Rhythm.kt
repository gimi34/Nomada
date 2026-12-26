package io.github.gimi34.nomada.audio

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.floor
import kotlin.math.ln
import kotlin.math.log10
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sqrt

/**
 * Ritmo de un trozo de canción: pulsos, compases y volumen a lo largo del tiempo, como rhythm.py.
 *
 * Detección de ataques por flujo espectral, tempo por autocorrelación y, con él, la rejilla regular de
 * pulsos (periodo y fase) que mejor cae sobre los ataques. Se comprueba por ventanas: si el tempo se mueve
 * (batería en vivo), la rejilla se ajusta solo cerca de la zona que se va a mezclar.
 */
object Rhythm {
    const val FPS = 100           // tramas por segundo de la envolvente de ataques
    private const val BANDS = 32
    private const val LOW_HZ = 160.0  // bombo y bajo: marcan el primer tiempo del compás
    private const val BPM_MIN = 60.0
    private const val BPM_MAX = 190.0
    private const val MIN_CONTRAST = 1.0  // ataque en la rejilla frente a la media: por debajo, sin ritmo claro
    private const val MAX_OFFSET = 0.03   // separación máxima (s) entre la rejilla y los ataques de una ventana

    /** Rejilla regular de pulsos: el pulso `k` cae en `start + k * period` segundos. */
    data class Grid(val start: Double, val period: Double, val downbeat: Int, val error: Double) {
        fun time(beat: Double) = start + beat * period
        fun beat(seconds: Double) = (seconds - start) / period
    }

    /** Ataques, ataques graves y nivel por bandas (tramas × bandas), a [FPS] tramas por segundo. */
    class Onsets(val env: DoubleArray, val low: DoubleArray, val level: Array<DoubleArray>)

    fun onsets(mono: FloatArray, rate: Int): Onsets {
        val hop = rate / FPS
        val size = if (rate > 32000) 4096 else 2048
        val half = size / 2
        val frames = (mono.size + size - size) / hop + 1  // como sliding_window_view(pad)[::hop]
        val top = min(12000.0, rate / 2.0)
        val edges = DoubleArray(BANDS + 1) { 40.0 * (top / 40.0).pow(it.toDouble() / BANDS) }
        val bins = edges.map { max(1, (it * size / rate).roundToInt()) }.distinct().sorted().toIntArray()
        val nb = bins.size - 1
        val window = FloatArray(size) { (0.5 - 0.5 * cos(2 * PI * it / (size - 1))).toFloat() }  // np.hanning
        val fft = FftF(size)
        val re = FloatArray(size)
        val im = FloatArray(size)
        val bands = Array(frames) { DoubleArray(nb) }
        fun sample(i: Int): Float { val k = i - half; return if (k in mono.indices) mono[k] else 0f }
        // Dos tramas reales en una FFT compleja (una en la parte real, otra en la imaginaria)
        var f = 0
        while (f < frames) {
            val g = f + 1
            for (i in 0 until size) {
                re[i] = sample(f * hop + i) * window[i]
                im[i] = if (g < frames) sample(g * hop + i) * window[i] else 0f
            }
            fft.forward(re, im)
            for (b in 0 until nb) {
                var s1 = 0.0
                var s2 = 0.0
                for (k in bins[b] until bins[b + 1]) {
                    val nk = (size - k) % size
                    val ar = (re[k] + re[nk]) / 2.0; val ai = (im[k] - im[nk]) / 2.0
                    val br = (im[k] + im[nk]) / 2.0; val bi = (re[nk] - re[k]) / 2.0
                    s1 += sqrt(ar * ar + ai * ai)
                    s2 += sqrt(br * br + bi * bi)
                }
                bands[f][b] = s1
                if (g < frames) bands[g][b] = s2
            }
            f += 2
        }
        val all = DoubleArray(frames * nb)
        for (i in 0 until frames) System.arraycopy(bands[i], 0, all, i * nb, nb)
        val p90 = percentile(all, 90.0) + 1e-9
        val level = Array(frames) { i -> DoubleArray(nb) { b -> ln(1 + bands[i][b] / p90 * 20) } }
        val lowBand = BooleanArray(nb) { bins[it].toDouble() * rate / size < LOW_HZ }
        val env = DoubleArray(frames)
        val low = DoubleArray(frames)
        for (i in 1 until frames) {
            for (b in 0 until nb) {
                val d = max(0.0, level[i][b] - level[i - 1][b])
                env[i] += d
                if (lowBand[b]) low[i] += d
            }
        }
        return Onsets(normalize(env), normalize(low), level)
    }

    /** Quita la media local (1 s) y deja la envolvente con desviación 1. */
    private fun normalize(env: DoubleArray): DoubleArray {
        val n = env.size
        val prefix = DoubleArray(n + 1)
        for (i in 0 until n) prefix[i + 1] = prefix[i] + env[i]
        val out = DoubleArray(n) { i ->
            val lo = max(0, i - FPS / 2)
            val hi = min(n, i + FPS / 2)  // [i-50, i+49]
            max(0.0, env[i] - (prefix[hi] - prefix[lo]) / FPS)
        }
        val sd = std(out) + 1e-9
        for (i in 0 until n) out[i] /= sd
        return out
    }

    /** Periodo del pulso en segundos, por autocorrelación con preferencia por ~115 BPM. */
    fun tempo(env: DoubleArray): Double {
        val n = env.size
        var size = 1
        while (size < 2 * n) size *= 2
        val mean = env.average()
        val re = DoubleArray(size) { if (it < n) env[it] - mean else 0.0 }
        val im = DoubleArray(size)
        val fft = FftD(size)
        fft.forward(re, im)
        for (i in 0 until size) { re[i] = re[i] * re[i] + im[i] * im[i]; im[i] = 0.0 }
        fft.inverse(re, im)
        val ac = DoubleArray(n) { re[it] / size / (n - it) }
        var best = 0.0
        var bestLag = 60.0 * FPS / 115
        var lag = 60.0 * FPS / BPM_MAX
        val last = 60.0 * FPS / BPM_MIN
        while (lag < last) {
            // Los múltiplos del periodo también deben coincidir: el compás entero afina mucho más
            val score = interp(ac, lag) * 1.0 + interp(ac, lag * 2) * 0.8 + interp(ac, lag * 4) * 0.8 + interp(ac, lag * 8) * 0.5
            val prior = exp(-0.5 * (log2(60.0 * FPS / lag / 115) / 0.7).pow(2))
            val v = max(score, 0.0) * prior
            if (v > best) { best = v; bestLag = lag }
            lag += 0.1
        }
        return bestLag / FPS
    }

    /** Ataque medio sobre la rejilla para cada periodo y fase (de 0 a 1 en 64 pasos), suavizado. */
    private fun fold(env: DoubleArray, start: Double, end: Double, periods: DoubleArray): Array<DoubleArray> {
        val t0 = max(0, (start * FPS).toInt())
        val t1 = min(env.size, (end * FPS).toInt())
        return Array(periods.size) { p ->
            val period = periods[p]
            val total = DoubleArray(64)
            val count = DoubleArray(64)
            for (t in t0 until t1) {
                val x = t.toDouble() / FPS / period
                val phase = (x - floor(x)) * 64
                val lo = min(63, phase.toInt())
                val frac = phase - lo
                val hi = (lo + 1) % 64
                total[lo] += env[t] * (1 - frac); total[hi] += env[t] * frac
                count[lo] += 1 - frac; count[hi] += frac
            }
            val out = DoubleArray(64) { total[it] / max(count[it], 1e-9) }
            DoubleArray(64) { (out[(it + 63) % 64] + 2 * out[it] + out[(it + 1) % 64]) / 4 }
        }
    }

    /** (fase del máximo, con parábola; contraste: cuánto destaca sobre el resto). */
    private fun peak(row: DoubleArray): Pair<Double, Double> {
        var i = 0
        for (k in 1 until 64) if (row[k] > row[i]) i = k
        val a = row[(i + 63) % 64]
        val b = row[i]
        val c = row[(i + 1) % 64]
        val frac = 0.5 * (a - c) / (a - 2 * b + c - 1e-12)
        val mean = row.average()
        return pmod((i + frac) / 64, 1.0) to (b - mean) / (mean + 1e-9)
    }

    private fun fit(env: DoubleArray, start: Double, end: Double, period: Double, spread: Double): Pair<Double, Double> {
        val periods = DoubleArray(161) { period * (1 + (-spread + 2 * spread * it / 160)) }
        val table = fold(env, start, end, periods)
        var best = 0
        var bestMax = Double.NEGATIVE_INFINITY
        for (i in table.indices) { val m = table[i].max(); if (m > bestMax) { bestMax = m; best = i } }
        return periods[best] to peak(table[best]).first
    }

    /** Pulsos del trozo `mono`, pensados para mezclar en la zona `focus` (segundos). null si no son claros. */
    fun findGrid(mono: FloatArray, rate: Int, focus: Pair<Double, Double>, onsets: Onsets = onsets(mono, rate)): Grid? {
        val beat = DoubleArray(onsets.env.size) { onsets.env[it] + 0.8 * onsets.low[it] }
        val total = beat.size.toDouble() / FPS
        if (total < 12) return null
        var (period, phase) = fit(beat, 0.0, total, tempo(beat), 0.012)
        var found = check(beat, 0.0, total, period, phase)
        val start: Double
        if (found == null) {  // el tempo se mueve: solo cuenta lo que pasa cerca de la mezcla
            val middle = (focus.first + focus.second) / 2
            start = min(max(0.0, middle - 12), max(0.0, total - 24))
            val fitted = fit(beat, start, start + 24, period, 0.03)
            period = fitted.first; phase = fitted.second
            found = check(beat, start, start + 24, period, phase, span = 8.0) ?: return null
        } else start = 0.0
        val end = if (start == 0.0) total else start + 24
        val origin = phase * period
        // La ventana del análisis ve el ataque antes de que ocurra: ~1/4 de su longitud
        val delay = 0.265 * (if (rate > 32000) 4096 else 2048) / rate
        return Grid(origin + delay, period, downbeat(origin, period, onsets.low, onsets.level, start, end), found)
    }

    /** Error de la rejilla ventana a ventana (null si alguna con ritmo claro se sale de ella). */
    private fun check(env: DoubleArray, start: Double, end: Double, period: Double, phase: Double, span: Double = 12.0): Double? {
        if (peak(fold(env, start, end, doubleArrayOf(period))[0]).second < MIN_CONTRAST) return null
        val offsets = ArrayList<Double>()
        var strong = 0
        val n = max(2, ((end - start) / span).toInt())
        for (i in 0 until n) {
            val a = start + (end - start) * i / n
            val (at, contrast) = peak(fold(env, a, a + (end - start) / n, doubleArrayOf(period))[0])
            if (contrast > MIN_CONTRAST) {
                strong++
                offsets += abs((pmod(at - phase + 0.5, 1.0) - 0.5) * period)
            }
        }
        if (strong < max(2, n / 3)) return null
        val sorted = offsets.sorted()
        return if (sorted[(0.8 * (sorted.size - 1)).toInt()] < MAX_OFFSET) offsets.average() else null
    }

    /** Primer tiempo del compás: donde pega el bombo y cambia la armonía. */
    private fun downbeat(origin: Double, period: Double, low: DoubleArray, level: Array<DoubleArray>, start: Double, end: Double): Int {
        val k0 = ceil((max(start, 0.0) - origin) / period).toInt()
        val k1 = floor((end - origin) / period).toInt()
        val width = max(2, (period * FPS * 0.8).roundToInt())
        val ks = ArrayList<Int>()
        val at = ArrayList<Int>()
        for (k in k0 until k1) {
            val a = ((origin + k * period) * FPS).roundToInt()
            if (a >= 2 && a + width < low.size) { ks += k; at += a }
        }
        if (ks.size < 8) return 0
        val nb = level[0].size
        val kick = DoubleArray(ks.size) { i -> (at[i] - 2..at[i] + 2).maxOf { low[it] } }
        val chord = Array(ks.size) { i -> DoubleArray(nb) { b -> (at[i] until at[i] + width).sumOf { level[it][b] } / width } }
        val change = DoubleArray(ks.size) { i -> if (i == 0) 0.0 else (0 until nb).sumOf { abs(chord[i][it] - chord[i - 1][it]) } }
        val sk = std(kick) + 1e-9
        val sc = std(change) + 1e-9
        val total = DoubleArray(ks.size) { kick[it] / sk + change[it] / sc }
        return (0 until 4).maxByOrNull { ph ->
            val sel = ks.indices.filter { Math.floorMod(ks[it], 4) == ph }
            if (sel.isEmpty()) Double.NEGATIVE_INFINITY else sel.sumOf { total[it] } / sel.size
        } ?: 0
    }

    /** Volumen en dB cada 100 ms (ventana de 400 ms). */
    fun loudness(mono: FloatArray, rate: Int): DoubleArray {
        val seg = rate / 10
        val n = mono.size / seg
        val energy = DoubleArray(n) { i ->
            var s = 0.0
            for (j in i * seg until (i + 1) * seg) s += mono[j].toDouble() * mono[j]
            s / seg
        }
        return DoubleArray(n) { i ->
            var s = 0.0
            for (j in i - 2..i + 1) if (j in 0 until n) s += energy[j]
            10 * log10(s / 4 + 1e-10)
        }
    }

    // ------------------------------------------------------------- utilidades
    /** Percentil con interpolación lineal, como numpy. */
    fun percentile(values: DoubleArray, q: Double): Double {
        if (values.isEmpty()) return 0.0
        val s = values.sortedArray()
        val pos = q / 100 * (s.size - 1)
        val lo = floor(pos).toInt()
        val hi = min(s.size - 1, lo + 1)
        return s[lo] + (s[hi] - s[lo]) * (pos - lo)
    }

    fun std(v: DoubleArray): Double {
        if (v.isEmpty()) return 0.0
        val m = v.average()
        var s = 0.0
        for (x in v) s += (x - m) * (x - m)
        return sqrt(s / v.size)
    }

    /** np.interp sobre índices 0..n-1 (fuera del rango, el extremo). */
    private fun interp(y: DoubleArray, x: Double): Double {
        if (x <= 0) return y[0]
        if (x >= y.size - 1) return y[y.size - 1]
        val i = x.toInt()
        return y[i] + (y[i + 1] - y[i]) * (x - i)
    }

    fun log2(x: Double) = ln(x) / ln(2.0)
    fun pmod(x: Double, m: Double): Double { val r = x % m; return if (r < 0) r + m else r }
}
