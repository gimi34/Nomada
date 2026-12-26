package io.github.gimi34.nomada.ui

import androidx.compose.animation.AnimatedContent
import androidx.media3.common.MediaMetadata
import androidx.media3.common.MediaItem
import kotlinx.coroutines.delay
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.spring
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CollectionsBookmark
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material.icons.rounded.LibraryMusic
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

private val TAB_ICONS: List<ImageVector> = listOf(Icons.Rounded.Home, Icons.Rounded.LibraryMusic, Icons.Rounded.CollectionsBookmark)

/**
 * Barra inferior flotante: el mini reproductor (cuando hay algo que suena) encima de los tres
 * apartados. Un indicador se desliza al apartado elegido (sigue al dedo al deslizar entre
 * apartados); el mini reproductor aparece y se va con un cambio de altura. Se tiñe con la carátula.
 */
@Composable
fun Dock(app: AppState, modifier: Modifier = Modifier) {
    // El color se lee al dibujar: su animación no recompone la barra en cada fotograma.
    // Con «Sonando» abierta la barra está tapada: no cambia hasta que se vuelve a ver.
    val current = holdWhile(app.sheetOpen, app.player.current)
    val tint = animateColorAsState(
        coverColor(coverOf(current))?.deep(0.13f) ?: Surface, motion(), label = "dock",
    )
    Column(
        modifier
            .fillMaxWidth()
            .shadow(16.dp, RoundedCornerShape(24.dp))
            .clip(RoundedCornerShape(24.dp))
            .drawBehind { drawRect(tint.value) },
    ) {
        AnimatedVisibility(
            visible = current != null,
            enter = expandVertically(motion()) + fadeIn(motion()),
            exit = shrinkVertically(motion()) + fadeOut(motion(MOTION_FAST)),
        ) { MiniBar(app) }
        Tabs(app)
    }
}

@Composable
private fun Tabs(app: AppState) {
    BoxWithConstraints(Modifier.fillMaxWidth().height(64.dp)) {
        val slot = maxWidth / TAB_NAMES.size
        // El indicador va entre dos apartados mientras se desliza (se lee al colocarlo, no al componer)
        Box(
            Modifier
                .offset {
                    val position = app.pager.currentPage + app.pager.currentPageOffsetFraction
                    IntOffset(((slot * position) + (slot - 60.dp) / 2).roundToPx(), 8.dp.roundToPx())
                }
                .size(60.dp, 32.dp)
                .clip(RoundedCornerShape(16.dp))
                .background(Accent.copy(alpha = 0.22f)),
        )
        Row(Modifier.fillMaxWidth()) {
            TAB_NAMES.forEachIndexed { i, name ->
                val current = app.pager.currentPage == i
                val settle = remember { Animatable(1f) }
                LaunchedEffect(current) { if (current) { settle.snapTo(0.7f); settle.animateTo(1f, motion()) } }
                val color by animateColorAsState(if (current) Accent else TextMain.copy(alpha = 0.75f), motion(), label = "tab")
                Column(
                    Modifier
                        .weight(1f)
                        .fillMaxHeight()
                        .clickable(remember { MutableInteractionSource() }, null) { app.goTab(i) },
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Spacer(Modifier.height(12.dp))
                    Icon(
                        TAB_ICONS[i], name, tint = color,
                        modifier = Modifier.size(24.dp).graphicsLayer { scaleX = settle.value; scaleY = settle.value },
                    )
                    Spacer(Modifier.height(6.dp))
                    Text(name, fontSize = 12.sp, color = color, fontWeight = if (current) FontWeight.Bold else FontWeight.Normal)
                }
            }
        }
    }
}

/**
 * Mini reproductor. Tocar abre «Sonando»; arrastrar hacia arriba la sube siguiendo el dedo;
 * deslizar a los lados cambia de canción (la fila acompaña al dedo). Se desvanece mientras
 * «Sonando» sube y la tapa.
 */
@Composable
private fun MiniBar(app: AppState) {
    val player = app.player
    // Bajo «Sonando» abierta no se ve: se queda con la canción de antes hasta que vuelva a verse
    val item = holdWhile(app.sheetOpen, player.current)
    val meta = holdWhile(app.sheetOpen, player.metadata)
    val scope = rememberCoroutineScope()
    val dx = remember { Animatable(0f) }
    var direction by remember { mutableIntStateOf(1) }  // 1: siguiente, -1: anterior, 0: sin transición
    var areaW by remember { mutableIntStateOf(1) }
    var dragging by remember { mutableStateOf(false) }
    var landing by remember { mutableStateOf<String?>(null) }  // la que se soltó y está por llegar
    // Las vecinas del carrusel: la siguiente entra por la derecha, la anterior por la izquierda
    val nextItem = holdWhile(app.sheetOpen, player.queue.getOrNull(player.nextIndex))
    val prevItem = holdWhile(app.sheetOpen, player.queue.getOrNull(player.previousIndex))
    // Llegó la canción soltada: ya está en el centro, el carrusel vuelve a su sitio sin saltos
    LaunchedEffect(item?.mediaId) {
        if (landing != null && item?.mediaId == landing) {
            dx.snapTo(0f); landing = null; dragging = false
            withFrameNanos { }; direction = 1
        }
    }
    // Por si no llega (la cola cambió entretanto): vuelve al centro
    LaunchedEffect(landing) {
        if (landing == null) return@LaunchedEffect
        delay(1500)
        landing = null; dragging = false; direction = 1
        dx.animateTo(0f, spring(dampingRatio = 0.8f, stiffness = 450f))
    }
    // Desplazamiento de la fila: en cuanto llega la soltada, a cero en el mismo fotograma
    val offset: () -> Float = { if (landing != null && item?.mediaId == landing) 0f else dx.value }

    Column(
        Modifier
            .fillMaxWidth()
            .height(72.dp)
            .graphicsLayer { alpha = 1f - (app.sheet.value * 2f).coerceAtMost(1f) }
            .clickable(remember { MutableInteractionSource() }, null) { app.openSheet() }
            .draggable(
                rememberDraggableState { app.dragSheet(it) },
                Orientation.Vertical,
                onDragStopped = { app.releaseSheet(it) },
            )
            .draggable(
                rememberDraggableState { delta ->
                    // Sigue al dedo; hacia un lado sin vecina, resiste
                    val toward = dx.value + delta
                    val free = (toward < 0f && nextItem != null) || (toward > 0f && prevItem != null)
                    scope.launch { dx.snapTo(dx.value + delta * if (free) 1f else 0.3f) }
                },
                Orientation.Horizontal,
                enabled = landing == null,
                onDragStarted = { dragging = true },
                onDragStopped = { v ->
                    val goNext = nextItem != null && (dx.value < -areaW * 0.3f || (v < -1000f && dx.value < 0f))
                    val goPrev = prevItem != null && (dx.value > areaW * 0.3f || (v > 1000f && dx.value > 0f))
                    scope.launch {
                        if (goNext || goPrev) {
                            // Termina de entrar la vecina y luego se cambia de canción, sin fundidos
                            dx.animateTo(if (goNext) -areaW.toFloat() else areaW.toFloat(), spring(stiffness = 600f), v)
                            direction = 0
                            landing = (if (goNext) nextItem else prevItem)?.mediaId
                            player.skipTo(if (goNext) player.nextIndex else player.previousIndex)
                        } else {
                            dx.animateTo(0f, spring(dampingRatio = 0.8f, stiffness = 450f), v)
                            dragging = false
                        }
                    }
                },
            ),
    ) {
        Row(
            Modifier.weight(1f).padding(start = 12.dp, end = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            // El carrusel se recorta en su zona: no se mete bajo los botones ni se sale de la barra
            Box(
                Modifier.weight(1f).fillMaxHeight().clipToBounds().onSizeChanged { areaW = it.width.coerceAtLeast(1) },
                contentAlignment = Alignment.CenterStart,
            ) {
                if (dragging || landing != null) {
                    prevItem?.let { MiniInfo(it, null, Modifier.offset { IntOffset((offset() - areaW).roundToInt(), 0) }) }
                    nextItem?.let { MiniInfo(it, null, Modifier.offset { IntOffset((offset() + areaW).roundToInt(), 0) }) }
                }
                // Con los botones (o desde fuera), lo nuevo entra desde el lado hacia el que se pasó
                AnimatedContent(
                    targetState = item,
                    contentKey = { it?.mediaId },
                    transitionSpec = {
                        if (direction == 0) EnterTransition.None togetherWith ExitTransition.None
                        else (fadeIn(motion()) + slideInHorizontally(motion()) { (it / 12) * direction }) togetherWith fadeOut(motion(MOTION_FAST))
                    },
                    modifier = Modifier.offset { IntOffset(offset().roundToInt(), 0) },
                    label = "mini",
                ) { shown -> MiniInfo(shown, meta) }
            }
            IconButton(onClick = player::toggle) {
                AnimatedContent(player.isPlaying, transitionSpec = { fadeIn(motion(MOTION_FAST)) togetherWith fadeOut(motion(MOTION_FAST)) }, label = "pp") { playing ->
                    Icon(
                        if (playing) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                        if (playing) "Pausa" else "Reproducir", modifier = Modifier.size(32.dp),
                    )
                }
            }
            if (app.podcast) IconButton(onClick = { player.skipBy(30_000) }) { SkipIcon(30, back = false, size = 30.dp) }
            else IconButton(onClick = { direction = 1; player.next() }) { Icon(Icons.Rounded.SkipNext, "Siguiente", modifier = Modifier.size(28.dp)) }
        }
        // Progreso: se pinta directamente (cuatro veces por segundo no recompone el mini reproductor)
        val accent = Accent
        Box(
            Modifier
                .padding(start = 16.dp, end = 16.dp, bottom = 6.dp)
                .fillMaxWidth()
                .height(3.dp)
                .clip(RoundedCornerShape(2.dp))
                .background(TextMain.copy(alpha = 0.15f))
                .drawBehind {
                    val progress = if (player.duration > 0) (player.position.toFloat() / player.duration).coerceIn(0f, 1f) else 0f
                    drawRoundRect(accent, size = size.copy(width = size.width * progress), cornerRadius = CornerRadius(size.height / 2))
                },
        )
    }
}

/** Carátula, título y artista de una canción en el mini reproductor. */
@Composable
private fun MiniInfo(item: MediaItem?, meta: MediaMetadata?, modifier: Modifier = Modifier) {
    Row(modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Cover(coverOf(item), Modifier.size(46.dp), corner = 10.dp)
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(
                (item?.mediaMetadata?.title ?: meta?.title ?: "").toString(),
                fontWeight = FontWeight.Bold, fontSize = 15.sp, maxLines = 1, overflow = TextOverflow.Ellipsis,
            )
            Text(
                (item?.mediaMetadata?.artist ?: meta?.artist ?: "").toString(),
                color = TextMain.copy(alpha = DIM), fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis,
            )
        }
    }
}
