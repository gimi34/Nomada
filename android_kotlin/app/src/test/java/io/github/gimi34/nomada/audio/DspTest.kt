package io.github.gimi34.nomada.audio

import androidx.media3.common.C
import androidx.media3.common.audio.AudioProcessor
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.log10
import kotlin.math.pow
import kotlin.math.sin
import kotlin.random.Random

class DspTest {
    @Test
    fun fftMatchesDft() {
        val n = 16
        val rnd = Random(1)
        val re = DoubleArray(n) { rnd.nextDouble(-1.0, 1.0) }
        val im = DoubleArray(n) { rnd.nextDouble(-1.0, 1.0) }
        val r2 = re.copyOf(); val i2 = im.copyOf()
        FftD(n).forward(r2, i2)
        for (k in 0 until n) {
            var sr = 0.0; var si = 0.0
            for (t in 0 until n) {
                val a = -2 * PI * k * t / n
                sr += re[t] * cos(a) - im[t] * sin(a)
                si += re[t] * sin(a) + im[t] * cos(a)
            }
            assertEquals(sr, r2[k], 1e-9); assertEquals(si, i2[k], 1e-9)
        }
        FftD(n).inverse(r2, i2)
        for (t in 0 until n) assertEquals(re[t], r2[t] / n, 1e-9)
    }

    /** El filtro diseñado suena como la curva pedida (gráfico + paramétrico). */
    @Test
    fun kernelFollowsCurve() {
        val rate = 48000
        val curve = EqCurve(presetGains("Rock"), -2.0, listOf(PeqBand(FilterType.PK, true, 3000.0, -6.0, 2.0), PeqBand(FilterType.HS, true, 8000.0, 3.0, 0.7)))
        val kernel = designKernel(curve, rate)
        var worst = 0.0
        var f = 40.0
        while (f < 18000) {
            var sr = 0.0; var si = 0.0
            for (t in kernel.indices) {
                val a = -2 * PI * f * t / rate
                sr += kernel[t] * cos(a); si += kernel[t] * sin(a)
            }
            val got = 20 * log10(hypot(sr, si))
            worst = maxOf(worst, abs(got - curve.db(f, rate)))
            f *= 1.07
        }
        assertTrue("error máximo $worst dB", worst < 0.3)
    }

    /** La convolución por bloques da lo mismo que la directa, en los dos canales. */
    @Test
    fun convolverMatchesDirect() {
        val rnd = Random(2)
        val taps = FloatArray(3000) { (rnd.nextDouble(-1.0, 1.0) * 0.999.pow(it)).toFloat() }
        val pk = PartitionedKernel.of(taps, 1, 48000)
        val blocks = 6
        val l = FloatArray(EQ_BLOCK * blocks) { rnd.nextFloat() - 0.5f }
        val r = FloatArray(EQ_BLOCK * blocks) { rnd.nextFloat() - 0.5f }
        val conv = Convolver()
        val outL = FloatArray(l.size); val outR = FloatArray(r.size)
        for (b in 0 until blocks) {
            val bl = l.copyOfRange(b * EQ_BLOCK, (b + 1) * EQ_BLOCK)
            val br = r.copyOfRange(b * EQ_BLOCK, (b + 1) * EQ_BLOCK)
            conv.process(if (b == 0) null else pk, bl, br)  // el primero, sin filtro: el cambio no debe romper nada
            bl.copyInto(outL, b * EQ_BLOCK); br.copyInto(outR, b * EQ_BLOCK)
        }
        for (i in 2 * EQ_BLOCK until l.size) {
            var el = 0.0; var er = 0.0
            for (k in taps.indices) if (i - k >= 0) { el += taps[k] * l[i - k]; er += taps[k] * r[i - k] }
            assertEquals("L $i", el, outL[i].toDouble(), 2e-3)
            assertEquals("R $i", er, outR[i].toDouble(), 2e-3)
        }
    }

    /** Lo centrado (L = R) no cambia; la suma L + R tampoco. */
    @Test
    fun crossfeedKeepsCenter() {
        val n = 2048
        val l = FloatArray(n) { sin(it * 0.05f) }
        val r = l.copyOf()
        CrossfeedDsp().process(l, r, n, CrossfeedSettings(true), 48000)
        for (i in 0 until n) { assertEquals(sin(i * 0.05f), l[i], 1e-6f); assertEquals(l[i], r[i], 1e-6f) }
        val a = FloatArray(n) { sin(it * 0.01f) }
        val b = FloatArray(n) { 0f }
        val sum = FloatArray(n) { a[it] + b[it] }
        CrossfeedDsp().process(a, b, n, CrossfeedSettings(true), 48000)
        for (i in 0 until n) assertEquals(sum[i], a[i] + b[i], 1e-5f)
        assertTrue(b.maxOf { abs(it) } > 0.1f)  // algo pasó al otro canal
    }

    /** El limitador no pasa del techo, ni entre muestras; lo bajo sale idéntico (con su retardo). */
    @Test
    fun limiterHoldsCeiling() {
        val rate = 48000
        val settings = LimiterSettings(true, ceiling = -1.0, threshold = -1.0, release = 100.0)
        val lim = LimiterDsp(rate, 2)
        val n = rate
        val inL = FloatArray(n) { (1.8 * sin(2 * PI * 11025.3 * it / rate + 0.3) * (if (it in 10000..30000) 1.0 else 0.2)).toFloat() }
        val inR = FloatArray(n) { (0.5 * sin(2 * PI * 440 * it / rate)).toFloat() }
        val outL = FloatArray(n); val outR = FloatArray(n)
        val written = lim.process(arrayOf(inL, inR), n, arrayOf(outL, outR), 0, settings)
        assertEquals(n - lim.delay, written)
        // Pico real con sobremuestreo ×8 (más fino que el del limitador)
        val ceiling = 10.0.pow(-1.0 / 20)
        var peak = 0.0
        for (i in 8 until written - 8) for (p in 0 until 8) {
            var acc = 0.0
            for (k in -8..8) { val x = k - p / 8.0; acc += outL[i + k] * (if (x == 0.0) 1.0 else sin(PI * x) / (PI * x)) }
            peak = maxOf(peak, abs(acc))
        }
        assertTrue("pico ${20 * log10(peak)} dBTP", 20 * log10(peak) < -1.0 + 0.35)
        assertTrue(outL.take(written).maxOf { abs(it) } <= ceiling + 1e-4)
        // Al principio (0,36 de amplitud, bajo el umbral) sale idéntico
        for (i in 0 until 5000) assertEquals(inL[i], outL[i], 0f)
        assertTrue(lim.takeReduction() > 5f)
    }

    @Test
    fun apoRoundTrip() {
        val text = "Preamp: -6.2 dB\nFilter 1: ON LSC Fc 105 Hz Gain 5,5 dB Q 0.7\nFilter 2: ON PK Fc 1,234.5 Hz Gain -3.3 dB Q 0.57\n" +
            "Filter 3: OFF HPQ Fc 20 Hz Q 0.7\nFilter 4: ON None\nFilter 5: ON LS 6dB Fc 100 Hz Gain 3 dB\n"
        val p = parseApo(text)
        assertEquals(-6.2, p.preamp, 1e-9)
        assertEquals(3, p.bands.size)
        assertEquals(1, p.skipped)
        assertEquals(PeqBand(FilterType.LS, true, 105.0, 5.5, 0.7), p.bands[0])
        assertEquals(1234.5, p.bands[1].freq, 1e-9)
        val again = parseApo(toApo(p.preamp, p.bands))
        assertEquals(p.bands, again.bands)
        assertEquals("1.4k", eqLabel(EQ_FREQUENCIES[14]))
        assertEquals("1k", eqLabel(EQ_FREQUENCIES[13]))
        assertEquals("20", eqLabel(EQ_FREQUENCIES[0]))
    }

    /**
     * Sin efectos, la salida es exactamente la entrada (en float). Entre dos canciones del mismo formato
     * no se pierde ni se repite nada: lo que queda a medio bloque pasa a la siguiente.
     */
    @Test
    fun processorPassThroughAndGapless() {
        val p = SoundProcessor()
        val out = p.configure(AudioProcessor.AudioFormat(44100, 2, C.ENCODING_PCM_16BIT))
        assertEquals(C.ENCODING_PCM_FLOAT, out.encoding)
        p.flush(AudioProcessor.StreamMetadata.DEFAULT)
        val rnd = Random(3)
        val samples = ShortArray(25_000 * 2) { rnd.nextInt(-20000, 20000).toShort() }
        val got = ArrayList<Float>()
        fun feed(from: Int, to: Int) {
            var at = from
            while (at < to) {
                val chunk = minOf(1500 * 2, to - at)
                val bb = ByteBuffer.allocateDirect(chunk * 2).order(ByteOrder.nativeOrder())
                for (i in 0 until chunk) bb.putShort(samples[at + i])
                bb.flip()
                p.queueInput(bb)
                assertEquals(0, bb.remaining())
                drain(p.output, got)
                at += chunk
            }
            p.queueEndOfStream()
            drain(p.output, got)
            assertTrue(p.isEnded)
        }
        feed(0, 10_001 * 2)  // la primera acaba a medio bloque
        p.flush(AudioProcessor.StreamMetadata.DEFAULT)
        feed(10_001 * 2, samples.size)
        // Solo falta lo último (medio bloque y el retardo del limitador)
        assertTrue(got.size > samples.size - 2 * (EQ_BLOCK + 300))
        for (i in got.indices) assertEquals("muestra $i", samples[i] / 32768f, got[i], 0f)
    }

    /** El punto de corte del fundido se encuentra aunque la intro decodificada venga desplazada. */
    @Test
    fun dropperFindsShift() {
        val rnd = Random(4)
        val n = 80_000
        val song = FloatArray(n) { (sin(it * 0.031) * 0.3 + rnd.nextDouble(-0.2, 0.2)).toFloat() }
        for (shift in listOf(0, 529, 1105, 2112, -300)) {
            val intro = FloatArray(n * 2)
            for (i in 0 until n) { val k = i - shift; val v = if (k in 0 until n) song[k] else 0f; intro[2 * i] = v; intro[2 * i + 1] = v }
            val mixed = 50_000
            val d = SoundProcessor.Dropper(mixed, intro)
            var first = -1
            for (i in 0 until n) if (!d.drop(song[i], song[i])) { first = i; break }
            assertEquals("desplazamiento $shift", mixed - shift, first)
        }
    }

    @Test
    fun replayGainTags() {
        val id3 = androidx.media3.common.Metadata(
            androidx.media3.extractor.metadata.id3.TextInformationFrame("TXXX", "REPLAYGAIN_TRACK_GAIN", listOf("-6.54 dB")),
            androidx.media3.extractor.metadata.id3.TextInformationFrame("TXXX", "replaygain_track_peak", listOf("0.988")),
        )
        assertEquals(-6.54, replayGainDb(id3)!!, 1e-9)
        // El pico limita la subida: con pico 0,5 no pasa de +6,02 dB
        val vorbis = androidx.media3.common.Metadata(
            androidx.media3.extractor.metadata.vorbis.VorbisComment("REPLAYGAIN_TRACK_GAIN", "+9,0 dB"),
            androidx.media3.extractor.metadata.vorbis.VorbisComment("REPLAYGAIN_TRACK_PEAK", "0.5"),
        )
        assertEquals(6.0206, replayGainDb(vorbis)!!, 1e-3)
        val opus = androidx.media3.common.Metadata(androidx.media3.extractor.metadata.vorbis.VorbisComment("R128_TRACK_GAIN", "-512"))
        assertEquals(3.0, replayGainDb(opus)!!, 1e-9)
        assertEquals(null, replayGainDb(androidx.media3.common.Metadata()))
    }

    private fun drain(b: ByteBuffer, into: MutableList<Float>) {
        b.order(ByteOrder.nativeOrder())
        while (b.remaining() >= 4) into += b.getFloat()
    }
}
