package io.github.gimi34.nomada.audio

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.log10
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt

/** Frames por bloque de la convolución: el retardo que añade el ecualizador (~21 ms a 48 kHz). */
const val EQ_BLOCK = 1024

// ====================================================================== ecualizador
/**
 * Un filtro FIR ya partido en trozos de [EQ_BLOCK] y pasado a frecuencia (con el 1/n incluido), listo
 * para [Convolver]. Se arma fuera del hilo de audio. `null` en su lugar = paso directo.
 */
class PartitionedKernel(val version: Int, val rate: Int, val re: Array<FloatArray>, val im: Array<FloatArray>) {
    val parts: Int get() = re.size

    companion object {
        fun of(kernel: FloatArray, version: Int, rate: Int, block: Int = EQ_BLOCK): PartitionedKernel {
            val n = 2 * block
            val fft = FftF(n)
            val parts = (kernel.size + block - 1) / block
            val re = Array(parts) { FloatArray(n) }
            val im = Array(parts) { FloatArray(n) }
            for (j in 0 until parts) {
                val r = re[j]
                for (i in 0 until block) {
                    val k = j * block + i
                    if (k < kernel.size) r[i] = kernel[k] / n
                }
                fft.forward(r, im[j])
            }
            return PartitionedKernel(version, rate, re, im)
        }
    }
}

/**
 * Convolución por bloques (overlap-save con particiones uniformes) del mismo filtro en los dos canales:
 * va todo en una sola FFT compleja, con el izquierdo como parte real y el derecho como imaginaria. No
 * añade retardo más allá del propio bloque.
 *
 * Al cambiar de filtro, ese bloque hace un fundido entre el viejo y el nuevo: mover un control no chasquea.
 */
class Convolver(private val block: Int = EQ_BLOCK) {
    private val MIN_PARTS = (8192 + block - 1) / block
    private val n = 2 * block
    private val fft = FftF(n)
    private val bufRe = FloatArray(n)  // [bloque anterior | bloque nuevo]
    private val bufIm = FloatArray(n)
    private var fdlRe = emptyArray<FloatArray>()  // espectros de los últimos bloques; el más nuevo en `pos`
    private var fdlIm = emptyArray<FloatArray>()
    private var pos = -1
    private val accRe = FloatArray(n)
    private val accIm = FloatArray(n)
    private val oldL = FloatArray(block)
    private val oldR = FloatArray(block)
    private var used: PartitionedKernel? = null

    fun reset() {
        bufRe.fill(0f); bufIm.fill(0f)
        for (a in fdlRe) a.fill(0f)
        for (a in fdlIm) a.fill(0f)
    }

    /** Filtra un bloque de `block` frames en el sitio. `right` null: mono. */
    fun process(kernel: PartitionedKernel?, left: FloatArray, right: FloatArray?) {
        System.arraycopy(bufRe, block, bufRe, 0, block)
        System.arraycopy(bufIm, block, bufIm, 0, block)
        System.arraycopy(left, 0, bufRe, block, block)
        if (right != null) System.arraycopy(right, 0, bufIm, block, block)

        // Siempre al menos lo que ocupa un filtro normal (8192 coeficientes): al activarlo, ya tiene historia
        val parts = max(MIN_PARTS, max(kernel?.parts ?: 0, used?.parts ?: 0))
        if (parts > fdlRe.size) grow(parts)
        if (fdlRe.isNotEmpty()) {
            // Se guarda siempre, también sin filtro: al activarlo ya tiene lo que sonó antes
            pos = (pos + 1) % fdlRe.size
            System.arraycopy(bufRe, 0, fdlRe[pos], 0, n)
            System.arraycopy(bufIm, 0, fdlIm[pos], 0, n)
            fft.forward(fdlRe[pos], fdlIm[pos])
        }
        val old = used
        used = kernel
        if (kernel === old) {
            if (kernel != null) filter(kernel, left, right)
            return
        }
        if (old != null) filter(old, oldL, if (right != null) oldR else null)
        else { System.arraycopy(left, 0, oldL, 0, block); if (right != null) System.arraycopy(right, 0, oldR, 0, block) }
        if (kernel != null) filter(kernel, left, right)
        for (i in 0 until block) {
            val t = (i + 1).toFloat() / block
            left[i] = oldL[i] + (left[i] - oldL[i]) * t
            if (right != null) right[i] = oldR[i] + (right[i] - oldR[i]) * t
        }
    }

    /** El bloque nuevo filtrado con `kernel`, en outL/outR. */
    private fun filter(kernel: PartitionedKernel, outL: FloatArray, outR: FloatArray?) {
        accRe.fill(0f); accIm.fill(0f)
        val size = fdlRe.size
        for (j in 0 until kernel.parts) {
            val slot = (pos - j + size) % size
            val xr = fdlRe[slot]; val xi = fdlIm[slot]
            val hr = kernel.re[j]; val hi = kernel.im[j]
            for (k in 0 until n) {
                val a = xr[k]; val b = xi[k]; val c = hr[k]; val d = hi[k]
                accRe[k] += a * c - b * d
                accIm[k] += a * d + b * c
            }
        }
        fft.inverse(accRe, accIm)
        System.arraycopy(accRe, block, outL, 0, block)
        if (outR != null) System.arraycopy(accIm, block, outR, 0, block)
    }

    private fun grow(parts: Int) {
        // Los espectros guardados siguen valiendo: se reordenan para que el más nuevo quede en `pos`
        val size = fdlRe.size
        val newRe = Array(parts) { FloatArray(n) }
        val newIm = Array(parts) { FloatArray(n) }
        for (age in 0 until size) {
            val from = (pos - age + size) % size
            System.arraycopy(fdlRe[from], 0, newRe[size - 1 - age], 0, n)
            System.arraycopy(fdlIm[from], 0, newIm[size - 1 - age], 0, n)
        }
        fdlRe = newRe; fdlIm = newIm
        pos = size - 1  // -1 si estaba vacío: el próximo va al 0
        if (pos < 0) pos = parts - 1
    }
}

// ====================================================================== crossfeed
/**
 * Crossfeed para audífonos: un poco de cada canal pasa al otro, más bajo, sin agudos y algo más tarde,
 * como al escuchar con altavoces. Con PB un paso bajo de un polo:
 *   I' = I - g·PB(I - D)    D' = D + g·PB(I - D)
 * La suma I + D no se toca: lo que suena centrado (la voz, el bajo) queda idéntico.
 */
class CrossfeedDsp {
    private var side = 0.0   // estado del paso bajo
    private var gain = 0.0   // g aplicado (se lleva en rampa hacia el objetivo)

    fun reset() { side = 0.0 }

    fun process(left: FloatArray, right: FloatArray, frames: Int, settings: CrossfeedSettings, rate: Int) {
        val target = if (settings.enabled) 1.0 / (1 + 10.0.pow(-settings.level / 20)) else 0.0
        if (target == 0.0 && gain == 0.0) { side = 0.0; return }
        val decay = 2 * PI * settings.cutoff / rate
        val e = exp(-decay)
        val norm = 1 - e  // ganancia unidad en continua
        val start = gain
        for (i in 0 until frames) {
            val g = if (start == target) target else start + (target - start) * (i + 1) / frames
            side = (left[i] - right[i]) + e * side
            val crossed = (g * norm * side).toFloat()
            left[i] -= crossed
            right[i] += crossed
        }
        gain = target
    }
}

// ====================================================================== limitador
/** Coeficientes por fase del filtro de sobremuestreo del True Peak. */
const val TP_TAPS = 16
private const val HALF = TP_TAPS / 2
private const val LOOKAHEAD_S = 0.005
private const val RELEASE_DB = 10.0  // la recuperación es lo que tarda en recuperar estos dB

/**
 * Filtro de interpolación del True Peak (BS.1770): para cada punto intermedio entre dos muestras, los
 * coeficientes que lo dan a partir de 16 muestras. ×4 por debajo de 96 kHz, ×2 hasta 192 kHz. Sinc con
 * ventana de Kaiser; cada fase deja pasar la continua tal cual.
 */
fun oversampler(rate: Int): Array<FloatArray>? {
    val factor = if (rate < 96000) 4 else if (rate < 192000) 2 else return null
    val half = factor * TP_TAPS / 2
    val m = (-half..half).toList()
    val beta = 6.0
    val len = m.size
    fun i0(x: Double): Double { var sum = 1.0; var term = 1.0; var k = 1; while (k < 50) { term *= (x / (2 * k)).pow(2); sum += term; k++ }; return sum }
    val h = DoubleArray(len) { idx ->
        val x = m[idx].toDouble() / factor
        val sinc = if (x == 0.0) 1.0 else sin(PI * x) / (PI * x)
        val r = 2.0 * idx / (len - 1) - 1
        sinc * i0(beta * sqrt(max(0.0, 1 - r * r))) / i0(beta)
    }
    return Array(factor - 1) { p0 ->
        val p = p0 + 1
        val phase = DoubleArray(TP_TAPS) { k -> h.getOrElse(p + k * factor) { 0.0 } }
        val sum = phase.sum()
        // Invertida: se multiplica por la ventana de muestras en su orden natural
        FloatArray(TP_TAPS) { k -> (phase[TP_TAPS - 1 - k] / sum).toFloat() }
    }
}

/**
 * Limitador True Peak: la salida no pasa del techo, también entre muestras. Mira [LOOKAHEAD_S] por
 * delante para bajar la ganancia antes de que llegue el pico: ese es su retardo, que es el mismo
 * activado o no (así encenderlo no corta el sonido). Lo que no llega al umbral sale idéntico. La misma
 * ganancia en todos los canales: la imagen estéreo no se mueve.
 */
class LimiterDsp(private val rate: Int, private val channels: Int) {
    private val ahead = max(HALF, (LOOKAHEAD_S * rate).roundToInt())
    /** Muestras que espera cada una. */
    val delay = ahead + HALF
    private val phases = oversampler(rate)

    // Últimas TP_TAPS muestras, dos veces seguidas: la ventana siempre es contigua, en [hp + 1, hp + TP_TAPS]
    private val hist = Array(channels) { FloatArray(2 * TP_TAPS) }
    private var hp = TP_TAPS - 1
    // Las que esperan para salir
    private val lineLen = delay + 1
    private val line = Array(channels) { FloatArray(lineLen) }
    private var lp = 0
    private var lastGap = 0.0  // pico del hueco entre la muestra analizada anterior y esta
    private var last = 0.0     // atenuación (dB), con su recuperación
    // Máximo de las últimas ahead + 1 atenuaciones (cola monótona): lo que viene, adelantado
    private val cap = ahead + 2
    private val qIdx = LongArray(cap)
    private val qVal = DoubleArray(cap)
    private var qHead = 0
    private var qCount = 0
    private var index = 0L
    // Media de los últimos ahead + 1 máximos: baja y sube en rampa, y nunca atenúa de menos
    private val avg = DoubleArray(ahead + 1)
    private var ap = 0
    private var avgSum = 0.0
    private var skip = delay  // al arrancar no sale nada hasta llenar el retardo

    @Volatile private var peakReduction = 0f

    /** La mayor atenuación (dB) desde la última consulta. */
    fun takeReduction(): Float = peakReduction.also { peakReduction = 0f }

    fun reset() {
        for (h in hist) h.fill(0f)
        for (l in line) l.fill(0f)
        hp = TP_TAPS - 1; lp = 0; lastGap = 0.0; last = 0.0
        qHead = 0; qCount = 0; index = 0L
        avg.fill(0.0); ap = 0; avgSum = 0.0
        skip = delay
    }

    /**
     * Procesa `frames` frames de `input` (un FloatArray por canal) y escribe en `output` lo que ya puede
     * sonar, desde `outOffset`; devuelve cuántos frames escribió (al arrancar, hasta `delay` menos).
     */
    fun process(input: Array<FloatArray>, frames: Int, output: Array<FloatArray>, outOffset: Int, s: LimiterSettings): Int {
        val threshold = min(s.threshold, s.ceiling)
        val room = s.ceiling - threshold
        val step = RELEASE_DB * 1000 / s.release / rate  // dB por muestra
        var written = 0
        var peakRed = peakReduction.toDouble()
        for (f in 0 until frames) {
            // 1. Entra la muestra
            hp = if (hp == TP_TAPS - 1) 0 else hp + 1
            lp = if (lp == lineLen - 1) 0 else lp + 1
            for (c in 0 until channels) {
                val v = input[c][f]
                hist[c][hp] = v
                hist[c][hp + TP_TAPS] = v
                line[c][lp] = v
            }
            // 2. Pico de la que queda HALF atrás: el suyo y el de los huecos a cada lado
            var red = 0.0
            if (s.enabled) {
                val w = hp + 1  // ventana: las últimas TP_TAPS, de la más antigua a la nueva
                var gap = 0.0
                var sample = 0.0
                for (c in 0 until channels) {
                    val h = hist[c]
                    sample = max(sample, abs(h[w + TP_TAPS - 1 - HALF]).toDouble())
                    if (phases != null) for (ph in phases) {
                        var acc = 0f
                        for (k in 0 until TP_TAPS) acc += ph[k] * h[w + k]
                        gap = max(gap, abs(acc).toDouble())
                    }
                }
                val peak = max(sample, max(lastGap, gap))
                lastGap = gap
                val over = max(0.0, 20 * log10(max(peak, 1e-9)) - threshold)
                red = if (room > 0.01) over + room * kotlin.math.expm1(-over / room) else over
            } else {
                lastGap = 0.0
            }
            // 3. Recuperación: baja al momento y sube en línea recta
            last = max(red, last - step)
            if (last < 1e-9) last = 0.0
            // 4. Máximo de la ventana
            while (qCount > 0 && qVal[(qHead + qCount - 1) % cap] <= last) qCount--
            val slot = (qHead + qCount) % cap
            qIdx[slot] = index; qVal[slot] = last; qCount++
            while (qIdx[qHead] < index - ahead) { qHead = (qHead + 1) % cap; qCount-- }
            val advanced = qVal[qHead]
            index++
            // 5. Media
            avgSum += advanced - avg[ap]
            avg[ap] = advanced
            ap = if (ap == avg.size - 1) 0 else ap + 1
            if (avgSum < 1e-9) avgSum = 0.0
            val reduction = avgSum / avg.size
            // 6. Sale la de hace `delay`: la más antigua de la línea
            if (skip > 0) { skip--; continue }
            val out = if (lp == lineLen - 1) 0 else lp + 1
            if (reduction > 0.0) {
                val g = 10.0.pow(-reduction / 20).toFloat()
                for (c in 0 until channels) output[c][outOffset + written] = line[c][out] * g
                if (reduction > peakRed) peakRed = reduction
            } else {
                for (c in 0 until channels) output[c][outOffset + written] = line[c][out]
            }
            written++
        }
        peakReduction = peakRed.toFloat()
        return written
    }
}
