package io.github.gimi34.nomada.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.foundation.background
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
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Album
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.SearchOff
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.gimi34.nomada.library.Album
import io.github.gimi34.nomada.library.Group
import io.github.gimi34.nomada.library.GroupKind
import io.github.gimi34.nomada.library.LibraryData
import io.github.gimi34.nomada.library.Track
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import java.text.Normalizer

private data class Results(val tracks: List<Track>, val albums: List<Album>, val artists: List<Group>) {
    val empty get() = tracks.isEmpty() && albums.isEmpty() && artists.isEmpty()
}

/** Sin acentos ni mayúsculas: «cancion» encuentra «Canción». */
private fun fold(text: String): String =
    Normalizer.normalize(text, Normalizer.Form.NFD).replace(Regex("\\p{Mn}+"), "").lowercase()

/** Todas las palabras tienen que aparecer, en cualquier orden, en el título, el artista o el álbum. */
private fun search(library: LibraryData, query: String): Results {
    val words = fold(query).split(' ').filter { it.isNotBlank() }
    if (words.isEmpty()) return Results(emptyList(), emptyList(), emptyList())
    fun matches(vararg fields: String): Boolean {
        val text = fields.joinToString(" ") { fold(it) }
        return words.all { it in text }
    }
    return Results(
        library.tracks.filter { matches(it.title, it.artist, it.album) }.take(200),
        library.albums.filter { matches(it.title, it.artist) }.take(30),
        library.artists.filter { matches(it.name) }.take(30),
    )
}

/** Buscar: el campo recibe el foco y abre el teclado al entrar; filtra un momento después de dejar de escribir. */
@Composable
fun SearchPage() {
    val app = LocalApp.current
    var query by rememberSaveable { mutableStateOf("") }
    var results by remember { mutableStateOf<Results?>(null) }
    val focus = remember { FocusRequester() }
    val focusManager = LocalFocusManager.current
    val list = rememberLazyListState()
    LaunchedEffect(Unit) { delay(MOTION_PAGE.toLong()); runCatching { focus.requestFocus() } }
    LaunchedEffect(query, app.library) {
        if (query.isBlank()) { results = null; return@LaunchedEffect }
        delay(180)
        results = withContext(Dispatchers.Default) { search(app.library, query) }
        list.scrollToItem(0)
    }
    LaunchedEffect(list.isScrollInProgress) { if (list.isScrollInProgress) focusManager.clearFocus() }

    Column(Modifier.fillMaxSize().statusBarsPadding()) {
        Row(Modifier.fillMaxWidth().height(64.dp).padding(horizontal = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            RoundIcon(Icons.AutoMirrored.Rounded.ArrowBack, "Atrás") { app.back() }
            Spacer(Modifier.width(10.dp))
            Row(
                Modifier.weight(1f).height(48.dp).clip(RoundedCornerShape(24.dp)).background(Surface).padding(start = 14.dp, end = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(Icons.Rounded.Search, null, tint = TextMain.copy(alpha = DIM), modifier = Modifier.size(20.dp))
                Spacer(Modifier.width(10.dp))
                Box(Modifier.weight(1f)) {
                    if (query.isEmpty()) Text("Canciones, artistas o álbumes", color = TextMain.copy(alpha = 0.5f), fontSize = 16.sp)
                    BasicTextField(
                        value = query,
                        onValueChange = { query = it },
                        singleLine = true,
                        textStyle = TextStyle(color = TextMain, fontSize = 16.sp),
                        cursorBrush = SolidColor(Accent),
                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                        keyboardActions = KeyboardActions(onSearch = { focusManager.clearFocus() }),
                        modifier = Modifier.fillMaxWidth().focusRequester(focus),
                    )
                }
                AnimatedVisibility(query.isNotEmpty(), enter = fadeIn(motion(MOTION_FAST)) + scaleIn(motion(MOTION_FAST)), exit = fadeOut(motion(MOTION_FAST)) + scaleOut(motion(MOTION_FAST))) {
                    IconButton(onClick = { query = ""; focus.requestFocus() }) { Icon(Icons.Rounded.Close, "Borrar búsqueda", modifier = Modifier.size(20.dp)) }
                }
            }
        }
        val r = results
        when {
            r == null -> EmptyState(
                Icons.Rounded.Search, "Busca en tu biblioteca",
                detail = "Por título, artista o álbum. Todas las palabras tienen que aparecer, en cualquier orden.",
                modifier = Modifier.padding(top = 48.dp),
            )
            r.empty -> EmptyState(Icons.Rounded.SearchOff, "Nada coincide con «${query.trim()}»", modifier = Modifier.padding(top = 48.dp))
            else -> LazyColumn(state = list, contentPadding = PaddingValues(bottom = app.dockHeight + 16.dp)) {
                if (r.albums.isNotEmpty()) {
                    item(key = "albums-title") { SectionTitle("Álbumes") }
                    item(key = "albums") {
                        LazyRow(contentPadding = PaddingValues(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                            items(r.albums, key = { it.id }) { album ->
                                CoverCard(album.title, album.artist, 128.dp, onClick = { app.open(Page.AlbumP(album.id)) }) {
                                    Cover(album.cover, it, corner = 12.dp, placeholder = Icons.Rounded.Album)
                                }
                            }
                        }
                    }
                }
                if (r.artists.isNotEmpty()) {
                    item(key = "artists-title") { SectionTitle("Artistas", Modifier.padding(top = 8.dp)) }
                    item(key = "artists") {
                        LazyRow(contentPadding = PaddingValues(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                            items(r.artists, key = { it.name }) { artist ->
                                CoverCard(artist.name, songs(artist.tracks.size), 104.dp, onClick = { app.open(Page.GroupP(GroupKind.Artist, artist.name)) }) {
                                    Cover(artist.cover, it, corner = 999.dp, placeholder = groupIcon(GroupKind.Artist))
                                }
                            }
                        }
                    }
                }
                if (r.tracks.isNotEmpty()) {
                    item(key = "songs-title") { SectionTitle("Canciones", Modifier.padding(top = 8.dp)) }
                    itemsIndexed(r.tracks, key = { _, t -> t.id }) { i, t ->
                        TrackRow(t, onClick = { focusManager.clearFocus(); app.player.playNow(t, app.library.tracks) }, subtitle = "${t.artist} · ${t.album}")
                    }
                }
            }
        }
    }
}
