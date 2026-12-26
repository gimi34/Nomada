package io.github.gimi34.nomada.audio

import android.net.Uri
import androidx.media3.common.C
import androidx.media3.common.PlaybackParameters
import androidx.media3.common.Player
import androidx.media3.common.Timeline
import androidx.media3.common.audio.AudioProcessor
import androidx.media3.common.audio.AudioProcessor.AudioFormat
import androidx.media3.common.audio.AudioProcessorChain
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.audio.AudioSink
import androidx.media3.exoplayer.audio.ForwardingAudioSink
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Los efectos de Nómada, en el hilo del reproductor: ReplayGain y fundido → ecualizadores → crossfeed →
 * balance → limitador, como en la versión de escritorio. Recibe PCM de 16 bits o float, mono o estéreo,
 * y entrega float: los realces del ecualizador no se recortan aquí (el limitador es lo que los contiene).
 *
 * Siempre activo con esos formatos, aunque no haya ningún efecto: encender uno no reconfigura la salida
 * (eso cortaría el sonido).
 *
 * **Cambio de canción.** Media3 vacía la cadena al final de cada canción (queueEndOfStream) y la reinicia
 * (flush) con la siguiente, diciendo cuál es y desde qué posición. Entre dos canciones del mismo formato no
 * se pierde nada: lo que quedaba a medio bloque y el estado de los filtros pasan a la siguiente. (Al final
 * de la última canción, eso son ~25 ms que no llegan a sonar.)
 *
 * **Fundido.** Unos segundos antes del final se decodifica aparte la intro de la siguiente
 * ([SoundEngine.prepareIntro]) y se mezcla con el final de esta. Cuando la siguiente empieza de verdad, se
 * salta lo que ya sonó: el punto exacto se busca comparando las dos señales (la intro decodificada aparte
 * puede traer unos ms de más), y se le dice a Media3 cuántas muestras se saltaron para que la posición de
 * la canción siga siendo correcta.
 *
 * **Al ritmo.** Minuto y medio antes del final se prepara en otro hilo la transición entera ([AutoMix]):
 * las dos canciones estiradas a un tempo común. Al llegar al punto de mezcla suena esa transición en lugar
 * de la canción; lo que sobra de esta y el principio de la siguiente se saltan (y se avisa a Media3, como en
 * el fundido), y la siguiente sigue en vivo justo en el compás donde la deja la transición. Los dos empalmes
 * (en vivo → preparado → en vivo) duran 30 ms, y el desfase del decodificador se mide antes de cada uno.
 */
@UnstableApi
class SoundProcessor : AudioProcessor {
    private var pending = AudioFormat.NOT_SET
    private var pendingInput = AudioFormat.NOT_SET
    private var format = AudioFormat.NOT_SET
    private var inputFormat = AudioFormat.NOT_SET
    private var channels = 0
    private var rate = 0

    private val inL = FloatArray(EQ_BLOCK)
    private val inR = FloatArray(EQ_BLOCK)
    private var fill = 0
    private val convolver = Convolver()
    private val crossfeed = CrossfeedDsp()
    private var limiter: LimiterDsp? = null
    private var outL = FloatArray(0)
    private var outR = FloatArray(0)

    private var buffer: ByteBuffer = AudioProcessor.EMPTY_BUFFER
    private var output: ByteBuffer = AudioProcessor.EMPTY_BUFFER
    private var inputEnded = false
    private var framesIn = 0L   // de esta canción desde el último flush (también las saltadas)

    /** ReplayGain de la canción que llega: lo pone [NomadaSink] al configurarse; vale desde el próximo flush. */
    var pendingGainDb: Double? = null
    private var gainDb: Double? = null
    private var gain = 1f            // la ganancia aplicada (va en rampa hacia la de los ajustes)
    private var balanceL = 1f
    private var balanceR = 1f

    /** Muestras de la entrada que no se enviaron (lo que ya sonó en el fundido), desde el último flush. */
    var skippedFrames = 0L
        private set

    // ------------------------------------------------------------- fundido
    private class Stream(val startUs: Long, val durationUs: Long, val uri: Uri?, val nextId: String?, val nextUri: Uri?)

    private class Intro(val seconds: Int, val start: Long, val frames: Int) {
        @Volatile var audio: FloatArray? = null
        @Volatile var gainDb: Double? = null
        @Volatile var failed = false
        var requested = false
        var mixed = 0  // frames de la intro ya mezclados
    }

    private class Handover(val nextId: String, val mixed: Int, val endGain: Float, val audio: FloatArray)

    private var stream: Stream? = null
    private var intro: Intro? = null
    private var handover: Handover? = null    // la canción acabó con el fundido empezado
    private var dropping: Dropper? = null     // al empezar la siguiente: lo que se salta
    private var rampFrom = 1f                 // si el fundido no llegó al final, la siguiente sube hasta 1
    private var rampLeft = 0

    // ------------------------------------------------------------- al ritmo
    /** La transición que se está preparando para esta canción. */
    private class Beat {
        @Volatile var result: BeatMix? = null
        @Volatile var failed = false
        @Volatile var cancelled = false
    }

    /** La transición sonando: `k` muestras ya entregadas; `inB` = ya va por la canción que entra. */
    private class Running(val r: BeatMix, val nextId: String) {
        var k = 0
        var inB = false
        var shiftA = Dropper.UNKNOWN
        var shiftB = Dropper.UNKNOWN
        val window = FloatArray(WINDOW)
    }

    private var beat: Beat? = null
    private var running: Running? = null
    private var beatHandover: Running? = null

    override fun configure(input: AudioFormat): AudioFormat {
        val ok = (input.encoding == C.ENCODING_PCM_16BIT || input.encoding == C.ENCODING_PCM_FLOAT) &&
            input.channelCount in 1..2 && input.sampleRate > 0
        pending = if (ok) AudioFormat(input.sampleRate, input.channelCount, C.ENCODING_PCM_FLOAT) else AudioFormat.NOT_SET
        pendingInput = if (ok) input else AudioFormat.NOT_SET
        return pending
    }

    override fun isActive() = pending != AudioFormat.NOT_SET

    override fun queueInput(input: ByteBuffer) {
        if (!input.hasRemaining()) return
        buffer.clear()  // la cadena solo da más entrada cuando la salida anterior ya se consumió
        val frames = input.remaining() / inputFormat.bytesPerFrame
        ensureOutput(frames + EQ_BLOCK)
        input.order(ByteOrder.nativeOrder())
        val float = inputFormat.encoding == C.ENCODING_PCM_FLOAT
        val s = SoundEngine.settings
        val target = targetGain(gainDb)
        val step = (target - gain) / EQ_BLOCK
        planFade(s.crossfade)
        planBeat(s.crossfade)
        val base = stream?.let { it.startUs * rate / 1_000_000 } ?: 0L
        beat?.let { b ->
            val r = b.result
            if (running == null && r != null && stream?.nextId != null) {
                // Tiene que dar tiempo a medir el desfase antes del empalme: si llega tarde, paso normal
                if (base + framesIn < r.mix.start - SHIFT_AHEAD) running = Running(r, stream!!.nextId!!)
                beat = null
            } else if (b.failed) beat = null
        }
        // La intro tiene que estar lista al empezar el fundido: si entra tarde, se notaría el salto
        intro?.let { if (it.audio == null && !it.failed && framesIn + frames > it.start) it.failed = true }
        val fade = intro?.takeIf { it.audio != null && !it.failed }
        val introGain = if (fade != null && s.replayGain) fade.gainDb?.let { 10.0.pow(it / 20).toFloat() } ?: 1f else 1f
        val stereo = channels == 2
        for (f in 0 until frames) {
            val l: Float
            val r: Float
            if (float) { l = input.getFloat(); r = if (stereo) input.getFloat() else l }
            else { l = input.getShort() / 32768f; r = if (stereo) input.getShort() / 32768f else l }
            val d = dropping
            if (d != null) {
                if (d.drop(l, r)) { skippedFrames++; continue }
                dropping = null
            }
            if (gain != target) gain = if (abs(target - gain) <= abs(step)) target else gain + step
            var a = l * gain
            var b = r * gain
            if (rampLeft > 0) {
                val g = 1f - (1f - rampFrom) * rampLeft / RAMP
                a *= g; b *= g; rampLeft--
            }
            val run = running
            if (run != null) {
                val p = base + framesIn + f
                val mix = run.r.mix
                if (!run.inB) {
                    run.shiftA = measureShift(run, p, mix.start, l, r, run.r.refA, run.shiftA)
                    if (p >= mix.start - known(run.shiftA)) {
                        val k = run.k
                        if (k >= mix.frames) { skippedFrames++; continue }  // el resto de esta ya sonó estirado
                        val w = min(1f, k.toFloat() / max(1, mix.seam))
                        a = a * (1 - w) + mix.audio[2 * k] * w
                        b = b * (1 - w) + mix.audio[2 * k + 1] * w
                        run.k = k + 1
                    }
                } else {
                    run.shiftB = measureShift(run, p, mix.join, l, r, run.r.refB, run.shiftB)
                    val k = run.k
                    if (k < mix.frames) {
                        a = mix.audio[2 * k]; b = mix.audio[2 * k + 1]
                        run.k = k + 1
                    } else if (p < mix.join - known(run.shiftB)) {
                        skippedFrames++; continue  // el principio de esta ya sonó estirado
                    } else {
                        val j = k - mix.frames
                        if (j < mix.seam) {
                            val w = j.toFloat() / mix.seam
                            a = mix.audio[2 * k] * (1 - w) + a * w
                            b = mix.audio[2 * k + 1] * (1 - w) + b * w
                            run.k = k + 1
                        } else running = null
                    }
                }
            }
            val pos = framesIn + f
            if (fade != null && pos >= fade.start) {
                val k = (pos - fade.start).toInt()
                val audio = fade.audio!!
                val t = min(1f, k.toFloat() / fade.frames)
                val ga = cos(t * PI / 2).toFloat()
                if (k < audio.size / 2) {
                    val gb = sin(t * PI / 2).toFloat() * introGain
                    a = a * ga + audio[2 * k] * gb
                    b = b * ga + audio[2 * k + 1] * gb
                    fade.mixed = k + 1
                } else {
                    a *= ga; b *= ga  // la canción dura más de lo que decía y la intro ya se acabó
                }
            }
            inL[fill] = if (stereo) a else (a + b) / 2
            inR[fill] = b
            if (++fill == EQ_BLOCK) runBlock()
        }
        framesIn += frames
        input.position(input.limit())
        maybeRequestIntro()
        publish()
    }

    override fun queueEndOfStream() {
        // Lo que queda a medio bloque y en el limitador sigue con la siguiente canción (ver la clase)
        if (inputEnded) return
        inputEnded = true
        val fade = intro
        val audio = fade?.audio
        val next = stream?.nextId
        handover = if (fade != null && audio != null && !fade.failed && fade.mixed > 0 && next != null) {
            val t = min(1f, fade.mixed.toFloat() / fade.frames)
            Handover(next, fade.mixed, sin(t * PI / 2).toFloat(), audio)
        } else null
        beatHandover = running?.takeIf { !it.inB && it.k > 0 }
    }

    override fun getOutput(): ByteBuffer {
        val out = output
        output = AudioProcessor.EMPTY_BUFFER
        return out
    }

    override fun isEnded() = inputEnded && output === AudioProcessor.EMPTY_BUFFER

    override fun flush(streamMetadata: AudioProcessor.StreamMetadata) = restart(streamMetadata)

    @Deprecated("Media3 llama a flush(StreamMetadata)")
    override fun flush() = restart(AudioProcessor.StreamMetadata.DEFAULT)

    private fun restart(meta: AudioProcessor.StreamMetadata) {
        var continues = inputEnded && limiter != null && pending == format  // la anterior acabó sola
        if (pending != AudioFormat.NOT_SET && (pending != format || limiter == null)) {
            format = pending
            channels = format.channelCount
            rate = format.sampleRate
            limiter = LimiterDsp(rate, channels)
            outL = FloatArray(EQ_BLOCK); outR = FloatArray(EQ_BLOCK)
            SoundEngine.setRate(rate)
            continues = false
        }
        if (pending != AudioFormat.NOT_SET) inputFormat = pendingInput
        SoundEngine.processor = this
        gainDb = pendingGainDb
        SoundEngine.trackGainDb.value = gainDb
        if (!continues) {
            fill = 0
            convolver.reset()
            crossfeed.reset()
            limiter?.reset()
            gain = targetGain(gainDb)
        }
        // Media3 puede reiniciar dos veces seguidas al cambiar de canción: si no llegó audio entre
        // medias, lo que había que saltar sigue pendiente
        val carried = if (continues && framesIn == 0L) dropping else null
        val carriedRun = if (continues && framesIn == 0L) running?.takeIf { it.inB } else null
        stream = streamOf(meta)
        val h = handover
        handover = null
        dropping = carried
        val bh = beatHandover
        beatHandover = null
        running = carriedRun
        if (carriedRun == null && continues && bh != null && (stream?.startUs ?: Long.MAX_VALUE) < 500_000 && idOf(meta) == bh.nextId) {
            bh.inB = true
            running = bh
            gain = targetGain(gainDb)  // la transición ya trae la ganancia de las dos
        }
        beat?.cancelled = true
        beat = null
        if (carried == null) rampLeft = 0
        if (carried == null && continues && h != null && (stream?.startUs ?: Long.MAX_VALUE) < 500_000 && idOf(meta) == h.nextId) {
            dropping = Dropper(h.mixed, h.audio)
            gain = targetGain(gainDb)  // la intro ya sonaba con su propia ganancia
            if (h.endGain < 0.999f) { rampFrom = h.endGain; rampLeft = RAMP }
        }
        intro = null
        buffer.clear()
        output = AudioProcessor.EMPTY_BUFFER
        inputEnded = false
        framesIn = 0
        skippedFrames = 0
    }

    override fun reset() {
        inputEnded = false
        restart(AudioProcessor.StreamMetadata.DEFAULT)
        pending = AudioFormat.NOT_SET
        pendingInput = AudioFormat.NOT_SET
        format = AudioFormat.NOT_SET
        inputFormat = AudioFormat.NOT_SET
        limiter = null
        buffer = AudioProcessor.EMPTY_BUFFER
        if (SoundEngine.processor === this) SoundEngine.processor = null
    }

    fun takeReduction(): Float = limiter?.takeReduction() ?: 0f

    // ----------------------------------------------------------- canciones
    private fun targetGain(db: Double?) =
        if (SoundEngine.settings.replayGain) db?.let { 10.0.pow(it / 20).toFloat() } ?: 1f else 1f

    private fun idOf(meta: AudioProcessor.StreamMetadata): String? = runCatching {
        val uid = meta.periodUid ?: return null
        if (meta.timeline.isEmpty) return null
        val period = meta.timeline.getPeriodByUid(uid, Timeline.Period())
        meta.timeline.getWindow(period.windowIndex, Timeline.Window()).mediaItem.mediaId
    }.getOrNull()

    /** Qué canción empieza, cuánto dura y cuál va después (con repetir y aleatorio). */
    private fun streamOf(meta: AudioProcessor.StreamMetadata): Stream? = runCatching {
        val tl = meta.timeline
        val uid = meta.periodUid ?: return null
        if (tl.isEmpty) return null
        val period = tl.getPeriodByUid(uid, Timeline.Period())
        val window = tl.getWindow(period.windowIndex, Timeline.Window())
        val repeat = SoundEngine.repeatMode
        val next = if (repeat == Player.REPEAT_MODE_ONE) C.INDEX_UNSET
        else tl.getNextWindowIndex(period.windowIndex, repeat, SoundEngine.shuffle)
        val nextWindow = if (next == C.INDEX_UNSET) null else tl.getWindow(next, Timeline.Window())
        Stream(
            meta.positionOffsetUs, window.durationUs, window.mediaItem.localConfiguration?.uri,
            nextWindow?.mediaItem?.mediaId, nextWindow?.mediaItem?.localConfiguration?.uri,
        )
    }.getOrNull()

    /** El fundido de esta canción con la siguiente, si hace falta y se puede (o se quita si se apagó). */
    private fun planFade(seconds: Int) {
        val current = intro
        if (current != null && (current.seconds == seconds || current.mixed > 0)) return
        intro = null
        val st = stream ?: return
        if (seconds <= 0 || st.nextUri == null || st.durationUs == C.TIME_UNSET) return
        // Como en escritorio: no en canciones muy cortas (lo de la siguiente lo mira prepareIntro, porque
        // Media3 aún no sabe cuánto dura)
        if (st.durationUs < 3L * seconds * 1_000_000) return
        val start = (st.durationUs - seconds * 1_000_000L - st.startUs) * rate / 1_000_000
        if (start <= framesIn) return  // ya se está dentro (al buscar cerca del final): paso normal
        intro = Intro(seconds, start, seconds * rate)
    }

    /** La transición al ritmo con la siguiente: se pide minuto y medio antes del final. */
    private fun planBeat(mode: Int) {
        if (mode != CROSSFADE_BEAT) { beat?.cancelled = true; beat = null; return }
        if (beat != null || running != null) return
        val st = stream ?: return
        val uri = st.uri ?: return
        val next = st.nextUri ?: return
        if (st.durationUs == C.TIME_UNSET) return
        val duration = st.durationUs * rate / 1_000_000
        val pos = st.startUs * rate / 1_000_000 + framesIn
        // Al arrastrar la barra de posición no se prepara una por cada salto: un segundo sonando primero
        if (duration < AutoMix.MIN_DURATION_S * rate || framesIn < rate) return
        if (pos < duration - AutoMix.LEAD_S * rate || pos > duration - 12L * rate) return
        val b = Beat()
        beat = b
        SoundEngine.prepareBeat(uri, next, rate, channels, targetGain(gainDb), { b.cancelled }) { result ->
            if (result == null) b.failed = true else b.result = result
        }
    }

    /**
     * Mide el desfase entre lo que llega y lo que se decodificó aparte, con un trozo que termina bastante
     * antes de `target` (el empalme). Devuelve el desfase (o el que ya se sabía).
     */
    private fun measureShift(run: Running, p: Long, target: Long, l: Float, r: Float, ref: FloatArray?, known: Int): Int {
        if (known != Dropper.UNKNOWN) return known
        val w0 = target - SHIFT_AHEAD
        if (p < w0) return known
        if (ref == null || p >= w0 + WINDOW) return 0  // sin referencia, o ya se pasó la ventana
        val i = (p - w0).toInt()
        run.window[i] = (l + r) / 2
        return if (i == WINDOW - 1) findShift(run.window, ref) else known
    }

    private fun known(shift: Int) = if (shift == Dropper.UNKNOWN) 0 else shift

    private fun maybeRequestIntro() {
        val fade = intro ?: return
        val uri = stream?.nextUri ?: return
        if (fade.requested || framesIn < fade.start - INTRO_LEAD_S * rate) return
        fade.requested = true
        // Un segundo de más: la duración que da Media3 puede quedarse algo corta
        SoundEngine.prepareIntro(uri, rate, channels, fade.frames + rate, 2L * fade.seconds * 1_000_000) { audio, gainDb ->
            fade.gainDb = gainDb
            if (audio == null) fade.failed = true else fade.audio = audio
        }
    }

    /**
     * Al empezar la siguiente: se salta lo que ya sonó en el fundido. La intro decodificada aparte puede
     * venir desplazada unas muestras (el retardo del códec, que Media3 sí recorta): antes de llegar al
     * punto de corte se mide ese desplazamiento comparando un trozo de las dos señales.
     */
    internal class Dropper(private val mixed: Int, private val intro: FloatArray) {
        private val windowStart = mixed - 8192
        private val window = FloatArray(WINDOW)
        private var p = 0
        var shift = if (windowStart < MIN_LAG) 0 else UNKNOWN  // la intro va `shift` muestras por delante
            private set

        /** true = esta muestra ya sonó. */
        fun drop(l: Float, r: Float): Boolean {
            if (shift == UNKNOWN && p >= windowStart) {
                window[p - windowStart] = (l + r) / 2
                if (p - windowStart == WINDOW - 1) shift = measure()
            }
            val end = mixed - (if (shift == UNKNOWN) 0 else shift)
            if (p < end) { p++; return true }
            return false
        }

        private fun measure(): Int {
            val introFrames = intro.size / 2
            val mono = FloatArray(WINDOW + MIN_LAG + MAX_LAG) { i ->
                val k = windowStart - MIN_LAG + i
                if (k in 0 until introFrames) (intro[2 * k] + intro[2 * k + 1]) / 2 else 0f
            }
            return findShift(window, mono)
        }

        companion object { const val UNKNOWN = Int.MIN_VALUE }
    }

    // ----------------------------------------------------------------- bloques
    private fun runBlock() {
        fill = 0
        val s = SoundEngine.settings
        val k = SoundEngine.kernel?.takeIf { it.rate == rate }
        val stereo = channels == 2
        convolver.process(k, inL, if (stereo) inR else null)
        if (stereo) {
            crossfeed.process(inL, inR, EQ_BLOCK, s.crossfeed, rate)
            // Balance, en rampa a lo largo del bloque
            val tl = min(1.0, 1 - s.balance).toFloat()
            val tr = min(1.0, 1 + s.balance).toFloat()
            if (tl != 1f || tr != 1f || balanceL != 1f || balanceR != 1f) {
                for (i in 0 until EQ_BLOCK) {
                    val t = (i + 1).toFloat() / EQ_BLOCK
                    inL[i] *= balanceL + (tl - balanceL) * t
                    inR[i] *= balanceR + (tr - balanceR) * t
                }
                balanceL = tl; balanceR = tr
            }
        }
        val lim = limiter ?: return
        val written = lim.process(if (stereo) arrayOf(inL, inR) else arrayOf(inL), EQ_BLOCK,
            if (stereo) arrayOf(outL, outR) else arrayOf(outL), 0, s.limiter)
        for (i in 0 until written) {
            buffer.putFloat(outL[i])
            if (stereo) buffer.putFloat(outR[i])
        }
    }

    private fun ensureOutput(frames: Int) {
        val need = (frames + (limiter?.delay ?: 0)) * max(1, format.bytesPerFrame) + buffer.position()
        if (buffer.capacity() < need) {
            val bigger = ByteBuffer.allocateDirect(max(need, 2 * buffer.capacity())).order(ByteOrder.nativeOrder())
            buffer.flip()
            bigger.put(buffer)
            buffer = bigger
        }
    }

    /** Lo escrito pasa a ser la salida (la anterior ya se consumió: así trabaja la cadena de Media3). */
    private fun publish() {
        if (buffer.position() == 0) return
        buffer.flip()
        output = buffer
    }

    companion object {
        private const val SHIFT_AHEAD = 8192  // el desfase se mide con un trozo que empieza esto antes del empalme
        private const val RAMP = 2048
        private const val INTRO_LEAD_S = 6  // la intro se decodifica este tiempo antes del fundido
        internal const val WINDOW = 2048
        internal const val MIN_LAG = 1024
        internal const val MAX_LAG = 3072
    }
}

/** Lo que [SoundEngine.prepareBeat] deja hecho: la transición y, para medir los desfases, un trozo de cada canción. */
class BeatMix(val mix: AutoMix.Mix, val refA: FloatArray?, val refB: FloatArray?)

/**
 * Cuántas muestras va por delante `ref` (mono, empieza [SoundProcessor.MIN_LAG] antes de la ventana) respecto
 * a `window` (lo que llegó). 0 si no se parecen lo bastante o es silencio.
 */
internal fun findShift(window: FloatArray, ref: FloatArray): Int {
    val w = SoundProcessor.WINDOW
    val minLag = SoundProcessor.MIN_LAG
    val maxLag = SoundProcessor.MAX_LAG
    var energy = 0.0
    for (v in window) energy += v * v
    if (energy < 1e-6) return 0  // silencio: da igual
    var best = 0
    var bestScore = 0.0
    for (lag in -minLag..maxLag) {
        val base = lag + minLag
        if (base + w > ref.size) break
        var sum = 0.0
        var e = 0.0
        for (j in 0 until w) {
            val v = ref[base + j]
            sum += window[j] * v
            e += v * v
        }
        if (e < 1e-9) continue
        val score = sum / sqrt(energy * e)
        if (score > bestScore) { bestScore = score; best = lag }
    }
    return if (bestScore > 0.6) best else 0
}

/**
 * La cadena de procesos del reproductor: solo los efectos de Nómada. Sin cambio de velocidad ni salto de
 * silencios (la app no los usa); lo que «se salta» son las muestras de la siguiente canción que ya sonaron
 * en el fundido, y con eso Media3 corrige la posición.
 */
@UnstableApi
class SoundChain(private val processor: SoundProcessor) : AudioProcessorChain {
    override fun getAudioProcessors(): Array<AudioProcessor> = arrayOf(processor)
    override fun applyPlaybackParameters(p: PlaybackParameters): PlaybackParameters = PlaybackParameters.DEFAULT
    override fun applySkipSilenceEnabled(enabled: Boolean) = false
    override fun getMediaDuration(playoutDuration: Long) = playoutDuration
    override fun getSkippedOutputFrameCount() = processor.skippedFrames
}

/** La salida de audio de Media3, que además lee el ReplayGain de cada canción al configurarse con ella. */
@UnstableApi
class NomadaSink(sink: AudioSink, private val processor: SoundProcessor) : ForwardingAudioSink(sink) {
    override fun configure(config: AudioSink.AudioSinkConfig) {
        processor.pendingGainDb = replayGainDb(config.format.metadata)
        super.configure(config)
    }
}
