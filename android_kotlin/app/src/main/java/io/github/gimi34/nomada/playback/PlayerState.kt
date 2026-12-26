package io.github.gimi34.nomada.playback

import android.content.ComponentName
import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.content.ContextCompat
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.Player
import androidx.media3.session.MediaController
import androidx.media3.session.SessionToken
import io.github.gimi34.nomada.library.Track
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

/** Formato de lo que suena, leído de la pista que decodifica ExoPlayer: «FLAC · 96 kHz · Estéreo». */
data class StreamInfo(val codec: String, val sampleRate: Int, val channels: Int, val bitrate: Int) {
    override fun toString(): String = buildList {
        add(codec)
        if (sampleRate > 0) add("${"%.1f".format(sampleRate / 1000.0).removeSuffix(",0").removeSuffix(".0")} kHz")
        if (bitrate > 0) add("${bitrate / 1000} kbps")
        when (channels) {
            1 -> add("Mono")
            2 -> add("Estéreo")
            0 -> {}
            else -> add("$channels canales")
        }
    }.joinToString(" · ")
}

/**
 * El reproductor visto desde la pantalla: se conecta al servicio (MediaController) y deja en estado
 * de Compose lo que hay que dibujar.
 */
class PlayerState(context: Context) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private var controller: MediaController? = null
    private var ticker: Job? = null

    var connected by mutableStateOf(false); private set
    var current by mutableStateOf<MediaItem?>(null); private set
    var metadata by mutableStateOf(MediaMetadata.EMPTY); private set
    var isPlaying by mutableStateOf(false); private set
    var position by mutableLongStateOf(0L); private set
    var duration by mutableLongStateOf(0L); private set
    var shuffle by mutableStateOf(false); private set
    var repeat by mutableStateOf(Player.REPEAT_MODE_OFF); private set
    var queue by mutableStateOf<List<MediaItem>>(emptyList()); private set
    var index by mutableStateOf(0); private set
    var stream by mutableStateOf<StreamInfo?>(null); private set
    /** La que sonaría con «siguiente» / «anterior» (respeta aleatorio y repetir); C.INDEX_UNSET si no hay. */
    var nextIndex by mutableStateOf(C.INDEX_UNSET); private set
    var previousIndex by mutableStateOf(C.INDEX_UNSET); private set
    /** Lo que sonará después de la actual, en orden (con aleatorio, el orden sorteado). */
    var upNext by mutableStateOf<List<Int>>(emptyList()); private set

    val currentId: Long? get() = current?.mediaId?.toLongOrNull()

    private val listener = object : Player.Listener {
        override fun onEvents(player: Player, events: Player.Events) = sync(player, events)
    }

    init {
        val token = SessionToken(context, ComponentName(context, PlaybackService::class.java))
        val future = MediaController.Builder(context, token).buildAsync()
        future.addListener({
            val c = runCatching { future.get() }.getOrNull() ?: return@addListener
            controller = c
            c.addListener(listener)
            connected = true
            sync(c)
        }, ContextCompat.getMainExecutor(context))
    }

    private var upNextFor: Triple<Int, Boolean, Int>? = null

    /** `events` nulo: sincronizar todo (al conectar). */
    private fun sync(p: Player, events: Player.Events? = null) {
        current = p.currentMediaItem
        metadata = p.mediaMetadata
        isPlaying = p.isPlaying
        duration = p.duration.takeIf { it != C.TIME_UNSET } ?: (current?.mediaMetadata?.durationMs ?: 0L)
        position = p.currentPosition
        shuffle = p.shuffleModeEnabled
        repeat = p.repeatMode
        index = p.currentMediaItemIndex
        val count = p.mediaItemCount
        // La cola (miles de canciones) solo se recorre si cambió la lista; antes se comparaba
        // entera en cada aviso del reproductor, y al cambiar de canción llegan varios seguidos
        val queueChanged = events?.contains(Player.EVENT_TIMELINE_CHANGED) != false &&
            (count != queue.size || (0 until count).any { p.getMediaItemAt(it).mediaId != queue[it].mediaId })
        if (queueChanged) queue = List(count) { p.getMediaItemAt(it) }
        val order = Triple(index, p.shuffleModeEnabled, count)
        if (queueChanged || order != upNextFor) {
            upNextFor = order
            val timeline = p.currentTimeline
            upNext = buildList {
                if (timeline.isEmpty || index !in 0 until count) return@buildList
                var i = timeline.getNextWindowIndex(index, Player.REPEAT_MODE_OFF, p.shuffleModeEnabled)
                while (i != C.INDEX_UNSET && size < count) {
                    add(i)
                    i = timeline.getNextWindowIndex(i, Player.REPEAT_MODE_OFF, p.shuffleModeEnabled)
                }
            }
        }
        // Repetir una canción no cuenta: «siguiente» pasa igual a la siguiente
        val timeline = p.currentTimeline
        val mode = if (p.repeatMode == Player.REPEAT_MODE_ONE) Player.REPEAT_MODE_OFF else p.repeatMode
        val valid = !timeline.isEmpty && index in 0 until timeline.windowCount
        nextIndex = if (valid) timeline.getNextWindowIndex(index, mode, p.shuffleModeEnabled) else C.INDEX_UNSET
        previousIndex = if (valid) timeline.getPreviousWindowIndex(index, mode, p.shuffleModeEnabled) else C.INDEX_UNSET
        stream = p.currentTracks.groups
            .firstOrNull { it.type == C.TRACK_TYPE_AUDIO && it.isSelected }
            ?.getTrackFormat(0)
            ?.let { f ->
                StreamInfo(codecName(f.sampleMimeType ?: f.codecs ?: ""), f.sampleRate.coerceAtLeast(0),
                    f.channelCount.coerceAtLeast(0), f.bitrate.coerceAtLeast(0).takeIf { f.sampleMimeType?.contains("flac") != true } ?: 0)
            }
        if (isPlaying && ticker?.isActive != true) {
            ticker = scope.launch {
                while (isActive) {
                    controller?.let { position = it.currentPosition }
                    delay(250)
                }
            }
        } else if (!isPlaying) {
            ticker?.cancel()
        }
    }

    // ------------------------------------------------------------------ acciones
    fun play(tracks: List<Track>, start: Int, shuffled: Boolean = false) {
        val c = controller ?: return
        c.shuffleModeEnabled = shuffled
        val first = if (shuffled && start < 0) tracks.indices.random() else start.coerceAtLeast(0)
        c.setMediaItems(tracks.map { it.toMediaItem() }, first, 0)
        c.prepare()
        c.play()
    }

    /**
     * Pone a sonar una canción sin tocar el resto de la cola (lo que se elige desde la búsqueda):
     * entra justo después de la que suena y, al acabar, la cola sigue como estaba.
     * Si no hay cola, suena con [fallback] (la biblioteca) a partir de ella.
     */
    fun playNow(track: Track, fallback: List<Track>) {
        val c = controller ?: return
        if (c.mediaItemCount == 0) {
            val i = fallback.indexOfFirst { it.id == track.id }
            return if (i >= 0) play(fallback, i, c.shuffleModeEnabled) else play(listOf(track), 0)
        }
        val cur = c.currentMediaItemIndex
        if (c.getMediaItemAt(cur).mediaId == track.id.toString()) {
            c.seekToDefaultPosition(cur)
        } else {
            val at = cur + 1
            c.addMediaItem(at, track.toMediaItem())
            c.seekToDefaultPosition(at)
        }
        if (c.playbackState == Player.STATE_IDLE) c.prepare()
        c.play()
    }

    fun toggle() {
        val c = controller ?: return
        if (c.isPlaying) c.pause() else {
            if (c.playbackState == Player.STATE_IDLE) c.prepare()
            if (c.playbackState == Player.STATE_ENDED) c.seekToDefaultPosition(0)
            c.play()
        }
    }

    fun next() { controller?.seekToNext() }
    fun previous() { controller?.seekToPrevious() }
    /** Salta a esa canción de la cola sin cambiar si suena o no (para los gestos: va justo a la que se ve). */
    fun skipTo(i: Int) { if (i != C.INDEX_UNSET) controller?.seekToDefaultPosition(i) }
    fun seek(ms: Long) { controller?.seekTo(ms); position = ms }
    /** Adelanta o atrasa (Podcast: −15 / +30 s), sin pasarse del principio ni del final. */
    fun skipBy(ms: Long) {
        val c = controller ?: return
        val end = c.duration.takeIf { it > 0 } ?: Long.MAX_VALUE
        val to = (c.currentPosition + ms).coerceIn(0, (end - 500).coerceAtLeast(0))
        c.seekTo(to)
        position = to
    }
    fun jumpTo(i: Int) { controller?.run { seekToDefaultPosition(i); play() } }
    fun toggleShuffle() { controller?.run { shuffleModeEnabled = !shuffleModeEnabled } }
    fun cycleRepeat() {
        controller?.run {
            repeatMode = when (repeatMode) {
                Player.REPEAT_MODE_OFF -> Player.REPEAT_MODE_ALL
                Player.REPEAT_MODE_ALL -> Player.REPEAT_MODE_ONE
                else -> Player.REPEAT_MODE_OFF
            }
        }
    }

    fun playNext(track: Track) = playNext(listOf(track))
    fun enqueue(track: Track) = enqueue(listOf(track))

    fun playNext(tracks: List<Track>) {
        val c = controller ?: return
        if (tracks.isEmpty()) return
        if (c.mediaItemCount == 0) return play(tracks, 0)
        c.addMediaItems(c.currentMediaItemIndex + 1, tracks.map { it.toMediaItem() })
    }

    fun enqueue(tracks: List<Track>) {
        val c = controller ?: return
        if (tracks.isEmpty()) return
        if (c.mediaItemCount == 0) return play(tracks, 0)
        c.addMediaItems(tracks.map { it.toMediaItem() })
    }

    fun removeAt(i: Int) { controller?.removeMediaItem(i) }
    fun move(from: Int, to: Int) { if (from != to) controller?.moveMediaItem(from, to) }

    fun release() {
        scope.cancel()
        controller?.run { removeListener(listener); release() }
        controller = null
    }
}

private fun codecName(mime: String): String = when {
    "flac" in mime -> "FLAC"
    "mpeg" in mime -> "MP3"
    "mp4a" in mime || "aac" in mime -> "AAC"
    "vorbis" in mime -> "Vorbis"
    "opus" in mime -> "Opus"
    "alac" in mime -> "ALAC"
    "raw" in mime || "wav" in mime -> "PCM"
    else -> mime.substringAfter('/').uppercase()
}
