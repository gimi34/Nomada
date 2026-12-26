package io.github.gimi34.nomada.ui

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Folder
import androidx.compose.material.icons.rounded.HourglassEmpty
import androidx.compose.material.icons.rounded.LibraryAdd
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Shuffle
import androidx.compose.material.icons.automirrored.rounded.TrendingUp
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.gimi34.nomada.library.SMART
import io.github.gimi34.nomada.library.SMART_PREFIX

private val SMART_ICONS: Map<String, ImageVector> = mapOf(
    "top" to Icons.AutoMirrored.Rounded.TrendingUp,
    "recent" to Icons.Rounded.LibraryAdd,
    "never" to Icons.Rounded.AutoAwesome,
    "forgotten" to Icons.Rounded.HourglassEmpty,
)

fun smartIcon(key: String): ImageVector? = SMART_ICONS[key.removePrefix(SMART_PREFIX)]

/** Inicio: lo que suena (o aleatorio), lo escuchado hace poco y las playlists automáticas. */
@Composable
fun HomeTab() {
    val app = LocalApp.current
    val library = app.library
    val history by app.user.history.collectAsState()
    val recent = remember(history, library) {
        history.asSequence().map { it.path }.distinct().mapNotNull { library.byPath(it) }.take(20).toList()
    }
    // Podcast: los episodios empezados y sin terminar, el último que sonó primero
    val halfway = remember(history, library, app.episodes, app.podcast) {
        if (!app.podcast) emptyList()
        else {
            val order = history.asSequence().map { it.path }.distinct().withIndex().associate { (i, p) -> p to i }
            library.tracks.filter { app.episodes[it.path]?.started == true }.sortedBy { order[it.path] ?: Int.MAX_VALUE }
        }
    }
    val smart = if (app.podcast) emptyMap() else remember(history, library) {
        SMART.keys.map { SMART_PREFIX + it }.associateWith { library.tracksOf(app.user.paths(it, library)) }
            .filterValues { it.isNotEmpty() }
    }

    if (library.tracks.isEmpty()) {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            EmptyState(
                Icons.Rounded.Folder, if (app.podcast) "Todavía no hay episodios" else "Todavía no hay canciones",
                detail = when {
                    library.allFolders.isEmpty() -> "Copia música al teléfono (por ejemplo, a la carpeta Music) y aparecerá aquí."
                    app.podcast -> "Elige la carpeta donde tienes tus podcasts. Cada perfil tiene sus carpetas: las de música no cambian."
                    else -> "Las carpetas con música están ocultas. Elige cuáles quieres ver."
                },
                action = "Elegir carpetas",
                onAction = { app.open(Page.SettingsGroup("library")) },
            )
        }
        return
    }

    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = app.dockHeight + 16.dp)) {
        item(key = "now") {
            AnimatedContent(
                targetState = app.player.current != null,
                transitionSpec = { fadeIn(motion()) togetherWith fadeOut(motion(MOTION_FAST)) },
                label = "now",
            ) { playing -> if (playing) NowCard() else if (app.podcast) ContinueCard(halfway) else ShuffleCard(library.tracks.size) }
        }
        if (halfway.isNotEmpty()) {
            item(key = "halfway-title") { SectionTitle("A medias", Modifier.padding(top = 12.dp)) }
            item(key = "halfway") {
                LazyRow(contentPadding = PaddingValues(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    itemsIndexed(halfway, key = { _, t -> t.id }) { i, t ->
                        val e = app.episodes[t.path]
                        CoverCard(
                            t.title, e?.let { "Quedan " + formatTime((it.duration - it.position).coerceAtLeast(0)) } ?: t.album, 132.dp,
                            onClick = { app.player.play(halfway, i) },
                            onLongClick = { app.trackMenu = TrackMenuInfo(t, onPlay = { app.player.play(halfway, i) }) },
                        ) {
                            Box(it) {
                                Cover(t.cover, Modifier.fillMaxSize(), corner = 14.dp)
                                Box(Modifier.align(Alignment.BottomCenter).padding(10.dp).fillMaxWidth().height(4.dp).clip(RoundedCornerShape(2.dp)).background(Color.Black.copy(alpha = 0.5f))) {
                                    Box(Modifier.fillMaxWidth(e?.progress ?: 0f).fillMaxHeight().background(Accent))
                                }
                            }
                        }
                    }
                }
            }
        }
        if (recent.isNotEmpty()) {
            item(key = "recent-title") { SectionTitle("Escuchado recientemente", Modifier.padding(top = 12.dp)) }
            item(key = "recent") {
                LazyRow(contentPadding = PaddingValues(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    itemsIndexed(recent, key = { _, t -> t.id }) { i, t ->
                        CoverCard(
                            t.title, t.artist, 132.dp,
                            onClick = { app.player.play(recent, i) },
                            onLongClick = { app.trackMenu = TrackMenuInfo(t, onPlay = { app.player.play(recent, i) }) },
                        ) { Cover(t.cover, it, corner = 14.dp) }
                    }
                }
            }
        }
        if (smart.isNotEmpty()) {
            item(key = "smart-title") { SectionTitle("Para ti, de tus escuchas", Modifier.padding(top = 12.dp)) }
            item(key = "smart") {
                LazyRow(contentPadding = PaddingValues(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    items(smart.entries.toList(), key = { it.key }) { (key, tracks) ->
                        CoverCard(
                            app.user.playlistName(key), songs(tracks.size), 132.dp,
                            onClick = { app.open(Page.PlaylistP(key)) },
                            onLongClick = { app.player.play(tracks, 0) },
                        ) { PlaylistCover(key, tracks, it, icon = smartIcon(key)) }
                    }
                }
            }
        }
    }
}

/** Podcast, sin nada sonando: seguir por el último episodio a medias o por el primero sin escuchar. */
@Composable
private fun ContinueCard(halfway: List<io.github.gimi34.nomada.library.Track>) {
    val app = LocalApp.current
    val next = halfway.firstOrNull()?.let { t -> app.library.seasons.firstOrNull { t in it.episodes } to t }
        ?: app.library.seasons.firstNotNullOfOrNull { s -> s.episodes.firstOrNull { app.episodes[it.path]?.listened != true }?.let { s to it } }
    Row(
        Modifier
            .padding(horizontal = 16.dp, vertical = 8.dp)
            .fillMaxWidth()
            .pressable(0.98f) {
                val (season, t) = next ?: return@pressable
                val list = season?.episodes ?: listOf(t)
                app.player.play(list, list.indexOf(t).coerceAtLeast(0))
            }
            .clip(RoundedCornerShape(20.dp))
            .background(Accent.copy(alpha = 0.16f))
            .padding(16.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.size(56.dp).clip(CircleShape).background(Accent), contentAlignment = Alignment.Center) {
            Icon(Icons.Rounded.PlayArrow, null, tint = Color.Black, modifier = Modifier.size(30.dp))
        }
        Spacer(Modifier.width(16.dp))
        Column {
            Text(if (halfway.isNotEmpty()) "Seguir escuchando" else "Empezar a escuchar", fontSize = 17.sp, fontWeight = FontWeight.Bold)
            Text(
                next?.second?.title ?: "Todo escuchado", fontSize = 14.sp, color = TextMain.copy(alpha = DIM),
                maxLines = 1, overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

/** Lo que suena: tocar abre «Sonando». */
@Composable
private fun NowCard() {
    val app = LocalApp.current
    val player = app.player
    val item = holdWhile(app.sheetOpen, player.current) ?: return  // tapada por «Sonando»: no cambia
    Row(
        Modifier
            .padding(horizontal = 16.dp, vertical = 8.dp)
            .fillMaxWidth()
            .pressable(0.98f) { app.openSheet() }
            .clip(RoundedCornerShape(20.dp))
            .background(Accent.copy(alpha = 0.16f))
            .padding(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Cover(coverOf(item), Modifier.size(68.dp), corner = 12.dp)
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f)) {
            Text(if (player.isPlaying) "Sonando" else "En pausa", color = Accent, fontSize = 12.sp, fontWeight = FontWeight.Bold)
            Text(
                (item.mediaMetadata.title ?: "").toString(), fontSize = 17.sp, fontWeight = FontWeight.Bold,
                maxLines = 1, overflow = TextOverflow.Ellipsis,
            )
            Text(
                (item.mediaMetadata.artist ?: "").toString(), fontSize = 14.sp, color = TextMain.copy(alpha = DIM),
                maxLines = 1, overflow = TextOverflow.Ellipsis,
            )
        }
        Box(
            Modifier.size(48.dp).clip(CircleShape).background(Accent).pressable(0.9f, onClick = player::toggle),
            contentAlignment = Alignment.Center,
        ) {
            AnimatedContent(
                player.isPlaying,
                transitionSpec = { scaleIn(motion(MOTION_FAST), initialScale = 0.6f) + fadeIn(motion(MOTION_FAST)) togetherWith fadeOut(motion(MOTION_FAST)) },
                label = "card-play",
            ) { playing ->
                Icon(if (playing) Icons.Rounded.Pause else Icons.Rounded.PlayArrow, if (playing) "Pausa" else "Reproducir", tint = Color.Black)
            }
        }
    }
}

@Composable
private fun ShuffleCard(count: Int) {
    val app = LocalApp.current
    Row(
        Modifier
            .padding(horizontal = 16.dp, vertical = 8.dp)
            .fillMaxWidth()
            .pressable(0.98f) { app.shuffleAll() }
            .clip(RoundedCornerShape(20.dp))
            .background(Accent.copy(alpha = 0.16f))
            .padding(16.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.size(56.dp).clip(CircleShape).background(Accent), contentAlignment = Alignment.Center) {
            Icon(Icons.Rounded.Shuffle, null, tint = Color.Black, modifier = Modifier.size(28.dp))
        }
        Spacer(Modifier.width(16.dp))
        Column {
            Text("Reproducir en aleatorio", fontSize = 17.sp, fontWeight = FontWeight.Bold)
            Text(songs(count), fontSize = 14.sp, color = TextMain.copy(alpha = DIM))
        }
    }
}
