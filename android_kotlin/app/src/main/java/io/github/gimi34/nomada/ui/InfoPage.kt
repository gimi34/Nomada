package io.github.gimi34.nomada.ui

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.media.MediaExtractor
import android.media.MediaFormat
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.gimi34.nomada.audio.CROSSFADE_BEAT
import io.github.gimi34.nomada.audio.readAudioFormat
import io.github.gimi34.nomada.audio.replayGainDb
import io.github.gimi34.nomada.library.Track
import io.github.gimi34.nomada.playback.currentOutput
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** Lo que se sabe del archivo, leído aparte (abrirlo cuesta: fuera del hilo principal). */
private class FileInfo(val sampleRate: Int, val channels: Int, val bits: Int, val bitrate: Int, val gainDb: Double?, val size: Long)

private fun khz(rate: Int) = "%.1f".format(Locale.forLanguageTag("es"), rate / 1000.0).removeSuffix(",0") + " kHz"

@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
private fun readInfo(context: Context, track: Track): FileInfo {
    var rate = 0; var channels = 0; var bits = 0; var bitrate = 0
    val extractor = MediaExtractor()
    runCatching {
        extractor.setDataSource(context, track.uri, null)
        val format = (0 until extractor.trackCount).map { extractor.getTrackFormat(it) }
            .firstOrNull { it.getString(MediaFormat.KEY_MIME)?.startsWith("audio/") == true }
        if (format != null) {
            if (format.containsKey(MediaFormat.KEY_SAMPLE_RATE)) rate = format.getInteger(MediaFormat.KEY_SAMPLE_RATE)
            if (format.containsKey(MediaFormat.KEY_CHANNEL_COUNT)) channels = format.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
            if (format.containsKey("bits-per-sample")) bits = format.getInteger("bits-per-sample")
            if (format.containsKey(MediaFormat.KEY_BIT_RATE)) bitrate = format.getInteger(MediaFormat.KEY_BIT_RATE)
        }
    }
    extractor.release()
    val gain = runCatching { replayGainDb(readAudioFormat(context, track.uri)?.metadata) }.getOrNull()
    val size = if (track.remote) 0L else runCatching { File(track.path).length() }.getOrDefault(0L)
    if (bitrate == 0 && size > 0 && track.durationMs > 0) bitrate = (size * 8_000 / track.durationMs).toInt()
    return FileInfo(rate, channels, bits, bitrate, gain, size)
}

/** Información técnica de una canción, como en la versión anterior; si es la que suena, también «Salida». */
@Composable
fun InfoPage(trackId: Long) {
    val app = LocalApp.current
    val context = LocalContext.current
    val track = app.library.track(trackId)
    val sound by rememberSound().settings.collectAsState()
    var info by remember(trackId) { mutableStateOf<FileInfo?>(null) }
    LaunchedEffect(trackId) { if (track != null) info = withContext(Dispatchers.IO) { readInfo(context, track) } }
    if (track == null) { SubPage("Información") {}; return }
    val isCurrent = app.player.currentId == trackId

    val i = info
    val lossless = track.lossless
    val hires = lossless && i != null && (i.bits > 16 || i.sampleRate > 48000)
    val fileRows = buildList {
        add("Título" to track.title)
        add("Artista" to track.artist)
        add("Álbum" to track.album)
        if (track.albumArtist != track.artist) add("Artista del álbum" to track.albumArtist)
        if (track.year > 0) add("Año" to track.year.toString())
        if (track.number > 0) add("Pista" to track.number.toString())
        if (track.genre != "Sin género") add("Género" to track.genre)
        add("Formato" to track.quality.substringBefore(" ·"))
        add("Tipo" to if (hires) "Hi-Res (alta resolución)" else if (lossless) "Sin pérdida" else "Con pérdida")
        if (i != null) {
            listOfNotNull(i.bits.takeIf { it > 0 }?.let { "$it bit" }, i.sampleRate.takeIf { it > 0 }?.let(::khz))
                .joinToString(" · ").takeIf { it.isNotEmpty() }?.let { add("Calidad" to it) }
            if (i.bitrate > 0) add("Bitrate" to "${(i.bitrate + 500) / 1000} kbps")
            when (i.channels) { 0 -> {}; 1 -> add("Canales" to "Mono"); 2 -> add("Canales" to "Estéreo"); else -> add("Canales" to "${i.channels} canales") }
            i.gainDb?.let { add("ReplayGain" to "%+.1f dB".format(Locale.forLanguageTag("es"), it)) }
            if (i.size > 0) add("Tamaño" to if (i.size >= 1_048_576) "%.1f MB".format(Locale.forLanguageTag("es"), i.size / 1_048_576.0) else "${i.size / 1024} KB")
        }
        add("Duración" to formatTime(track.durationMs))
        if (track.dateAdded > 0) add("Añadida" to SimpleDateFormat("d 'de' MMMM 'de' yyyy", Locale.forLanguageTag("es")).format(Date(track.dateAdded * 1000)))
        add("Ubicación" to if (track.remote) "Navidrome · ${track.path.removePrefix("navidrome:")}" else track.path.removePrefix("/storage/emulated/0/"))
    }
    val outputRows = if (!isCurrent) emptyList() else buildList {
        add("Dispositivo" to currentOutput(context).label)
        app.player.stream?.let { s -> add("Decodificado" to s.toString()) }
        val effects = listOfNotNull(
            "Ecualizador".takeIf { sound.eq.enabled }, "Paramétrico".takeIf { sound.peq.enabled },
            "Crossfeed".takeIf { sound.crossfeed.enabled }, "Limitador".takeIf { sound.limiter.enabled },
            "ReplayGain".takeIf { sound.replayGain }, "Balance".takeIf { sound.balance != 0.0 },
        )
        add("Efectos" to effects.joinToString(", ").ifEmpty { "Ninguno" })
        add("Fundido" to when (sound.crossfade) { 0 -> "Desactivado"; CROSSFADE_BEAT -> "Al ritmo"; else -> "${sound.crossfade} s" })
        if (app.podcast && app.user.settings.value.speed != 1f) add("Velocidad" to io.github.gimi34.nomada.library.speedLabel(app.user.settings.value.speed))
    }

    SubPage("Información", actions = {
        IconButton(onClick = {
            val text = (fileRows + outputRows).joinToString("\n") { "${it.first}: ${it.second}" }
            context.getSystemService(ClipboardManager::class.java).setPrimaryClip(ClipData.newPlainText("Nómada", text))
            app.toast("Información copiada")
        }) { Icon(Icons.Rounded.ContentCopy, "Copiar la información") }
    }) {
        LazyColumn(contentPadding = PaddingValues(bottom = app.dockHeight + 16.dp)) {
            item {
                Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                    Cover(track.cover, Modifier.size(76.dp), corner = 12.dp)
                    Spacer(Modifier.width(14.dp))
                    Column(Modifier.weight(1f)) {
                        Text(track.title, fontSize = 18.sp, fontWeight = FontWeight.Bold, maxLines = 2, overflow = TextOverflow.Ellipsis)
                        Text(
                            listOfNotNull(if (hires) "HI-RES" else if (lossless) "LOSSLESS" else null, track.quality).joinToString("  ·  "),
                            color = Accent, fontSize = 13.sp,
                        )
                    }
                }
            }
            item { GroupHeader("Archivo") }
            items(fileRows, key = { "f" + it.first }) { (label, value) -> InfoRow(label, value) }
            if (outputRows.isNotEmpty()) {
                item { GroupHeader("Salida") }
                items(outputRows, key = { "o" + it.first }) { (label, value) -> InfoRow(label, value) }
                item {
                    Text(
                        "Nómada decodifica la canción, aplica los efectos en coma flotante y entrega el resultado a Android, " +
                            "que lo lleva al dispositivo.",
                        color = TextMain.copy(alpha = DIM), fontSize = 12.sp, modifier = Modifier.padding(horizontal = 20.dp, vertical = 10.dp),
                    )
                }
            }
        }
    }
}

@Composable
private fun InfoRow(label: String, value: String) {
    Row(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 7.dp)) {
        Text(label, color = TextMain.copy(alpha = DIM), fontSize = 14.sp, modifier = Modifier.width(130.dp))
        Text(value, fontSize = 14.sp, modifier = Modifier.weight(1f))
    }
}
