package io.github.gimi34.nomada.ui

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.BugReport
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Cloud
import androidx.compose.material.icons.rounded.ManageAccounts
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.Folder
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.Lyrics
import androidx.compose.material.icons.rounded.Palette
import androidx.compose.material.icons.rounded.PlayCircle
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material3.Icon
import androidx.compose.material3.RadioButton
import androidx.compose.material3.RadioButtonDefaults
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.gimi34.nomada.BuildConfig
import io.github.gimi34.nomada.R
import io.github.gimi34.nomada.library.SEASONS_BY_FOLDER
import io.github.gimi34.nomada.library.SEASONS_BY_NAME
import io.github.gimi34.nomada.library.Settings
import io.github.gimi34.nomada.playback.SleepTimer

/** Ajustes: un índice de categorías; debajo de cada nombre, cómo está ahora. */
@Composable
fun SettingsPage() {
    val app = LocalApp.current
    val settings by app.user.settings.collectAsState()
    val sleepEnd by SleepTimer.endAt.collectAsState()
    val library = app.library
    val sound by rememberSound().settings.collectAsState()
    val server by io.github.gimi34.nomada.library.Navidrome.state.collectAsState()
    val profiles by io.github.gimi34.nomada.library.Profiles.items.collectAsState()
    val activeProfile by io.github.gimi34.nomada.library.Profiles.active.collectAsState()
    SubPage("Ajustes") {
        LazyColumn(contentPadding = PaddingValues(bottom = app.dockHeight + 16.dp)) {
            item { Category(Icons.Rounded.Palette, "Apariencia", "Tema: ${themeName(settings.theme)}") { app.open(Page.SettingsGroup("theme")) } }
            item {
                val shown = library.allFolders.size - library.hiddenFolders.size
                Category(Icons.Rounded.Folder, "Biblioteca", "${if (shown == 1) "1 carpeta" else "$shown carpetas"} · ${app.items(library.tracks.size)}") {
                    app.open(Page.SettingsGroup("library"))
                }
            }
            item {
                Category(Icons.Rounded.ManageAccounts, "Perfiles", profileSummary(activeProfile, profiles.size)) { app.open(Page.SettingsGroup("profiles")) }
            }
            item { Category(Icons.Rounded.Cloud, "Servidor", serverSummary(server)) { app.open(Page.SettingsGroup("server")) } }
            item { Category(Icons.Rounded.GraphicEq, "Sonido", soundSummary(sound, settings.speed.takeIf { app.podcast })) { app.open(Page.SettingsGroup("sound")) } }
            item {
                Category(
                    Icons.Rounded.PlayCircle, "Reproducción",
                    if (sleepEnd > 0) "Temporizador activo" else "Temporizador de apagado",
                ) { app.open(Page.SettingsGroup("playback")) }
            }
            item {
                Category(Icons.Rounded.Lyrics, "Letras", "${LYRICS_SIZES[settings.lyricsSize]} · ${mapOf("left" to "a la izquierda", "right" to "a la derecha")[settings.lyricsAlign] ?: "centrada"}") {
                    app.open(Page.SettingsGroup("lyrics"))
                }
            }
            item { Category(Icons.Rounded.Info, "Acerca de", "Nómada ${BuildConfig.VERSION_NAME}") { app.open(Page.SettingsGroup("about")) } }
        }
    }
}

@Composable
fun Category(icon: ImageVector, title: String, detail: String, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().pressable(0.98f, onClick = onClick).padding(horizontal = 16.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        TintedIcon(icon, 44.dp)
        Spacer(Modifier.width(16.dp))
        Column(Modifier.weight(1f)) {
            Text(title, fontSize = 17.sp)
            Text(detail, fontSize = 13.sp, color = TextMain.copy(alpha = DIM), maxLines = 2, overflow = TextOverflow.Ellipsis)
        }
        Icon(Icons.Rounded.ChevronRight, null, tint = TextMain.copy(alpha = 0.5f))
    }
}

@Composable
fun SettingsGroupPage(group: String) {
    when (group) {
        "theme" -> ThemeSettings()
        "library" -> LibrarySettings()
        "playback" -> PlaybackSettings()
        "sound" -> SoundSettings()
        "lyrics" -> LyricsSettings()
        "server" -> ServerSettings()
        "profiles" -> ProfilesSettings()
        "diagnostics" -> DiagnosticsPage()
        else -> AboutPage()
    }
}

// ------------------------------------------------------------------ apariencia
@Composable
private fun ThemeSettings() {
    val app = LocalApp.current
    val settings by app.user.settings.collectAsState()
    SubPage("Apariencia") {
        LazyVerticalGrid(
            columns = GridCells.Adaptive(96.dp),
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = app.dockHeight + 16.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            item(span = { androidx.compose.foundation.lazy.grid.GridItemSpan(maxLineSpan) }) {
                Text("Color de acento", color = Accent, fontWeight = FontWeight.Bold, fontSize = 14.sp)
            }
            items(THEMES, key = { it.key }) { option ->
                Swatch(option.name, Brush.linearGradient(listOf(option.color, option.color.deep(0.35f))), settings.theme == option.key) {
                    app.user.updateSettings { it.copy(theme = option.key) }
                }
            }
            item(key = DYNAMIC) {
                Swatch(
                    "Dinámico",
                    Brush.sweepGradient(THEMES.map { it.color } + THEMES.first().color),
                    settings.theme == DYNAMIC,
                    icon = Icons.Rounded.AutoAwesome,
                ) { app.user.updateSettings { it.copy(theme = DYNAMIC) } }
            }
            item(span = { androidx.compose.foundation.lazy.grid.GridItemSpan(maxLineSpan) }) {
                Text(
                    "Dinámico toma el color de la carátula que suena.",
                    color = TextMain.copy(alpha = DIM), fontSize = 13.sp,
                )
            }
        }
    }
}

/** Muestra de color: el elegido lleva un aro y una marca; el aro crece al elegirlo. */
@Composable
private fun Swatch(name: String, brush: Brush, selected: Boolean, icon: ImageVector? = null, onClick: () -> Unit) {
    val ring by animateDpAsState(if (selected) 3.dp else 0.dp, motion(), label = "ring")
    Column(Modifier.pressable(0.92f, onClick = onClick), horizontalAlignment = Alignment.CenterHorizontally) {
        Box(
            Modifier
                .size(72.dp)
                .border(ring, TextMain, CircleShape)
                .padding(6.dp)
                .clip(CircleShape)
                .background(brush),
            contentAlignment = Alignment.Center,
        ) {
            if (selected) Icon(Icons.Rounded.Check, null, tint = Color.Black, modifier = Modifier.size(28.dp))
            else if (icon != null) Icon(icon, null, tint = Color.White, modifier = Modifier.size(24.dp))
        }
        Spacer(Modifier.height(6.dp))
        Text(name, fontSize = 13.sp, fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal)
    }
}

// ------------------------------------------------------------------ biblioteca
@Composable
private fun LibrarySettings() {
    val app = LocalApp.current
    val settings by app.user.settings.collectAsState()
    val library = app.library
    SubPage("Biblioteca") {
        LazyColumn(contentPadding = PaddingValues(bottom = app.dockHeight + 16.dp)) {
            if (app.podcast) item {
                GroupHeader("Temporadas")
                Text("Agrupar", fontSize = 16.sp, modifier = Modifier.padding(start = 20.dp, top = 4.dp, bottom = 8.dp))
                val names = mapOf(SEASONS_BY_FOLDER to "Por carpeta", SEASONS_BY_NAME to "Por el nombre")
                Pills(names.values.toList(), names[settings.seasonsBy] ?: "Por carpeta") { name ->
                    app.setSeasonsBy(names.entries.first { it.value == name }.key)
                }
                Text(
                    if (settings.seasonsBy == SEASONS_BY_NAME) "La temporada sale del nombre del archivo o de su carpeta: «T3», «S03E05», «Temporada 3». Los que no la dicen van a «Sin temporada»."
                    else "Cada carpeta con episodios es una temporada, con el nombre de la carpeta.",
                    color = TextMain.copy(alpha = DIM), fontSize = 13.sp, modifier = Modifier.padding(horizontal = 20.dp, vertical = 8.dp),
                )
            }
            item { GroupHeader(if (app.podcast) "Ordenar episodios por" else "Ordenar canciones por") }
            items(SONG_ORDERS, key = { "o" + it.first }) { (key, name) ->
                Row(
                    Modifier.fillMaxWidth().pressable(0.98f) { app.user.updateSettings { it.copy(songOrder = key) } }.padding(horizontal = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    RadioButton(
                        selected = settings.songOrder == key,
                        onClick = { app.user.updateSettings { it.copy(songOrder = key) } },
                        colors = RadioButtonDefaults.colors(selectedColor = Accent),
                    )
                    Text(name, fontSize = 16.sp)
                }
            }
            item {
                GroupHeader("Carpetas")
                Text(
                    if (app.podcast) "Elige dónde están tus podcasts. Estas carpetas son solo de este perfil: las de Normal no cambian."
                    else "Elige qué carpetas forman tu biblioteca. Las de WhatsApp, grabaciones y llamadas empiezan ocultas.",
                    color = TextMain.copy(alpha = DIM), fontSize = 13.sp, modifier = Modifier.padding(horizontal = 20.dp, vertical = 4.dp),
                )
            }
            items(library.allFolders, key = { "f" + it.path }) { folder ->
                val shown = folder.path !in library.hiddenFolders
                fun toggle() {
                    val hidden = library.hiddenFolders.toMutableSet()
                    if (shown) hidden += folder.path else hidden -= folder.path
                    app.setHiddenFolders(hidden)
                }
                val alpha by animateColorAsState(if (shown) TextMain else TextMain.copy(alpha = 0.45f), motion(), label = "folder")
                Row(
                    Modifier.fillMaxWidth().pressable(0.98f, onClick = ::toggle).padding(horizontal = 16.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(Icons.Rounded.Folder, null, tint = if (shown) Accent else TextMain.copy(alpha = 0.35f))
                    Spacer(Modifier.width(14.dp))
                    Column(Modifier.weight(1f)) {
                        Text(folder.name.ifEmpty { "/" }, color = alpha, fontSize = 16.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(
                            "${app.items(folder.count)} · ${folder.path.removePrefix("/storage/emulated/0")}",
                            color = TextMain.copy(alpha = DIM * 0.85f), fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis,
                        )
                    }
                    Switch(
                        checked = shown, onCheckedChange = { toggle() },
                        colors = SwitchDefaults.colors(checkedTrackColor = Accent, checkedThumbColor = Color.Black),
                    )
                }
            }
            item {
                Row(
                    Modifier.fillMaxWidth().pressable(0.98f) { app.rescan() }.padding(horizontal = 16.dp, vertical = 16.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    TintedIcon(Icons.Rounded.Refresh)
                    Spacer(Modifier.width(16.dp))
                    Column {
                        Text(if (app.podcast) "Buscar episodios nuevos" else "Buscar canciones nuevas", fontSize = 16.sp)
                        Text("Nómada usa la lista de música de Android; se pone al día sola.", fontSize = 12.sp, color = TextMain.copy(alpha = DIM))
                    }
                }
            }
        }
    }
}

@Composable
fun GroupHeader(text: String) {
    Text(text, color = Accent, fontWeight = FontWeight.Bold, fontSize = 14.sp, modifier = Modifier.padding(start = 20.dp, top = 16.dp, bottom = 4.dp))
}

// ---------------------------------------------------------------- reproducción
@Composable
private fun PlaybackSettings() {
    val app = LocalApp.current
    val end by SleepTimer.endAt.collectAsState()
    SubPage("Reproducción") {
        LazyColumn(contentPadding = PaddingValues(bottom = app.dockHeight + 16.dp)) {
            item {
                GroupHeader("Temporizador de apagado")
                Text("La música se pausa sola pasado este tiempo.", color = TextMain.copy(alpha = DIM), fontSize = 13.sp, modifier = Modifier.padding(horizontal = 20.dp, vertical = 4.dp))
            }
            item { SleepOptions(end) }
        }
    }
}

/** Opciones del temporizador (Ajustes y el diálogo del panel lateral). */
@Composable
fun SleepOptions(end: Long, onPicked: () -> Unit = {}) {
    Column {
        Row(Modifier.fillMaxWidth().pressable(0.98f) { SleepTimer.cancel(); onPicked() }.padding(horizontal = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            RadioButton(selected = end <= 0, onClick = { SleepTimer.cancel(); onPicked() }, colors = RadioButtonDefaults.colors(selectedColor = Accent))
            Text("Desactivado", fontSize = 16.sp)
        }
        SLEEP_MINUTES.forEach { m ->
            Row(Modifier.fillMaxWidth().pressable(0.98f) { SleepTimer.start(m); onPicked() }.padding(horizontal = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                RadioButton(selected = false, onClick = { SleepTimer.start(m); onPicked() }, colors = RadioButtonDefaults.colors(selectedColor = Accent))
                Text("$m minutos", fontSize = 16.sp)
            }
        }
    }
}

// ------------------------------------------------------------------------ letras
private val LYRICS_SIZES = linkedMapOf("small" to "Pequeño", "medium" to "Mediano", "large" to "Grande", "xlarge" to "Muy grande")
private val LYRICS_ALIGNS = linkedMapOf("left" to "Izquierda", "center" to "Centro", "right" to "Derecha")
private val LYRICS_ANCHORS = linkedMapOf("top" to "Arriba", "center" to "Centro", "bottom" to "Abajo")

/** Cómo se ve la letra en «Sonando». */
@Composable
private fun LyricsSettings() {
    val app = LocalApp.current
    val settings by app.user.settings.collectAsState()
    @Composable
    fun Choice(title: String, options: Map<String, String>, value: String, set: (Settings, String) -> Settings) {
        Text(title, fontSize = 16.sp, modifier = Modifier.padding(start = 20.dp, top = 12.dp, bottom = 8.dp))
        Pills(options.values.toList(), options[value]) { name ->
            val key = options.entries.first { it.value == name }.key
            app.user.updateSettings { set(it, key) }
        }
    }
    SubPage("Letras") {
        LazyColumn(contentPadding = PaddingValues(bottom = app.dockHeight + 16.dp)) {
            item {
                Hint("La letra se abre tocando la portada en «Sonando». Nómada usa la que viene en las etiquetas de cada canción; si tiene marcas de tiempo, la va siguiendo y tocar una línea salta a ella.")
                Choice("Tamaño", LYRICS_SIZES, settings.lyricsSize) { s, v -> s.copy(lyricsSize = v) }
                Choice("Alineación", LYRICS_ALIGNS, settings.lyricsAlign) { s, v -> s.copy(lyricsAlign = v) }
                Choice("Línea actual", LYRICS_ANCHORS, settings.lyricsAnchor) { s, v -> s.copy(lyricsAnchor = v) }
                Hint("Dónde queda la línea que suena mientras la letra avanza.")
            }
        }
    }
}

// --------------------------------------------------------------------- acerca de
@Composable
private fun AboutPage() {
    SubPage("Acerca de") {
        Column(Modifier.fillMaxSize().padding(32.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Spacer(Modifier.height(24.dp))
            Image(painterResource(R.mipmap.ic_launcher), null, modifier = Modifier.size(96.dp).clip(RoundedCornerShape(24.dp)))
            Spacer(Modifier.height(16.dp))
            Text("Nómada", fontSize = 28.sp, fontWeight = FontWeight.Bold)
            Text("Versión ${BuildConfig.VERSION_NAME}", color = TextMain.copy(alpha = DIM))
            Spacer(Modifier.height(16.dp))
            Text(
                "Tu música, sin conexión y sin anuncios. Todo lo que guardas (favoritas, playlists, historial) se queda en el teléfono.",
                textAlign = TextAlign.Center, color = TextMain.copy(alpha = 0.85f),
            )
            Spacer(Modifier.height(24.dp))
            val app = LocalApp.current
            Category(Icons.Rounded.BugReport, "Diagnóstico", "Si algo no suena: un informe para compartir") { app.open(Page.SettingsGroup("diagnostics")) }
        }
    }
}
