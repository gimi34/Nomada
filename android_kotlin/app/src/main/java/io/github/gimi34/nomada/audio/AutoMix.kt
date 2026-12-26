package io.github.gimi34.nomada.audio

import io.github.gimi34.nomada.audio.Rhythm.Grid
import io.github.gimi34.nomada.audio.Rhythm.log2
import io.github.gimi34.nomada.audio.Rhythm.percentile
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.log10
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.roundToLong
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Mezcla al ritmo, como automix.py: la siguiente canción entra a tempo, compás sobre compás, como lo haría
 * un DJ. Se busca el pulso del final de esta y del principio de la siguiente ([Rhythm]); las dos se estiran
 * sin cambiar de tono (WSOLA) para que sus pulsos coincidan, el tempo pasa poco a poco de una a otra y el
 * bajo se cambia de golpe en un compás. Si los tempos no se parecen o no hay ritmo claro, hace un fundido
 * corto que empieza a compás.
 *
 * Todo esto es cálculo puro (sin Android): lo usa [SoundEngine] en un hilo propio y se prueba en el ordenador.
 */
object AutoMix {
    const val LEAD_S = 90           // cuánto antes del final se prepara
    const val MIN_DURATION_S = 60
    const val TAIL_S = 75           // lo que se analiza de cada canción
    const val HEAD_S = 60
    const val SEAM_S = 0.03         // empalme entre el audio en vivo y el preparado
    private const val MAX_STRETCH = 1.2  // diferencia de tempo que se iguala estirando
    private const val BAR = 4
    private const val BASS_HZ = 180.0
    private const val BODY_DB = 6.0      // cuánto por debajo de su volumen habitual empieza el final tranquilo
    private const val BODY_SMOOTH = 20   // en tramos de 100 ms

    /** Segundos de cada canción; `out[k]` es cuándo suena el pulso `k` en la mezcla. */
    class Plan(val a: DoubleArray, val b: DoubleArray, val out: DoubleArray, val matched: Boolean)

    /**
     * La transición hecha. `start`: muestra de la que sale donde empieza; `join`: muestra de la que entra
     * donde la mezcla la deja; `frames`: lo que dura (después vienen `seam` muestras de la que entra, sin
     * estirar, para el empalme). Estéreo intercalado.
     */
    class Mix(val start: Long, val join: Long, val frames: Int, val seam: Int, val matched: Boolean, val audio: FloatArray)

    // ---------------------------------------------------------------- plan
    private fun everyTwo(g: Grid) = Grid(g.time(g.downbeat.toDouble()), g.period * 2, 0, g.error)

    /** Dónde acaba de verdad la música: sin el silencio ni el fundido finales, pero sin comerse un final tranquilo. */
    private fun musicEnd(level: DoubleArray): Double {
        val ref = percentile(level, 75.0)
        val loud = level.indices.last { level[it] > ref - 18 }
        val audible = level.indices.last { level[it] > ref - 45 }
        return max(loud + 1, audible + 1 - 150) / 10.0
    }

    /** Hasta dónde suena con el volumen de la canción: después vienen el fundido o el final tranquilo. */
    private fun bodyEnd(level: DoubleArray, end: Double): Double {
        val n = max(1, (end * 10).toInt()).coerceAtMost(level.size)
        val music = DoubleArray(n) { 10.0.pow(level[it] / 10) }  // se promedia la energía, no los dB
        val smooth = DoubleArray(n) { j ->
            var s = 0.0
            for (m in j - BODY_SMOOTH / 2 until j + BODY_SMOOTH / 2) s += music[m.coerceIn(0, n - 1)]
            10 * log10(s / BODY_SMOOTH + 1e-10)
        }
        var body = n
        repeat(2) {  // la segunda vez, el volumen de referencia ya no cuenta el final tranquilo
            val ref = percentile(smooth.copyOf(body), 75.0) - BODY_DB
            body = smooth.indices.last { smooth[it] >= ref } + 1
        }
        return min(end, body / 10.0)
    }

    private fun musicStart(level: DoubleArray): Double {
        val ref = percentile(level, 75.0)
        val loud = level.indices.first { level[it] > ref - 24 }
        val audible = level.indices.first { level[it] > ref - 45 }
        return min(loud, audible + 60) / 10.0
    }

    private fun nextBar(g: Grid, seconds: Double): Int {
        var beat = ceil(g.beat(seconds - 0.1)).toInt()
        beat += Math.floorMod(g.downbeat - beat, BAR)
        while (g.time(beat.toDouble()) < 0) beat += BAR
        return beat
    }

    /** Cómo mezclar el final `tail` con el principio `head` (mono). null si no hay con qué. */
    fun plan(tail: FloatArray, head: FloatArray, rate: Int): Plan? {
        val levelA = Rhythm.loudness(tail, rate)
        val levelB = Rhythm.loudness(head, rate)
        if (levelA.size < 200 || levelB.size < 200 || levelA.max() < -60 || levelB.max() < -60) return null
        val end = musicEnd(levelA)
        val start = musicStart(levelB)
        // La mezcla cae donde la que sale aún suena entera: a lo sumo su segunda mitad pisa el final tranquilo
        val body = bodyEnd(levelA, end)
        var a = Rhythm.findGrid(tail, rate, (body - 14) to (body + 4))
        var b = Rhythm.findGrid(head, rate, start to (start + 15))
        if (a == null) {  // sin pulso claro: fundido simple, recortando los silencios
            val seconds = min(5.0, end / 3)
            val stop = min(end, body + seconds / 2)
            val begin = b?.let { it.time(nextBar(it, start).toDouble()) } ?: start
            return Plan(doubleArrayOf(stop - seconds, stop), doubleArrayOf(begin, begin + seconds), doubleArrayOf(0.0, seconds), false)
        }
        var matched = false
        if (b != null) {
            val octave = log2(a.period / b.period).roundToInt()
            val (a2, b2) = when (octave) {
                1 -> a to everyTwo(b)
                -1 -> everyTwo(a) to b
                else -> a to b
            }
            matched = abs(log2(a2.period / b2.period)) <= log2(MAX_STRETCH)
            if (matched) { a = a2; b = b2 }
        }
        val n: Int
        if (matched) {
            b!!
            // Más larga si las dos se prestan: final y principio tranquilos
            val e10 = (end * 10).toInt()
            val s10 = (start * 10).toInt()
            val calm = median(levelA, max(0, e10 - 120), e10) < percentile(levelA, 75.0) - 5 &&
                median(levelB, s10, s10 + 120) < percentile(levelB, 75.0) - 5
            val far = max(a.period / b.period, b.period / a.period) > 1.08  // cuanto más cambia el tempo, más despacio
            val target = if (calm) 14.0 else if (far) 11.0 else 8.0
            n = intArrayOf(8, 16, 32).minBy { abs(it * (a.period + b.period) / 2 - target) }
        } else {
            n = intArrayOf(4, 8).minBy { abs(it * a.period - 4.5) }
        }
        var last = floor(a.beat(min(end, body + n * a.period / 2) + 0.1)).toInt()
        last -= Math.floorMod(last - a.downbeat, BAR)
        val beatsA = DoubleArray(n + 1) { a.time((last - n + it).toDouble()) }
        val beatsB: DoubleArray
        val out: DoubleArray
        if (matched) {
            b!!
            val first = nextBar(b, start)
            beatsB = DoubleArray(n + 1) { b.time((first + it).toDouble()) }
            out = DoubleArray(n + 1)
            for (k in 0 until n) {
                var s = (k + 0.5) / n
                s = s * s * (3 - 2 * s)  // el tempo va de una a otra sin tirones
                out[k + 1] = out[k] + (1 - s) * a.period + s * b.period
            }
        } else {
            out = DoubleArray(n + 1) { it * a.period }
            val begin = b?.let { it.time(nextBar(it, start).toDouble()) } ?: start
            beatsB = DoubleArray(n + 1) { begin + out[it] }
        }
        if (beatsA[0] < 1 || beatsB[n] > head.size.toDouble() / rate - 1) return null
        return Plan(beatsA, beatsB, out, matched)
    }

    private fun median(v: DoubleArray, from: Int, to: Int): Double {
        val part = v.copyOfRange(from.coerceIn(0, v.size), to.coerceIn(0, v.size))
        return if (part.isEmpty()) Double.NaN else percentile(part, 50.0)
    }

    // ---------------------------------------------------------------- audio
    /**
     * WSOLA: el instante `src[k]` de `x` (estéreo intercalado) pasa a sonar en `out[k]`, sin cambiar el tono.
     * Devuelve además [SEAM_S] de audio sin estirar por detrás, para el empalme.
     */
    fun stretch(x: FloatArray, rate: Int, outIn: DoubleArray, srcIn: DoubleArray): FloatArray {
        val out = outIn + (outIn.last() + 1)
        val src = srcIn + (srcIn.last() + 1)
        val hop = (rate * 0.025).toInt()
        val tol = (rate * 0.008).toInt()
        val size = 2 * hop
        val length = ((out[out.size - 2] + SEAM_S) * rate).roundToInt()
        val count = length / hop + 2
        val pad = size + tol
        val frames = x.size / 2
        val total = pad + frames + pad + rate
        fun left(i: Int): Float { val k = i - pad; return if (k in 0 until frames) x[2 * k] else 0f }
        fun right(i: Int): Float { val k = i - pad; return if (k in 0 until frames) x[2 * k + 1] else 0f }
        val mono = FloatArray(total) { (left(it) + right(it)) / 2 }
        val energy = DoubleArray(total + 1)
        for (i in 0 until total) energy[i + 1] = energy[i] + mono[i].toDouble() * mono[i]
        val window = FloatArray(size) { (0.5 - 0.5 * cos(2 * PI * it / size)).toFloat() }
        val y = FloatArray((count * hop + size) * 2)
        val drift = DoubleArray(2 * tol + 1) { 0.3 * ((it - tol).toDouble() / tol).pow(2) }
        val fixUntil = (out[out.size - 2] - 0.05) * rate
        var previous = -1
        for (i in 0 until count) {
            val center = (interp(out, src, i.toDouble() * hop / rate) * rate).roundToLong().toInt() + pad
            var at = center - hop
            if (previous >= 0 && i * hop < fixUntil && previous + hop + size <= total) {  // el final cae en su muestra exacta
                // De los trozos cercanos, el que mejor continúa lo que ya sonó (a igualdad, el que menos se mueve)
                val t0 = previous + hop
                val eT = max(energy[t0 + size] - energy[t0], 1e-6)
                var best = 0
                var bestScore = Double.NEGATIVE_INFINITY
                for (j in 0..2 * tol) {
                    val s0 = at - tol + j
                    if (s0 < 0 || s0 + size > total) continue
                    var sum = 0.0
                    for (m in 0 until size) sum += mono[s0 + m] * mono[t0 + m]
                    val norm = sqrt(max(energy[s0 + size] - energy[s0], 1e-6) * eT)
                    val score = sum / norm - drift[j]
                    if (score > bestScore) { bestScore = score; best = j }
                }
                at += best - tol
            }
            at = at.coerceIn(0, total - size)
            val base = i * hop
            for (m in 0 until size) {
                val w = window[m]
                y[2 * (base + m)] += left(at + m) * w
                y[2 * (base + m) + 1] += right(at + m) * w
            }
            previous = at
        }
        return y.copyOfRange(2 * hop, 2 * (hop + length))
    }

    /** np.interp: fuera del rango, el valor del extremo. */
    private fun interp(xs: DoubleArray, ys: DoubleArray, x: Double): Double {
        if (x <= xs[0]) return ys[0]
        if (x >= xs.last()) return ys.last()
        var i = 0
        while (xs[i + 1] < x) i++
        val t = (x - xs[i]) / (xs[i + 1] - xs[i])
        return ys[i] + (ys[i + 1] - ys[i]) * t
    }

    /** (graves, resto), sin desfase entre los dos: un filtro en la FFT con las dos canales juntas. */
    fun split(x: FloatArray, rate: Int): Pair<FloatArray, FloatArray> {
        val frames = x.size / 2
        var n = 1
        while (n < frames + rate) n *= 2
        val re = FloatArray(n)
        val im = FloatArray(n)
        for (i in 0 until frames) { re[i] = x[2 * i]; im[i] = x[2 * i + 1] }
        val fft = FftF(n)
        fft.forward(re, im)
        for (k in 0 until n) {
            val f = min(k, n - k).toDouble() * rate / n
            val h = (1.0 / (1 + (f / BASS_HZ).pow(4)) / n).toFloat()
            re[k] *= h; im[k] *= h
        }
        fft.inverse(re, im)
        val low = FloatArray(x.size)
        val high = FloatArray(x.size)
        for (i in 0 until frames) {
            low[2 * i] = re[i]; low[2 * i + 1] = im[i]
            high[2 * i] = x[2 * i] - re[i]; high[2 * i + 1] = x[2 * i + 1] - im[i]
        }
        return low to high
    }

    /** Baja con suavidad donde la suma de las dos canciones saturaría. */
    fun limit(y: FloatArray, rate: Int): FloatArray {
        val block = rate / 100
        val frames = y.size / 2
        val n = (frames + block - 1) / block
        val peaks = DoubleArray(n)
        for (i in 0 until frames) peaks[i / block] = max(peaks[i / block], max(abs(y[2 * i]), abs(y[2 * i + 1])).toDouble())
        if ((peaks.maxOrNull() ?: 0.0) <= 1.0) return y
        val padded = DoubleArray(n + 20) { k -> if (k - 10 in 0 until n) min(1.0, 1.0 / max(peaks[k - 10], 1e-9)) else 1.0 }
        val slid = DoubleArray(n + 10) { i -> (i..i + 10).minOf { padded[it] } }  // con 50 ms de margen a cada lado...
        val taps = DoubleArray(7) { 0.5 - 0.5 * cos(2 * PI * (it + 1) / 8) }
        val tapSum = taps.sum()
        val gain = DoubleArray(n) { c ->  // ...y sin escalones
            var s = 0.0
            for (d in -3..3) { val k = c + 5 + d; if (k in slid.indices) s += slid[k] * taps[d + 3] }
            s / tapSum
        }
        val out = FloatArray(y.size)
        for (i in 0 until frames) {
            val pos = (i.toDouble() / block) - 0.5
            val g = when {
                pos <= 0 -> gain[0]
                pos >= n - 1 -> gain[n - 1]
                else -> { val j = pos.toInt(); gain[j] + (gain[j + 1] - gain[j]) * (pos - j) }
            }.toFloat()
            out[2 * i] = y[2 * i] * g; out[2 * i + 1] = y[2 * i + 1] * g
        }
        return out
    }

    /** La transición completa, más [SEAM_S] de la canción que entra (estéreo intercalado). */
    fun render(p: Plan, tail: FloatArray, head: FloatArray, rate: Int): FloatArray {
        val first = max(0, ((p.a[0] - 1) * rate).toInt())
        val a = stretch(tail.copyOfRange(2 * first, tail.size), rate, p.out, DoubleArray(p.a.size) { p.a[it] - first.toDouble() / rate })
        val headEnd = min(head.size / 2, ((p.b.last() + 2) * rate).toInt())
        val b = stretch(head.copyOfRange(0, 2 * headEnd), rate, p.out, p.b)
        val total = p.out.last()
        val n = p.out.size - 1
        val beat = if (n > 1) total / n else 0.5
        val (lowA, highA) = split(a, rate)
        val (lowB, highB) = split(b, rate)
        val frames = a.size / 2
        val body = FloatArray(a.size)
        fun ramp(x: Double): Double = x.coerceIn(0.0, 1.0) * (PI / 2)
        for (i in 0 until frames) {
            val t = i.toDouble() / rate
            val u = t / total
            // Sin tempo común, la que sale se retira antes para que no choquen los dos ritmos
            val outHigh = cos(ramp(if (p.matched) (u - 0.15) / 0.85 else u / 0.8)).toFloat()
            val inHigh = sin(ramp(u / 0.85)).toFloat()
            // Dos bajos a la vez emborronan: se cambian en un pulso, sobre el compás central
            val lowX = ramp(if (n > 1) (t - p.out[n / 2] + beat / 2) / beat else u)
            val outLow = cos(lowX).toFloat()
            val inLow = sin(lowX).toFloat()
            for (c in 0..1) {
                val k = 2 * i + c
                body[k] = lowA[k] * outLow + highA[k] * outHigh + lowB[k] * inLow + highB[k] * inHigh
            }
        }
        return limit(body, rate)
    }

    /**
     * La mezcla del final `tail` (estéreo, las últimas muestras de una canción de `durationFrames`) con el
     * principio `head` de la siguiente, o null. Las ganancias (ReplayGain) ya vienen aplicadas.
     */
    fun build(tail: FloatArray, durationFrames: Long, head: FloatArray, rate: Int): Mix? {
        val monoA = FloatArray(tail.size / 2) { (tail[2 * it] + tail[2 * it + 1]) / 2 }
        val monoB = FloatArray(head.size / 2) { (head[2 * it] + head[2 * it + 1]) / 2 }
        val p = plan(monoA, monoB, rate) ?: return null
        val offset = (durationFrames - monoA.size).toDouble() / rate
        val start = offset + p.a[0]
        // Como en escritorio: el cambio no puede caer cerca del principio de ninguna de las dos
        if (start < 3 * p.out.last() || start < p.b.last() + 10) return null
        val audio = render(p, tail, head, rate)
        val frames = (p.out.last() * rate).roundToInt()
        return Mix((start * rate).roundToLong(), (p.b.last() * rate).roundToLong(), frames, audio.size / 2 - frames, p.matched, audio)
    }
}
