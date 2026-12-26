package io.github.gimi34.nomada.playback

import android.app.PendingIntent
import android.content.ContentUris
import android.content.Context
import android.content.Intent
import android.os.Handler
import android.os.HandlerThread
import android.os.Process
import android.provider.MediaStore
import androidx.core.content.edit
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.annotation.OptIn
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.audio.AudioSink
import androidx.media3.exoplayer.audio.DefaultAudioSink
import io.github.gimi34.nomada.audio.NomadaSink
import io.github.gimi34.nomada.audio.SoundChain
import io.github.gimi34.nomada.audio.SoundEngine
import io.github.gimi34.nomada.audio.SoundProcessor
import io.github.gimi34.nomada.audio.SoundStore
import androidx.media3.session.MediaSession
import androidx.media3.session.MediaSessionService
import com.google.common.util.concurrent.Futures
import com.google.common.util.concurrent.ListenableFuture
import io.github.gimi34.nomada.MainActivity
import io.github.gimi34.nomada.library.CoverCache
import io.github.gimi34.nomada.library.Library
import io.github.gimi34.nomada.library.Profiles
import io.github.gimi34.nomada.library.UserData
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.android.asCoroutineDispatcher
import java.util.concurrent.CountDownLatch
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch

/**
 * Reproduce en segundo plano. Media3 se encarga de la notificación, la pantalla de bloqueo, los
 * botones de los audífonos, el foco de audio y de seguir la salida que Android elija (Bluetooth,
 * cable, altavoz).
 */
@OptIn(UnstableApi::class)
class PlaybackService : MediaSessionService() {
    @Volatile private var session: MediaSession? = null

    // El reproductor y su sesión viven en un hilo propio, no en el de la pantalla. Al cambiar de
    // canción, la sesión avisa al sistema (notificación, pantalla de bloqueo, tarjeta de vivo) con
    // la carátula, y cada aviso tardaba 30-40 ms: en el hilo de la pantalla eso era el tirón.
    // Todo lo que toca el reproductor tiene que ir por este hilo (Media3 lo exige).
    private val playerThread = HandlerThread("Nomada-reproductor", Process.THREAD_PRIORITY_AUDIO).apply { start() }
    private val playerHandler = Handler(playerThread.looper)
    private val scope = CoroutineScope(SupervisorJob() + playerHandler.asCoroutineDispatcher())
    // La cola guardada es de cada perfil
    private var profileId = Profiles.NORMAL
    private val prefs get() = getSharedPreferences(Profiles.playbackPrefs(profileId), Context.MODE_PRIVATE)
    private var podcast = false
    private var episodeJob: Job? = null
    private var listening: Job? = null
    private var heardId: String? = null      // la que suena: ¿ya contó como escuchada?
    private var heard = false

    override fun onCreate() {
        super.onCreate()
        // La sesión se arma en el hilo del reproductor; onGetSession la necesita ya lista
        val ready = CountDownLatch(1)
        playerHandler.post {
            try { createSession() } finally { ready.countDown() }
        }
        ready.await()
    }

    private fun createSession() {
        // Los efectos (ecualizadores, crossfeed, limitador) van en la cadena de audio del reproductor
        SoundStore.get(this)  // lee los ajustes guardados y se los pasa a SoundEngine
        SoundEngine.init(this)
        Profiles.init(this)
        profileId = Profiles.active.value.id
        podcast = Profiles.active.value.podcast
        val renderers = object : DefaultRenderersFactory(this) {
            override fun buildAudioSink(context: Context, enableFloatOutput: Boolean, enableAudioOutputPlaybackParams: Boolean): AudioSink {
                val processor = SoundProcessor()
                return NomadaSink(
                    DefaultAudioSink.Builder(context)
                        .setAudioProcessorChain(SoundChain(processor))
                        // La velocidad (Podcast) la aplica la salida: los efectos y el fundido no cambian
                        .setEnableAudioOutputPlaybackParameters(true)
                        .build(),
                    processor,
                )
            }
        }
        val player = ExoPlayer.Builder(this, renderers)
            .setLooper(playerThread.looper)
            .setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(C.USAGE_MEDIA)
                    .setContentType(C.AUDIO_CONTENT_TYPE_MUSIC)
                    .build(),
                /* handleAudioFocus = */ true,
            )
            .setHandleAudioBecomingNoisy(true)  // pausa al desconectar los audífonos
            .setWakeMode(C.WAKE_MODE_LOCAL)
            .build()
        player.addListener(object : Player.Listener {
            // Un episodio que terminó solo queda como escuchado
            override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
                if (podcast && reason == Player.MEDIA_ITEM_TRANSITION_REASON_AUTO) lastEpisode?.let { (path, duration) ->
                    UserData.get(this@PlaybackService).finishEpisode(path, duration)
                }
            }

            override fun onPlaybackStateChanged(state: Int) {
                if (podcast && state == Player.STATE_ENDED) lastEpisode?.let { (path, duration) ->
                    UserData.get(this@PlaybackService).finishEpisode(path, duration)
                }
            }

            // Para el fundido: cuál es la siguiente depende de repetir y aleatorio
            override fun onRepeatModeChanged(repeatMode: Int) { SoundEngine.repeatMode = repeatMode }
            override fun onShuffleModeEnabledChanged(shuffleModeEnabled: Boolean) { SoundEngine.shuffle = shuffleModeEnabled }

            override fun onEvents(player: Player, events: Player.Events) {
                if (events.containsAny(
                        Player.EVENT_TIMELINE_CHANGED, Player.EVENT_MEDIA_ITEM_TRANSITION,
                        Player.EVENT_PLAY_WHEN_READY_CHANGED, Player.EVENT_SHUFFLE_MODE_ENABLED_CHANGED,
                        Player.EVENT_REPEAT_MODE_CHANGED,
                    )
                ) save(player)
                if (events.containsAny(Player.EVENT_TIMELINE_CHANGED, Player.EVENT_MEDIA_ITEM_TRANSITION,
                        Player.EVENT_SHUFFLE_MODE_ENABLED_CHANGED, Player.EVENT_REPEAT_MODE_CHANGED)
                ) prefetchCovers(player)
                if (events.contains(Player.EVENT_MEDIA_ITEM_TRANSITION)) {
                    heardId = player.currentMediaItem?.mediaId
                    heard = false
                    if (podcast) resumeEpisode(player)
                }
                if (podcast && events.containsAny(Player.EVENT_IS_PLAYING_CHANGED, Player.EVENT_MEDIA_ITEM_TRANSITION)) watchEpisode(player)
                if (events.containsAny(Player.EVENT_IS_PLAYING_CHANGED, Player.EVENT_MEDIA_ITEM_TRANSITION)) watchListening(player)
            }
        })
        val open = PendingIntent.getActivity(
            this, 0, Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        session = MediaSession.Builder(this, player)
            .setSessionActivity(open)
            .setBitmapLoader(CoverBitmapLoader(this))
            .setCallback(Callback())
            .build()
        restore(player)
        applySpeed(player)
        // Otro perfil: se guarda la cola del anterior y se deja lista (sin sonar) la del nuevo
        scope.launch {
            Profiles.active.collect { profile ->
                if (profile.id == profileId) return@collect
                save(player)
                episodeJob?.cancel()
                // Parado del todo (no «terminado»): así la cola del otro perfil siempre se prepara
                player.stop()
                player.clearMediaItems()
                profileId = profile.id
                podcast = profile.podcast
                lastEpisode = null
                applySpeed(player)
                restore(player)
            }
        }
        scope.launch { UserData.get(this@PlaybackService).settings.collect { applySpeed(player) } }
        // Temporizador de apagado: vive aquí (no en la pantalla) para que funcione con la app cerrada
        scope.launch {
            SleepTimer.endAt.collectLatest { end ->
                if (end <= 0) return@collectLatest
                delay((end - System.currentTimeMillis()).coerceAtLeast(0))
                player.pause()
                SleepTimer.cancel()
            }
        }
    }

    override fun onGetSession(controllerInfo: MediaSession.ControllerInfo): MediaSession? = session

    override fun onTaskRemoved(rootIntent: Intent?) {
        // Cerrada desde recientes: si no suena, no hay nada que mantener vivo
        playerHandler.post {
            val player = session?.player
            if (player != null) save(player)
            if (player == null || !player.playWhenReady || player.mediaItemCount == 0) stopSelf()
        }
    }

    override fun onDestroy() {
        val ending = session
        session = null
        playerHandler.post {
            ending?.run {
                save(player)
                player.release()
                release()
            }
            scope.cancel()
        }
        playerThread.quitSafely()  // termina lo pendiente (lo de arriba) y se cierra
        super.onDestroy()
    }

    /**
     * La carátula de lo que suena y de lo que sonaría con «siguiente» o «anterior», lista en memoria
     * antes del cambio: así la tarjeta de vivo recibe título y carátula a la vez.
     */
    private fun prefetchCovers(player: Player) {
        val indices = listOf(player.currentMediaItemIndex, player.nextMediaItemIndex, player.previousMediaItemIndex)
        for (i in indices) {
            if (i == C.INDEX_UNSET || i >= player.mediaItemCount) continue
            val item = player.getMediaItemAt(i)
            val (track, album) = CoverCache.trackOf(item.mediaMetadata.artworkUri) ?: continue
            CoverCache.prefetch(this, track, album)
        }
    }

    /**
     * Historial: una canción cuenta cuando lleva sonando 30 s o la mitad (lo que llegue antes),
     * igual que en la versión de escritorio. Se mira cada pocos segundos solo mientras suena.
     */
    private fun watchListening(player: Player) {
        listening?.cancel()
        if (!player.isPlaying) return
        listening = scope.launch {
            while (isActive && !heard) {
                val item = player.currentMediaItem ?: break
                if (item.mediaId != heardId) { heardId = item.mediaId; heard = false }
                val duration = player.duration.takeIf { it > 0 } ?: Long.MAX_VALUE
                if (player.currentPosition >= minOf(30_000L, duration / 2)) {
                    heard = true
                    val track = item.mediaId.toLongOrNull()?.let { Library.get(this@PlaybackService).data.value.track(it) }
                    if (track != null) UserData.get(this@PlaybackService).recordPlay(track.path)
                    break
                }
                delay(3000)
            }
        }
    }

    // ------------------------------------------------------------- Podcast
    private var lastEpisode: Pair<String, Long>? = null  // (ruta, duración) del episodio que suena

    private fun applySpeed(player: Player) {
        val speed = if (podcast) UserData.get(this).settings.value.speed else 1f
        if (player.playbackParameters.speed != speed) player.setPlaybackSpeed(speed)
    }

    private fun pathOf(item: MediaItem?): String? =
        item?.mediaId?.toLongOrNull()?.let { Library.get(this).data.value.track(it)?.path }

    /** Un episodio sigue por donde se dejó (si se empieza desde el principio). */
    private fun resumeEpisode(player: Player) {
        val path = pathOf(player.currentMediaItem) ?: return
        if (player.currentPosition > 1500) return  // la cola de la última vez ya trae su posición
        val at = UserData.get(this).resumeAt(path)
        if (at > 0) player.seekTo(at)
    }

    /** Mientras suena un episodio, se guarda por dónde va (cada 5 s y al pausar). */
    private fun watchEpisode(player: Player) {
        episodeJob?.cancel()
        val user = UserData.get(this)
        fun record() {
            val path = pathOf(player.currentMediaItem) ?: return
            val duration = player.duration.takeIf { it > 0 } ?: return
            lastEpisode = path to duration
            user.updateEpisode(path, player.currentPosition, duration)
        }
        if (!player.isPlaying) { record(); return }
        episodeJob = scope.launch {
            while (isActive) {
                record()
                delay(5000)
            }
        }
    }

    // ------------------------------------------------- cola guardada entre sesiones
    private fun save(player: Player) {
        if (player.mediaItemCount == 0) return
        val ids = (0 until player.mediaItemCount).joinToString(",") { player.getMediaItemAt(it).mediaId }
        prefs.edit {
            putString("queue", ids)
            putInt("index", player.currentMediaItemIndex)
            putLong("position", player.currentPosition)
            putBoolean("shuffle", player.shuffleModeEnabled)
            putInt("repeat", player.repeatMode)
        }
    }

    /** Deja lista (sin sonar) la cola de la última vez. */
    private fun restore(player: ExoPlayer) {
        val ids = prefs.getString("queue", null)?.split(',')?.mapNotNull { it.toLongOrNull() } ?: return
        if (ids.isEmpty()) return
        scope.launch {
            val library = Library.get(this@PlaybackService)
            if (!library.data.value.loaded) runCatching { library.load() }
            val wanted = profileId
            if (library.data.value.profileId != wanted) return@launch  // la biblioteca es de otro perfil
            if (player.mediaItemCount > 0) return@launch  // la pantalla ya puso otra cosa
            val data = library.data.value
            val saved = ids.getOrNull(prefs.getInt("index", 0))
            val items = ids.mapNotNull { data.track(it)?.toMediaItem() }
            if (items.isEmpty()) return@launch
            val index = items.indexOfFirst { it.mediaId == saved.toString() }.coerceAtLeast(0)
            player.shuffleModeEnabled = prefs.getBoolean("shuffle", false)
            player.repeatMode = prefs.getInt("repeat", Player.REPEAT_MODE_OFF)
            player.setMediaItems(items, index, if (index >= 0) prefs.getLong("position", 0) else 0)
            player.prepare()
        }
    }

    private inner class Callback : MediaSession.Callback {
        // Lo que manda la pantalla llega sin la dirección del archivo: se rehace con el id
        override fun onAddMediaItems(
            mediaSession: MediaSession,
            controller: MediaSession.ControllerInfo,
            mediaItems: MutableList<MediaItem>,
        ): ListenableFuture<MutableList<MediaItem>> = Futures.immediateFuture(
            mediaItems.map { item ->
                val id = item.mediaId.toLongOrNull()
                val known = id?.let { Library.get(this@PlaybackService).data.value.track(it) }
                when {
                    known != null -> known.toMediaItem()
                    id != null && id >= 0 -> item.buildUpon()
                        .setUri(ContentUris.withAppendedId(MediaStore.Audio.Media.EXTERNAL_CONTENT_URI, id))
                        .build()
                    else -> item
                }
            }.toMutableList()
        )
    }
}
