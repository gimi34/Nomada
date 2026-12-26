package io.github.gimi34.nomada.ui

import android.net.Uri
import android.provider.OpenableColumns
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ShowChart
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Compress
import androidx.compose.material.icons.rounded.Equalizer
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.Headphones
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CheckboxDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.setProgress
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.gimi34.nomada.audio.AutoEq
import io.github.gimi34.nomada.audio.CROSSFADE_BEAT
import io.github.gimi34.nomada.audio.CROSSFADE_SECONDS
import io.github.gimi34.nomada.audio.CROSSFEED_CUTOFF
import io.github.gimi34.nomada.audio.CROSSFEED_LEVEL
import io.github.gimi34.nomada.audio.CROSSFEED_PROFILES
import io.github.gimi34.nomada.audio.CUSTOM_PRESET
import io.github.gimi34.nomada.audio.CrossfeedSettings
import io.github.gimi34.nomada.audio.EQ_FREQUENCIES
import io.github.gimi34.nomada.audio.EQ_MAX_GAIN
import io.github.gimi34.nomada.audio.EQ_PRESETS
import io.github.gimi34.nomada.audio.EqCurve
import io.github.gimi34.nomada.audio.FilterType
import io.github.gimi34.nomada.audio.LIMITER_CEILING
import io.github.gimi34.nomada.audio.LIMITER_RELEASE
import io.github.gimi34.nomada.audio.LIMITER_THRESHOLD
import io.github.gimi34.nomada.audio.LimiterSettings
import io.github.gimi34.nomada.audio.PEQ_MAX_BANDS
import io.github.gimi34.nomada.audio.PEQ_PREAMP_RANGE
import io.github.gimi34.nomada.audio.PeqBand
import io.github.gimi34.nomada.audio.PeqPreset
import io.github.gimi34.nomada.audio.PeqSettings
import io.github.gimi34.nomada.audio.SoundEngine
import io.github.gimi34.nomada.library.SPEEDS
import io.github.gimi34.nomada.library.speedLabel
import io.github.gimi34.nomada.audio.SoundSettings
import io.github.gimi34.nomada.audio.SoundStore
import io.github.gimi34.nomada.audio.autoPreamp
import io.github.gimi34.nomada.audio.cleanPreamp
import io.github.gimi34.nomada.audio.eqLabel
import io.github.gimi34.nomada.audio.parseApo
import io.github.gimi34.nomada.audio.presetGains
import io.github.gimi34.nomada.audio.snapGain
import io.github.gimi34.nomada.audio.toApo
import io.github.gimi34.nomada.playback.rememberOutput
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import java.util.Locale
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.exp
import kotlin.math.ln
import kotlin.math.max
import kotlin.math.pow
import kotlin.math.roundToInt

// ===================================================================== formato
/** «1,5» con coma decimal y el signo menos tipográfico. */
fun decimal(v: Double, digits: Int): String {
    val text = String.format(Locale.ROOT, "%.${digits}f", abs(v)).replace('.', ',')
    val zero = text.all { it == '0' || it == ',' }
    return if (v < 0 && !zero) "−$text" else text
}

private fun db(v: Double) = (if (v > 0.0) "+" else "") + decimal(v, 1) + " dB"
private fun eqDb(v: Double) = when {
    v == 0.0 -> "0 dB"
    else -> (if (v > 0) "+" else "") + decimal(v, if (v % 1.0 != 0.0) 1 else 0) + " dB"
}
private fun hz(v: Double) = decimal(v, if (v < 100) 1 else 0) + " Hz"

@Composable
fun rememberSound(): SoundStore {
    val context = LocalContext.current
    return remember { SoundStore.get(context) }
}

/** Nombre del preset del paramétrico que coincide con lo que suena, o «Personalizado». */
private fun peqPreset(peq: PeqSettings, presets: Map<String, PeqPreset>): String =
    presets.entries.firstOrNull { it.value.preamp == peq.preamp && it.value.bands == peq.bands }?.key ?: CUSTOM_PRESET

/** Lo que dice «Sonido» en el índice de Ajustes. */
/** Lo que está activado; con `speed` (Podcast) la velocidad va en lugar del fundido. */
fun soundSummary(s: SoundSettings, speed: Float? = null): String = listOfNotNull(
    when {
        speed != null -> "Velocidad ${speedLabel(speed)}"
        s.crossfade == CROSSFADE_BEAT -> "Fundido al ritmo"
        s.crossfade > 0 -> "Fundido de ${s.crossfade} s"
        else -> "Sin fundido"
    },
    "ReplayGain".takeIf { s.replayGain },
    "Ecualizador".takeIf { s.eq.enabled },
    "Paramétrico".takeIf { s.peq.enabled },
    "Crossfeed".takeIf { s.crossfeed.enabled },
    "Limitador".takeIf { s.limiter.enabled },
).joinToString(" · ").ifEmpty { "Sin efectos" }

@Composable
fun SoundPage(what: String) {
    when (what) {
        "eq" -> EqualizerPage()
        "peq" -> ParametricPage()
        "headphones" -> HeadphonesPage()
        "crossfeed" -> CrossfeedPage()
        else -> LimiterPage()
    }
}

// ============================================================ Ajustes › Sonido
@Composable
fun SoundSettings() {
    val app = LocalApp.current
    val store = rememberSound()
    val s by store.settings.collectAsState()
    val presets by store.presets.collectAsState()
    val output = rememberOutput()
    SubPage("Sonido") {
        LazyColumn(contentPadding = PaddingValues(bottom = app.dockHeight + 16.dp)) {
            item { GroupHeader("Efectos") }
            item {
                Category(Icons.Rounded.Equalizer, "Ecualizador", if (s.eq.enabled) "Activado · ${s.eq.preset}" else "Desactivado") {
                    app.open(Page.SoundP("eq"))
                }
            }
            item {
                Category(
                    Icons.AutoMirrored.Rounded.ShowChart, "Ecualizador paramétrico",
                    if (s.peq.enabled) "Activado · ${peqPreset(s.peq, presets)}" else "Desactivado. Para corregir el sonido de tus audífonos",
                ) { app.open(Page.SoundP("peq")) }
            }
            item {
                Category(
                    Icons.Rounded.Headphones, "Crossfeed",
                    if (s.crossfeed.enabled) "Activado · ${s.crossfeed.profile}" else "Desactivado. Para escuchar con audífonos como con altavoces",
                ) { app.open(Page.SoundP("crossfeed")) }
            }
            item {
                Category(
                    Icons.Rounded.Compress, "Limitador",
                    if (s.limiter.enabled) "Activado · ${decimal(s.limiter.ceiling, 1)} dBTP" else "Desactivado. Evita que la música sature",
                ) { app.open(Page.SoundP("limiter")) }
            }
            if (app.podcast) item {
                // En Podcast no hay fundido (cortaría el final de un episodio): la velocidad va aquí
                val user by app.user.settings.collectAsState()
                GroupHeader("Velocidad")
                Pills(SPEEDS.map(::speedLabel), speedLabel(user.speed)) { name ->
                    val speed = SPEEDS.first { speedLabel(it) == name }
                    app.user.updateSettings { it.copy(speed = speed) }
                }
                Hint("Más rápido o más lento sin cambiar el tono de la voz. También se cambia con el botón de la izquierda en «Sonando».")
            } else item {
                GroupHeader("Transiciones")
                Text("Fundido entre canciones", fontSize = 16.sp, modifier = Modifier.padding(start = 20.dp, top = 4.dp, bottom = 8.dp))
                val options = listOf(0, CROSSFADE_BEAT) + CROSSFADE_SECONDS.drop(1)
                fun label(v: Int) = when (v) { 0 -> "Desactivado"; CROSSFADE_BEAT -> "Al ritmo"; else -> "$v s" }
                Pills(options.map(::label), label(s.crossfade)) { name ->
                    store.update { it.copy(crossfade = options.first { v -> label(v) == name }) }
                }
                Hint(
                    when (s.crossfade) {
                        0 -> "Las canciones siguen una tras otra, sin silencios entre ellas."
                        CROSSFADE_BEAT -> "Iguala el tempo y hace coincidir los compases, como un DJ. Si los ritmos son muy distintos, " +
                            "hace un fundido corto a compás. Se prepara minuto y medio antes del final; al cambiar tú de canción, no hay mezcla."
                        else -> "El final de cada canción se mezcla con el principio de la siguiente. Al cambiar tú de canción, no hay fundido."
                    },
                )
            }
            item {
                GroupHeader("Volumen")
                val trackGain by SoundEngine.trackGainDb.collectAsState()
                SwitchLine(
                    "Igualar volumen (ReplayGain)",
                    "Usa las etiquetas ReplayGain de cada canción para que todas suenen igual de fuerte. Las que no las tienen no cambian." +
                        (trackGain?.let { " Esta canción: ${db(it)}." } ?: ""),
                    s.replayGain,
                ) { on -> store.update { it.copy(replayGain = on) } }
            }
            item {
                GroupHeader("Salida")
                Row(Modifier.fillMaxWidth().padding(start = 20.dp, end = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text("Balance", fontSize = 16.sp)
                    Text("I", color = TextMain.copy(alpha = DIM), modifier = Modifier.padding(start = 16.dp, end = 4.dp))
                    NSlider(s.balance, -1.0, 1.0, { v -> store.update { it.copy(balance = (v * 20).roundToInt() / 20.0) } },
                        Modifier.weight(1f).height(44.dp), center = 0.0, label = "Balance",
                        text = if (s.balance == 0.0) "Centro" else "${abs(s.balance * 100).roundToInt()} % ${if (s.balance > 0) "derecha" else "izquierda"}")
                    Text("D", color = TextMain.copy(alpha = DIM), modifier = Modifier.padding(start = 4.dp))
                    TextButton(onClick = { store.update { it.copy(balance = 0.0) } }, enabled = s.balance != 0.0) {
                        Text("Centro", color = if (s.balance != 0.0) Accent else TextMain.copy(alpha = 0.4f))
                    }
                }
                Hint("Salida: ${output.label}. Los efectos se aplican antes de enviar el sonido, sea cual sea la salida.")
            }
        }
    }
}

// ================================================================= ecualizador
@Composable
private fun EqualizerPage() {
    val app = LocalApp.current
    val store = rememberSound()
    val s by store.settings.collectAsState()
    val eq = s.eq
    fun setGain(i: Int, v: Double) = store.updateEq { e ->
        e.copy(gains = e.gains.toMutableList().also { it[i] = snapGain(v) }, enabled = true)
    }
    SubPage("Ecualizador", actions = { AccentSwitch(eq.enabled) { on -> store.updateEq { it.copy(enabled = on) } } }) {
        LazyColumn(contentPadding = PaddingValues(bottom = app.dockHeight + 16.dp)) {
            item(key = "curve") {
                CurveCard(EqCurve(eq.gains, eq.preamp, emptyList()), eq.enabled)
            }
            item(key = "presets") {
                Pills(EQ_PRESETS.keys.toList(), eq.preset, Modifier.padding(top = 4.dp)) { name ->
                    val gains = presetGains(name)
                    // Margen para que los realces no saturen
                    store.updateEq { it.copy(gains = gains, preamp = snapGain(-max(0.0, gains.max())), enabled = true) }
                }
            }
            item(key = "hint") {
                Row(Modifier.fillMaxWidth().padding(end = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.weight(1f)) {
                        Hint("Toca el valor de una banda para dejarla en 0 dB. Si subes muchas, baja el preamplificador para que no sature.")
                    }
                    TextButton(onClick = { store.updateEq { it.copy(gains = List(EQ_FREQUENCIES.size) { 0.0 }, preamp = 0.0) } }) {
                        Text("Restablecer", color = Accent)
                    }
                }
            }
            item(key = "pre") {
                BandSlider("Pre", eq.preamp, -EQ_MAX_GAIN, EQ_MAX_GAIN, eqDb(eq.preamp), strong = true,
                    onChange = { v -> store.updateEq { it.copy(preamp = snapGain(v), enabled = true) } },
                    onTap = { store.updateEq { it.copy(preamp = 0.0) } })
                HorizontalDivider(Modifier.padding(horizontal = 20.dp, vertical = 4.dp), color = TextMain.copy(alpha = 0.08f))
            }
            itemsIndexed(EQ_FREQUENCIES.toList(), key = { i, _ -> "b$i" }) { i, f ->
                BandSlider(eqLabel(f), eq.gains[i], -EQ_MAX_GAIN, EQ_MAX_GAIN, eqDb(eq.gains[i]),
                    onChange = { v -> setGain(i, v) }, onTap = { setGain(i, 0.0) })
            }
            item(key = "foot") { Hint("Frecuencias en Hz. El cambio se oye al momento: mover un control no corta el sonido.") }
        }
    }
}

// ================================================================= paramétrico
private class NumberAsk(val title: String, val value: Double, val digits: Int, val apply: (Double) -> Unit)

@Composable
private fun ParametricPage() {
    val app = LocalApp.current
    val context = LocalContext.current
    val store = rememberSound()
    val s by store.settings.collectAsState()
    val presets by store.presets.collectAsState()
    val peq = s.peq
    val preset = peqPreset(peq, presets)
    var open by remember { mutableIntStateOf(-1) }
    var menu by remember { mutableStateOf(false) }
    var naming by remember { mutableStateOf(false) }
    var asking by remember { mutableStateOf<NumberAsk?>(null) }

    fun setBand(i: Int, change: (PeqBand) -> PeqBand) = store.updatePeq { p ->
        if (i !in p.bands.indices) p else p.copy(bands = p.bands.toMutableList().also { it[i] = change(it[i]).clean() })
    }

    /** Aplica unos filtros y los guarda como preset; si ya hay otro distinto con ese nombre, lo numera. */
    fun adopt(base: String, preamp: Double, bands: List<PeqBand>): String {
        val clean = base.trim().replace(Regex("""\s+"""), " ").take(94)
        var name = clean
        var n = 2
        val all = store.presets.value
        while (name == CUSTOM_PRESET || (all[name]?.let { it != PeqPreset(preamp, bands) } == true)) { name = "$clean ($n)"; n++ }
        open = -1
        store.updatePeq { PeqSettings(true, preamp, bands) }
        store.savePreset(name, PeqPreset(preamp, bands))
        return name
    }

    val importer = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri: Uri? ->
        uri ?: return@rememberLauncherForActivityResult
        val message = runCatching {
            val bytes = context.contentResolver.openInputStream(uri)!!.use { it.readBytes() }
            require(bytes.size <= 64 * 1024) { "El archivo es demasiado grande para ser de filtros." }
            val parsed = parseApo(bytes.toString(Charsets.UTF_8).removePrefix("\uFEFF"))
            val stem = context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
                if (c.moveToFirst()) c.getString(0) else null
            }?.substringBeforeLast('.')?.ifBlank { null } ?: "Importado"
            val name = adopt(stem, parsed.preamp, parsed.bands)
            "Filtros importados: $name" + if (parsed.skipped > 0) " (${parsed.skipped} no se pudieron leer)" else ""
        }.getOrElse { it.message ?: "No se pudo leer el archivo." }
        app.toast(message)
    }
    val exporter = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("text/plain")) { uri: Uri? ->
        uri ?: return@rememberLauncherForActivityResult
        val ok = runCatching {
            context.contentResolver.openOutputStream(uri)!!.use { it.write(toApo(peq.preamp, peq.bands).toByteArray()) }
        }.isSuccess
        app.toast(if (ok) "Filtros exportados" else "No se pudo guardar el archivo")
    }

    SubPage("Paramétrico", actions = {
        AccentSwitch(peq.enabled) { on -> store.updatePeq { it.copy(enabled = on) } }
        Box {
            IconButton(onClick = { menu = true }) { Icon(Icons.Rounded.MoreVert, "Más opciones") }
            DropdownMenu(expanded = menu, onDismissRequest = { menu = false }, containerColor = SurfaceHigh) {
                MenuEntry("Buscar mis audífonos…") { menu = false; app.open(Page.SoundP("headphones")) }
                MenuEntry("Importar archivo…") { menu = false; importer.launch(arrayOf("text/*", "application/octet-stream")) }
                MenuEntry("Exportar archivo…", enabled = peq.bands.isNotEmpty()) {
                    menu = false
                    exporter.launch((if (preset != CUSTOM_PRESET) preset else "Nómada") + ".txt")
                }
                MenuEntry("Guardar como preset…", enabled = peq.bands.isNotEmpty()) { menu = false; naming = true }
                MenuEntry("Eliminar este preset", enabled = preset != CUSTOM_PRESET) {
                    menu = false
                    store.removePreset(preset)
                    app.toast("Preset eliminado")
                }
                MenuEntry("Quitar todos los filtros", enabled = peq.bands.isNotEmpty()) {
                    menu = false
                    open = -1
                    store.updatePeq { it.copy(bands = emptyList(), preamp = 0.0) }
                }
            }
        }
    }) {
        LazyColumn(contentPadding = PaddingValues(bottom = app.dockHeight + 16.dp)) {
            item(key = "curve") { CurveCard(EqCurve(null, peq.preamp, peq.bands), peq.enabled) }
            item(key = "hint") {
                Hint(
                    if (peq.bands.isEmpty()) "Para corregir tus audífonos, busca tu modelo: Nómada trae las mediciones de miles. " +
                        "También puedes importar un archivo de AutoEQ, Equalizer APO o REW."
                    else "La curva de estos filtros. Toca un número para escribirlo.",
                )
            }
            if (peq.bands.isEmpty()) item(key = "find") {
                Row(Modifier.padding(horizontal = 16.dp, vertical = 4.dp)) {
                    PillButton(Icons.Rounded.Search, "Buscar mis audífonos", filled = true) { app.open(Page.SoundP("headphones")) }
                }
            }
            if (presets.isNotEmpty()) item(key = "presets") {
                Pills(presets.keys.sortedBy { it.lowercase() }, preset, Modifier.padding(vertical = 4.dp)) { name ->
                    val p = presets[name] ?: return@Pills
                    open = -1
                    store.updatePeq { PeqSettings(true, p.preamp, p.bands) }
                }
            }
            if (peq.bands.isNotEmpty()) {
                item(key = "pre") {
                    ValueRow("Preamplificador", db(peq.preamp), peq.preamp, PEQ_PREAMP_RANGE.start, PEQ_PREAMP_RANGE.endInclusive,
                        onChange = { v -> store.updatePeq { it.copy(preamp = cleanPreamp((v * 10).roundToInt() / 10.0)) } },
                        onTap = { asking = NumberAsk("Preamplificador (dB)", peq.preamp, 1) { v -> store.updatePeq { it.copy(preamp = cleanPreamp(v)) } } })
                    Row(Modifier.fillMaxWidth().padding(end = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                        Box(Modifier.weight(1f)) { Hint("Ajustar lo baja lo justo para que estos filtros no saturen.") }
                        TextButton(onClick = { store.updatePeq { it.copy(preamp = autoPreamp(it.bands)) } }) { Text("Ajustar", color = Accent) }
                    }
                }
            }
            itemsIndexed(peq.bands, key = { i, _ -> "f$i" }) { i, band ->
                FilterItem(
                    band, i, expanded = open == i,
                    onToggle = { open = if (open == i) -1 else i },
                    onChange = { change -> setBand(i, change) },
                    onAsk = { asking = it },
                    onRemove = {
                        open = -1
                        store.updatePeq { p -> p.copy(bands = p.bands.toMutableList().also { it.removeAt(i) }) }
                    },
                )
            }
            item(key = "add") {
                val can = peq.bands.size < PEQ_MAX_BANDS
                Row(Modifier.padding(horizontal = 16.dp, vertical = 8.dp)) {
                    PillButton(Icons.Rounded.Add, if (can) "Añadir filtro" else "Máximo de $PEQ_MAX_BANDS filtros", enabled = can) {
                        store.updatePeq { it.copy(bands = it.bands + PeqBand(), enabled = true) }
                        open = peq.bands.size
                    }
                }
            }
        }
    }

    asking?.let { ask -> NumberDialog(ask) { asking = null } }
    if (naming) NameDialog(onDismiss = { naming = false }) { name ->
        naming = false
        if (name.isNotBlank() && name != CUSTOM_PRESET) {
            store.savePreset(name.trim().take(100), PeqPreset(peq.preamp, peq.bands))
            app.toast("Preset guardado")
        }
    }
}

@Composable
private fun FilterItem(
    band: PeqBand,
    index: Int,
    expanded: Boolean,
    onToggle: () -> Unit,
    onChange: ((PeqBand) -> PeqBand) -> Unit,
    onAsk: (NumberAsk) -> Unit,
    onRemove: () -> Unit,
) {
    val turn by animateFloatAsState(if (expanded) 180f else 0f, motion(MOTION_MENU), label = "chevron")
    Column(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp, vertical = 4.dp)
            .clip(RoundedCornerShape(18.dp))
            .background(if (expanded) Surface.copy(alpha = 0.9f) else Color.Transparent),
    ) {
        Row(Modifier.fillMaxWidth().clickable(onClick = onToggle).padding(end = 12.dp, top = 4.dp, bottom = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            Checkbox(
                checked = band.enabled, onCheckedChange = { on -> onChange { it.copy(enabled = on) } },
                colors = CheckboxDefaults.colors(checkedColor = Accent, checkmarkColor = Color.Black),
                modifier = Modifier.semantics { contentDescription = "Filtro ${index + 1}" },
            )
            Column(Modifier.weight(1f).graphicsLayer { alpha = if (band.enabled) 1f else 0.5f }) {
                Text("${band.type.label} · ${hz(band.freq)}", fontSize = 16.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(
                    (if (band.type.hasGain) db(band.gain) + " · " else "") + "Q " + decimal(band.q, 2),
                    fontSize = 13.sp, color = TextMain.copy(alpha = DIM),
                )
            }
            Icon(Icons.Rounded.ExpandMore, if (expanded) "Cerrar" else "Editar", tint = TextMain.copy(alpha = 0.6f), modifier = Modifier.rotate(turn))
        }
        AnimatedVisibility(expanded, enter = expandVertically(motion()) + fadeIn(motion()), exit = shrinkVertically(motion()) + fadeOut(motion(MOTION_FAST))) {
            Column(Modifier.padding(bottom = 8.dp)) {
                Pills(FilterType.entries.map { it.label }, band.type.label, Modifier.padding(vertical = 4.dp)) { label ->
                    val type = FilterType.entries.first { it.label == label }
                    onChange { it.copy(type = type) }
                }
                ValueRow("Frecuencia", hz(band.freq), ln(band.freq), ln(20.0), ln(20000.0),
                    onChange = { v -> val f = exp(v); onChange { it.copy(freq = if (f < 100) (f * 10).roundToInt() / 10.0 else f.roundToInt().toDouble()) } },
                    onTap = { onAsk(NumberAsk("Frecuencia (Hz)", band.freq, 1) { v -> onChange { it.copy(freq = v) } }) })
                if (band.type.hasGain) {
                    ValueRow("Ganancia", db(band.gain), band.gain, -20.0, 20.0, center = 0.0,
                        onChange = { v -> onChange { it.copy(gain = (v * 10).roundToInt() / 10.0) } },
                        onTap = { onAsk(NumberAsk("Ganancia (dB)", band.gain, 1) { v -> onChange { it.copy(gain = v) } }) })
                }
                ValueRow("Q (más alto, más estrecho)", decimal(band.q, 2), ln(band.q), ln(0.1), ln(10.0),
                    onChange = { v -> onChange { it.copy(q = (exp(v) * 100).roundToInt() / 100.0) } },
                    onTap = { onAsk(NumberAsk("Q", band.q, 2) { v -> onChange { it.copy(q = v) } }) })
                TextButton(onClick = onRemove, modifier = Modifier.padding(start = 8.dp)) {
                    Text("Quitar filtro", color = Color(0xFFFF6B6B))
                }
            }
        }
    }
}

@Composable
private fun NumberDialog(ask: NumberAsk, onDismiss: () -> Unit) {
    var text by remember { mutableStateOf(decimal(ask.value, ask.digits).replace("−", "-")) }
    val value = text.replace(',', '.').replace("−", "-").toDoubleOrNull()?.takeIf { it.isFinite() }
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { runCatching { focus.requestFocus() } }
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = SurfaceHigh,
        shape = RoundedCornerShape(24.dp),
        title = { Text(ask.title) },
        text = {
            OutlinedTextField(
                value = text, onValueChange = { text = it }, singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                colors = OutlinedTextFieldDefaults.colors(focusedBorderColor = Accent, cursorColor = Accent),
                modifier = Modifier.fillMaxWidth().focusRequester(focus),
            )
        },
        confirmButton = {
            TextButton(onClick = { value?.let(ask.apply); onDismiss() }, enabled = value != null) { Text("Aceptar", color = Accent) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancelar", color = TextMain) } },
    )
}

@Composable
private fun NameDialog(onDismiss: () -> Unit, onSave: (String) -> Unit) {
    var name by remember { mutableStateOf("") }
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { runCatching { focus.requestFocus() } }
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = SurfaceHigh,
        shape = RoundedCornerShape(24.dp),
        title = { Text("Guardar como preset") },
        text = {
            OutlinedTextField(
                value = name, onValueChange = { name = it.take(100) }, singleLine = true,
                placeholder = { Text("Mis audífonos") },
                colors = OutlinedTextFieldDefaults.colors(focusedBorderColor = Accent, cursorColor = Accent),
                modifier = Modifier.fillMaxWidth().focusRequester(focus),
            )
        },
        confirmButton = {
            TextButton(onClick = { onSave(name) }, enabled = name.isNotBlank() && name.trim() != CUSTOM_PRESET) { Text("Guardar", color = Accent) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancelar", color = TextMain) } },
    )
}

// ============================================================== mis audífonos
@Composable
private fun HeadphonesPage() {
    val app = LocalApp.current
    val context = LocalContext.current
    val store = rememberSound()
    val focusManager = LocalFocusManager.current
    var query by remember { mutableStateOf("") }
    val available by produceState(0) { value = withContext(Dispatchers.Default) { AutoEq.count(context) } }
    var found by remember { mutableStateOf<Pair<List<AutoEq.Result>, Int>>(emptyList<AutoEq.Result>() to 0) }
    LaunchedEffect(query) {
        delay(180)  // mientras se escribe, una búsqueda al parar
        found = withContext(Dispatchers.Default) { AutoEq.search(context, query) }
    }
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { runCatching { focus.requestFocus() } }
    val list = rememberLazyListState()
    LaunchedEffect(found) { list.scrollToItem(0) }

    fun pick(r: AutoEq.Result) {
        focusManager.clearFocus()
        val profile = AutoEq.profile(context, r.id) ?: return
        val base = "${profile.name} (${profile.source})".trim().replace(Regex("""\s+"""), " ").take(94)
        var name = base
        var n = 2
        val mine = PeqPreset(profile.preamp, profile.bands)
        while (store.presets.value[name]?.let { it != mine } == true) { name = "$base ($n)"; n++ }
        store.updatePeq { PeqSettings(true, profile.preamp, profile.bands) }
        store.savePreset(name, mine)
        app.toast("Corrección activada: $name")
        app.back()
    }

    SubPage("Mis audífonos") {
        Column {
            OutlinedTextField(
                value = query, onValueChange = { query = it }, singleLine = true,
                placeholder = { Text("Marca o modelo, p. ej. HD 600") },
                leadingIcon = { Icon(Icons.Rounded.Search, null, tint = TextMain.copy(alpha = DIM)) },
                trailingIcon = {
                    if (query.isNotEmpty()) IconButton(onClick = { query = "" }) { Icon(Icons.Rounded.Close, "Borrar búsqueda") }
                },
                shape = RoundedCornerShape(50),
                colors = OutlinedTextFieldDefaults.colors(focusedBorderColor = Accent, cursorColor = Accent, unfocusedBorderColor = TextMain.copy(alpha = 0.2f)),
                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp).focusRequester(focus),
            )
            val (items, total) = found
            LazyColumn(state = list, contentPadding = PaddingValues(top = 8.dp, bottom = app.dockHeight + 16.dp)) {
                items(items, key = { it.id }) { r ->
                    val detail = listOf("Medición de ${r.source}", r.rig, r.form).filter { it.isNotBlank() }.joinToString(" · ")
                    Row(
                        Modifier.fillMaxWidth().pressable(0.98f) { pick(r) }.padding(horizontal = 20.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(Modifier.weight(1f)) {
                            Text(r.name, fontSize = 16.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text(detail, fontSize = 13.sp, color = TextMain.copy(alpha = DIM), maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                        if (r.recommended) Icon(Icons.Rounded.Star, "Recomendada", tint = Accent, modifier = Modifier.size(20.dp))
                    }
                }
                item {
                    val head = when {
                        query.isBlank() -> "Escribe el modelo de tus audífonos. Al elegirlo, Nómada corrige su respuesta para acercarla a un sonido equilibrado."
                        items.isEmpty() -> "No hay ningún modelo con ese nombre. Prueba solo con el número o la marca."
                        else -> (if (total > items.size) "Se muestran ${items.size} de $total: escribe algo más. " else "") +
                            "★ La medición que recomienda AutoEQ para ese modelo."
                    }
                    Hint("$head\n\n$available mediciones del proyecto AutoEQ, de Jaakko Pasanen (licencia MIT). Vienen con Nómada: no se consulta internet.")
                }
            }
        }
    }
}

// ================================================================== crossfeed
@Composable
private fun CrossfeedPage() {
    val app = LocalApp.current
    val store = rememberSound()
    val s by store.settings.collectAsState()
    val cf = s.crossfeed
    val defaults = CrossfeedSettings()
    SubPage("Crossfeed", actions = { AccentSwitch(cf.enabled) { on -> store.updateCrossfeed { it.copy(enabled = on) } } }) {
        LazyColumn(contentPadding = PaddingValues(bottom = app.dockHeight + 16.dp)) {
            item {
                Hint(
                    "Solo para audífonos: deja pasar un poco de cada canal al otro, como al escuchar con altavoces. " +
                        "Cansa menos en canciones con instrumentos en un solo lado. Lo que suena en el centro no cambia.",
                )
            }
            item {
                Pills(CROSSFEED_PROFILES.keys.toList(), cf.profile, Modifier.padding(vertical = 8.dp)) { name ->
                    val (level, cutoff) = CROSSFEED_PROFILES.getValue(name)
                    store.updateCrossfeed { it.copy(level = level, cutoff = cutoff, enabled = true) }
                }
            }
            item {
                ValueRow("Intensidad", db(cf.level), cf.level, CROSSFEED_LEVEL.start, CROSSFEED_LEVEL.endInclusive,
                    onChange = { v -> store.updateCrossfeed { it.copy(level = (v * 2).roundToInt() / 2.0) } },
                    onTap = { store.updateCrossfeed { it.copy(level = defaults.level) } })
                ValueRow("Frecuencia", hz(cf.cutoff), cf.cutoff, CROSSFEED_CUTOFF.start, CROSSFEED_CUTOFF.endInclusive,
                    onChange = { v -> store.updateCrossfeed { it.copy(cutoff = (v / 10).roundToInt() * 10.0) } },
                    onTap = { store.updateCrossfeed { it.copy(cutoff = defaults.cutoff) } })
            }
            item {
                Hint(
                    "Intensidad: cuánto más bajo que el canal directo llega el otro. Frecuencia: por encima, se " +
                        "mezclan cada vez menos. Toca un valor para volver al inicial.",
                )
            }
        }
    }
}

// ================================================================== limitador
@Composable
private fun LimiterPage() {
    val app = LocalApp.current
    val store = rememberSound()
    val s by store.settings.collectAsState()
    val lim = s.limiter
    val defaults = LimiterSettings()
    var reduction by remember { mutableFloatStateOf(0f) }
    LaunchedEffect(Unit) {
        while (true) {
            // El pico desde la última consulta; baja despacio para que se pueda leer
            reduction = max(SoundEngine.takeReduction(), reduction - 0.6f).coerceAtLeast(0f)
            delay(100)
        }
    }
    SubPage("Limitador", actions = { AccentSwitch(lim.enabled) { on -> store.updateLimiter { it.copy(enabled = on) } } }) {
        LazyColumn(contentPadding = PaddingValues(bottom = app.dockHeight + 16.dp)) {
            item {
                Hint(
                    "Evita que la música sature: baja el volumen un instante solo en los picos que pasan del techo, " +
                        "también entre muestras (True Peak). Lo demás suena igual. Útil con el ecualizador o con " +
                        "canciones grabadas muy alto.",
                )
            }
            item {
                ValueRow("Techo", decimal(lim.ceiling, 1) + " dBTP", lim.ceiling, LIMITER_CEILING.start, LIMITER_CEILING.endInclusive,
                    onChange = { v -> store.updateLimiter { it.copy(ceiling = (v * 10).roundToInt() / 10.0) } },
                    onTap = { store.updateLimiter { it.copy(ceiling = defaults.ceiling) } })
                ValueRow("Umbral", decimal(lim.threshold, 1) + " dBTP", lim.threshold, LIMITER_THRESHOLD.start, LIMITER_THRESHOLD.endInclusive,
                    onChange = { v -> store.updateLimiter { it.copy(threshold = (v * 10).roundToInt() / 10.0) } },
                    onTap = { store.updateLimiter { it.copy(threshold = defaults.threshold) } })
                ValueRow("Recuperación", "${lim.release.roundToInt()} ms", lim.release, LIMITER_RELEASE.start, LIMITER_RELEASE.endInclusive,
                    onChange = { v -> store.updateLimiter { it.copy(release = (v / 10).roundToInt() * 10.0) } },
                    onTap = { store.updateLimiter { it.copy(release = defaults.release) } })
            }
            item { ReductionMeter(if (lim.enabled) reduction else 0f, lim.enabled) }
            item {
                Hint(
                    "Con el umbral por debajo del techo empieza a actuar antes, de forma más suave. La recuperación es " +
                        "lo que tarda en devolver 10 dB. Toca un valor para volver al inicial.",
                )
            }
        }
    }
}

@Composable
private fun ReductionMeter(reduction: Float, enabled: Boolean) {
    val shown by animateFloatAsState(reduction, tween(90), label = "reduction")
    Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 12.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("Atenuación", fontSize = 16.sp, modifier = Modifier.weight(1f))
            Text(
                if (!enabled) "Desactivado" else if (shown < 0.05f) "0 dB" else decimal(-shown.toDouble(), 1) + " dB",
                fontSize = 14.sp, color = if (enabled && shown >= 0.05f) Accent else TextMain.copy(alpha = DIM),
            )
        }
        Spacer(Modifier.height(8.dp))
        Canvas(Modifier.fillMaxWidth().height(8.dp)) {
            val r = CornerRadius(size.height / 2)
            drawRoundRect(TextMain.copy(alpha = 0.12f), cornerRadius = r)
            val f = (shown / 12f).coerceIn(0f, 1f)
            if (f > 0f) drawRoundRect(Accent, size = Size(max(size.height, size.width * f), size.height), cornerRadius = r)
        }
    }
}

// ================================================================ componentes
@Composable
fun Hint(text: String, modifier: Modifier = Modifier) {
    Text(text, color = TextMain.copy(alpha = DIM), fontSize = 13.sp, modifier = modifier.padding(horizontal = 20.dp, vertical = 6.dp))
}

/** Un interruptor con su nombre y una explicación debajo; toda la fila lo cambia. */
@Composable
private fun SwitchLine(title: String, hint: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(
        Modifier.fillMaxWidth().clickable { onChange(!checked) }.padding(start = 20.dp, end = 12.dp, top = 6.dp, bottom = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(title, fontSize = 16.sp)
            Text(hint, fontSize = 13.sp, color = TextMain.copy(alpha = DIM))
        }
        AccentSwitch(checked, onChange)
    }
}

@Composable
fun AccentSwitch(checked: Boolean, onChange: (Boolean) -> Unit) {
    Switch(
        checked = checked, onCheckedChange = onChange,
        colors = SwitchDefaults.colors(checkedTrackColor = Accent, checkedThumbColor = Color.Black),
        modifier = Modifier.padding(horizontal = 4.dp),
    )
}

@Composable
private fun MenuEntry(text: String, enabled: Boolean = true, onClick: () -> Unit) {
    DropdownMenuItem(
        text = { Text(text, color = TextMain.copy(alpha = if (enabled) 1f else 0.4f)) },
        onClick = onClick, enabled = enabled,
    )
}

/** Botón en forma de píldora; `filled`, con el acento de fondo. */
@Composable
private fun PillButton(icon: androidx.compose.ui.graphics.vector.ImageVector, text: String, filled: Boolean = false, enabled: Boolean = true, onClick: () -> Unit) {
    val fg = if (filled) Color.Black else Accent
    Row(
        Modifier
            .clip(RoundedCornerShape(50))
            .background(if (filled) Accent else Accent.copy(alpha = 0.14f))
            .then(if (enabled) Modifier.pressable(0.95f, onClick = onClick) else Modifier)
            .graphicsLayer { alpha = if (enabled) 1f else 0.5f }
            .padding(start = 14.dp, end = 18.dp, top = 10.dp, bottom = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(icon, null, tint = fg, modifier = Modifier.size(20.dp))
        Spacer(Modifier.width(8.dp))
        Text(text, color = fg, fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
    }
}

/** Opciones en píldoras que se desplazan de lado; la elegida, con el acento. */
@Composable
fun Pills(options: List<String>, selected: String?, modifier: Modifier = Modifier, inset: androidx.compose.ui.unit.Dp = 16.dp, onPick: (String) -> Unit) {
    val state = rememberLazyListState(initialFirstVisibleItemIndex = options.indexOf(selected).coerceAtLeast(0).let { max(0, it - 1) })
    LazyRow(modifier, state = state, contentPadding = PaddingValues(horizontal = inset), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        items(options, key = { it }) { name ->
            val on = name == selected
            val bg by animateColorAsState(if (on) Accent else Surface, motion(MOTION_MENU), label = "pill")
            val fg by animateColorAsState(if (on) Color.Black else TextMain, motion(MOTION_MENU), label = "pillText")
            Text(
                name, color = fg, fontSize = 14.sp, fontWeight = if (on) FontWeight.SemiBold else FontWeight.Normal,
                modifier = Modifier
                    .clip(RoundedCornerShape(50))
                    .background(bg)
                    .pressable(0.94f) { onPick(name) }
                    .padding(horizontal = 16.dp, vertical = 9.dp),
            )
        }
    }
}

/** Una banda del ecualizador: nombre, control y valor en una línea. Tocar el valor lo deja en 0. */
@Composable
private fun BandSlider(
    label: String, value: Double, min: Double, max: Double, text: String, strong: Boolean = false,
    onChange: (Double) -> Unit, onTap: () -> Unit,
) {
    Row(Modifier.fillMaxWidth().height(44.dp).padding(start = 20.dp, end = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(label, fontSize = 13.sp, fontWeight = if (strong) FontWeight.Bold else FontWeight.Normal, color = TextMain.copy(alpha = 0.8f), modifier = Modifier.width(42.dp))
        NSlider(value, min, max, onChange, Modifier.weight(1f).fillMaxHeight(), center = 0.0, label = label, text = text)
        Text(
            text, fontSize = 13.sp, textAlign = TextAlign.End,
            color = TextMain.copy(alpha = if (value != 0.0) 0.95f else 0.45f),
            modifier = Modifier.width(70.dp).clip(RoundedCornerShape(8.dp)).clickable(onClick = onTap).padding(vertical = 8.dp, horizontal = 6.dp),
        )
    }
}

/** Un ajuste con nombre y valor arriba y el control debajo. Tocar el valor: `onTap`. */
@Composable
private fun ValueRow(
    label: String, text: String, value: Double, min: Double, max: Double,
    onChange: (Double) -> Unit, onTap: () -> Unit, center: Double? = null,
) {
    Column(Modifier.fillMaxWidth().padding(start = 20.dp, end = 12.dp, top = 6.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(label, fontSize = 16.sp, modifier = Modifier.weight(1f))
            Text(
                text, fontSize = 14.sp, color = Accent, fontWeight = FontWeight.SemiBold,
                modifier = Modifier.clip(RoundedCornerShape(8.dp)).clickable(onClick = onTap).padding(horizontal = 8.dp, vertical = 6.dp),
            )
        }
        NSlider(value, min, max, onChange, Modifier.fillMaxWidth().height(36.dp), center = center, label = label, text = text)
    }
}

/**
 * Control deslizante propio: más ligero que el de Material y, con `center`, la parte activa sale del
 * centro (lo natural para ±dB). Arrastrar o tocar fija el valor.
 */
@Composable
private fun NSlider(
    value: Double, min: Double, max: Double, onChange: (Double) -> Unit, modifier: Modifier = Modifier,
    center: Double? = null, label: String = "", text: String = "",
) {
    val change by rememberUpdatedState(onChange)
    var dragging by remember { mutableStateOf(false) }
    val grow by animateFloatAsState(if (dragging) 1f else 0f, motion(MOTION_FAST), label = "thumb")
    val pad = 10.dp
    fun at(x: Float, width: Float, padPx: Float): Double {
        val t = ((x - padPx) / (width - 2 * padPx)).coerceIn(0f, 1f)
        return min + (max - min) * t
    }
    Canvas(
        modifier
            .semantics {
                contentDescription = label
                stateDescription = text
                progressBarRangeInfo = ProgressBarRangeInfo(value.toFloat(), min.toFloat()..max.toFloat())
                setProgress { v -> change(v.toDouble().coerceIn(min, max)); true }
            }
            .pointerInput(min, max) {
                detectTapGestures { change(at(it.x, size.width.toFloat(), pad.toPx())) }
            }
            .pointerInput(min, max) {
                detectHorizontalDragGestures(
                    onDragStart = { dragging = true; change(at(it.x, size.width.toFloat(), pad.toPx())) },
                    onDragEnd = { dragging = false },
                    onDragCancel = { dragging = false },
                ) { input, _ -> change(at(input.position.x, size.width.toFloat(), pad.toPx())) }
            },
    ) {
        val p = pad.toPx()
        val w = size.width - 2 * p
        val y = size.height / 2
        val track = 4.dp.toPx()
        fun xOf(v: Double) = p + (((v - min) / (max - min)).toFloat().coerceIn(0f, 1f)) * w
        drawLine(TextMain.copy(alpha = 0.14f), Offset(p, y), Offset(p + w, y), track, StrokeCap.Round)
        val from = xOf(center ?: min)
        val to = xOf(value)
        if (abs(to - from) > 0.5f) drawLine(Accent, Offset(from, y), Offset(to, y), track, StrokeCap.Round)
        if (center != null) drawCircle(TextMain.copy(alpha = 0.35f), 2.dp.toPx(), Offset(from, y))
        if (grow > 0f) drawCircle(Accent.copy(alpha = 0.22f * grow), (8 + 10 * grow).dp.toPx(), Offset(to, y))
        drawCircle(Accent, (7 + 2 * grow).dp.toPx(), Offset(to, y))
    }
}

// ----------------------------------------------------------- curva de respuesta
private const val CURVE_POINTS = 160
private val CURVE_HZ = DoubleArray(CURVE_POINTS) { 20 * 1000.0.pow(it / (CURVE_POINTS - 1.0)) }

/** La curva (dB) de unos ajustes, sobre una tarjeta; con una transición corta al cambiar. */
@Composable
private fun CurveCard(curve: EqCurve, active: Boolean) {
    val target = remember(curve) { FloatArray(CURVE_POINTS) { curve.db(CURVE_HZ[it], 48000).toFloat() } }
    var shown by remember { mutableStateOf(target) }
    LaunchedEffect(target) {
        val start = shown
        animate(0f, 1f, animationSpec = tween(220, easing = MotionEasing)) { t, _ ->
            shown = FloatArray(CURVE_POINTS) { start[it] + (target[it] - start[it]) * t }
        }
    }
    val peak = remember(target) { target.maxOf { abs(it) } }
    val span by animateFloatAsState(max(12f, ceil(peak / 6f) * 6f), motion(), label = "span")
    val alpha by animateFloatAsState(if (active) 1f else 0.45f, motion(), label = "curveAlpha")
    val measurer = rememberTextMeasurer()
    val labelStyle = TextStyle(color = TextMain.copy(alpha = 0.45f), fontSize = 10.sp)
    Box(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 8.dp)
            .clip(RoundedCornerShape(20.dp))
            .background(Surface.copy(alpha = 0.7f))
            .padding(start = 8.dp, end = 12.dp, top = 12.dp, bottom = 6.dp),
    ) {
        Canvas(Modifier.fillMaxWidth().height(150.dp).graphicsLayer { this.alpha = alpha }) {
            val left = 30.dp.toPx()
            val bottom = 16.dp.toPx()
            val w = size.width - left
            val h = size.height - bottom
            fun yOf(db: Float) = h / 2 - db / span * (h / 2)
            fun xOf(f: Double) = left + (ln(f / 20) / ln(1000.0)).toFloat() * w
            // Rejilla: 0 dB más marcado, ±span/2 y ±span; 100 Hz, 1 kHz y 10 kHz
            for (g in listOf(-span, -span / 2, 0f, span / 2, span)) {
                val y = yOf(g)
                drawLine(TextMain.copy(alpha = if (g == 0f) 0.22f else 0.07f), Offset(left, y), Offset(size.width, y), 1.dp.toPx())
                val label = (if (g > 0) "+" else if (g < 0) "−" else "") + abs(g).roundToInt()
                val m = measurer.measure(label, labelStyle)
                drawText(m, topLeft = Offset(left - m.size.width - 6.dp.toPx(), (y - m.size.height / 2).coerceIn(0f, h - m.size.height)))
            }
            for ((f, label) in listOf(100.0 to "100", 1000.0 to "1k", 10000.0 to "10k")) {
                val x = xOf(f)
                drawLine(TextMain.copy(alpha = 0.07f), Offset(x, 0f), Offset(x, h), 1.dp.toPx())
                val m = measurer.measure(label, labelStyle)
                drawText(m, topLeft = Offset(x - m.size.width / 2, h + 2.dp.toPx()))
            }
            val values = shown
            val line = Path()
            val fill = Path()
            val zero = yOf(0f)
            fill.moveTo(left, zero)
            for (i in 0 until CURVE_POINTS) {
                val x = xOf(CURVE_HZ[i])
                val y = yOf(values[i].coerceIn(-span * 1.05f, span * 1.05f))
                if (i == 0) line.moveTo(x, y) else line.lineTo(x, y)
                fill.lineTo(x, y)
            }
            fill.lineTo(left + w, zero)
            fill.close()
            drawPath(fill, Accent.copy(alpha = 0.16f))
            drawPath(line, Accent, style = Stroke(2.5.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round))
        }
    }
}
