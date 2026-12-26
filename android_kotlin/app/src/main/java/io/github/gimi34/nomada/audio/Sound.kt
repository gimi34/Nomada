package io.github.gimi34.nomada.audio

import io.github.gimi34.nomada.library.Profiles
import io.github.gimi34.nomada.library.writeProfileJson
import android.content.Context
import android.os.Handler
import android.os.HandlerThread
import android.os.Process
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import kotlin.math.pow
import java.util.concurrent.atomic.AtomicInteger

// ======================================================================= ajustes
data class EqSettings(
    val enabled: Boolean = false,
    val preamp: Double = 0.0,
    val gains: List<Double> = List(EQ_FREQUENCIES.size) { 0.0 },
) {
    val preset: String get() = presetOf(gains)
}

data class PeqSettings(val enabled: Boolean = false, val preamp: Double = 0.0, val bands: List<PeqBand> = emptyList())

data class CrossfeedSettings(val enabled: Boolean = false, val level: Double = -6.0, val cutoff: Double = 700.0) {
    val profile: String get() = CROSSFEED_PROFILES.entries.firstOrNull { it.value == level to cutoff }?.key ?: CUSTOM_PRESET
}

data class LimiterSettings(
    val enabled: Boolean = false,
    val ceiling: Double = -0.3,
    val threshold: Double = 0.0,
    val release: Double = 200.0,
)

data class SoundSettings(
    val eq: EqSettings = EqSettings(),
    val peq: PeqSettings = PeqSettings(),
    val crossfeed: CrossfeedSettings = CrossfeedSettings(),
    val limiter: LimiterSettings = LimiterSettings(),
    val crossfade: Int = 0,             // segundos de fundido entre canciones; 0 = sin fundido
    val replayGain: Boolean = false,    // igualar el volumen con las etiquetas ReplayGain
    val balance: Double = 0.0,          // -1 = solo izquierdo, 1 = solo derecho
) {
    /** Lo que hacen juntos los dos ecualizadores activados. */
    val curve: EqCurve
        get() {
            val gains = if (eq.enabled) eq.gains else null
            var preamp = if (eq.enabled) eq.preamp else 0.0
            val bands = if (peq.enabled) peq.bands.filter { it.active } else emptyList()
            if (peq.enabled) preamp += peq.preamp
            return EqCurve(gains, preamp, bands)
        }
}

/** Los tres ajustes clásicos de bs2b: el de J. Meier, el de Chu Moy y el suyo por defecto. */
val CROSSFEED_PROFILES = linkedMapOf("Suave" to (-9.5 to 650.0), "Medio" to (-6.0 to 700.0), "Intenso" to (-4.5 to 700.0))
val CROSSFEED_LEVEL = -15.0..-3.0
val CROSSFEED_CUTOFF = 300.0..2000.0
val LIMITER_CEILING = -6.0..0.0
val LIMITER_THRESHOLD = -12.0..0.0
val LIMITER_RELEASE = 20.0..1000.0
val CROSSFADE_SECONDS = listOf(0, 2, 4, 6, 8, 10, 12)
/** Valor de `crossfade` para la mezcla al ritmo ([AutoMix]). */
const val CROSSFADE_BEAT = -1

/** Un preset del paramétrico: es de la app, no de un perfil; sirve para todos. */
data class PeqPreset(val preamp: Double, val bands: List<PeqBand>)

// ======================================================================= guardado
/**
 * Los ajustes de sonido, en su propio archivo (`sonido.json`): mientras se arrastra un control cambian
 * decenas de veces por segundo, y se guardan medio segundo después del último cambio.
 */
class SoundStore private constructor(private val context: Context) {
    companion object {
        @Volatile private var instance: SoundStore? = null
        fun get(context: Context): SoundStore = instance ?: synchronized(this) {
            instance ?: SoundStore(context.applicationContext).also { instance = it }
        }
    }

    // Cada perfil tiene sus ajustes; los presets del paramétrico son de todos (van en el de Normal)
    private val base = File(context.filesDir, "sonido.json")
    @Volatile private var file = base
    @Volatile private var profileId = ""
    @Volatile private var dirty = false  // hay cambios sin escribir
    private val io = HandlerThread("Nomada-sonido", Process.THREAD_PRIORITY_BACKGROUND).apply { start() }
    private val ioHandler = Handler(io.looper)
    private val writeNow = Runnable { write() }

    private val _settings = MutableStateFlow(SoundSettings())
    private val _presets = MutableStateFlow<Map<String, PeqPreset>>(emptyMap())
    val settings: StateFlow<SoundSettings> = _settings
    val presets: StateFlow<Map<String, PeqPreset>> = _presets

    init {
        Profiles.init(context)
        open(Profiles.active.value.id)
    }

    /** Pasa a los ajustes de otro perfil (lo pendiente del anterior se escribe antes en su archivo). */
    @Synchronized
    fun switchTo(id: String) {
        if (id == profileId) return
        if (dirty) {
            dirty = false
            ioHandler.removeCallbacks(writeNow)
            val f = file
            val snap = _settings.value
            ioHandler.post { write(f, snap) }
        }
        open(id)
    }

    private fun open(id: String) {
        profileId = id
        file = File(Profiles.dir(context, id), "sonido.json")
        _settings.value = SoundSettings()
        read()
        SoundEngine.update(_settings.value)
    }

    fun update(change: (SoundSettings) -> SoundSettings) {
        val new = change(_settings.value)
        if (new == _settings.value) return
        _settings.value = new
        SoundEngine.update(new)
        dirty = true
        ioHandler.removeCallbacks(writeNow)
        ioHandler.postDelayed(writeNow, 500)
    }

    fun updateEq(change: (EqSettings) -> EqSettings) = update { it.copy(eq = change(it.eq)) }
    fun updatePeq(change: (PeqSettings) -> PeqSettings) = update { it.copy(peq = change(it.peq)) }
    fun updateCrossfeed(change: (CrossfeedSettings) -> CrossfeedSettings) = update { it.copy(crossfeed = change(it.crossfeed)) }
    fun updateLimiter(change: (LimiterSettings) -> LimiterSettings) = update { it.copy(limiter = change(it.limiter)) }

    fun savePreset(name: String, preset: PeqPreset) {
        _presets.value = _presets.value + (name to preset)
        ioHandler.post(writeNow)
    }

    fun removePreset(name: String) {
        _presets.value = _presets.value - name
        ioHandler.post(writeNow)
    }

    // ------------------------------------------------------------------ archivo
    private fun read() {
        val shared = runCatching { JSONObject(base.readText()) }.getOrNull()
        _presets.value = presetsOf(shared?.optJSONObject("peqPresets"))
        val json = runCatching { JSONObject(file.readText()) }.getOrNull() ?: return
        _settings.value = parse(json)
    }

    /** Los ajustes de sonido de un perfil, para duplicarlo o exportarlo. */
    @Synchronized
    fun profileSound(id: String): JSONObject =
        if (id == profileId) toJson(_settings.value)
        else runCatching { JSONObject(File(Profiles.dir(context, id), "sonido.json").readText()) }.getOrNull()?.let { toJson(parse(it)) } ?: toJson(SoundSettings())

    /** Cambia los ajustes de sonido de un perfil (null: los de fábrica). */
    @Synchronized
    fun setProfileSound(id: String, json: JSONObject?) {
        val s = parse(json ?: JSONObject())
        if (id == profileId) { update { s }; return }
        val target = File(Profiles.dir(context, id), "sonido.json")
        ioHandler.post { write(target, s) }
    }

    private fun parse(json: JSONObject) = SoundSettings(
            eq = json.optJSONObject("eq")?.let { o ->
                val gains = o.optJSONArray("gains")?.doubles()?.map(::snapGain)
                EqSettings(
                    o.optBoolean("enabled"), snapGain(o.optDouble("preamp", 0.0)),
                    gains?.takeIf { it.size == EQ_FREQUENCIES.size } ?: List(EQ_FREQUENCIES.size) { 0.0 },
                )
            } ?: EqSettings(),
            peq = json.optJSONObject("peq")?.let { o ->
                PeqSettings(o.optBoolean("enabled"), cleanPreamp(o.optDouble("preamp", 0.0)), bandsOf(o.optJSONArray("bands")))
            } ?: PeqSettings(),
            crossfeed = json.optJSONObject("crossfeed")?.let { o ->
                CrossfeedSettings(
                    o.optBoolean("enabled"),
                    o.optDouble("level", -6.0).coerceIn(CROSSFEED_LEVEL),
                    o.optDouble("cutoff", 700.0).coerceIn(CROSSFEED_CUTOFF),
                )
            } ?: CrossfeedSettings(),
            limiter = json.optJSONObject("limiter")?.let { o ->
                LimiterSettings(
                    o.optBoolean("enabled"),
                    o.optDouble("ceiling", -0.3).coerceIn(LIMITER_CEILING),
                    o.optDouble("threshold", 0.0).coerceIn(LIMITER_THRESHOLD),
                    o.optDouble("release", 200.0).coerceIn(LIMITER_RELEASE),
                )
            } ?: LimiterSettings(),
            crossfade = json.optInt("crossfade", 0).takeIf { it in CROSSFADE_SECONDS || it == CROSSFADE_BEAT } ?: 0,
            replayGain = json.optBoolean("replayGain", false),
            balance = json.optDouble("balance", 0.0).takeIf { it.isFinite() }?.coerceIn(-1.0, 1.0) ?: 0.0,
        )

    private fun presetsOf(o: JSONObject?): Map<String, PeqPreset> = o?.let {
        it.keys().asSequence().mapNotNull { name ->
            val p = it.optJSONObject(name) ?: return@mapNotNull null
            name to PeqPreset(cleanPreamp(p.optDouble("preamp", 0.0)), bandsOf(p.optJSONArray("bands")))
        }.toMap()
    } ?: emptyMap()

    private fun write() { dirty = false; write(file, _settings.value) }

    private fun write(target: File, s: SoundSettings) {
        val json = toJson(s)
        val presets = JSONObject().apply {
            for ((name, p) in _presets.value) put(name, JSONObject().put("preamp", p.preamp).put("bands", bandsJson(p.bands)))
        }
        runCatching { writeProfileJson(target, json, base, mapOf("peqPresets" to presets)) }
    }

    private fun toJson(s: SoundSettings): JSONObject = JSONObject()
            .put("eq", JSONObject().put("enabled", s.eq.enabled).put("preamp", s.eq.preamp).put("gains", JSONArray(s.eq.gains)))
            .put("peq", JSONObject().put("enabled", s.peq.enabled).put("preamp", s.peq.preamp).put("bands", bandsJson(s.peq.bands)))
            .put("crossfeed", JSONObject().put("enabled", s.crossfeed.enabled).put("level", s.crossfeed.level).put("cutoff", s.crossfeed.cutoff))
            .put("limiter", JSONObject().put("enabled", s.limiter.enabled).put("ceiling", s.limiter.ceiling)
                .put("threshold", s.limiter.threshold).put("release", s.limiter.release))
            .put("crossfade", s.crossfade).put("replayGain", s.replayGain).put("balance", s.balance)
}

private fun JSONArray.doubles(): List<Double> = (0 until length()).map { optDouble(it, 0.0) }

private fun bandsOf(arr: JSONArray?): List<PeqBand> {
    arr ?: return emptyList()
    return (0 until arr.length()).mapNotNull { i ->
        val o = arr.optJSONObject(i) ?: return@mapNotNull null
        val type = FilterType.of(o.optString("type")) ?: return@mapNotNull null
        PeqBand(type, o.optBoolean("enabled", true), o.optDouble("freq", 1000.0), o.optDouble("gain", 0.0), o.optDouble("q", 0.71)).clean()
    }.take(PEQ_MAX_BANDS)
}

private fun bandsJson(bands: List<PeqBand>) = JSONArray(bands.map {
    JSONObject().put("type", it.type.code).put("enabled", it.enabled).put("freq", it.freq).put("gain", it.gain).put("q", it.q)
})

// ======================================================================= motor
/**
 * El puente entre los ajustes (hilo principal) y el proceso de audio (hilo del reproductor): el filtro de
 * los ecualizadores se diseña en un hilo propio, y el audio toma el último que esté listo.
 */
object SoundEngine {
    @Volatile var settings = SoundSettings(); private set
    /** Repetir y aleatorio del reproductor (para saber cuál es la siguiente): los pone PlaybackService. */
    @Volatile var repeatMode = 0
    @Volatile var shuffle = false
    /** ReplayGain de la canción que suena (dB, sin aplicar el ajuste), o null si no trae etiquetas. */
    val trackGainDb = kotlinx.coroutines.flow.MutableStateFlow<Double?>(null)
    @Volatile private var appContext: Context? = null
    private val intro by lazy {
        Handler(HandlerThread("Nomada-intro", Process.THREAD_PRIORITY_BACKGROUND).apply { start() }.looper)
    }

    fun init(context: Context) { appContext = context.applicationContext }

    /**
     * Prepara la intro de la siguiente canción para el fundido, en su hilo: `done(audio, ganancia)`,
     * con audio null si no se pudo (formato distinto, archivo corto o ilegible).
     */
    @androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
    fun prepareIntro(uri: android.net.Uri, rate: Int, channels: Int, frames: Int, minDurationUs: Long, done: (FloatArray?, Double?) -> Unit) {
        val context = appContext ?: return done(null, null)
        intro.post {
            val gain = replayGainDb(readAudioFormat(context, uri)?.metadata)
            done(decodeHead(context, uri, rate, channels, frames, minDurationUs), gain)
        }
    }
    private val mixer by lazy {
        Handler(HandlerThread("Nomada-mezcla", Process.THREAD_PRIORITY_BACKGROUND).apply { start() }.looper)
    }

    /**
     * Prepara en su hilo la transición al ritmo de `a` (la que suena, con ganancia `gainA`) a `b`:
     * `done(mezcla)`, o null si no se puede (formatos distintos, sin con qué mezclar, cancelada).
     */
    @androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
    fun prepareBeat(a: android.net.Uri, b: android.net.Uri, rate: Int, channels: Int, gainA: Float, cancelled: () -> Boolean, done: (BeatMix?) -> Unit) {
        val context = appContext ?: return done(null)
        mixer.post {
            if (cancelled()) return@post done(null)
            val result = runCatching { buildBeat(context, a, b, rate, channels, gainA, cancelled) }
                .onFailure { android.util.Log.w("Nomada", "mezcla al ritmo", it) }.getOrNull()
            done(if (cancelled()) null else result)
        }
    }

    @androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
    private fun buildBeat(context: Context, a: android.net.Uri, b: android.net.Uri, rate: Int, channels: Int, gainA: Float, cancelled: () -> Boolean): BeatMix? {
        val (tail, total) = decodeAudio(context, a, rate, channels, tail = AutoMix.TAIL_S * rate, timeoutMs = 30_000, cancelled = cancelled) ?: return null
        if (total < AutoMix.MIN_DURATION_S.toLong() * rate) return null
        val (head, _) = decodeAudio(context, b, rate, channels, head = AutoMix.HEAD_S * rate, timeoutMs = 15_000, cancelled = cancelled) ?: return null
        if (cancelled()) return null
        val gainB = if (settings.replayGain) replayGainDb(readAudioFormat(context, b)?.metadata)?.let { 10.0.pow(it / 20).toFloat() } ?: 1f else 1f
        if (gainA != 1f) for (i in tail.indices) tail[i] *= gainA
        if (gainB != 1f) for (i in head.indices) head[i] *= gainB
        val mix = AutoMix.build(tail, total, head, rate) ?: return null
        // La siguiente no puede llegar a su punto de entrada mientras aún suena la transición
        val restA = total - mix.start
        if (mix.frames - restA > mix.join - 4096) return null
        fun ref(audio: FloatArray, target: Long): FloatArray? {
            val from = target - 8192 - SoundProcessor.MIN_LAG
            val n = SoundProcessor.WINDOW + SoundProcessor.MIN_LAG + SoundProcessor.MAX_LAG
            if (from < 0 || from + n > audio.size / 2) return null
            return FloatArray(n) { val k = (from + it).toInt(); (audio[2 * k] + audio[2 * k + 1]) / 2 }
        }
        val offset = total - tail.size / 2
        return BeatMix(mix, ref(tail, mix.start - offset), ref(head, mix.join))
    }

    /** El filtro de los ecualizadores para [rate]; null = no hace falta (curva plana). */
    @Volatile var kernel: PartitionedKernel? = null; private set
    @Volatile private var rate = 0
    /** Lo que se está procesando, para el indicador del limitador. */
    @Volatile var processor: SoundProcessor? = null

    private val version = AtomicInteger()
    private val designer by lazy {
        Handler(HandlerThread("Nomada-filtros", Process.THREAD_PRIORITY_DEFAULT).apply { start() }.looper)
    }

    fun update(new: SoundSettings) {
        val changed = new.curve != settings.curve
        settings = new
        if (changed) redesign()
    }

    /** Lo llama el proceso de audio al saber a qué frecuencia de muestreo va a sonar. */
    fun setRate(r: Int) {
        if (r != rate) {
            rate = r
            redesign()
        }
    }

    private fun redesign() {
        val v = version.incrementAndGet()
        designer.post {
            if (v != version.get()) return@post  // ya hay otro cambio detrás: este no se llega a oír
            val r = rate
            val curve = settings.curve
            val k = if (r == 0 || curve.flat) null else PartitionedKernel.of(designKernel(curve, r), v, r)
            if (v == version.get()) kernel = k
        }
    }

    /** Atenuación máxima (dB) del limitador desde la última consulta. */
    fun takeReduction(): Float = processor?.takeReduction() ?: 0f
}
