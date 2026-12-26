package io.github.gimi34.nomada.ui

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Shuffle
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.palette.graphics.Palette
import coil3.compose.AsyncImage
import coil3.compose.AsyncImagePainter
import coil3.imageLoader
import coil3.request.ImageRequest
import coil3.request.SuccessResult
import coil3.request.allowHardware
import coil3.toBitmap
import io.github.gimi34.nomada.library.FAVORITES_KEY
import io.github.gimi34.nomada.library.Track
import io.github.gimi34.nomada.library.TrackCover
import io.github.gimi34.nomada.library.indexLetter
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Carátula de lo que hay en la cola (el id de la canción y su álbum van en el MediaItem). */
fun coverOf(item: androidx.media3.common.MediaItem?): TrackCover? {
    val id = item?.mediaId?.toLongOrNull() ?: return null
    return TrackCover(id, item.mediaMetadata.extras?.getLong(Track.EXTRA_ALBUM_ID) ?: -1)
}

fun formatTime(ms: Long): String {
    val s = (ms / 1000).coerceAtLeast(0)
    return if (s >= 3600) "%d:%02d:%02d".format(s / 3600, s / 60 % 60, s % 60) else "%d:%02d".format(s / 60, s % 60)
}

fun minutes(tracks: List<Track>): String {
    val m = tracks.sumOf { it.durationMs } / 60000
    return if (m >= 60) "${m / 60} h ${m % 60} min" else "$m min"
}

// ------------------------------------------------------------------ movimiento
/** Se encoge un poco mientras se pulsa (tarjetas 0,96; tarjetas grandes 0,98). */
fun Modifier.pressScale(interaction: MutableInteractionSource, pressed: Float = 0.96f): Modifier = composed {
    val down by interaction.collectIsPressedAsState()
    val scale by animateFloatAsState(if (down) pressed else 1f, motion(MOTION_FAST), label = "press")
    graphicsLayer { scaleX = scale; scaleY = scale }
}

/** Tocar y mantener pulsado, con el encogimiento al pulsar. */
@OptIn(ExperimentalFoundationApi::class)
fun Modifier.pressable(
    pressed: Float = 0.96f,
    onLongClick: (() -> Unit)? = null,
    onClick: () -> Unit,
): Modifier = composed {
    val interaction = remember { MutableInteractionSource() }
    pressScale(interaction, pressed).combinedClickable(
        interactionSource = interaction,
        indication = null,
        onLongClick = onLongClick,
        onClick = onClick,
    )
}

// --------------------------------------------------------------------- carátulas
/** Carátula con esquinas redondeadas (`corner` muy grande: redonda); si no hay, una nota sobre gris. */
@Composable
fun Cover(model: Any?, modifier: Modifier = Modifier, corner: Dp = 12.dp, placeholder: ImageVector = Icons.Rounded.MusicNote) {
    val shape = if (corner >= 999.dp) CircleShape else RoundedCornerShape(corner)
    // AsyncImage y no SubcomposeAsyncImage: este armaba una composición aparte por cada carátula
    // y cada cambio de estado, y se notaba al cambiar de canción y en las listas
    var loaded by remember(model) { mutableStateOf(false) }
    Box(modifier.clip(shape).background(SurfaceHigh), contentAlignment = Alignment.Center) {
        if (!loaded) Icon(placeholder, null, tint = TextMain.copy(alpha = 0.35f), modifier = Modifier.fillMaxSize(0.4f))
        if (model != null) AsyncImage(
            model = model,
            contentDescription = null,
            contentScale = ContentScale.Crop,
            modifier = Modifier.fillMaxSize(),
            onState = { loaded = it is AsyncImagePainter.State.Success },
        )
    }
}

/** Portada de playlist: el corazón de Favoritas, o un mosaico con las carátulas de sus canciones. */
@Composable
fun PlaylistCover(key: String, tracks: List<Track>, modifier: Modifier = Modifier, corner: Dp = 14.dp, icon: ImageVector? = null) {
    val shape = RoundedCornerShape(corner)
    if (key == FAVORITES_KEY) {
        Box(
            modifier.clip(shape).background(Brush.linearGradient(listOf(Accent, Accent.copy(alpha = 0.45f)))),
            contentAlignment = Alignment.Center,
        ) { Icon(Icons.Rounded.Favorite, null, tint = Color.White, modifier = Modifier.fillMaxSize(0.38f)) }
        return
    }
    val covers = remember(tracks) { tracks.distinctBy { it.albumId }.take(4).map { it.cover } }
    Box(modifier.clip(shape).background(SurfaceHigh)) {
        when {
            covers.size >= 4 -> Column(Modifier.fillMaxSize()) {
                for (row in 0..1) Row(Modifier.weight(1f)) {
                    for (col in 0..1) Cover(covers[row * 2 + col], Modifier.weight(1f).fillMaxHeight(), corner = 0.dp)
                }
            }
            covers.isNotEmpty() -> Cover(covers.first(), Modifier.fillMaxSize(), corner = 0.dp)
            else -> Icon(
                icon ?: Icons.Rounded.MusicNote, null, tint = TextMain.copy(alpha = 0.35f),
                modifier = Modifier.fillMaxSize(0.4f).align(Alignment.Center),
            )
        }
        if (icon != null && covers.isNotEmpty()) {  // automáticas: su icono en una esquina
            Box(
                Modifier.align(Alignment.BottomStart).padding(8.dp).size(30.dp).clip(CircleShape)
                    .background(Color.Black.copy(alpha = 0.55f)),
                contentAlignment = Alignment.Center,
            ) { Icon(icon, null, tint = Accent, modifier = Modifier.size(18.dp)) }
        }
    }
}

/** Color de la carátula para teñir fondos; null mientras se calcula o si no hay (ver [hasNoColor]). */
@Composable
fun coverColor(model: Any?): Color? {
    val context = LocalContext.current
    // El mismo color lo piden la barra inferior, «Sonando» y el tema dinámico: se calcula una vez
    // Ojo: al cambiar `model`, produceState conserva el valor anterior; hay que mirar la caché del
    // nuevo, no si ya hay valor (eso dejaba el color de la primera canción para siempre)
    val color by produceState(model?.let { colorCache.get(it) }?.takeIf { it != NO_COLOR }, model) {
        val cached = model?.let { colorCache.get(it) }
        if (model == null || cached != null) { value = cached?.takeIf { it != NO_COLOR }; return@produceState }
        val picked = withContext(Dispatchers.Default) {
            val request = ImageRequest.Builder(context).data(model).size(128).allowHardware(false).build()
            val result = context.imageLoader.execute(request) as? SuccessResult ?: return@withContext NO_COLOR
            val palette = Palette.from(result.image.toBitmap()).maximumColorCount(24).generate()
            pickColor(palette.swatches)?.let { Color(it) } ?: NO_COLOR
        }
        colorCache.put(model, picked)
        value = picked.takeIf { it != NO_COLOR }
    }
    return color
}

/** Ya se miró y la carátula es gris (o no hay): distinto de «todavía no se sabe». */
fun hasNoColor(model: Any?): Boolean = model != null && colorCache.get(model) == NO_COLOR

private val NO_COLOR = Color.Unspecified
private val colorCache = android.util.LruCache<Any, Color>(64)

/**
 * El color que representa la carátula: pesa cuánto ocupa (70 %) y lo vivo que es (30 %), como el
 * color dinámico de Android con el fondo de pantalla. Antes ganaba el más vivo aunque fuera un
 * detalle (en una portada dorada con letras rojas, salía rojo). Los grises y casi negros no cuentan;
 * si la carátula es toda gris, no hay color (`null`).
 */
private fun pickColor(swatches: List<Palette.Swatch>): Int? {
    val total = swatches.sumOf { it.population }.toFloat().takeIf { it > 0 } ?: return null
    val lab = DoubleArray(3)
    return swatches
        .mapNotNull { sw ->
            // Croma perceptual (Lab): un plateado azulado cuenta como gris, un dorado como color
            androidx.core.graphics.ColorUtils.colorToLAB(sw.rgb, lab)
            val chroma = kotlin.math.hypot(lab[1], lab[2]).toFloat()  // 0 (gris) .. ~130
            val share = sw.population / total
            if (chroma < 20f || share < 0.01f) return@mapNotNull null
            val score = share * 100f * 0.7f + (chroma - 48f) * (if (chroma < 48f) 0.1f else 0.3f)
            sw.rgb to score
        }
        .maxByOrNull { it.second }
        ?.first
}

/** Un color de carátula llevado a un tono que deja leer texto blanco encima. */
fun Color.deep(lightness: Float): Color {
    val hsl = FloatArray(3)
    androidx.core.graphics.ColorUtils.colorToHSL(toArgb(), hsl)
    hsl[1] = hsl[1].coerceAtMost(0.75f)
    hsl[2] = lightness
    return Color(androidx.core.graphics.ColorUtils.HSLToColor(hsl))
}

// ------------------------------------------------------------------------ filas
/**
 * Fila de canción: tocar reproduce; mantener pulsado o «⋮» abre su menú. La que suena va teñida
 * con el acento y, si está sonando, con el ecualizador encima de la carátula.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun TrackRow(
    track: Track,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    menu: TrackMenuInfo = TrackMenuInfo(track, onPlay = onClick),
    number: Int? = null,
    subtitle: String = "${track.artist} · ${formatTime(track.durationMs)}",
) {
    val app = LocalApp.current
    // Solo las filas que pasan a ser (o dejan de ser) la actual se reconstruyen al cambiar de canción
    val current by remember(track.id) { derivedStateOf { track.id == app.player.currentId } }
    val playing = current && app.player.isPlaying
    // Podcast: por dónde va y si ya se escuchó (solo cambia la fila de ese episodio)
    val episode by remember(track.path) { derivedStateOf { if (app.podcast) app.episodes[track.path] else null } }
    val listened = episode?.listened == true
    val background by animateColorAsState(
        if (current) Accent.copy(alpha = 0.14f) else Color.Transparent, motion(MOTION_FAST), label = "row",
    )
    Row(
        modifier
            .fillMaxWidth()
            .background(background)
            .combinedClickable(onLongClick = { app.trackMenu = menu }, onClick = onClick)
            .padding(start = 16.dp, end = 4.dp, top = 8.dp, bottom = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.size(if (number != null) 28.dp else 46.dp, 46.dp), contentAlignment = Alignment.Center) {
            if (number == null) {
                Cover(track.cover, Modifier.fillMaxSize(), corner = 8.dp)
                if (playing) Box(Modifier.fillMaxSize().clip(RoundedCornerShape(8.dp)).background(Color.Black.copy(alpha = 0.45f)))
            } else if (!current) {
                Text(if (number > 0) number.toString() else "–", color = TextMain.copy(alpha = DIM), fontSize = 15.sp)
            }
            if (current && (playing || number != null)) {
                Icon(
                    if (playing) Icons.Rounded.GraphicEq else Icons.Rounded.Pause, null,
                    tint = if (number == null) Color.White else Accent, modifier = Modifier.size(22.dp),
                )
            }
        }
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f)) {
            Text(
                track.title,
                color = if (current) Accent else if (listened) TextMain.copy(alpha = DIM) else TextMain,
                fontSize = 16.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (listened) {
                    Icon(Icons.Rounded.Check, null, tint = Accent, modifier = Modifier.padding(end = 4.dp).size(14.dp))
                    Text("Escuchado · ", color = Accent, fontSize = 13.sp)
                } else if (episode?.started == true) {
                    val e = episode!!
                    Text("Quedan ${formatTime((e.duration - e.position).coerceAtLeast(0))} · ", color = Accent, fontSize = 13.sp)
                } else {
                    QualityBadge(track)
                }
                Text(subtitle, color = TextMain.copy(alpha = DIM), fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            if (episode?.started == true) {
                val p = episode!!.progress
                Box(Modifier.padding(top = 5.dp).fillMaxWidth(0.6f).height(3.dp).clip(RoundedCornerShape(2.dp)).background(TextMain.copy(alpha = 0.15f))) {
                    Box(Modifier.fillMaxWidth(p).fillMaxHeight().background(Accent))
                }
            }
        }
        IconButton(onClick = { app.trackMenu = menu }) {
            Icon(Icons.Rounded.MoreVert, "Opciones de ${track.title}", tint = TextMain.copy(alpha = DIM), modifier = Modifier.size(22.dp))
        }
    }
}

/** «FLAC» resaltado en las canciones sin pérdida. */
@Composable
fun QualityBadge(track: Track) {
    if (!track.lossless) return
    Text(
        "FLAC",
        color = Accent,
        fontSize = 9.sp,
        fontWeight = FontWeight.Bold,
        modifier = Modifier
            .padding(end = 6.dp)
            .clip(RoundedCornerShape(4.dp))
            .background(Accent.copy(alpha = 0.22f))
            .padding(horizontal = 5.dp, vertical = 1.dp),
    )
}

/** Botón redondo con fondo, como los de la barra de arriba. */
@Composable
fun RoundIcon(
    icon: ImageVector,
    description: String,
    modifier: Modifier = Modifier,
    tint: Color = TextMain,
    background: Color = Surface,
    onClick: () -> Unit,
) {
    Box(
        modifier
            .size(44.dp)
            .clip(CircleShape)
            .background(background)
            .pressable(0.9f, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) { Icon(icon, description, tint = tint, modifier = Modifier.size(24.dp)) }
}

/** Icono redondo teñido con el acento (entradas de Colección y de Ajustes). */
@Composable
fun TintedIcon(icon: ImageVector, size: Dp = 40.dp) {
    Box(Modifier.size(size).clip(CircleShape).background(Accent.copy(alpha = 0.18f)), contentAlignment = Alignment.Center) {
        Icon(icon, null, tint = Accent, modifier = Modifier.size(size * 0.52f))
    }
}

/** Reproducir y Aleatorio, encima de las canciones de un álbum, artista o playlist. */
@Composable
fun PlayRow(onPlay: () -> Unit, onShuffle: () -> Unit, modifier: Modifier = Modifier) =
    TwoButtons(Icons.Rounded.PlayArrow, "Reproducir", onPlay, Icons.Rounded.Shuffle, "Aleatorio", onShuffle, modifier)

/** Dos botones anchos: el principal relleno con el acento, el otro discreto. */
@Composable
fun TwoButtons(
    icon: ImageVector, text: String, onClick: () -> Unit,
    icon2: ImageVector, text2: String, onClick2: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Button(
            onClick = onClick,
            modifier = Modifier.weight(1f).height(48.dp),
            colors = ButtonDefaults.buttonColors(containerColor = Accent, contentColor = Color.Black),
        ) {
            Icon(icon, null)
            Spacer(Modifier.width(6.dp))
            Text(text, fontWeight = FontWeight.SemiBold, maxLines = 1)
        }
        Button(
            onClick = onClick2,
            modifier = Modifier.weight(1f).height(48.dp),
            colors = ButtonDefaults.buttonColors(containerColor = Color.White.copy(alpha = 0.1f), contentColor = TextMain),
        ) {
            Icon(icon2, null, tint = Accent)
            Spacer(Modifier.width(6.dp))
            Text(text2, fontWeight = FontWeight.SemiBold, maxLines = 1)
        }
    }
}

@Composable
fun SectionTitle(text: String, modifier: Modifier = Modifier) {
    Text(
        text,
        fontSize = 20.sp,
        fontWeight = FontWeight.Bold,
        color = TextMain,
        modifier = modifier.padding(horizontal = 16.dp, vertical = 10.dp),
    )
}

/** Mensaje para una lista vacía, con un icono y un botón opcional. */
@Composable
fun EmptyState(
    icon: ImageVector,
    text: String,
    modifier: Modifier = Modifier,
    detail: String = "",
    action: String? = null,
    onAction: () -> Unit = {},
) {
    Column(
        modifier.fillMaxWidth().padding(32.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Box(Modifier.size(72.dp).clip(CircleShape).background(Surface), contentAlignment = Alignment.Center) {
            Icon(icon, null, tint = TextMain.copy(alpha = DIM), modifier = Modifier.size(34.dp))
        }
        Spacer(Modifier.height(16.dp))
        Text(text, fontSize = 18.sp, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center)
        if (detail.isNotEmpty()) {
            Spacer(Modifier.height(6.dp))
            Text(detail, color = TextMain.copy(alpha = DIM), fontSize = 14.sp, textAlign = TextAlign.Center)
        }
        if (action != null) {
            Spacer(Modifier.height(18.dp))
            Button(onClick = onAction, colors = ButtonDefaults.buttonColors(containerColor = Accent, contentColor = Color.Black)) {
                Text(action, fontWeight = FontWeight.SemiBold)
            }
        }
    }
}

/** Tarjeta cuadrada con texto debajo (filas de Inicio, Buscar y páginas de artista). */
@Composable
fun CoverCard(
    title: String,
    subtitle: String,
    width: Dp,
    onClick: () -> Unit,
    onLongClick: (() -> Unit)? = null,
    cover: @Composable (Modifier) -> Unit,
) {
    Column(Modifier.width(width).pressable(0.96f, onLongClick, onClick)) {
        cover(Modifier.fillMaxWidth().aspectRatio(1f))
        Spacer(Modifier.height(8.dp))
        Text(title, fontWeight = FontWeight.SemiBold, fontSize = 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
        Text(subtitle, color = TextMain.copy(alpha = DIM), fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

/**
 * Índice A–Z del borde derecho: tocar o arrastrar salta a la primera entrada de esa letra.
 * `sections`: letra → posición en la lista.
 */
@Composable
fun AlphabetIndex(sections: Map<Char, Int>, onJump: (Int) -> Unit, modifier: Modifier = Modifier) {
    val letters = remember(sections) { sections.keys.sortedBy { if (it == '#') 0 else it.code } }
    if (letters.size < 2) return
    var height by remember { mutableIntStateOf(1) }
    var active by remember { mutableStateOf<Char?>(null) }
    fun pick(y: Float) {
        val i = (y / height * letters.size).toInt().coerceIn(0, letters.lastIndex)
        val letter = letters[i]
        if (letter != active) {
            active = letter
            sections[letter]?.let(onJump)
        }
    }
    Column(
        modifier
            .fillMaxHeight()
            .width(24.dp)
            .padding(vertical = 8.dp)
            .onSizeChanged { height = it.height.coerceAtLeast(1) }
            .pointerInput(letters) {
                detectVerticalDragGestures(
                    onDragStart = { pick(it.y) },
                    onDragEnd = { active = null },
                    onDragCancel = { active = null },
                ) { change, _ -> pick(change.position.y) }
            }
            .pointerInput(letters) { detectTapGestures { pick(it.y); active = null } },
        verticalArrangement = Arrangement.SpaceEvenly,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        letters.forEach { letter ->
            val on = letter == active
            val scale by animateFloatAsState(if (on) 1.5f else 1f, motion(MOTION_FAST), label = "letter")
            Text(
                letter.toString(),
                fontSize = 10.sp,
                lineHeight = 12.sp,  // sin esto hereda 24 sp y las letras no caben
                fontWeight = FontWeight.Medium,
                color = if (on) Accent else TextMain.copy(alpha = DIM),
                modifier = Modifier.graphicsLayer { scaleX = scale; scaleY = scale },
            )
        }
    }
}

fun <T> sectionsOf(items: List<T>, offset: Int = 0, key: (T) -> String): Map<Char, Int> {
    val out = LinkedHashMap<Char, Int>()
    items.forEachIndexed { i, item -> out.putIfAbsent(indexLetter(key(item)), i + offset) }
    return out
}
