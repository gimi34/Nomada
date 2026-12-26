package io.github.gimi34.nomada.ui

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.draw.shadow
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.Sort
import androidx.compose.material.icons.rounded.Album
import androidx.compose.material.icons.rounded.Category
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Event
import androidx.compose.material.icons.rounded.Folder
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Podcasts
import androidx.compose.material.icons.rounded.Replay
import androidx.compose.material.icons.rounded.VideoLibrary
import androidx.compose.material.icons.rounded.Shuffle
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.gimi34.nomada.library.Group
import io.github.gimi34.nomada.library.GroupKind
import io.github.gimi34.nomada.library.SEASONS_BY_NAME
import io.github.gimi34.nomada.library.Season
import io.github.gimi34.nomada.library.Track
import kotlinx.coroutines.launch
import java.text.Collator
import java.util.Locale

private val VIEWS = listOf("Canciones", "Álbumes", "Artistas", "Géneros", "Años", "Carpetas")
private val PODCAST_VIEWS = listOf("Episodios", "Temporadas")
private val VIEW_KINDS = listOf(null, null, GroupKind.Artist, GroupKind.Genre, GroupKind.Year, GroupKind.Folder)

val SONG_ORDERS = listOf("title" to "Título", "artist" to "Artista", "album" to "Álbum", "added" to "Más recientes", "duration" to "Duración")

/** Biblioteca: píldoras arriba (Canciones, Álbumes…) y la vista elegida, que entra con un fundido. */
@Composable
fun LibraryTab() {
    val app = LocalApp.current
    val pills = rememberLazyListState()
    // Atrás en otra pestaña de la biblioteca vuelve a Canciones (lo mira App.Main)
    LaunchedEffect(app.libraryView) { pills.animateScrollToItem((app.libraryView - 1).coerceAtLeast(0)) }
    Column(Modifier.fillMaxSize()) {
        LazyRow(
            state = pills,
            modifier = Modifier.fillMaxWidth().height(48.dp),
            contentPadding = PaddingValues(horizontal = 16.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            itemsIndexed(if (app.podcast) PODCAST_VIEWS else VIEWS) { i, name ->
                val on = i == app.libraryView
                val bg by animateColorAsState(if (on) Accent.copy(alpha = 0.22f) else Surface, motion(), label = "pill")
                val fg by animateColorAsState(if (on) Accent else TextMain, motion(), label = "pill-text")
                Box(
                    Modifier
                        .height(36.dp)
                        .clip(RoundedCornerShape(18.dp))
                        .background(bg)
                        .pressable(0.94f) { app.libraryView = i }
                        .padding(horizontal = 16.dp),
                    contentAlignment = Alignment.Center,
                ) { Text(name, color = fg, fontSize = 14.sp, fontWeight = if (on) FontWeight.Bold else FontWeight.Normal) }
            }
        }
        AnimatedContent(
            targetState = app.libraryView,
            transitionSpec = { fadeIn(motion()) togetherWith fadeOut(motion(MOTION_FAST)) },
            label = "library-view",
        ) { view ->
            when {
                view == 0 -> SongsView()
                app.podcast -> SeasonsView()
                view == 1 -> AlbumsView()
                else -> GroupsView(VIEW_KINDS[view]!!)
            }
        }
    }
}

private val collator: Collator = Collator.getInstance(Locale.forLanguageTag("es")).apply { strength = Collator.PRIMARY }

fun sortSongs(tracks: List<Track>, order: String): List<Track> = when (order) {
    "artist" -> tracks.sortedWith { a, b -> collator.compare(a.artist, b.artist).takeIf { it != 0 } ?: collator.compare(a.album, b.album).takeIf { it != 0 } ?: a.trackNumber.compareTo(b.trackNumber) }
    "album" -> tracks.sortedWith { a, b -> collator.compare(a.album, b.album).takeIf { it != 0 } ?: a.trackNumber.compareTo(b.trackNumber) }
    "added" -> tracks.sortedByDescending { it.dateAdded }
    "duration" -> tracks.sortedByDescending { it.durationMs }
    else -> tracks  // ya vienen por título
}

// ------------------------------------------------------------------ canciones
@Composable
private fun SongsView() {
    val app = LocalApp.current
    val settings by app.user.settings.collectAsState()
    val order = settings.songOrder
    val tracks = remember(app.library, order) { sortSongs(app.library.tracks, order) }
    val sections = remember(tracks, order) {
        when (order) {
            "title" -> sectionsOf(tracks) { it.title }
            "artist" -> sectionsOf(tracks) { it.artist }
            "album" -> sectionsOf(tracks) { it.album }
            else -> emptyMap()
        }
    }
    val list = rememberLazyListState()
    val scope = rememberCoroutineScope()
    LaunchedEffect(order) { list.scrollToItem(0) }
    Column(Modifier.fillMaxSize()) {
        Row(Modifier.fillMaxWidth().height(48.dp).padding(start = 16.dp, end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(app.items(tracks.size), color = TextMain.copy(alpha = DIM), modifier = Modifier.weight(1f))
            SortButton(order) { o -> app.user.updateSettings { it.copy(songOrder = o) } }
            IconButton(onClick = { app.player.play(tracks, -1, shuffled = true) }) {
                Icon(Icons.Rounded.Shuffle, "Reproducir en aleatorio", tint = Accent)
            }
        }
        Box(Modifier.fillMaxSize()) {
            LazyColumn(
                state = list,
                contentPadding = PaddingValues(bottom = app.dockHeight + 16.dp),
                modifier = Modifier.fillMaxSize().padding(end = if (sections.isEmpty()) 0.dp else 18.dp),
            ) {
                itemsIndexed(tracks, key = { _, t -> t.id }) { i, t ->
                    TrackRow(t, onClick = { app.player.play(tracks, i) }, subtitle = if (order == "album") "${t.album} · ${t.artist}" else "${t.artist} · ${formatTime(t.durationMs)}")
                }
            }
            AlphabetIndex(
                sections, onJump = { scope.launch { list.scrollToItem(it) } },
                modifier = Modifier.align(Alignment.CenterEnd).padding(bottom = app.dockHeight),
            )
        }
    }
}

/** Por qué va ordenada la lista; tocarlo abre las opciones. */
@Composable
private fun SortButton(order: String, onPick: (String) -> Unit) {
    var open by remember { mutableStateOf(false) }
    Box {
        Row(
            Modifier.clip(RoundedCornerShape(18.dp)).pressable(0.94f) { open = true }.padding(horizontal = 10.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(Icons.AutoMirrored.Rounded.Sort, null, tint = TextMain.copy(alpha = DIM), modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(6.dp))
            Text(SONG_ORDERS.firstOrNull { it.first == order }?.second ?: "", fontSize = 13.sp)
        }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }, containerColor = SurfaceHigh) {
            SONG_ORDERS.forEach { (key, name) ->
                DropdownMenuItem(
                    text = { Text(name, color = if (key == order) Accent else TextMain) },
                    trailingIcon = { if (key == order) Icon(Icons.Rounded.Check, null, tint = Accent) },
                    onClick = { open = false; onPick(key) },
                )
            }
        }
    }
}

// -------------------------------------------------------------------- álbumes
@Composable
private fun AlbumsView() {
    val app = LocalApp.current
    val albums = app.library.albums
    val grid = rememberLazyGridState()
    val scope = rememberCoroutineScope()
    val sections = remember(albums) { sectionsOf(albums) { it.title } }
    Box(Modifier.fillMaxSize()) {
        LazyVerticalGrid(
            columns = GridCells.Adaptive(150.dp),
            state = grid,
            contentPadding = PaddingValues(start = 16.dp, end = 26.dp, top = 4.dp, bottom = app.dockHeight + 16.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
            modifier = Modifier.fillMaxSize(),
        ) {
            items(albums, key = { it.id }) { album ->
                Column(
                    Modifier.pressable(0.96f, onLongClick = { app.player.play(album.tracks, 0) }) { app.open(Page.AlbumP(album.id)) },
                ) {
                    Cover(album.cover, Modifier.fillMaxWidth().aspectRatio(1f), corner = 14.dp, placeholder = Icons.Rounded.Album)
                    Spacer(Modifier.height(8.dp))
                    Text(album.title, fontWeight = FontWeight.SemiBold, fontSize = 15.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(
                        listOfNotNull(album.artist, album.year.takeIf { it > 0 }?.toString()).joinToString(" · "),
                        color = TextMain.copy(alpha = DIM), fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
        AlphabetIndex(
            sections, onJump = { scope.launch { grid.scrollToItem(it) } },
            modifier = Modifier.align(Alignment.CenterEnd).padding(bottom = app.dockHeight),
        )
    }
}

// ------------------------------------------------------- temporadas (Podcast)
/** Episodios de una temporada que faltan por escuchar. */
fun AppState.unheard(season: Season) = season.episodes.count { episodes[it.path]?.listened != true }

@Composable
private fun SeasonsView() {
    val app = LocalApp.current
    val seasons = app.library.seasons
    if (seasons.isEmpty()) {
        val settings by app.user.settings.collectAsState()
        EmptyState(
            Icons.Rounded.VideoLibrary, "Todavía no hay temporadas",
            detail = if (settings.seasonsBy == SEASONS_BY_NAME) "La temporada sale del nombre: «T3», «S03E05», «Temporada 3»."
            else "Cada carpeta con episodios es una temporada.",
        )
        return
    }
    LazyVerticalGrid(
        columns = GridCells.Adaptive(150.dp),
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 4.dp, bottom = app.dockHeight + 16.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
        modifier = Modifier.fillMaxSize(),
    ) {
        items(seasons, key = { it.key }) { season ->
            Column(Modifier.pressable(0.96f, onLongClick = { app.continueSeason(season) }) { app.open(Page.SeasonP(season.key)) }) {
                Cover(season.episodes.first().cover, Modifier.fillMaxWidth().aspectRatio(1f), corner = 14.dp, placeholder = Icons.Rounded.Podcasts)
                Spacer(Modifier.height(8.dp))
                Text(season.title, fontWeight = FontWeight.SemiBold, fontSize = 15.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                val left = app.unheard(season)
                Text(
                    episodes(season.episodes.size) + when (left) {
                        0 -> " · escuchada"
                        season.episodes.size -> ""
                        else -> " · faltan $left"
                    },
                    color = TextMain.copy(alpha = DIM), fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

/** Sigue por el primer episodio sin terminar (desde donde se quedó). */
fun AppState.continueSeason(season: Season) {
    val i = season.episodes.indexOfFirst { episodes[it.path]?.listened != true }.takeIf { it >= 0 } ?: 0
    player.play(season.episodes, i)
}

@Composable
fun SeasonPage(key: String) {
    val app = LocalApp.current
    val season = app.library.season(key) ?: return LaunchedEffect(Unit) { app.back() }
    val left = app.unheard(season)
    val parts = listOfNotNull(episodes(season.episodes.size), "faltan $left".takeIf { left in 1 until season.episodes.size }, minutes(season.episodes))
    val cover = season.episodes.first().cover
    CollectionPage(
        season.title, parts.joinToString(" · "), cover, season.episodes,
        cover = { Cover(cover, it.shadowed(), corner = 20.dp, placeholder = Icons.Rounded.Podcasts) },
        playRow = {
            TwoButtons(
                Icons.Rounded.PlayArrow, if (left == season.episodes.size) "Empezar" else "Continuar", { app.continueSeason(season) },
                Icons.Rounded.Replay, "Desde el primero", { app.player.play(season.episodes, 0) },
            )
        },
    ) {
        season.episodes.forEachIndexed { i, t ->
            item(key = t.id) {
                TrackRow(t, onClick = { app.player.play(season.episodes, i) }, subtitle = formatTime(t.durationMs))
            }
        }
    }
}

// ------------------------------------------- artistas, géneros, años, carpetas
fun groupIcon(kind: GroupKind): ImageVector = when (kind) {
    GroupKind.Artist -> Icons.Rounded.Person
    GroupKind.Genre -> Icons.Rounded.Category
    GroupKind.Year -> Icons.Rounded.Event
    GroupKind.Folder -> Icons.Rounded.Folder
}

@Composable
private fun GroupsView(kind: GroupKind) {
    val app = LocalApp.current
    val groups = app.library.groups(kind)
    val list = rememberLazyListState()
    val scope = rememberCoroutineScope()
    val sections = remember(groups) { if (kind == GroupKind.Year) emptyMap() else sectionsOf(groups) { it.label } }
    Box(Modifier.fillMaxSize()) {
        LazyColumn(
            state = list,
            contentPadding = PaddingValues(top = 4.dp, bottom = app.dockHeight + 16.dp),
            modifier = Modifier.fillMaxSize().padding(end = if (sections.isEmpty()) 0.dp else 18.dp),
        ) {
            items(groups, key = { it.name }) { group -> GroupRow(group) }
        }
        AlphabetIndex(
            sections, onJump = { scope.launch { list.scrollToItem(it) } },
            modifier = Modifier.align(Alignment.CenterEnd).padding(bottom = app.dockHeight),
        )
    }
}

@Composable
private fun GroupRow(group: Group) {
    val app = LocalApp.current
    Row(
        Modifier
            .fillMaxWidth()
            .pressable(0.98f, onLongClick = { app.player.play(group.tracks, 0); app.toast("Reproduciendo «${group.label}»") }) {
                app.open(Page.GroupP(group.kind, group.name))
            }
            .padding(horizontal = 16.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Cover(group.cover, Modifier.size(56.dp), corner = if (group.kind == GroupKind.Artist) 999.dp else 12.dp, placeholder = groupIcon(group.kind))
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f)) {
            Text(group.label, fontWeight = FontWeight.SemiBold, fontSize = 16.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(
                if (group.kind == GroupKind.Folder) "${songs(group.tracks.size)} · ${group.name.substringBeforeLast('/').substringAfterLast('/')}"
                else "${albums(group.albums)} · ${songs(group.tracks.size)}",
                color = TextMain.copy(alpha = DIM), fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

// ------------------------------------------------- páginas de álbum y grupo
/**
 * Cabecera de las páginas (álbum, artista, playlist): el fondo se tiñe con la carátula, la
 * carátula grande, el nombre, los datos y Reproducir / Aleatorio.
 */
@Composable
fun CollectionPage(
    title: String,
    subtitle: String,
    tintModel: Any?,
    tracks: List<Track>,
    cover: @Composable (Modifier) -> Unit,
    actions: @Composable () -> Unit = {},
    extra: @Composable ColumnScope.() -> Unit = {},
    playRow: (@Composable () -> Unit)? = null,  // en lugar de Reproducir / Aleatorio
    content: LazyListScope.() -> Unit,
) {
    val app = LocalApp.current
    val tint by animateColorAsState(coverColor(tintModel)?.deep(0.24f) ?: Surface, motion(), label = "page-tint")
    // El fondo llega hasta arriba; la lista se queda debajo de la barra de estado (no pasa por detrás del reloj)
    LazyColumn(
        contentPadding = PaddingValues(bottom = app.dockHeight + 16.dp),
        modifier = Modifier.fillMaxSize().background(Brush.verticalGradient(0f to tint, 0.5f to Window)).statusBarsPadding(),
    ) {
        item(key = "header") {
            Column(Modifier.fillMaxWidth()) {
                Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                    RoundIcon(Icons.AutoMirrored.Rounded.ArrowBack, "Atrás", background = Color.Black.copy(alpha = 0.25f)) { app.back() }
                    Spacer(Modifier.weight(1f))
                    actions()
                }
                cover(Modifier.align(Alignment.CenterHorizontally).fillMaxWidth(0.62f).aspectRatio(1f))
                Spacer(Modifier.height(18.dp))
                Text(
                    title, fontSize = 24.sp, fontWeight = FontWeight.Bold, maxLines = 2, overflow = TextOverflow.Ellipsis,
                    textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth().padding(horizontal = 24.dp),
                )
                Text(
                    subtitle, color = TextMain.copy(alpha = DIM), fontSize = 14.sp, textAlign = TextAlign.Center,
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 4.dp),
                )
                extra()
                Spacer(Modifier.height(10.dp))
                if (tracks.isNotEmpty() && playRow != null) playRow()
                else if (tracks.isNotEmpty()) {
                    PlayRow(onPlay = { app.player.play(tracks, 0) }, onShuffle = { app.player.play(tracks, -1, shuffled = true) })
                }
                Spacer(Modifier.height(8.dp))
            }
        }
        content()
    }
}

@Composable
fun AlbumPage(id: Long) {
    val app = LocalApp.current
    val album = app.library.album(id) ?: return LaunchedEffect(Unit) { app.back() }
    val parts = listOfNotNull(album.artist, album.year.takeIf { it > 0 }?.toString(), songs(album.tracks.size), minutes(album.tracks))
    CollectionPage(
        album.title, parts.joinToString(" · "), album.cover, album.tracks,
        cover = { Cover(album.cover, it.shadowed(), corner = 20.dp, placeholder = Icons.Rounded.Album) },
    ) {
        val discs = album.tracks.map { it.disc }.distinct().size > 1
        var lastDisc = -1
        album.tracks.forEachIndexed { i, t ->
            if (discs && t.disc != lastDisc) {
                lastDisc = t.disc
                item(key = "disc$lastDisc") {
                    Text("Disco ${t.disc}", color = Accent, fontWeight = FontWeight.Bold, fontSize = 13.sp, modifier = Modifier.padding(start = 20.dp, top = 12.dp, bottom = 4.dp))
                }
            }
            item(key = t.id) {
                TrackRow(t, onClick = { app.player.play(album.tracks, i) }, number = t.number, subtitle = "${t.artist} · ${formatTime(t.durationMs)}")
            }
        }
    }
}

/** Un artista, género, año o carpeta: sus álbumes (en fila) y sus canciones. */
@Composable
fun GroupPage(kind: GroupKind, name: String) {
    val app = LocalApp.current
    val group = app.library.groups(kind).firstOrNull { it.name == name } ?: return LaunchedEffect(Unit) { app.back() }
    val albumsOf = remember(group, app.library) {
        group.tracks.map { it.albumId }.distinct().mapNotNull { app.library.album(it) }
    }
    CollectionPage(
        group.label,
        "${albums(group.albums)} · ${songs(group.tracks.size)} · ${minutes(group.tracks)}",
        group.cover, group.tracks,
        cover = {
            Cover(
                group.cover, it.shadowed(if (kind == GroupKind.Artist) 999.dp else 20.dp),
                corner = if (kind == GroupKind.Artist) 999.dp else 20.dp, placeholder = groupIcon(kind),
            )
        },
    ) {
        if (albumsOf.size > 1) {
            item(key = "albums-title") { SectionTitle("Álbumes") }
            item(key = "albums") {
                LazyRow(contentPadding = PaddingValues(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    items(albumsOf, key = { it.id }) { album ->
                        CoverCard(
                            album.title, album.year.takeIf { it > 0 }?.toString() ?: songs(album.tracks.size), 128.dp,
                            onClick = { app.open(Page.AlbumP(album.id)) },
                            onLongClick = { app.player.play(album.tracks, 0) },
                        ) { Cover(album.cover, it, corner = 12.dp, placeholder = Icons.Rounded.Album) }
                    }
                }
            }
            item(key = "songs-title") { SectionTitle("Canciones", Modifier.padding(top = 8.dp)) }
        }
        itemsIndexed(group.tracks, key = { _, t -> t.id }) { i, t ->
            TrackRow(t, onClick = { app.player.play(group.tracks, i) }, subtitle = "${t.album} · ${formatTime(t.durationMs)}")
        }
    }
}

fun Modifier.shadowed(corner: androidx.compose.ui.unit.Dp = 20.dp): Modifier =
    shadow(24.dp, if (corner >= 999.dp) CircleShape else RoundedCornerShape(corner))
