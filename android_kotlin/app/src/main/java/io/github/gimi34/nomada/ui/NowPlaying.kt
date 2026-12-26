package io.github.gimi34.nomada.ui

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.VisibilityThreshold
import kotlin.math.abs
import androidx.compose.animation.scaleOut
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.basicMarquee
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.QueueMusic
import androidx.compose.material.icons.rounded.Bedtime
import androidx.compose.material.icons.rounded.Bluetooth
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Equalizer
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.FavoriteBorder
import androidx.compose.material.icons.rounded.Headphones
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.Lyrics
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PhoneAndroid
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Repeat
import androidx.compose.material.icons.rounded.RepeatOne
import androidx.compose.material.icons.rounded.Replay
import androidx.compose.material.icons.rounded.Shuffle
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material.icons.rounded.SkipPrevious
import androidx.compose.material.icons.rounded.Usb
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.SwipeToDismissBox
import androidx.compose.material3.SwipeToDismissBoxValue
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.material3.rememberSwipeToDismissBoxState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.withFrameNanos
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import io.github.gimi34.nomada.library.SPEEDS
import io.github.gimi34.nomada.library.speedLabel
import io.github.gimi34.nomada.library.Track
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import io.github.gimi34.nomada.playback.Output
import io.github.gimi34.nomada.playback.SleepTimer
import io.github.gimi34.nomada.playback.StreamInfo
import io.github.gimi34.nomada.playback.rememberOutput
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

/**
 * «Sonando» a pantalla completa: portada, título, progreso y controles.
 * Gestos de la portada: a los lados, otra canción; hacia abajo, cerrar; hacia arriba, la cola;
 * doble toque, favorita; mantener, el menú de la canción. La barra de arriba también se arrastra.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun NowPlaying() {
    val app = LocalApp.current
    val player = app.player
    // Cerrada sigue compuesta (para abrirse sin tirón), pero no se pone al día con cada canción
    // mientras nadie la ve: lo hace al empezar a abrirse
    val closed = app.sheetClosed
    val item = holdWhile(closed, player.current) ?: return
    val meta = holdWhile(closed, player.metadata)
    val track = item.mediaId.toLongOrNull()?.let { app.library.track(it) }
    val cover = coverOf(item)
    val base = coverColor(cover)
    val top = animateColorAsState(base?.deep(0.26f) ?: SurfaceHigh, motion(), label = "top")  // se lee al dibujar
    val favorites by app.user.favorites.collectAsState()
    val favorite = track != null && track.path in favorites
    var queueOpen by remember { mutableStateOf(false) }
    var direction by remember { mutableIntStateOf(1) }  // 1: siguiente, -1: anterior, 0: sin transición
    // Si al abrirla la canción ya no es la de la última vez, la carátula aparece sin deslizarse
    LaunchedEffect(closed) {
        if (closed) direction = 0
        else if (direction == 0) { withFrameNanos { }; if (direction == 0) direction = 1 }
    }
    val scope = rememberCoroutineScope()
    val dx = remember { Animatable(0f) }
    var exitDx by remember { mutableFloatStateOf(0f) }  // dónde soltó el dedo la carátula que se va
    var dragUp by remember { mutableFloatStateOf(0f) }
    var pop by remember { mutableStateOf<Boolean?>(null) }  // aviso del doble toque: favorita sí/no
    var skipPop by remember { mutableStateOf<String?>(null) }  // Podcast: «−15 s» / «+30 s»

    fun menu() { if (track != null) app.trackMenu = TrackMenuInfo(track) }
    val lyrics = rememberLyrics(track)
    val lyricsShown by animateFloatAsState(if (app.showLyrics) 1f else 0f, motion(MOTION_PAGE), label = "lyrics")

    Box(
        Modifier
            .fillMaxSize()
            .background(Window)
            .clickable(remember { MutableInteractionSource() }, null) {},  // que los toques no pasen abajo
    ) {
        // ---------------------------------------------------------------- fondo
        Box(Modifier.fillMaxSize().drawBehind { drawRect(Brush.verticalGradient(listOf(top.value, Window))) })
        // Carátula difuminada: una miniatura de 32 px desenfocada y ampliada. Mucho más barata que un
        // desenfoque a pantalla completa en cada fotograma, y vale en todo Android.
        AnimatedContent(cover, transitionSpec = { fadeIn(motion()) togetherWith fadeOut(motion()) }, label = "bg") { c ->
            BlurredCover(c, Modifier.fillMaxSize().graphicsLayer { alpha = 0.55f })
        }
        Box(
            Modifier.fillMaxSize().background(
                Brush.verticalGradient(
                    0f to Color.Black.copy(alpha = 0.15f), 0.55f to Color.Black.copy(alpha = 0.35f),
                    1f to Accent.copy(alpha = 0.16f),
                ),
            ),
        )

        Column(Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding().padding(bottom = 12.dp)) {
            // ------------------------------------------------------------ barra
            Row(
                Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 4.dp)
                    .draggable(rememberDraggableState { app.dragSheet(it) }, Orientation.Vertical, onDragStopped = { app.releaseSheet(it) }),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                IconButton(onClick = app::closeSheet) { Icon(Icons.Rounded.KeyboardArrowDown, "Cerrar", modifier = Modifier.size(32.dp)) }
                Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
                    Text("Sonando desde", fontSize = 12.sp, color = TextMain.copy(alpha = DIM))
                    Text(
                        (meta.albumTitle ?: "").toString(), fontSize = 13.sp, fontWeight = FontWeight.SemiBold,
                        maxLines = 1, overflow = TextOverflow.Ellipsis, textAlign = TextAlign.Center,
                    )
                }
                IconButton(onClick = ::menu) { Icon(Icons.Rounded.MoreVert, "Opciones de la canción") }
            }

            // ------------------------------------------------------------ portada
            BoxWithConstraints(Modifier.fillMaxWidth().weight(1f).padding(24.dp), contentAlignment = Alignment.Center) {
                val side = minOf(maxWidth, maxHeight)
                val pausedScale by animateFloatAsState(if (player.isPlaying) 1f else 0.9f, motion(), label = "paused")
                val sidePx = with(LocalDensity.current) { side.toPx() }
                if (lyricsShown < 1f) Box(Modifier.graphicsLayer { alpha = 1f - lyricsShown }, contentAlignment = Alignment.Center) {
                // Carrusel: la carátula que se va sigue hacia su lado desde donde la soltó el dedo,
                // y la nueva entra desde el otro con un muelle
                AnimatedContent(
                    targetState = item,
                    contentKey = { it.mediaId },
                    transitionSpec = {
                        if (direction == 0) return@AnimatedContent androidx.compose.animation.EnterTransition.None togetherWith
                            androidx.compose.animation.ExitTransition.None
                        val slide = spring(dampingRatio = 0.85f, stiffness = 380f, visibilityThreshold = IntOffset.VisibilityThreshold)
                        (androidx.compose.animation.slideInHorizontally(slide) { (it / 3) * direction } +
                            fadeIn(motion(MOTION_PAGE)) + scaleIn(spring(dampingRatio = 0.85f, stiffness = 380f), initialScale = 0.92f)) togetherWith
                            (androidx.compose.animation.slideOutHorizontally(slide) { -(it / 3) * direction } +
                                fadeOut(motion(MOTION_MENU)) + scaleOut(motion(MOTION_PAGE), targetScale = 0.92f))
                    },
                    label = "cover",
                ) { shown ->
                    val leaving = shown.mediaId != item.mediaId
                    Cover(
                        coverOf(shown),
                        Modifier
                            .size(side)
                            .offset { IntOffset((if (leaving) exitDx else dx.value).roundToInt(), (dragUp * 0.3f).roundToInt()) }
                            .graphicsLayer {
                                // Al arrastrar se aleja un poco: se nota que se puede soltar hacia ese lado
                                val f = if (leaving) 0f else (abs(dx.value) / sidePx).coerceIn(0f, 1f)
                                scaleX = pausedScale * (1f - 0.08f * f); scaleY = scaleX
                                alpha = 1f - 0.35f * f
                            }
                            .shadow(24.dp, RoundedCornerShape(18.dp))
                            .draggable(
                                rememberDraggableState { d -> scope.launch { dx.snapTo(dx.value + d * 0.85f) } },
                                Orientation.Horizontal,
                                onDragStopped = { v ->
                                    // Pasa de canción si se llevó lejos o se lanzó rápido hacia ese lado
                                    val goNext = dx.value < -sidePx * 0.22f || (v < -1000f && dx.value < 0f)
                                    val goPrev = dx.value > sidePx * 0.22f || (v > 1000f && dx.value > 0f)
                                    // En el scope de la pantalla, no en el del gesto: al cambiar de
                                    // canción esta carátula se quita y la animación se cancelaba a medias
                                    if (goNext || goPrev) {
                                        direction = if (goNext) 1 else -1
                                        exitDx = dx.value
                                        scope.launch { dx.snapTo(0f) }
                                        // A la vecina directamente: «anterior» reiniciaba la canción si llevaba más de 3 s
                                        val target = if (goNext) player.nextIndex else player.previousIndex
                                        if (target != androidx.media3.common.C.INDEX_UNSET) player.skipTo(target)
                                        else if (goNext) player.next() else player.previous()
                                    } else {
                                        scope.launch { dx.animateTo(0f, spring(dampingRatio = 0.75f, stiffness = 500f), v) }
                                    }
                                },
                            )
                            .draggable(
                                rememberDraggableState { d ->
                                    if (d > 0 && dragUp >= 0f) app.dragSheet(d) else dragUp = (dragUp + d).coerceAtMost(0f)
                                },
                                Orientation.Vertical,
                                onDragStopped = { v ->
                                    val toQueue = dragUp < -90f || (dragUp < -30f && v < -900f)
                                    dragUp = 0f
                                    if (toQueue) queueOpen = true else app.releaseSheet(v)
                                },
                            )
                            .pointerInput(track) {
                                detectTapGestures(
                                    onTap = { app.showLyrics = true },
                                    onDoubleTap = { at ->
                                        // Podcast: a la izquierda atrasa 15 s, a la derecha adelanta 30 s
                                        if (app.podcast) {
                                            val back = at.x < size.width / 2
                                            player.skipBy(if (back) -15_000 else 30_000)
                                            skipPop = if (back) "−15 s" else "+30 s"
                                        } else if (track != null) { app.user.toggleFavorite(track.path); pop = app.user.isFavorite(track.path) }
                                    },
                                    onLongPress = { menu() },
                                )
                            },
                        corner = 18.dp,
                    )
                }
                }
                if (lyricsShown > 0f) {
                    LyricsPane(lyrics, Modifier.fillMaxSize().graphicsLayer { alpha = lyricsShown })
                }
                // Aviso del doble toque: aparece, se posa y se va solo
                // Cada canción nueva termina centrada, la cambie el gesto, un botón o los audífonos
                LaunchedEffect(item.mediaId) { if (dx.value != 0f) dx.animateTo(0f, spring(dampingRatio = 0.85f, stiffness = 500f)) }
                LaunchedEffect(pop) { if (pop != null) { delay(1000); pop = null } }
                LaunchedEffect(skipPop) { if (skipPop != null) { delay(700); skipPop = null } }
                androidx.compose.animation.AnimatedVisibility(
                    visible = skipPop != null,
                    enter = fadeIn(motion(MOTION_FAST)) + scaleIn(spring(dampingRatio = Spring.DampingRatioMediumBouncy), initialScale = 0.7f),
                    exit = fadeOut(motion()),
                ) {
                    var shown by remember { mutableStateOf("") }
                    skipPop?.let { shown = it }
                    Text(
                        shown, color = Color.White, fontWeight = FontWeight.Bold, fontSize = 20.sp,
                        modifier = Modifier.clip(RoundedCornerShape(28.dp)).background(Color.Black.copy(alpha = 0.6f)).padding(horizontal = 22.dp, vertical = 14.dp),
                    )
                }
                androidx.compose.animation.AnimatedVisibility(
                    visible = pop != null,
                    enter = fadeIn(motion(MOTION_FAST)) + scaleIn(spring(dampingRatio = Spring.DampingRatioMediumBouncy), initialScale = 0.7f),
                    exit = fadeOut(motion()),
                ) {
                    var shownFav by remember { mutableStateOf(true) }
                    pop?.let { shownFav = it }
                    Row(
                        Modifier.clip(RoundedCornerShape(28.dp)).background(Color.Black.copy(alpha = 0.6f)).padding(horizontal = 18.dp, vertical = 14.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Icon(if (shownFav) Icons.Rounded.Favorite else Icons.Rounded.FavoriteBorder, null, tint = Accent)
                        Spacer(Modifier.width(8.dp))
                        Text(if (shownFav) "En favoritas" else "Quitada de favoritas", color = Color.White, fontWeight = FontWeight.Bold)
                    }
                }
            }

            // ------------------------------------------- la línea de la letra que suena
            if (lyrics?.synced == true && !app.showLyrics) {
                LyricLineStrip(lyrics, onClick = { app.showLyrics = true }, modifier = Modifier.padding(horizontal = 24.dp).height(46.dp))
            }

            // ------------------------------------------------------- título y corazón
            Row(Modifier.fillMaxWidth().padding(start = 24.dp, end = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                AnimatedContent(
                    targetState = item,
                    contentKey = { it.mediaId },
                    transitionSpec = { fadeIn(motion()) togetherWith fadeOut(motion(MOTION_FAST)) },
                    modifier = Modifier.weight(1f),
                    label = "title",
                ) { shown ->
                    Column {
                        Text(
                            (shown.mediaMetadata.title ?: "").toString(), fontSize = 22.sp, fontWeight = FontWeight.Bold,
                            maxLines = 1, modifier = Modifier.basicMarquee(),
                        )
                        Text(
                            (shown.mediaMetadata.artist ?: "").toString(), fontSize = 16.sp, color = TextMain.copy(alpha = DIM),
                            maxLines = 1, modifier = Modifier.basicMarquee(),
                        )
                        Box(Modifier.pressable(0.97f) { shown.mediaId.toLongOrNull()?.let { app.open(Page.InfoP(it)); app.closeSheet() } }) {
                            QualityLine(player.stream, shown)
                        }
                    }
                }
                HeartButton(favorite) { if (track != null) app.toggleFavorite(track) }
            }

            // ------------------------------------------------------------ progreso
            SeekBar()

            // ------------------------------------------------------------ controles
            if (app.podcast) PodcastControls()
            else Controls(onPrevious = { direction = -1; player.previous() }, onNext = { direction = 1; player.next() })

            // ------------------------------------------------------------ extras
            Extras(
                onQueue = { queueOpen = true },
                lyricsOn = app.showLyrics,
                hasLyrics = lyrics?.isEmpty == false,
                onLyrics = { app.showLyrics = !app.showLyrics },
            )
        }
    }

    if (queueOpen) {
        ModalBottomSheet(
            onDismissRequest = { queueOpen = false },
            sheetState = rememberModalBottomSheetState(),
            containerColor = Surface,
        ) { QueueList(Modifier.fillMaxWidth().height(560.dp)) }
    }
}

/** «HI-RES  FLAC · 96 kHz · Estéreo» o el formato del archivo mientras ExoPlayer no lo dice. */
@Composable
private fun QualityLine(stream: StreamInfo?, item: MediaItem) {
    val text = stream?.toString() ?: item.mediaMetadata.extras?.getString(Track.EXTRA_QUALITY) ?: return
    val lossless = stream?.codec in setOf("FLAC", "ALAC", "PCM")
    val tag = when {
        lossless && (stream?.sampleRate ?: 0) > 48000 -> "HI-RES"
        lossless -> "LOSSLESS"
        else -> null
    }
    Row(Modifier.padding(top = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        if (tag != null) {
            Text(
                tag, color = Accent, fontSize = 10.sp, fontWeight = FontWeight.Bold,
                modifier = Modifier.clip(RoundedCornerShape(4.dp)).background(Accent.copy(alpha = 0.22f)).padding(horizontal = 5.dp, vertical = 1.dp),
            )
            Spacer(Modifier.width(8.dp))
        }
        Text(text, fontSize = 12.sp, color = TextMain.copy(alpha = DIM), maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

/** Corazón: late un poco al marcarlo. */
@Composable
private fun HeartButton(on: Boolean, onClick: () -> Unit) {
    val beat = remember { Animatable(1f) }
    var first by remember { mutableStateOf(true) }
    LaunchedEffect(on) {
        if (first) { first = false; return@LaunchedEffect }
        beat.snapTo(0.6f)
        beat.animateTo(1f, spring(dampingRatio = Spring.DampingRatioMediumBouncy, stiffness = Spring.StiffnessMedium))
    }
    val tint by animateColorAsState(if (on) Accent else TextMain, motion(MOTION_FAST), label = "heart")
    IconButton(onClick = onClick, modifier = Modifier.size(52.dp).clip(CircleShape).background(Color.White.copy(alpha = 0.08f))) {
        Icon(
            if (on) Icons.Rounded.Favorite else Icons.Rounded.FavoriteBorder,
            if (on) "Quitar de favoritas" else "Añadir a favoritas",
            tint = tint,
            modifier = Modifier.graphicsLayer { scaleX = beat.value; scaleY = beat.value },
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun SeekBar() {
    val player = LocalApp.current.player
    var dragging by remember { mutableStateOf(false) }
    var dragValue by remember { mutableFloatStateOf(0f) }
    val duration = player.duration.coerceAtLeast(1)
    val value = if (dragging) dragValue else (player.position.toFloat() / duration).coerceIn(0f, 1f)
    Column(Modifier.padding(horizontal = 12.dp, vertical = 4.dp)) {
        Slider(
            value = value,
            onValueChange = { dragging = true; dragValue = it },
            onValueChangeFinished = { player.seek((dragValue * duration).toLong()); dragging = false },
            colors = SliderDefaults.colors(thumbColor = Accent, activeTrackColor = Accent, inactiveTrackColor = TextMain.copy(alpha = 0.18f)),
            // Fina y con un punto: la de serie de Material 3.4 es gruesa y con una barra vertical
            thumb = {
                val size by animateFloatAsState(if (dragging) 20f else 14f, motion(MOTION_FAST), label = "thumb")
                Box(Modifier.size(20.dp), contentAlignment = Alignment.Center) {
                    Box(Modifier.size(size.dp).clip(CircleShape).background(Accent))
                }
            },
            track = { state ->
                SliderDefaults.Track(
                    sliderState = state,
                    modifier = Modifier.height(4.dp),
                    colors = SliderDefaults.colors(activeTrackColor = Accent, inactiveTrackColor = TextMain.copy(alpha = 0.18f)),
                    drawStopIndicator = null,
                    thumbTrackGapSize = 0.dp,
                )
            },
        )
        Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp)) {
            Text(formatTime((value * duration).toLong()), fontSize = 12.sp, color = TextMain.copy(alpha = DIM))
            Spacer(Modifier.weight(1f))
            Text(formatTime(player.duration), fontSize = 12.sp, color = TextMain.copy(alpha = DIM))
        }
    }
}

@Composable
private fun Controls(onPrevious: () -> Unit, onNext: () -> Unit) {
    val player = LocalApp.current.player
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 6.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        val shuffleTint by animateColorAsState(if (player.shuffle) Accent else TextMain.copy(alpha = DIM), motion(MOTION_FAST), label = "sh")
        IconButton(onClick = player::toggleShuffle) { Icon(Icons.Rounded.Shuffle, "Aleatorio", tint = shuffleTint) }
        IconButton(onClick = onPrevious, modifier = Modifier.size(60.dp)) {
            Icon(Icons.Rounded.SkipPrevious, "Anterior", modifier = Modifier.size(40.dp))
        }
        // Reproducir: se encoge al pulsar y el icono entra creciendo al cambiar. Su color se funde
        // al cambiar de canción (con el tema dinámico) y se lee al dibujar
        val playColor = animateColorAsState(Accent, motion(MOTION_PAGE), label = "play")
        Box(
            Modifier
                .size(76.dp)
                .shadow(8.dp, CircleShape)
                .clip(CircleShape)
                .drawBehind { drawRect(playColor.value) }
                .pressable(0.94f, onClick = player::toggle),
            contentAlignment = Alignment.Center,
        ) {
            AnimatedContent(
                player.isPlaying,
                transitionSpec = { scaleIn(motion(MOTION_FAST), initialScale = 0.6f) + fadeIn(motion(MOTION_FAST)) togetherWith fadeOut(motion(MOTION_FAST)) },
                label = "play",
            ) { playing ->
                Icon(
                    if (playing) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                    if (playing) "Pausa" else "Reproducir", tint = Color.Black, modifier = Modifier.size(42.dp),
                )
            }
        }
        IconButton(onClick = onNext, modifier = Modifier.size(60.dp)) {
            Icon(Icons.Rounded.SkipNext, "Siguiente", modifier = Modifier.size(40.dp))
        }
        val repeatTint by animateColorAsState(
            if (player.repeat != Player.REPEAT_MODE_OFF) Accent else TextMain.copy(alpha = DIM), motion(MOTION_FAST), label = "rp",
        )
        IconButton(onClick = player::cycleRepeat) {
            Icon(
                if (player.repeat == Player.REPEAT_MODE_ONE) Icons.Rounded.RepeatOne else Icons.Rounded.Repeat,
                listOf("Repetir: desactivado", "Repetir: una", "Repetir: todo")[player.repeat.coerceIn(0, 2)],
                tint = repeatTint,
            )
        }
    }
}

/** Podcast: velocidad, −15 s, reproducir, +30 s y repetir. */
@Composable
private fun PodcastControls() {
    val app = LocalApp.current
    val player = app.player
    val settings by app.user.settings.collectAsState()
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 6.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        // Velocidad: cada toque pasa a la siguiente (0,75 → 1 → 1,25 → 1,5 → 2)
        val speed = settings.speed
        Box(
            Modifier.size(48.dp).clip(CircleShape).pressable(0.9f) {
                val next = SPEEDS[(SPEEDS.indexOf(speed) + 1) % SPEEDS.size]
                app.user.updateSettings { it.copy(speed = next) }
            },
            contentAlignment = Alignment.Center,
        ) {
            AnimatedContent(speed, transitionSpec = { fadeIn(motion(MOTION_FAST)) togetherWith fadeOut(motion(MOTION_FAST)) }, label = "speed") { s ->
                Text(
                    speedLabel(s), fontWeight = FontWeight.Bold, fontSize = 15.sp,
                    color = if (s == 1f) TextMain.copy(alpha = DIM) else Accent,
                    modifier = Modifier.semantics { contentDescription = "Velocidad ${speedLabel(s)}" },
                )
            }
        }
        IconButton(onClick = { player.skipBy(-15_000) }, modifier = Modifier.size(60.dp)) {
            SkipIcon(15, back = true, size = 40.dp)
        }
        val playColor = animateColorAsState(Accent, motion(MOTION_PAGE), label = "play")
        Box(
            Modifier
                .size(76.dp)
                .shadow(8.dp, CircleShape)
                .clip(CircleShape)
                .drawBehind { drawRect(playColor.value) }
                .pressable(0.94f, onClick = player::toggle),
            contentAlignment = Alignment.Center,
        ) {
            AnimatedContent(
                player.isPlaying,
                transitionSpec = { scaleIn(motion(MOTION_FAST), initialScale = 0.6f) + fadeIn(motion(MOTION_FAST)) togetherWith fadeOut(motion(MOTION_FAST)) },
                label = "play",
            ) { playing ->
                Icon(
                    if (playing) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                    if (playing) "Pausa" else "Reproducir", tint = Color.Black, modifier = Modifier.size(42.dp),
                )
            }
        }
        IconButton(onClick = { player.skipBy(30_000) }, modifier = Modifier.size(60.dp)) {
            SkipIcon(30, back = false, size = 40.dp)
        }
        val repeatTint by animateColorAsState(
            if (player.repeat != Player.REPEAT_MODE_OFF) Accent else TextMain.copy(alpha = DIM), motion(MOTION_FAST), label = "rp",
        )
        IconButton(onClick = player::cycleRepeat) {
            Icon(
                if (player.repeat == Player.REPEAT_MODE_ONE) Icons.Rounded.RepeatOne else Icons.Rounded.Repeat,
                listOf("Repetir: desactivado", "Repetir: uno", "Repetir: todo")[player.repeat.coerceIn(0, 2)],
                tint = repeatTint,
            )
        }
    }
}

/** La flecha circular con los segundos dentro (Material no trae la de 15). */
@Composable
fun SkipIcon(seconds: Int, back: Boolean, size: androidx.compose.ui.unit.Dp, tint: Color = TextMain) {
    Box(
        Modifier.size(size).semantics { contentDescription = if (back) "Atrasar $seconds segundos" else "Adelantar $seconds segundos" },
        contentAlignment = Alignment.Center,
    ) {
        Icon(Icons.Rounded.Replay, null, tint = tint, modifier = Modifier.fillMaxSize().graphicsLayer { if (!back) scaleX = -1f })
        Text(
            seconds.toString(), color = tint, fontWeight = FontWeight.Bold, fontSize = (size.value * 0.24f).sp,
            modifier = Modifier.padding(top = size * 0.1f),
        )
    }
}

/** Temporizador, por dónde sale el sonido y la cola. */
@Composable
private fun Extras(onQueue: () -> Unit, lyricsOn: Boolean, hasLyrics: Boolean, onLyrics: () -> Unit) {
    val app = LocalApp.current
    val output = rememberOutput()
    val sleepEnd by SleepTimer.endAt.collectAsState()
    Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
        SleepButton(sleepEnd)
        Spacer(Modifier.weight(1f))
        RouteLine(output)
        Spacer(Modifier.weight(1f))
        Box {
            IconButton(onClick = onLyrics) {
                Icon(Icons.Rounded.Lyrics, if (lyricsOn) "Ver portada" else "Ver letra", tint = if (lyricsOn) Accent else TextMain.copy(alpha = DIM))
            }
            // Un punto: esta canción tiene letra
            if (hasLyrics && !lyricsOn) {
                Box(Modifier.align(Alignment.TopEnd).offset(x = (-8).dp, y = 10.dp).size(7.dp).clip(CircleShape).background(Accent))
            }
        }
        val sound by rememberSound().settings.collectAsState()
        IconButton(onClick = { app.closeSheet(); app.open(Page.SoundP("eq")) }) {
            Icon(Icons.Rounded.Equalizer, "Ecualizador", tint = if (sound.eq.enabled) Accent else TextMain.copy(alpha = DIM))
        }
        Box {
            IconButton(onClick = onQueue) { Icon(Icons.AutoMirrored.Rounded.QueueMusic, "Cola de reproducción") }
            val count = app.player.upNext.size
            if (count > 0) {
                Text(
                    if (count > 99) "99+" else count.toString(), fontSize = 10.sp, fontWeight = FontWeight.Bold, color = Color.Black,
                    modifier = Modifier.align(Alignment.TopEnd).offset(x = 6.dp, y = (-2).dp).clip(RoundedCornerShape(50)).background(Accent).padding(horizontal = 5.dp, vertical = 1.dp),
                )
            }
        }
    }
}

@Composable
private fun SleepButton(end: Long) {
    var open by remember { mutableStateOf(false) }
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(end) { while (end > 0) { now = System.currentTimeMillis(); delay(15_000) } }
    val left = if (end > 0) ((end - now) / 60_000 + 1).coerceAtLeast(1) else 0
    Box {
        IconButton(onClick = { open = true }) {
            Icon(Icons.Rounded.Bedtime, "Temporizador de apagado", tint = if (end > 0) Accent else TextMain.copy(alpha = DIM))
        }
        if (end > 0) {
            Text("$left min", fontSize = 10.sp, color = Accent, modifier = Modifier.align(Alignment.BottomCenter).offset(y = 6.dp))
        }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }, containerColor = SurfaceHigh) {
            Text("Pausar en…", fontSize = 13.sp, color = TextMain.copy(alpha = DIM), modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp))
            SLEEP_MINUTES.forEach { m ->
                DropdownMenuItem(text = { Text("$m minutos") }, onClick = { open = false; SleepTimer.start(m) })
            }
            if (end > 0) DropdownMenuItem(text = { Text("Cancelar temporizador") }, onClick = { open = false; SleepTimer.cancel() })
        }
    }
}

val SLEEP_MINUTES = listOf(15, 30, 45, 60, 90)

/** Por dónde sale: «Galaxy Buds», «Altavoz del teléfono»… */
@Composable
private fun RowScope.RouteLine(output: Output) {
    val icon: ImageVector = when (output.kind) {
        Output.Kind.Bluetooth -> Icons.Rounded.Bluetooth
        Output.Kind.Wired -> Icons.Rounded.Headphones
        Output.Kind.Usb -> Icons.Rounded.Usb
        else -> Icons.Rounded.PhoneAndroid
    }
    Row(
        Modifier
            .weight(4f, fill = false)
            .clip(RoundedCornerShape(50))
            .background(Color.White.copy(alpha = 0.08f))
            .padding(horizontal = 14.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(icon, null, modifier = Modifier.size(16.dp), tint = if (output.kind == Output.Kind.Bluetooth) Accent else TextMain)
        Spacer(Modifier.width(8.dp))
        Text(output.label, fontSize = 12.sp, color = TextMain.copy(alpha = 0.85f), maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

// -------------------------------------------------------------------------- cola
/**
 * La que suena y lo que sigue (con aleatorio, en el orden sorteado). Deslizar una canción a un lado
 * la quita; mantenerla pulsada abre su menú (subir, bajar, quitar…).
 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalFoundationApi::class)
@Composable
fun QueueList(modifier: Modifier = Modifier, bottomPadding: androidx.compose.ui.unit.Dp = 16.dp) {
    val app = LocalApp.current
    val player = app.player
    val queue = player.queue
    val list = rememberLazyListState()
    LazyColumn(state = list, modifier = modifier, contentPadding = androidx.compose.foundation.layout.PaddingValues(bottom = bottomPadding)) {
        val current = queue.getOrNull(player.index)
        if (current != null) {
            item(key = "now-title") { SectionTitle("Sonando") }
            item(key = "now") { QueueRow(current, player.index, current = true) }
        }
        item(key = "next-title") {
            SectionTitle(if (player.upNext.isEmpty()) "No hay nada más en la cola" else "A continuación · ${app.items(player.upNext.size)}")
        }
        itemsIndexed(player.upNext, key = { pos, i -> "q$pos-${queue.getOrNull(i)?.mediaId}" }) { _, i ->
            val mediaItem = queue.getOrNull(i) ?: return@itemsIndexed
            val state = rememberSwipeToDismissBoxState()
            LaunchedEffect(state.currentValue) {
                if (state.currentValue != SwipeToDismissBoxValue.Settled) {
                    player.removeAt(i)
                    app.toast("Quitada de la cola")
                }
            }
            SwipeToDismissBox(
                state = state,
                modifier = Modifier.animateItem(),
                backgroundContent = {
                    Box(Modifier.fillMaxSize().background(Accent.copy(alpha = 0.25f)).padding(horizontal = 24.dp), contentAlignment = Alignment.CenterEnd) {
                        Icon(Icons.Rounded.Delete, null, tint = Accent)
                    }
                },
            ) { QueueRow(mediaItem, i, current = false) }
        }
    }
}

@Composable
private fun QueueRow(item: MediaItem, index: Int, current: Boolean) {
    val app = LocalApp.current
    val track = item.mediaId.toLongOrNull()?.let { app.library.track(it) }
    Box(Modifier.background(Surface)) {
        if (track != null) {
            TrackRow(
                track,
                onClick = { app.player.jumpTo(index) },
                menu = TrackMenuInfo(track, queueIndex = index.takeIf { !current }),
            )
        } else {
            Text((item.mediaMetadata.title ?: "").toString(), modifier = Modifier.fillMaxWidth().padding(16.dp))
        }
    }
}

private val blurred = android.util.LruCache<Long, androidx.compose.ui.graphics.ImageBitmap>(12)

/** La carátula reducida a 32 px, desenfocada y estirada: sirve de fondo. */
@Composable
private fun BlurredCover(cover: io.github.gimi34.nomada.library.TrackCover?, modifier: Modifier) {
    val context = androidx.compose.ui.platform.LocalContext.current
    val image by androidx.compose.runtime.produceState(cover?.let { blurred.get(it.trackId) }, cover) {
        val cached = cover?.let { blurred.get(it.trackId) }
        if (cover == null || cached != null) { value = cached; return@produceState }
        value = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
            val full = io.github.gimi34.nomada.library.CoverCache.load(context, cover.trackId, cover.albumId) ?: return@withContext null
            boxBlur(android.graphics.Bitmap.createScaledBitmap(full, 32, 32, true)).asImageBitmap().also { blurred.put(cover.trackId, it) }
        }
    }
    val img = image ?: return
    androidx.compose.foundation.Image(
        img, null, modifier = modifier,
        contentScale = androidx.compose.ui.layout.ContentScale.Crop,
        filterQuality = androidx.compose.ui.graphics.FilterQuality.Low,
    )
}

/** Tres pasadas de desenfoque de caja (casi gaussiano) sobre una imagen pequeña, con los bordes envolviendo. */
private fun boxBlur(src: android.graphics.Bitmap, radius: Int = 3, passes: Int = 3): android.graphics.Bitmap {
    val w = src.width
    val h = src.height
    val px = IntArray(w * h).also { src.getPixels(it, 0, w, 0, 0, w, h) }
    val tmp = IntArray(w * h)
    val n = radius * 2 + 1
    fun pass(from: IntArray, to: IntArray, horizontal: Boolean) {
        val lines = if (horizontal) h else w
        val len = if (horizontal) w else h
        for (line in 0 until lines) {
            for (i in 0 until len) {
                var r = 0; var g = 0; var b = 0
                for (k in -radius..radius) {
                    val j = ((i + k) % len + len) % len
                    val c = if (horizontal) from[line * w + j] else from[j * w + line]
                    r += (c shr 16) and 0xFF; g += (c shr 8) and 0xFF; b += c and 0xFF
                }
                val out = (0xFF shl 24) or ((r / n) shl 16) or ((g / n) shl 8) or (b / n)
                if (horizontal) to[line * w + i] = out else to[i * w + line] = out
            }
        }
    }
    repeat(passes) {
        pass(px, tmp, true); pass(tmp, px, false)
    }
    return android.graphics.Bitmap.createBitmap(px, w, h, android.graphics.Bitmap.Config.ARGB_8888)
}
