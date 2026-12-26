package io.github.gimi34.nomada.ui

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.Process
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.gimi34.nomada.BuildConfig
import io.github.gimi34.nomada.audio.SoundStore
import io.github.gimi34.nomada.library.Navidrome
import io.github.gimi34.nomada.library.Profiles
import io.github.gimi34.nomada.playback.currentOutput
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Por qué no suena, en un teléfono que no se puede conectar al PC (como el vivo): el teléfono, el estado
 * del reproductor y el registro de Android de Nómada. Solo sale del teléfono si el usuario lo comparte.
 */
@Composable
fun DiagnosticsPage() {
    val app = LocalApp.current
    val context = LocalContext.current
    var report by remember { mutableStateOf("") }
    var round by remember { mutableIntStateOf(0) }
    val player = app.player
    val header = buildString {
        appendLine("Nómada ${BuildConfig.VERSION_NAME} · ${SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.ROOT).format(Date())}")
        appendLine("Teléfono: ${Build.MANUFACTURER} ${Build.MODEL} (${Build.DEVICE}) · Android ${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT})")
        appendLine("Sistema: ${Build.DISPLAY}")
        appendLine("Perfil: ${Profiles.active.value.name} (${Profiles.active.value.typeName}) · ${Profiles.items.value.size} perfiles")
        val lib = app.library
        appendLine("Biblioteca: ${lib.tracks.size} canciones, ${lib.allFolders.size - lib.hiddenFolders.size}/${lib.allFolders.size} carpetas")
        Navidrome.state.value.server?.let { appendLine("Navidrome: ${it.url} · ${Navidrome.state.value.count} canciones${Navidrome.state.value.error.let { e -> if (e.isEmpty()) "" else " · $e" }}") }
        appendLine("Salida: ${currentOutput(context).label}")
        appendLine("Reproductor: ${if (player.connected) "conectado" else "sin conectar"} · ${if (player.isPlaying) "sonando" else "en pausa"} · ${formatTime(player.position)}")
        player.current?.let { item ->
            appendLine("Canción: ${item.mediaMetadata.title} — ${item.mediaMetadata.artist}")
            appendLine("Archivo: ${item.localConfiguration?.uri?.let { if (it.scheme?.startsWith("http") == true) "${it.scheme}://${it.host}/…" else it.toString() }}")
        }
        player.stream?.let { appendLine("Formato: $it") }
        val s = SoundStore.get(context).settings.value
        appendLine(
            "Sonido: EQ ${on(s.eq.enabled)} · PEQ ${on(s.peq.enabled)} · crossfeed ${on(s.crossfeed.enabled)} · limitador ${on(s.limiter.enabled)} · " +
                "ReplayGain ${on(s.replayGain)} · fundido ${s.crossfade} · balance ${s.balance}",
        )
    }
    LaunchedEffect(round) {
        report = "Preparando el informe…"
        val log = withContext(Dispatchers.IO) { logcat() }
        report = header + "\n--- Registro de Android (Nómada) ---\n" + log
    }
    SubPage("Diagnóstico") {
        LazyColumn(contentPadding = PaddingValues(bottom = app.dockHeight + 16.dp)) {
            item {
                Text(
                    "Si una canción no suena, tócala, espera unos segundos y vuelve aquí. El informe incluye el modelo del teléfono y el nombre " +
                        "de la canción; no se envía a nadie si no lo compartes.",
                    color = TextMain.copy(alpha = DIM), fontSize = 13.sp, modifier = Modifier.padding(horizontal = 20.dp, vertical = 8.dp),
                )
            }
            item {
                Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    TextButton(onClick = { share(context, report) }) { Text("Compartir", color = Accent) }
                    TextButton(onClick = {
                        context.getSystemService(ClipboardManager::class.java).setPrimaryClip(ClipData.newPlainText("Diagnóstico de Nómada", report))
                        app.toast("Informe copiado")
                    }) { Text("Copiar", color = Accent) }
                    TextButton(onClick = { round++ }) { Text("Actualizar", color = Accent) }
                }
            }
            item {
                SelectionContainer {
                    Text(report, fontSize = 11.sp, fontFamily = FontFamily.Monospace, lineHeight = 15.sp, modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp))
                }
            }
        }
    }
}

private fun on(value: Boolean) = if (value) "sí" else "no"

/** Las últimas líneas del registro de este proceso (Android deja leer el propio sin permisos). */
private fun logcat(): String = runCatching {
    val process = ProcessBuilder(
        "logcat", "-d", "-t", "300", "-v", "time", "--pid", Process.myPid().toString(),
        // Avisos y errores de todo; de lo que suena, también la información (sin el ruido de las ventanas)
        "*:W", "Nomada:V", "ExoPlayerImpl:V", "ExoPlayerImplInternal:V", "MediaSessionService:V", "AudioTrack:I",
    )
        .redirectErrorStream(true).start()
    val text = process.inputStream.bufferedReader().use { it.readText() }
    process.waitFor()
    text.lines().filterNot { "AccessibilityNodeInfoDumper" in it }.takeLast(250).joinToString("\n")
}.getOrElse { "(no disponible: ${it.message})" }

private fun share(context: Context, text: String) {
    val send = Intent(Intent.ACTION_SEND).setType("text/plain")
        .putExtra(Intent.EXTRA_SUBJECT, "Diagnóstico de Nómada")
        .putExtra(Intent.EXTRA_TEXT, text)
    context.startActivity(Intent.createChooser(send, "Compartir el informe").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
}
