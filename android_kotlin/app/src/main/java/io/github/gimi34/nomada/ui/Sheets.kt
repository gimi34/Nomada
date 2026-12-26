package io.github.gimi34.nomada.ui

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.PlaylistAdd
import androidx.compose.material.icons.automirrored.rounded.PlaylistPlay
import androidx.compose.material.icons.automirrored.rounded.QueueMusic
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.Album
import androidx.compose.material.icons.rounded.ArrowDownward
import androidx.compose.material.icons.rounded.ArrowUpward
import androidx.compose.material.icons.rounded.DoneAll
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.RemoveDone
import androidx.compose.material.icons.rounded.VideoLibrary
import androidx.compose.material.icons.rounded.FavoriteBorder
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.RemoveCircleOutline
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.gimi34.nomada.library.FAVORITES_KEY
import io.github.gimi34.nomada.library.GroupKind
import io.github.gimi34.nomada.library.PLAYLIST_PREFIX
import io.github.gimi34.nomada.playback.SleepTimer
import kotlinx.coroutines.launch

/** Menú de una canción como hoja inferior; «Añadir a playlist…» cambia el contenido sin cerrarla. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TrackSheet(info: TrackMenuInfo) {
    val app = LocalApp.current
    val track = info.track
    val state = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val scope = rememberCoroutineScope()
    val favorites by app.user.favorites.collectAsState()
    val playlists by app.user.playlists.collectAsState()
    val favorite = track.path in favorites
    var choosing by remember { mutableStateOf(false) }

    fun run(action: () -> Unit) {
        scope.launch { state.hide() }.invokeOnCompletion { app.trackMenu = null; action() }
    }

    ModalBottomSheet(onDismissRequest = { app.trackMenu = null }, sheetState = state, containerColor = Surface) {
        Column(Modifier.fillMaxWidth().navigationBarsPadding().verticalScroll(rememberScrollState())) {
            Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                Cover(track.cover, Modifier.size(52.dp), corner = 8.dp)
                Spacer(Modifier.width(14.dp))
                Column(Modifier.weight(1f)) {
                    Text(track.title, fontWeight = FontWeight.Bold, fontSize = 16.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text("${track.artist} · ${track.album}", color = TextMain.copy(alpha = DIM), maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
            HorizontalDivider(Modifier.padding(vertical = 8.dp), color = SurfaceHigh)
            AnimatedContent(
                targetState = choosing,
                transitionSpec = {
                    val dir = if (targetState) 1 else -1
                    (slideInHorizontally(motion(MOTION_MENU)) { it / 4 * dir } + fadeIn(motion(MOTION_MENU))) togetherWith
                        (slideOutHorizontally(motion(MOTION_MENU)) { -it / 4 * dir } + fadeOut(motion(MOTION_FAST)))
                },
                label = "track-sheet",
            ) { pick ->
                Column {
                    if (!pick) {
                        info.onPlay?.let { play -> Entry(Icons.Rounded.PlayArrow, "Reproducir") { run(play) } }
                        if (info.queueIndex == null) {
                            Entry(Icons.AutoMirrored.Rounded.PlaylistPlay, "Reproducir a continuación") {
                                run { app.player.playNext(track); app.toast("Sonará a continuación") }
                            }
                            Entry(Icons.AutoMirrored.Rounded.QueueMusic, "Añadir a la cola") {
                                run { app.player.enqueue(track); app.toast("Añadida a la cola") }
                            }
                        }
                        Entry(
                            if (favorite) Icons.Rounded.Favorite else Icons.Rounded.FavoriteBorder,
                            if (favorite) "Quitar de favoritas" else "Añadir a favoritas",
                        ) { run { app.toggleFavorite(track) } }
                        Entry(Icons.AutoMirrored.Rounded.PlaylistAdd, "Añadir a playlist…") { choosing = true }
                        // Subir y bajar: en las playlists propias y en la cola (sin aleatorio)
                        val key = info.playlistKey
                        if (key != null && key.startsWith(PLAYLIST_PREFIX)) {
                            Entry(Icons.Rounded.ArrowUpward, "Subir") { run { app.user.moveInPlaylist(key, track.path, -1) } }
                            Entry(Icons.Rounded.ArrowDownward, "Bajar") { run { app.user.moveInPlaylist(key, track.path, 1) } }
                        }
                        val q = info.queueIndex
                        if (q != null && !app.player.shuffle) {
                            Entry(Icons.Rounded.ArrowUpward, "Subir") { run { if (q - 1 > app.player.index) app.player.move(q, q - 1) } }
                            Entry(Icons.Rounded.ArrowDownward, "Bajar") { run { if (q + 1 < app.player.queue.size) app.player.move(q, q + 1) } }
                        }
                        if (app.podcast) {
                            val listened = app.episodes[track.path]?.listened == true
                            Entry(
                                if (listened) Icons.Rounded.RemoveDone else Icons.Rounded.DoneAll,
                                if (listened) "Marcar como no escuchado" else "Marcar como escuchado",
                            ) { run { app.user.setListened(track.path, !listened) } }
                            app.library.seasons.firstOrNull { track in it.episodes }?.let { season ->
                                Entry(Icons.Rounded.VideoLibrary, "Ir a la temporada") { run { app.open(Page.SeasonP(season.key)) } }
                            }
                        } else {
                            Entry(Icons.Rounded.Album, "Ir al álbum") { run { app.open(Page.AlbumP(track.albumId)) } }
                            Entry(Icons.Rounded.Person, "Ir al artista") { run { app.open(Page.GroupP(GroupKind.Artist, track.artist)) } }
                        }
                        when {
                            q != null -> Entry(Icons.Rounded.RemoveCircleOutline, "Quitar de la cola") {
                                run { app.player.removeAt(q); app.toast("Quitada de la cola") }
                            }
                            key == FAVORITES_KEY -> {}  // ya está «Quitar de favoritas»
                            key != null && key.startsWith(PLAYLIST_PREFIX) -> Entry(Icons.Rounded.RemoveCircleOutline, "Quitar de la playlist") {
                                run { app.user.removeFromPlaylist(key, track.path); app.toast("Quitada de «${app.user.playlistName(key)}»") }
                            }
                        }
                        Entry(Icons.Rounded.Info, "Información") { run { app.open(Page.InfoP(track.id)) } }
                    } else {
                        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(start = 4.dp)) {
                            IconButton(onClick = { choosing = false }) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, "Volver") }
                            Text("Añadir a playlist", fontWeight = FontWeight.Bold, fontSize = 16.sp)
                        }
                        Entry(Icons.Rounded.Add, "Nueva playlist…") {
                            run { app.playlistDialog = PlaylistDialogInfo(adding = listOf(track.path)) }
                        }
                        playlists.forEach { p ->
                            val already = track.path in p.paths
                            Entry(Icons.AutoMirrored.Rounded.QueueMusic, p.name + if (already) "  (ya está)" else "", enabled = !already) {
                                run { app.user.addToPlaylist(p.key, track.path); app.toast("Añadida a «${p.name}»") }
                            }
                        }
                    }
                }
            }
            Spacer(Modifier.size(12.dp))
        }
    }
}

@Composable
private fun Entry(icon: ImageVector, text: String, enabled: Boolean = true, onClick: () -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .heightIn(min = 52.dp)
            .then(if (enabled) Modifier.pressable(0.98f, onClick = onClick) else Modifier)
            .padding(horizontal = 20.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(icon, null, tint = TextMain.copy(alpha = if (enabled) 0.85f else 0.35f))
        Spacer(Modifier.width(18.dp))
        Text(text, fontSize = 16.sp, color = TextMain.copy(alpha = if (enabled) 1f else 0.45f))
    }
}

/** Crear una playlist (y añadirle la canción de la que se vino) o cambiarle el nombre. */
@Composable
fun PlaylistDialog(info: PlaylistDialogInfo) {
    val app = LocalApp.current
    val old = info.key?.let { app.user.playlistName(it) } ?: ""
    var name by remember { mutableStateOf(TextFieldValue(old, TextRange(0, old.length))) }
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { runCatching { focus.requestFocus() } }
    fun save() {
        val key = info.key
        if (key != null) app.user.renamePlaylist(key, name.text)
        else {
            val created = app.user.createPlaylist(name.text)
            info.adding.forEach { app.user.addToPlaylist(created, it) }
            app.toast(if (info.adding.isEmpty()) "Playlist creada" else "Añadida a «${app.user.playlistName(created)}»")
        }
        app.playlistDialog = null
    }
    AlertDialog(
        onDismissRequest = { app.playlistDialog = null },
        containerColor = SurfaceHigh,
        shape = RoundedCornerShape(24.dp),
        title = { Text(if (info.key == null) "Nueva playlist" else "Cambiar nombre") },
        text = {
            OutlinedTextField(
                value = name,
                onValueChange = { name = it },
                singleLine = true,
                placeholder = { Text("Nombre") },
                colors = OutlinedTextFieldDefaults.colors(focusedBorderColor = Accent, cursorColor = Accent),
                modifier = Modifier.fillMaxWidth().focusRequester(focus),
            )
        },
        confirmButton = {
            TextButton(onClick = ::save, enabled = name.text.isNotBlank()) { Text(if (info.key == null) "Crear" else "Guardar", color = Accent) }
        },
        dismissButton = { TextButton(onClick = { app.playlistDialog = null }) { Text("Cancelar", color = TextMain) } },
    )
}

/** Temporizador desde el panel lateral. */
@Composable
fun SleepDialog() {
    val app = LocalApp.current
    val end by SleepTimer.endAt.collectAsState()
    AlertDialog(
        onDismissRequest = { app.sleepDialog = false },
        containerColor = SurfaceHigh,
        shape = RoundedCornerShape(24.dp),
        title = { Text("Pausar la música en…") },
        text = {
            SleepOptions(end) {
                app.sleepDialog = false
                val now = SleepTimer.endAt.value
                app.toast(if (now > 0) "La música se pausará en ${(now - System.currentTimeMillis() + 59_000) / 60_000} minutos" else "Temporizador apagado")
            }
        },
        confirmButton = { TextButton(onClick = { app.sleepDialog = false }) { Text("Cerrar", color = TextMain) } },
    )
}
