package io.github.gimi34.nomada.ui

import android.util.LruCache
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsDraggedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Lyrics
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.media3.common.util.UnstableApi
import io.github.gimi34.nomada.library.Lyrics
import io.github.gimi34.nomada.library.Track
import io.github.gimi34.nomada.library.readLyrics
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import kotlin.math.abs
import kotlin.math.max

private val lyricsCache = LruCache<Long, Lyrics>(40)

/** La letra de la canción, leída aparte la primera vez; null mientras se lee. */
@androidx.annotation.OptIn(UnstableApi::class)
@Composable
fun rememberLyrics(track: Track?): Lyrics? {
    val context = LocalContext.current
    val lyrics by produceState(track?.let { lyricsCache.get(it.id) } ?: Lyrics.EMPTY.takeIf { track == null }, track?.id) {
        if (track == null) { value = Lyrics.EMPTY; return@produceState }
        lyricsCache.get(track.id)?.let { value = it; return@produceState }
        value = null
        value = withContext(Dispatchers.IO) {
            runCatching { readLyrics(context, track) }.getOrDefault(Lyrics.EMPTY)
        }.also { lyricsCache.put(track.id, it) }
    }
    return lyrics
}

/** Tamaño de letra, en sp, de cada opción de Ajustes › Letras. */
private fun lyricsFont(size: String) = when (size) { "small" -> 18f; "medium" -> 22f; "xlarge" -> 32f; else -> 26f }

/**
 * La letra entera. Sincronizada: resalta la línea que suena y la sigue; tocar una línea salta a ella.
 * Si se desplaza a mano, deja de seguir la canción unos segundos.
 */
@Composable
fun LyricsPane(lyrics: Lyrics?, modifier: Modifier = Modifier) {
    val app = LocalApp.current
    val settings by app.user.settings.collectAsState()
    if (lyrics == null) { Box(modifier); return }
    if (lyrics.isEmpty) {
        Box(modifier, contentAlignment = Alignment.Center) {
            EmptyState(
                Icons.Rounded.Lyrics, "Esta canción no tiene letra",
                detail = "Nómada muestra la letra que viene en las etiquetas del archivo. Si tiene marcas de tiempo (LRC), la va siguiendo.",
            )
        }
        return
    }
    val synced = lyrics.synced
    val font = lyricsFont(settings.lyricsSize)
    val align = when (settings.lyricsAlign) { "left" -> TextAlign.Start; "right" -> TextAlign.End; else -> TextAlign.Center }
    val originX = when (settings.lyricsAlign) { "left" -> 0f; "right" -> 1f; else -> 0.5f }
    val anchor = when (settings.lyricsAnchor) { "top" -> 0.16f; "bottom" -> 0.6f; else -> 0.38f }
    // Solo cambia al pasar de línea (la posición llega cuatro veces por segundo)
    val current by remember(lyrics) { derivedStateOf { lyrics.indexAt(app.player.position) } }
    BoxWithConstraints(modifier) {
        val top = if (synced) maxHeight * anchor else 24.dp
        val bottom = if (synced) maxHeight * (1 - anchor) else 24.dp
        val state = rememberLazyListState(initialFirstVisibleItemIndex = current.coerceAtLeast(0))
        val dragged by state.interactionSource.collectIsDraggedAsState()
        var resumeAt by remember { mutableLongStateOf(0L) }
        LaunchedEffect(dragged) { if (!dragged) resumeAt = System.currentTimeMillis() + 3000 else resumeAt = Long.MAX_VALUE }
        LaunchedEffect(current, dragged, synced) {
            if (!synced || dragged) return@LaunchedEffect
            val wait = resumeAt - System.currentTimeMillis()
            if (wait > 0) delay(wait)
            // Con el relleno de arriba, la línea que encabeza la lista queda a la altura elegida
            state.animateScrollToItem(current.coerceAtLeast(0))
        }
        LazyColumn(
            state = state,
            contentPadding = PaddingValues(top = top, bottom = bottom),
            verticalArrangement = Arrangement.spacedBy((font * if (synced) 0.5f else 0.2f).dp),
            modifier = Modifier
                .fillMaxSize()
                // Los bordes de arriba y abajo se desvanecen
                .graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }
                .drawWithContent {
                    drawContent()
                    drawRect(
                        Brush.verticalGradient(0f to Color.Transparent, 0.08f to Color.Black, 0.9f to Color.Black, 1f to Color.Transparent),
                        blendMode = BlendMode.DstIn,
                    )
                },
        ) {
            itemsIndexed(lyrics.lines) { i, line ->
                val active = synced && i == current
                val distance = if (!synced) 0 else if (current < 0) i + 1 else abs(i - current)
                val color by animateColorAsState(if (active) Accent else TextMain, motion(MOTION_PAGE), label = "lyricColor")
                val alpha = animateFloatAsState(
                    if (!synced) 0.92f else if (active) 1f else max(0.3f, 0.62f - distance * 0.08f), motion(MOTION_PAGE), label = "lyricAlpha",
                )
                val scale = animateFloatAsState(if (!synced || active) 1f else 0.9f, motion(MOTION_PAGE), label = "lyricScale")
                Text(
                    line.text.ifEmpty { if (synced) "♪" else " " },
                    color = color,
                    fontSize = (if (synced) font else font * 0.72f).sp,
                    lineHeight = (if (synced) font * 1.25f else font * 0.72f * 1.4f).sp,
                    fontWeight = if (synced) FontWeight.Bold else FontWeight.Normal,
                    textAlign = align,
                    modifier = Modifier
                        .fillMaxWidth()
                        .graphicsLayer {
                            this.alpha = alpha.value
                            scaleX = scale.value; scaleY = scale.value
                            transformOrigin = TransformOrigin(originX, 0.5f)
                        }
                        .then(
                            if (synced) Modifier.clickable(remember { MutableInteractionSource() }, null) { app.player.seek(line.timeMs) }
                            else Modifier,
                        )
                        .padding(horizontal = 8.dp, vertical = 4.dp),
                )
            }
        }
    }
}

/** La línea que suena, debajo de la portada (solo con letra sincronizada). */
@Composable
fun LyricLineStrip(lyrics: Lyrics?, onClick: () -> Unit, modifier: Modifier = Modifier) {
    val app = LocalApp.current
    if (lyrics == null || !lyrics.synced) return
    val current by remember(lyrics) { derivedStateOf { lyrics.indexAt(app.player.position) } }
    val text = lyrics.lines.getOrNull(current)?.text?.takeIf { it.isNotBlank() } ?: "♪"
    AnimatedContent(
        text,
        transitionSpec = { (fadeIn(motion()) + slideInVertically(motion()) { it / 3 }) togetherWith fadeOut(motion(MOTION_FAST)) },
        modifier = modifier.fillMaxWidth().clickable(remember { MutableInteractionSource() }, null, onClick = onClick),
        label = "lyricLine",
    ) { shown ->
        Text(
            shown, fontSize = 17.sp, fontWeight = FontWeight.Bold, maxLines = 2, overflow = TextOverflow.Ellipsis,
            lineHeight = 21.sp, modifier = Modifier.fillMaxWidth(),
        )
    }
}
