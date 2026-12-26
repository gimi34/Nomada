package io.github.gimi34.nomada.audio

import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.ln
import kotlin.math.log10
import kotlin.math.log2
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt

/*
 * Lo mismo que equalizer.py y parametric.py de la versión de escritorio: los dos ecualizadores suman sus
 * curvas y se aplican como un solo filtro FIR de fase mínima. Usar ambos a la vez no cuesta más.
 */

// ------------------------------------------------------------------ gráfico
/** 24 bandas de 20 Hz a 20 kHz, separadas por igual en escala logarítmica, con 1 kHz exacto. */
val EQ_FREQUENCIES = DoubleArray(24) { k -> 1000 * 10.0.pow((k - 13) * 3.0 / 23) }
const val EQ_MAX_GAIN = 12.0
const val EQ_STEP = 0.5
const val CUSTOM_PRESET = "Personalizado"

/** Presets: puntos (Hz → dB) de una curva; las bandas se interpolan entre ellos. */
val EQ_PRESETS: Map<String, Map<Int, Double>> = linkedMapOf(
    "Plano" to emptyMap(),
    "Más graves" to mapOf(20 to 6.0, 60 to 6.0, 150 to 3.0, 400 to 0.0),
    "Menos graves" to mapOf(20 to -6.0, 60 to -6.0, 150 to -3.0, 400 to 0.0),
    "Más agudos" to mapOf(2000 to 0.0, 6000 to 4.0, 12000 to 6.0, 20000 to 6.0),
    "Menos agudos" to mapOf(2000 to 0.0, 6000 to -4.0, 12000 to -6.0, 20000 to -6.0),
    "Voces" to mapOf(20 to -3.0, 150 to -2.0, 400 to 0.0, 1000 to 2.0, 2500 to 4.0, 5000 to 2.0, 10000 to 0.0),
    "Rock" to mapOf(20 to 4.0, 80 to 4.0, 250 to 0.0, 800 to -2.0, 2500 to 1.0, 6000 to 4.0, 20000 to 4.0),
    "Pop" to mapOf(20 to -1.0, 100 to 1.0, 400 to 3.0, 1500 to 3.0, 5000 to 1.0, 20000 to -1.0),
    "Electrónica" to mapOf(20 to 6.0, 60 to 5.0, 200 to 0.0, 1000 to -1.0, 5000 to 2.0, 10000 to 4.0, 20000 to 4.0),
    "Acústica" to mapOf(20 to 2.0, 100 to 2.0, 300 to 0.0, 1000 to 1.0, 4000 to 3.0, 12000 to 2.0, 20000 to 1.0),
    "Volumen bajo (noche)" to mapOf(20 to 6.0, 80 to 4.0, 300 to 0.0, 3000 to 0.0, 10000 to 3.0, 20000 to 4.0),
)

/** '20', '540', '1k', '1.4k', '20k' (dos cifras significativas). */
fun eqLabel(freq: Double): String {
    val digits = floor2(freq)
    fun plain(v: Double) = if (v == v.toLong().toDouble()) v.toLong().toString() else v.toString()
    return if (digits >= 1000) plain(digits / 1000) + "k" else plain(digits)
}

private fun floor2(v: Double): Double {
    val mag = 10.0.pow(kotlin.math.floor(log10(v)) - 1)
    return (v / mag).roundToInt() * mag
}

fun snapGain(db: Double): Double = (db.coerceIn(-EQ_MAX_GAIN, EQ_MAX_GAIN) / EQ_STEP).roundToInt() * EQ_STEP

/** Interpola `ys` (definida en `xs`, crecientes) en `x`; plana fuera de los extremos (como numpy.interp). */
private fun interp(x: Double, xs: DoubleArray, ys: DoubleArray): Double {
    if (x <= xs[0]) return ys[0]
    if (x >= xs[xs.size - 1]) return ys[ys.size - 1]
    var i = 1
    while (xs[i] < x) i++
    val t = (x - xs[i - 1]) / (xs[i] - xs[i - 1])
    return ys[i - 1] + t * (ys[i] - ys[i - 1])
}

private val LOG_FREQS = DoubleArray(EQ_FREQUENCIES.size) { log2(EQ_FREQUENCIES[it]) }

fun presetGains(name: String): List<Double> {
    val anchors = EQ_PRESETS[name] ?: return List(EQ_FREQUENCIES.size) { 0.0 }
    if (anchors.isEmpty()) return List(EQ_FREQUENCIES.size) { 0.0 }
    val points = anchors.entries.sortedBy { it.key }
    val xs = DoubleArray(points.size) { log2(points[it].key.toDouble()) }
    val ys = DoubleArray(points.size) { points[it].value }
    return List(EQ_FREQUENCIES.size) { snapGain(interp(LOG_FREQS[it], xs, ys)) }
}

fun presetOf(gains: List<Double>): String = EQ_PRESETS.keys.firstOrNull { presetGains(it) == gains } ?: CUSTOM_PRESET

// --------------------------------------------------------------- paramétrico
enum class FilterType(val code: String, val label: String, val hasGain: Boolean) {
    PK("PK", "Campana", true), LS("LS", "Graves", true), HS("HS", "Agudos", true),
    HP("HP", "Corta graves", false), LP("LP", "Corta agudos", false), NO("NO", "Muesca", false), BP("BP", "Paso banda", false);

    companion object { fun of(code: String) = entries.firstOrNull { it.code == code } }
}

data class PeqBand(
    val type: FilterType = FilterType.PK,
    val enabled: Boolean = true,
    val freq: Double = 1000.0,
    val gain: Double = 0.0,
    val q: Double = 0.71,
) {
    /** Cambia algo (los que tienen ganancia, solo si no es 0). */
    val active: Boolean get() = enabled && (gain != 0.0 || !type.hasGain)

    fun clean() = copy(
        freq = round3(freq.coerceIn(20.0, 20000.0).finiteOr(1000.0)),
        gain = round3(gain.coerceIn(-20.0, 20.0).finiteOr(0.0)),
        q = round3(q.coerceIn(0.1, 10.0).finiteOr(0.71)),
    )
}

const val PEQ_MAX_BANDS = 20
val PEQ_PREAMP_RANGE = -24.0..12.0
private const val FLOOR_DB = -120.0

private fun Double.finiteOr(other: Double) = if (isFinite()) this else other
private fun round3(v: Double) = (v * 1000).roundToInt() / 1000.0
fun cleanPreamp(v: Double) = (v.finiteOr(0.0).coerceIn(PEQ_PREAMP_RANGE) * 100).roundToInt() / 100.0

/** (b0, b1, b2, a0, a1, a2) de cada filtro: las fórmulas del «Audio EQ Cookbook» de R. Bristow-Johnson. */
fun coefficients(band: PeqBand, rate: Int): DoubleArray {
    val w0 = 2 * PI * min(band.freq, 0.49 * rate) / rate
    val c = cos(w0)
    val alpha = sin(w0) / (2 * band.q)
    val a = 10.0.pow(band.gain / 40)
    return when (band.type) {
        FilterType.PK -> doubleArrayOf(1 + alpha * a, -2 * c, 1 - alpha * a, 1 + alpha / a, -2 * c, 1 - alpha / a)
        FilterType.LS, FilterType.HS -> {
            val s = if (band.type == FilterType.LS) 1 else -1
            val r = 2 * sqrt(a) * alpha
            doubleArrayOf(
                a * (a + 1 - s * (a - 1) * c + r), s * 2 * a * (a - 1 - s * (a + 1) * c), a * (a + 1 - s * (a - 1) * c - r),
                a + 1 + s * (a - 1) * c + r, -s * 2 * (a - 1 + s * (a + 1) * c), a + 1 + s * (a - 1) * c - r,
            )
        }
        FilterType.LP -> doubleArrayOf((1 - c) / 2, 1 - c, (1 - c) / 2, 1 + alpha, -2 * c, 1 - alpha)
        FilterType.HP -> doubleArrayOf((1 + c) / 2, -1 - c, (1 + c) / 2, 1 + alpha, -2 * c, 1 - alpha)
        FilterType.NO -> doubleArrayOf(1.0, -2 * c, 1.0, 1 + alpha, -2 * c, 1 - alpha)
        FilterType.BP -> doubleArrayOf(alpha, 0.0, -alpha, 1 + alpha, -2 * c, 1 - alpha)
    }
}

/** Respuesta (dB) de los filtros activos, uno tras otro, en `freq`. */
fun responseDb(freq: Double, bands: List<PeqBand>, rate: Int): Double {
    val w = 2 * PI * min(freq, rate / 2.0) / rate
    val c1 = cos(w); val s1 = -sin(w)        // z⁻¹ = e^{-jw}
    val c2 = cos(2 * w); val s2 = -sin(2 * w)
    var total = 0.0
    for (band in bands) {
        if (!band.active) continue
        val k = coefficients(band, rate)
        val nr = k[0] + k[1] * c1 + k[2] * c2; val ni = k[1] * s1 + k[2] * s2
        val dr = k[3] + k[4] * c1 + k[5] * c2; val di = k[4] * s1 + k[5] * s2
        val h = sqrt((nr * nr + ni * ni) / (dr * dr + di * di))
        total += max(20 * log10(max(h, 1e-9)), FLOOR_DB)
    }
    return max(total, FLOOR_DB)
}

/** Cuánto resuena el filtro más estrecho (constante de tiempo, en segundos). */
fun ringSeconds(bands: List<PeqBand>): Double = bands.filter { it.active }.maxOfOrNull { it.q / (PI * it.freq) } ?: 0.0

// --------------------------------------------------------------- el filtro
/** Lo que suena: las 24 bandas (o null), la preamplificación total y los filtros paramétricos. */
data class EqCurve(val gains: List<Double>?, val preamp: Double, val bands: List<PeqBand>) {
    val flat: Boolean get() = preamp == 0.0 && (gains == null || gains.all { it == 0.0 }) && bands.none { it.active }

    /** La curva (dB) en `freq`: las bandas interpoladas en escala logarítmica, más los paramétricos. */
    fun db(freq: Double, rate: Int): Double {
        var db = preamp
        if (gains != null) db += interp(log2(max(freq, 1.0)), LOG_FREQS, gains.toDoubleArray())
        if (bands.isNotEmpty()) db += responseDb(freq, bands, rate)
        return db
    }
}

/**
 * Respuesta al impulso de fase mínima que sigue la curva. Fase mínima: sin retardo añadido, y la misma
 * fase que tendrían los filtros paramétricos por separado. Tarda decenas de ms: nunca en el hilo de audio.
 */
fun designKernel(curve: EqCurve, rate: Int): FloatArray {
    val high = rate > 50000
    var length = if (high) 16384 else 8192  // suficiente para separar las bandas graves
    // Un filtro estrecho en graves resuena más: hasta ×4
    val ring = ringSeconds(curve.bands)
    while (length < (if (high) 65536 else 32768) && length < 12 * ring * rate) length *= 2
    val n = 4 * length
    val fft = FftD(n)
    // Cepstro real del logaritmo de la magnitud → espectro de fase mínima con la misma magnitud
    val re = DoubleArray(n)
    val im = DoubleArray(n)
    val gains = curve.gains?.toDoubleArray()
    for (k in 0..n / 2) {
        val freq = k.toDouble() * rate / n
        var db = curve.preamp
        if (gains != null) db += interp(log2(max(freq, 1.0)), LOG_FREQS, gains)
        if (curve.bands.isNotEmpty()) db += responseDb(freq, curve.bands, rate)
        re[k] = db * (ln(10.0) / 20)
        if (k in 1 until n / 2) re[n - k] = re[k]
    }
    fft.inverse(re, im)  // espectro real y par → cepstro real
    for (i in 0 until n) { re[i] /= n; im[i] = 0.0 }
    for (i in 1 until n / 2) re[i] *= 2.0
    for (i in n / 2 + 1 until n) re[i] = 0.0
    fft.forward(re, im)
    // exp() complejo
    for (i in 0 until n) {
        val m = exp(re[i])
        val ph = im[i]
        re[i] = m * cos(ph); im[i] = m * sin(ph)
    }
    fft.inverse(re, im)
    val kernel = FloatArray(length) { (re[it] / n).toFloat() }
    val fade = length / 8
    for (i in 0 until fade) {
        kernel[length - fade + i] *= (0.5 * (1 + cos(PI * i / (fade - 1)))).toFloat()
    }
    return kernel
}

// ------------------------------------------------------- texto (Equalizer APO)
private val KINDS = mapOf(
    "PK" to "PK", "PEQ" to "PK", "MODAL" to "PK", "LS" to "LS", "LSC" to "LS", "LSQ" to "LS", "HS" to "HS",
    "HSC" to "HS", "HSQ" to "HS", "LP" to "LP", "LPQ" to "LP", "HP" to "HP", "HPQ" to "HP", "NO" to "NO", "BP" to "BP",
)
private val NAMES = mapOf("LS" to "LSC", "HS" to "HSC", "LP" to "LPQ", "HP" to "HPQ")
private const val NUM = """([+-]?\d[\d.,]*)"""
private val FILTER_RE = Regex("""\s*Filter\s*\d*\s*:\s*(ON|OFF)\s+(\w+)(.*)""", RegexOption.IGNORE_CASE)
private val PREAMP_RE = Regex("""\s*Preamp\s*:\s*$NUM\s*dB""", RegexOption.IGNORE_CASE)
private val CHANNEL_RE = Regex("""\s*Channel\s*:\s*(.+)""", RegexOption.IGNORE_CASE)

private fun value(pattern: String, text: String): Double? {
    val m = Regex(pattern, RegexOption.IGNORE_CASE).find(text) ?: return null
    var number = m.groupValues[1]
    // «1,234.5» (miles) o «63,5» (coma decimal)
    number = if ('.' in number) number.replace(",", "") else number.replace(",", ".")
    return number.toDoubleOrNull()
}

class ParseResult(val preamp: Double, val bands: List<PeqBand>, val skipped: Int)

/** Lee un archivo de Equalizer APO, AutoEQ o REW. IllegalArgumentException, con el motivo, si no sirve. */
fun parseApo(text: String): ParseResult {
    var preamp = 0.0
    val bands = mutableListOf<PeqBand>()
    var skipped = 0
    for (line in text.lines()) {
        CHANNEL_RE.matchEntire(line)?.let {
            if (it.groupValues[1].trim().lowercase() != "all") {
                throw IllegalArgumentException("El archivo tiene filtros distintos para cada canal, y Nómada aplica los mismos a los dos.")
            }
        }
        if (PREAMP_RE.find(line)?.range?.first == 0) {
            preamp += value("""Preamp\s*:\s*$NUM""", line) ?: 0.0
            continue
        }
        val m = FILTER_RE.matchEntire(line) ?: continue
        val (state, name, rest) = m.destructured
        if (name.uppercase() == "NONE") continue  // REW: «ON None» es un hueco vacío
        val kind = KINDS[name.uppercase()]?.let { FilterType.of(it) }
        val freq = value("""\bFc\s+$NUM\s*Hz""", rest)
        // «LS 6dB», «LSC 10 dB»: pendiente en vez de Q. Leerlos a medias daría otra curva
        if (kind == null || freq == null || Regex("""^\s*[\d.,]+\s*dB""", RegexOption.IGNORE_CASE).containsMatchIn(rest) ||
            Regex("""\bBW\b""").containsMatchIn(rest)
        ) {
            skipped++
            continue
        }
        bands += PeqBand(
            kind, state.uppercase() == "ON", freq,
            value("""\bGain\s+$NUM\s*dB""", rest) ?: 0.0,
            value("""\bQ\s+$NUM""", rest) ?: 0.71,
        ).clean()
    }
    if (bands.isEmpty()) throw IllegalArgumentException("El archivo no tiene filtros paramétricos que Nómada pueda leer.")
    skipped += max(0, bands.size - PEQ_MAX_BANDS)
    return ParseResult(cleanPreamp(preamp), bands.take(PEQ_MAX_BANDS), skipped)
}

private fun g(v: Double): String {
    val s = "%.10g".format(java.util.Locale.ROOT, v).trimEnd('0').trimEnd('.')
    return if ('e' in s) v.toString() else s
}

fun toApo(preamp: Double, bands: List<PeqBand>): String = buildString {
    append("Preamp: ${g(preamp)} dB\n")
    bands.forEachIndexed { i, b ->
        val gain = if (b.type.hasGain) " Gain ${g(b.gain)} dB" else ""
        append("Filter ${i + 1}: ${if (b.enabled) "ON" else "OFF"} ${NAMES[b.type.code] ?: b.type.code} Fc ${g(b.freq)} Hz$gain Q ${g(b.q)}\n")
    }
}

/** El preamplificador que deja el realce más alto en 0 dB: así los filtros no hacen saturar. */
fun autoPreamp(bands: List<PeqBand>, rate: Int = 48000): Double {
    var peak = 0.0
    val steps = 4000
    for (i in 0 until steps) {
        val f = 10 * (24000.0 / 10).pow(i.toDouble() / (steps - 1))
        peak = max(peak, responseDb(f, bands, rate))
    }
    return cleanPreamp(-kotlin.math.ceil(peak * 10 - 1e-6) / 10)
}
