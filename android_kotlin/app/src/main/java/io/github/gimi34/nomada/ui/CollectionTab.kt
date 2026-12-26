package io.github.gimi34.nomada.ui

import androidx.compose.animation.core.Animatable
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.wrapContentWidth
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.QueueMusic
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.Insights
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.gimi34.nomada.library.FAVORITES_KEY
import io.github.gimi34.nomada.library.PLAYLIST_PREFIX
import io.github.gimi34.nomada.library.SMART
import io.github.gimi34.nomada.library.SMART_PREFIX
import io.github.gimi34.nomada.library.Track
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

/** Una playlist tal como se enseña: clave, nombre y canciones que siguen en la biblioteca. */
data class PlaylistView(val key: String, val name: String, val tracks: List<Track>)

@Composable
fun rememberPlaylists(): List<PlaylistView> {
    val app = LocalApp.current
    val favorites by app.user.favorites.collectAsState()
    val playlists by app.user.playlists.collectAsState()
    val history by app.user.history.collectAsState()
    val library = app.library
    return remember(favorites, playlists, history, library) {
        val keys = listOf(FAVORITES_KEY) + SMART.keys.map { SMART_PREFIX + it } + playlists.map { it.key }
        keys.map { PlaylistView(it, app.user.playlistName(it), library.tracksOf(app.user.paths(it, library))) }
    }
}

/** Colección: la cola, el historial y las estadísticas; debajo, las playlists. */
@Composable
fun CollectionTab() {
    val app = LocalApp.current
    val playlists = rememberPlaylists()
    val history by app.user.history.collectAsState()
    Box(Modifier.fillMaxSize()) {
        LazyVerticalGrid(
            columns = GridCells.Adaptive(160.dp),
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = app.dockHeight + 88.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
            modifier = Modifier.fillMaxSize(),
        ) {
            item(span = { GridItemSpan(maxLineSpan) }, key = "entries") {
                Column {
                    val queued = app.player.upNext.size
                    CollectionEntry(
                        Icons.AutoMirrored.Rounded.QueueMusic, "Cola de reproducción",
                        if (app.player.current == null) "Vacía" else if (queued == 0) "Solo la que suena" else "${app.items(queued)} a continuación",
                    ) { app.open(Page.Queue) }
                    CollectionEntry(Icons.Rounded.History, "Historial", if (history.isEmpty()) "Aún no hay nada" else "${history.size} reproducciones") {
                        app.open(Page.History)
                    }
                    CollectionEntry(Icons.Rounded.Insights, "Estadísticas", "Lo que más escuchas") { app.open(Page.Stats) }
                }
            }
            item(span = { GridItemSpan(maxLineSpan) }, key = "playlists-title") {
                Text("Playlists", fontSize = 20.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(top = 12.dp))
            }
            items(playlists.filter { it.key == FAVORITES_KEY || it.key.startsWith(PLAYLIST_PREFIX) || it.tracks.isNotEmpty() }, key = { it.key }) { p ->
                Column(
                    Modifier.animateItem().pressable(0.96f, onLongClick = { if (p.tracks.isNotEmpty()) app.player.play(p.tracks, 0) }) {
                        app.open(Page.PlaylistP(p.key))
                    },
                ) {
                    PlaylistCover(p.key, p.tracks, Modifier.fillMaxWidth().aspectRatio(1f), icon = smartIcon(p.key))
                    Spacer(Modifier.height(8.dp))
                    Text(p.name, fontWeight = FontWeight.SemiBold, fontSize = 15.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(app.items(p.tracks.size), color = TextMain.copy(alpha = DIM), fontSize = 13.sp)
                }
            }
        }
        // Nueva playlist
        Box(
            Modifier
                .align(Alignment.BottomEnd)
                .padding(end = 20.dp, bottom = app.dockHeight + 16.dp)
                .size(60.dp)
                .shadow(8.dp, RoundedCornerShape(20.dp))
                .clip(RoundedCornerShape(20.dp))
                .background(Accent)
                .pressable(0.92f) { app.playlistDialog = PlaylistDialogInfo() },
            contentAlignment = Alignment.Center,
        ) { Icon(Icons.Rounded.Add, "Nueva playlist", tint = Color.Black, modifier = Modifier.size(30.dp)) }
    }
}

@Composable
private fun CollectionEntry(icon: ImageVector, title: String, detail: String, onClick: () -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .pressable(0.98f, onClick = onClick)
            .padding(vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        TintedIcon(icon)
        Spacer(Modifier.width(16.dp))
        Column(Modifier.weight(1f)) {
            Text(title, fontSize = 16.sp)
            Text(detail, fontSize = 13.sp, color = TextMain.copy(alpha = DIM))
        }
        Icon(Icons.Rounded.ChevronRight, null, tint = TextMain.copy(alpha = 0.5f))
    }
}

// ------------------------------------------------------------------- playlist
@Composable
fun PlaylistPage(key: String) {
    val app = LocalApp.current
    val playlists = rememberPlaylists()
    val p = playlists.firstOrNull { it.key == key } ?: return LaunchedEffect(Unit) { app.back() }
    val mine = key.startsWith(PLAYLIST_PREFIX)
    val description = SMART[key.removePrefix(SMART_PREFIX)]?.second
    var askDelete by remember { mutableStateOf(false) }
    CollectionPage(
        p.name,
        if (p.tracks.isEmpty()) "Vacía" else "${app.items(p.tracks.size)} · ${minutes(p.tracks)}",
        p.tracks.firstOrNull()?.cover, p.tracks,
        cover = { PlaylistCover(key, p.tracks, it.shadowed(20.dp), corner = 20.dp, icon = smartIcon(key)) },
        actions = {
            if (mine) {
                var open by remember { mutableStateOf(false) }
                Box {
                    RoundIcon(Icons.Rounded.MoreVert, "Opciones de la playlist", background = Color.Black.copy(alpha = 0.25f)) { open = true }
                    DropdownMenu(expanded = open, onDismissRequest = { open = false }, containerColor = SurfaceHigh) {
                        DropdownMenuItem(
                            text = { Text("Cambiar nombre") }, leadingIcon = { Icon(Icons.Rounded.Edit, null) },
                            onClick = { open = false; app.playlistDialog = PlaylistDialogInfo(key) },
                        )
                        DropdownMenuItem(
                            text = { Text("Borrar playlist") }, leadingIcon = { Icon(Icons.Rounded.DeleteOutline, null) },
                            onClick = { open = false; askDelete = true },
                        )
                    }
                }
            }
        },
        extra = {
            if (description != null) {
                Text(
                    description, color = TextMain.copy(alpha = DIM), fontSize = 13.sp,
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 32.dp),
                    textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                )
            }
        },
    ) {
        if (p.tracks.isEmpty()) {
            item(key = "empty") {
                EmptyState(
                    if (key == FAVORITES_KEY) Icons.Rounded.Add else Icons.AutoMirrored.Rounded.QueueMusic,
                    if (key == FAVORITES_KEY) "Aún no hay favoritas" else "Playlist vacía",
                    detail = if (key == FAVORITES_KEY) "Toca el corazón en «Sonando» o mantén pulsada una canción."
                    else "Mantén pulsada una canción y elige «Añadir a playlist…».",
                )
            }
        }
        itemsIndexed(p.tracks, key = { _, t -> t.id }) { i, t ->
            TrackRow(
                t, onClick = { app.player.play(p.tracks, i) },
                modifier = Modifier.animateItem(),
                menu = TrackMenuInfo(t, onPlay = { app.player.play(p.tracks, i) }, playlistKey = key),
            )
        }
    }
    if (askDelete) {
        AlertDialog(
            onDismissRequest = { askDelete = false },
            containerColor = SurfaceHigh,
            title = { Text("¿Borrar «${p.name}»?") },
            text = { Text("Las canciones siguen en tu biblioteca.") },
            confirmButton = {
                TextButton(onClick = { askDelete = false; app.back(); app.user.deletePlaylist(key); app.toast("Playlist borrada") }) {
                    Text("Borrar", color = Accent)
                }
            },
            dismissButton = { TextButton(onClick = { askDelete = false }) { Text("Cancelar", color = TextMain) } },
        )
    }
}

// ------------------------------------------------------------ páginas simples
/** Página con flecha atrás y título grande (Cola, Historial, Estadísticas, Buscar, Ajustes). */
@Composable
fun SubPage(title: String, actions: @Composable () -> Unit = {}, content: @Composable () -> Unit) {
    val app = LocalApp.current
    Column(Modifier.fillMaxSize().statusBarsPadding()) {
        Row(Modifier.fillMaxWidth().height(64.dp).padding(horizontal = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            RoundIcon(Icons.AutoMirrored.Rounded.ArrowBack, "Atrás") { app.back() }
            Text(title, fontSize = 24.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f).padding(horizontal = 14.dp))
            actions()
        }
        Box(Modifier.weight(1f)) { content() }
    }
}

@Composable
fun QueuePage() {
    val app = LocalApp.current
    SubPage("Cola de reproducción") {
        if (app.player.current == null) {
            EmptyState(Icons.AutoMirrored.Rounded.QueueMusic, "No suena nada", detail = "Toca una canción para empezar.")
        } else {
            QueueList(Modifier.fillMaxSize(), bottomPadding = app.dockHeight + 16.dp)
        }
    }
}

@Composable
fun HistoryPage() {
    val app = LocalApp.current
    val history by app.user.history.collectAsState()
    var askClear by remember { mutableStateOf(false) }
    val days = remember(history, app.library) {
        history.mapNotNull { play -> app.library.byPath(play.path)?.let { it to play.at } }
            .groupBy { dayLabel(it.second) }
            .toList()
    }
    SubPage("Historial", actions = {
        if (history.isNotEmpty()) IconButton(onClick = { askClear = true }) { Icon(Icons.Rounded.DeleteOutline, "Borrar historial") }
    }) {
        if (days.isEmpty()) {
            EmptyState(Icons.Rounded.History, "Aún no hay historial", detail = "Una canción cuenta cuando suena 30 segundos o la mitad.")
        } else {
            LazyColumn(contentPadding = PaddingValues(bottom = app.dockHeight + 16.dp)) {
                days.forEach { (day, plays) ->
                    item(key = "d$day") { SectionTitle(day) }
                    plays.forEachIndexed { i, (track, at) ->
                        item(key = "$day-$i-$at") {
                            val tracks = plays.map { it.first }
                            TrackRow(track, onClick = { app.player.play(tracks, i) }, subtitle = "${track.artist} · ${TIME.format(Date(at))}")
                        }
                    }
                }
            }
        }
    }
    if (askClear) {
        AlertDialog(
            onDismissRequest = { askClear = false },
            containerColor = SurfaceHigh,
            title = { Text("¿Borrar el historial?") },
            text = { Text("También se vacían las estadísticas y «Más escuchadas».") },
            confirmButton = { TextButton(onClick = { askClear = false; app.user.clearHistory() }) { Text("Borrar", color = Accent) } },
            dismissButton = { TextButton(onClick = { askClear = false }) { Text("Cancelar", color = TextMain) } },
        )
    }
}

private val TIME = SimpleDateFormat("HH:mm", Locale.forLanguageTag("es"))
private val DAY = SimpleDateFormat("EEEE d 'de' MMMM", Locale.forLanguageTag("es"))

private fun dayLabel(at: Long): String {
    val day = Calendar.getInstance().apply { timeInMillis = at }
    val today = Calendar.getInstance()
    fun same(a: Calendar, b: Calendar) = a.get(Calendar.YEAR) == b.get(Calendar.YEAR) && a.get(Calendar.DAY_OF_YEAR) == b.get(Calendar.DAY_OF_YEAR)
    if (same(day, today)) return "Hoy"
    today.add(Calendar.DAY_OF_YEAR, -1)
    if (same(day, today)) return "Ayer"
    return DAY.format(Date(at)).replaceFirstChar { it.uppercase() }
}

// --------------------------------------------------------------- estadísticas
private val PERIODS = listOf(7 to "7 días", 30 to "30 días", 0 to "Siempre")

/** Cifras, minutos por día (o por mes, en «Siempre») y lo más escuchado, como la versión anterior. */
@Composable
fun StatsPage() {
    val app = LocalApp.current
    val history by app.user.history.collectAsState()
    val library = app.library
    var days by rememberSaveable { mutableIntStateOf(30) }
    val stats = remember(history, library, days) { statsOf(history, library, days) }
    SubPage("Estadísticas") {
        if (history.isEmpty()) {
            EmptyState(Icons.Rounded.Insights, "Aún no hay estadísticas", detail = "Escucha un poco y aquí verás lo que más suena.")
            return@SubPage
        }
        LazyColumn(contentPadding = PaddingValues(bottom = app.dockHeight + 16.dp)) {
            item(key = "period") {
                Pills(PERIODS.map { it.second }, PERIODS.first { it.first == days }.second, Modifier.padding(vertical = 4.dp)) { name ->
                    days = PERIODS.first { it.second == name }.first
                }
            }
            item(key = "figures") {
                Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Figure(hoursText(stats.ms), "de música", Modifier.weight(1f))
                    Figure(stats.plays.toString(), if (stats.plays == 1) "escucha" else "escuchas", Modifier.weight(1f))
                    Figure(stats.songs.toString(), if (stats.songs == 1) "canción" else "canciones", Modifier.weight(1f))
                }
            }
            item(key = "chart-title") { SectionTitle(if (days > 0) "Minutos por día" else "Minutos por mes", Modifier.padding(top = 8.dp)) }
            item(key = "chart-$days") { Bars(stats.chart) }
            item(key = "top-title") { SectionTitle("Canciones más escuchadas", Modifier.padding(top = 12.dp)) }
            if (stats.top.isEmpty()) item(key = "top-empty") { Nothing() }
            val tops = stats.top.map { it.first }
            itemsIndexed(stats.top, key = { _, it -> "t${it.first.id}" }) { i, (track, count) ->
                TrackRow(track, onClick = { app.player.play(tops, i) }, subtitle = "${track.artist} · ${times(count)}")
            }
            item(key = "artists-title") { SectionTitle("Artistas más escuchados", Modifier.padding(top = 12.dp)) }
            if (stats.artists.isEmpty()) item(key = "artists-empty") { Nothing() }
            items(stats.artists, key = { "a${it.first}" }) { (artist, count) ->
                val group = library.artists.firstOrNull { it.name == artist }
                RankRow(group?.cover, artist, null, count, round = true) { group?.let { app.open(Page.GroupP(it.kind, it.name)) } }
            }
            item(key = "albums-title") { SectionTitle("Álbumes más escuchados", Modifier.padding(top = 12.dp)) }
            if (stats.albums.isEmpty()) item(key = "albums-empty") { Nothing() }
            items(stats.albums, key = { "al${it.first.id}" }) { (album, count) ->
                RankRow(album.cover, album.title, album.artist, count) { app.open(Page.AlbumP(album.id)) }
            }
            item(key = "note") {
                Text(
                    "Una canción cuenta si suena al menos 30 segundos (o la mitad, si es más corta). Todo se guarda solo en este teléfono, " +
                        "y cada perfil tiene las suyas.",
                    color = TextMain.copy(alpha = DIM), fontSize = 12.sp, modifier = Modifier.padding(horizontal = 20.dp, vertical = 16.dp),
                )
            }
        }
    }
}

private fun times(n: Int) = if (n == 1) "1 vez" else "$n veces"

private fun hoursText(ms: Long): String {
    val m = (ms + 30_000) / 60_000
    return if (m < 60) "$m min" else if (m < 6000) "${m / 60} h ${m % 60} m" else "${m / 60} h"
}

@Composable
private fun Nothing() {
    Text("Nada todavía en este periodo.", color = TextMain.copy(alpha = DIM), modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp))
}

@Composable
private fun RankRow(cover: Any?, title: String, subtitle: String?, count: Int, round: Boolean = false, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().pressable(0.98f, onClick = onClick).padding(horizontal = 16.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Cover(cover, Modifier.size(48.dp), corner = if (round) 999.dp else 10.dp)
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f)) {
            Text(title, fontSize = 16.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (subtitle != null) Text(subtitle, fontSize = 13.sp, color = TextMain.copy(alpha = DIM), maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        Text(times(count), color = TextMain.copy(alpha = DIM), fontSize = 13.sp)
    }
}

private class Stats(
    val plays: Int,
    val ms: Long,
    val songs: Int,
    val top: List<Pair<Track, Int>>,
    val artists: List<Pair<String, Int>>,
    val albums: List<Pair<io.github.gimi34.nomada.library.Album, Int>>,
    val chart: List<Bar>,
)

private class Bar(val label: String, val detail: String, val minutes: Float, val today: Boolean)

private fun statsOf(history: List<io.github.gimi34.nomada.library.Play>, library: io.github.gimi34.nomada.library.LibraryData, days: Int): Stats {
    val es = Locale.forLanguageTag("es")
    fun midnight(back: Int) = Calendar.getInstance().apply {
        set(Calendar.HOUR_OF_DAY, 0); set(Calendar.MINUTE, 0); set(Calendar.SECOND, 0); set(Calendar.MILLISECOND, 0)
        add(Calendar.DAY_OF_YEAR, -back)
    }
    val since = if (days > 0) midnight(days - 1).timeInMillis else 0L
    val plays = history.filter { it.at >= since }.mapNotNull { p -> library.byPath(p.path)?.let { it to p.at } }
    val top = plays.groupingBy { it.first }.eachCount().entries.sortedByDescending { it.value }.take(10).map { it.key to it.value }
    val artists = plays.groupingBy { it.first.artist }.eachCount().entries.sortedByDescending { it.value }.take(5).map { it.key to it.value }
    val albums = plays.groupingBy { it.first.albumId }.eachCount().entries.sortedByDescending { it.value }.take(5)
        .mapNotNull { (id, n) -> library.album(id)?.let { it to n } }
    val chart = if (days > 0) {
        val short = SimpleDateFormat(if (days <= 7) "EEEEE" else "d", es)
        val long = SimpleDateFormat("EEEE d 'de' MMMM", es)
        (days - 1 downTo 0).map { back ->
            val from = midnight(back).timeInMillis
            val to = midnight(back - 1).timeInMillis
            Bar(short.format(Date(from)).uppercase(), long.format(Date(from)), plays.filter { it.second in from until to }.sumOf { it.first.durationMs } / 60000f, back == 0)
        }
    } else {
        val first = plays.minOfOrNull { it.second } ?: System.currentTimeMillis()
        val start = Calendar.getInstance().apply { timeInMillis = first; set(Calendar.DAY_OF_MONTH, 1); set(Calendar.HOUR_OF_DAY, 0); set(Calendar.MINUTE, 0); set(Calendar.SECOND, 0); set(Calendar.MILLISECOND, 0) }
        val now = Calendar.getInstance()
        val months = ((now.get(Calendar.YEAR) - start.get(Calendar.YEAR)) * 12 + now.get(Calendar.MONTH) - start.get(Calendar.MONTH) + 1).coerceIn(1, 12)
        val short = SimpleDateFormat("MMM", es)
        val long = SimpleDateFormat("MMMM 'de' yyyy", es)
        (months - 1 downTo 0).map { back ->
            val c = Calendar.getInstance().apply { set(Calendar.DAY_OF_MONTH, 1); set(Calendar.HOUR_OF_DAY, 0); set(Calendar.MINUTE, 0); set(Calendar.SECOND, 0); set(Calendar.MILLISECOND, 0); add(Calendar.MONTH, -back) }
            val from = c.timeInMillis
            c.add(Calendar.MONTH, 1)
            val to = c.timeInMillis
            Bar(short.format(Date(from)).trimEnd('.').replaceFirstChar { it.uppercase() }, long.format(Date(from)), plays.filter { it.second in from until to }.sumOf { it.first.durationMs } / 60000f, back == 0)
        }
    }
    return Stats(plays.size, plays.sumOf { it.first.durationMs }, plays.map { it.first.id }.distinct().size, top, artists, albums, chart)
}

@Composable
private fun Figure(value: String, label: String, modifier: Modifier) {
    Column(modifier.clip(RoundedCornerShape(16.dp)).background(Surface).padding(vertical = 14.dp, horizontal = 12.dp)) {
        Text(value, fontSize = 20.sp, fontWeight = FontWeight.Bold, color = Accent, maxLines = 1, softWrap = false)
        Text(label, fontSize = 12.sp, color = TextMain.copy(alpha = DIM), maxLines = 1)
    }
}

/** Barras del periodo: crecen desde abajo al abrir; tocar una dice sus minutos. */
@Composable
private fun Bars(bars: List<Bar>) {
    val grow = remember { Animatable(0f) }
    LaunchedEffect(Unit) { grow.animateTo(1f, motion(700)) }
    var selected by remember { mutableIntStateOf(-1) }
    val max = (bars.maxOfOrNull { it.minutes } ?: 0f).coerceAtLeast(1f)
    val every = (bars.size + 6) / 7  // como mucho 7 etiquetas
    Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp).clip(RoundedCornerShape(16.dp)).background(Surface).padding(12.dp)) {
        Text(
            bars.getOrNull(selected)?.let { "${it.detail.replaceFirstChar { c -> c.uppercase() }}: ${it.minutes.toInt()} min" } ?: "${max.toInt()} min máx.",
            fontSize = 12.sp, color = TextMain.copy(alpha = DIM), modifier = Modifier.align(Alignment.End),
        )
        Row(Modifier.fillMaxWidth().height(130.dp).padding(top = 6.dp), horizontalArrangement = Arrangement.spacedBy(if (bars.size > 12) 3.dp else 8.dp)) {
            bars.forEachIndexed { i, bar ->
                val on = i == selected || (selected < 0 && bar.today)
                Box(
                    Modifier.weight(1f).fillMaxHeight().pressable(0.9f) { selected = if (selected == i) -1 else i },
                    contentAlignment = Alignment.BottomCenter,
                ) {
                    Box(
                        Modifier
                            .fillMaxWidth()
                            .fillMaxHeight(if (bar.minutes > 0) (bar.minutes / max).coerceAtLeast(0.03f) * grow.value else 0f)
                            .clip(RoundedCornerShape(if (bars.size > 12) 3.dp else 6.dp))
                            .background(if (on) Accent else Accent.copy(alpha = 0.45f)),
                    )
                }
            }
        }
        Row(Modifier.fillMaxWidth().padding(top = 4.dp), horizontalArrangement = Arrangement.spacedBy(if (bars.size > 12) 3.dp else 8.dp)) {
            bars.forEachIndexed { i, bar ->
                val show = (bars.lastIndex - i) % every == 0
                // La etiqueta puede ser más ancha que su barra: sale de su casilla, centrada
                Box(Modifier.weight(1f), contentAlignment = Alignment.Center) {
                    if (show) Text(
                        bar.label, fontSize = 11.sp, maxLines = 1, softWrap = false,
                        color = if (bar.today) Accent else TextMain.copy(alpha = DIM),
                        modifier = Modifier.wrapContentWidth(unbounded = true),
                    )
                }
            }
        }
    }
}
