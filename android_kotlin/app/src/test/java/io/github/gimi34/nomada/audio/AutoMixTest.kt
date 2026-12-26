package io.github.gimi34.nomada.audio

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.sin
import kotlin.random.Random

class AutoMixTest {
    private val rate = 24000  // con hop exacto (rate / 100), como 44100 y 48000

    /** Una «canción» a `bpm`: bombo en cada pulso, charles a contratiempo y bajo que cambia en cada compás. */
    private fun song(bpm: Double, seconds: Double, offset: Double = 0.1, seed: Int = 1): FloatArray {
        val n = (seconds * rate).toInt()
        val out = FloatArray(n * 2)
        val period = 60.0 / bpm
        val random = Random(seed)
        val notes = doubleArrayOf(55.0, 73.4, 65.4, 49.0)
        for (i in 0 until n) {
            val t = i.toDouble() / rate - offset
            var v = 0.0
            if (t >= 0) {
                val beat = (t / period).toInt()
                val inBeat = t - beat * period
                v += 0.6 * sin(2 * PI * 60 * inBeat) * exp(-inBeat * 18)                // bombo
                val off = inBeat - period / 2
                if (off >= 0) v += 0.15 * (random.nextDouble() * 2 - 1) * exp(-off * 60)  // charles
                val bar = beat / 4
                v += 0.2 * sin(2 * PI * notes[bar % 4] * t) * (if (beat % 4 == 0) 1.0 else 0.6)  // bajo
            }
            out[2 * i] = v.toFloat(); out[2 * i + 1] = v.toFloat()
        }
        return out
    }

    private fun mono(x: FloatArray) = FloatArray(x.size / 2) { (x[2 * it] + x[2 * it + 1]) / 2 }

    @Test
    fun findsTempo() {
        for (bpm in doubleArrayOf(96.0, 120.0, 128.0)) {
            val g = Rhythm.findGrid(mono(song(bpm, 40.0)), rate, 10.0 to 30.0)
            assertNotNull("sin rejilla a $bpm", g)
            assertEquals("periodo a $bpm", 60 / bpm, g!!.period, 60 / bpm * 0.01)
            // Los pulsos caen sobre los golpes de bombo (empiezan en 0,1 s)
            val phase = Rhythm.pmod(g.start - 0.1, g.period)
            assertTrue("fase $phase a $bpm", phase < 0.03 || g.period - phase < 0.03)
        }
    }

    @Test
    fun stretchKeepsAudio() {
        val x = song(120.0, 6.0)
        val y = AutoMix.stretch(x, rate, doubleArrayOf(0.0, 4.0), doubleArrayOf(1.0, 5.0))
        assertTrue(abs(((4.0 + AutoMix.SEAM_S) * rate).toInt() - y.size / 2) <= 1)
        // Sin cambio de tempo, sale lo mismo que entra (desde el segundo 1)
        var err = 0.0
        var ref = 0.0
        for (i in rate / 10 until 3 * rate) {
            val a = x[2 * (i + rate)]
            err += (y[2 * i] - a) * (y[2 * i] - a)
            ref += a * a
        }
        assertTrue("error ${err / ref}", err / ref < 0.01)
    }

    @Test
    fun mixesAtTempo() {
        val tail = song(120.0, AutoMix.TAIL_S.toDouble(), seed = 2)
        val head = song(126.0, AutoMix.HEAD_S.toDouble(), offset = 0.3, seed = 3)
        val p = AutoMix.plan(mono(tail), mono(head), rate)
        assertNotNull(p)
        assertTrue("a tempo", p!!.matched)
        assertTrue(p.out.size - 1 in intArrayOf(8, 16, 32))
        for (k in 1 until p.out.size) assertTrue(p.out[k] > p.out[k - 1])
        // Los pulsos de la que sale y de la que entra están en sus rejillas
        for (t in p.a) assertTrue(abs(Rhythm.pmod(t - 0.1 + 0.25, 0.5) - 0.25) < 0.03)
        val mix = AutoMix.build(tail, (200.0 * rate).toLong(), head, rate)
        assertNotNull(mix)
        assertTrue(abs((p.out.last() * rate).toInt() - mix!!.frames) <= 1)
        assertEquals(mix.frames + mix.seam, mix.audio.size / 2)
        assertTrue(mix.audio.all { abs(it) <= 1.0001f })
    }
}
