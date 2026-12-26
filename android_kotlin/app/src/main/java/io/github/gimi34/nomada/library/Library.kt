package io.github.gimi34.nomada.library

import android.content.ContentUris
import android.content.Context
import android.database.ContentObserver
import android.net.Uri
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.provider.MediaStore
import androidx.core.os.bundleOf
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.text.Collator
import java.util.Locale

data class Track(
    val id: Long,
    val title: String,
    val artist: String,
    val album: String,
    val albumId: Long,
    val albumArtist: String,
    val durationMs: Long,
    val trackNumber: Int,  // como lo guarda Android: disco × 1000 + pista
    val year: Int,
    val mime: String,
    val bitrate: Int,      // bit/s; 0 si Android no lo sabe
    val folder: String,
    val dateAdded: Long,   // segundos
    val path: String,
    val genre: String,
    val isPodcast: Boolean = false,  // Android lo marca como podcast (p. ej. en la carpeta Podcasts)
    val stream: String? = null,      // canción de un servidor Navidrome: su dirección (ver [Navidrome])
) {
    val remote: Boolean get() = stream != null
    val uri: Uri get() = stream?.let(Uri::parse) ?: ContentUris.withAppendedId(MediaStore.Audio.Media.EXTERNAL_CONTENT_URI, id)
    val cover: TrackCover get() = TrackCover(id, albumId)
    val disc: Int get() = trackNumber / 1000
    val number: Int get() = trackNumber % 1000

    /** «FLAC», «MP3 · 320 kbps»… */
    val quality: String
        get() {
            val format = formatName(mime)
            return if (bitrate > 0 && !lossless) "$format · ${bitrate / 1000} kbps" else format
        }
    val lossless: Boolean get() = mime.contains("flac") || mime.contains("alac") || mime.contains("wav")

    fun toMediaItem(): MediaItem = MediaItem.Builder()
        .setMediaId(id.toString())
        .setUri(uri)
        .setMediaMetadata(metadata())
        .build()

    fun metadata(): MediaMetadata = MediaMetadata.Builder()
        .setTitle(title)
        .setArtist(artist)
        .setAlbumTitle(album)
        .setAlbumArtist(albumArtist)
        .setArtworkUri(CoverCache.artworkUri(id, albumId))  // la de este archivo, no la del álbum
        .setTrackNumber(number)
        .setDiscNumber(disc.takeIf { it > 0 })
        .setReleaseYear(year.takeIf { it > 0 })
        .setDurationMs(durationMs)
        .setIsPlayable(true)
        .setIsBrowsable(false)
        .setExtras(bundleOf(EXTRA_QUALITY to quality, EXTRA_ALBUM_ID to albumId))
        .build()

    companion object {
        const val EXTRA_QUALITY = "nomada.quality"
        const val EXTRA_ALBUM_ID = "nomada.albumId"
    }
}

data class Album(val id: Long, val title: String, val artist: String, val year: Int, val tracks: List<Track>) {
    val cover: TrackCover get() = tracks.first().cover
}

/** Artista, género, año o carpeta: un nombre y sus canciones. */
data class Group(val kind: GroupKind, val name: String, val tracks: List<Track>) {
    val albums: Int get() = tracks.map { it.albumId }.distinct().size
    val cover: TrackCover? get() = tracks.firstOrNull()?.cover
    val label: String get() = if (kind == GroupKind.Folder) name.substringAfterLast('/') else name
}

enum class GroupKind(val title: String) { Artist("Artistas"), Genre("Géneros"), Year("Años"), Folder("Carpetas") }

/** Una carpeta con música, para elegir cuáles se ven. */
data class MusicFolder(val path: String, val count: Int, val podcasts: Int = 0) {
    val name: String get() = path.substringAfterLast('/')
}

data class LibraryData(
    val tracks: List<Track> = emptyList(),
    val albums: List<Album> = emptyList(),
    val artists: List<Group> = emptyList(),
    val genres: List<Group> = emptyList(),
    val years: List<Group> = emptyList(),
    val folders: List<Group> = emptyList(),
    val allFolders: List<MusicFolder> = emptyList(),  // también las ocultas
    val hiddenFolders: Set<String> = emptySet(),
    val loaded: Boolean = false,
    val profileId: String = Profiles.NORMAL,
    val seasons: List<Season> = emptyList(),  // perfil Podcast
) {
    private val byId by lazy { tracks.associateBy { it.id } }
    private val byPath by lazy { tracks.associateBy { it.path } }
    fun track(id: Long): Track? = byId[id]
    fun byPath(path: String): Track? = byPath[path]
    fun tracksOf(paths: List<String>): List<Track> = paths.mapNotNull { byPath[it] }
    fun groups(kind: GroupKind): List<Group> = when (kind) {
        GroupKind.Artist -> artists
        GroupKind.Genre -> genres
        GroupKind.Year -> years
        GroupKind.Folder -> folders
    }
    fun album(id: Long): Album? = albums.firstOrNull { it.id == id }
    fun season(key: String): Season? = seasons.firstOrNull { it.key == key }
}

fun albumArt(albumId: Long): Uri =
    ContentUris.withAppendedId(Uri.parse("content://media/external/audio/albumart"), albumId)

private fun formatName(mime: String): String = when {
    "flac" in mime -> "FLAC"
    "mpeg" in mime || "mp3" in mime -> "MP3"
    "mp4" in mime || "aac" in mime || "m4a" in mime -> "AAC"
    "ogg" in mime || "vorbis" in mime -> "OGG"
    "opus" in mime -> "Opus"
    "wav" in mime -> "WAV"
    "alac" in mime -> "ALAC"
    else -> mime.substringAfter('/').uppercase(Locale.ROOT)
}

/** Primera letra para el índice lateral: A–Z, «#» para números y símbolos. */
fun indexLetter(text: String): Char {
    val c = java.text.Normalizer.normalize(text.trim().take(1), java.text.Normalizer.Form.NFD)
        .firstOrNull()?.uppercaseChar() ?: return '#'
    return if (c in 'A'..'Z') c else '#'
}

/**
 * La música del teléfono, tal como la indexa Android (MediaStore). Se vuelve a leer cuando Android
 * avisa de cambios (canciones nuevas o borradas).
 */
class Library private constructor(private val context: Context) {
    companion object {
        @Volatile private var instance: Library? = null

        /** Una para toda la app: la pantalla y el servicio de reproducción ven la misma. */
        fun get(context: Context): Library = instance ?: synchronized(this) {
            instance ?: Library(context.applicationContext).also { instance = it }
        }
    }

    private val _data = MutableStateFlow(LibraryData())
    val data: StateFlow<LibraryData> = _data
    private var all: List<Track> = emptyList()
    private var remote: List<Track> = run { Navidrome.init(context); Navidrome.songs.value }  // las del servidor del perfil
    private var hidden: Set<String>? = UserData.get(context).settings.value.hiddenFolders?.toSet()
    private var profile: Profile = Profiles.active.value
    private var seasonsBy: String = UserData.get(context).settings.value.seasonsBy

    private val scope = CoroutineScope(Dispatchers.Main)
    private var reload: Job? = null
    private val observer = object : ContentObserver(Handler(Looper.getMainLooper())) {
        override fun onChange(selfChange: Boolean) {
            // Android avisa muchas veces seguidas al copiar canciones: una sola lectura al final
            reload?.cancel()
            reload = scope.launch { delay(1500); load() }
        }
    }
    private var watching = false

    suspend fun load() {
        val tracks = withContext(Dispatchers.IO) { query() }
        // Android también avisa por cosas que no cambian la lista (p. ej. al crear las miniaturas de
        // las carátulas): si las canciones son las mismas, no se toca nada (la lista saltaba)
        if (_data.value.loaded && all.size == tracks.size && all.toSet() == tracks.toSet()) return
        all = tracks
        regroup()
        if (!watching) {
            watching = true
            context.contentResolver.registerContentObserver(MediaStore.Audio.Media.EXTERNAL_CONTENT_URI, true, observer)
        }
    }

    /** Carpetas que no se ven (WhatsApp, grabaciones…): se vuelve a agrupar sin leer de nuevo. */
    suspend fun setHidden(folders: Set<String>?) {
        if (folders == hidden) return
        hidden = folders
        if (_data.value.loaded) regroup()
    }

    /** Otro perfil: sus carpetas y su forma de armar las temporadas (sin volver a leer). */
    suspend fun setProfile(profile: Profile, folders: Set<String>?, seasonsBy: String) {
        this.profile = profile
        hidden = folders
        this.seasonsBy = seasonsBy
        remote = Navidrome.songs.value
        if (_data.value.loaded) regroup()
    }

    /** Las canciones del servidor Navidrome del perfil cambiaron (al sincronizar o desconectar). */
    suspend fun setRemote(tracks: List<Track>) {
        remote = tracks
        if (_data.value.loaded) regroup()
    }

    suspend fun setSeasonsBy(by: String) {
        if (by == seasonsBy) return
        seasonsBy = by
        if (_data.value.loaded) regroup()
    }

    private suspend fun regroup() {
        val tracks = if (remote.isEmpty()) all else all + remote
        val folders = hidden
        val p = profile
        val by = seasonsBy
        _data.value = withContext(Dispatchers.Default) { group(tracks, folders, p, by) }
    }

    private fun query(): List<Track> {
        val modern = Build.VERSION.SDK_INT >= Build.VERSION_CODES.R
        val columns = buildList {
            add(MediaStore.Audio.Media._ID)
            add(MediaStore.Audio.Media.TITLE)
            add(MediaStore.Audio.Media.ARTIST)
            add(MediaStore.Audio.Media.ALBUM)
            add(MediaStore.Audio.Media.ALBUM_ID)
            add(MediaStore.Audio.Media.DURATION)
            add(MediaStore.Audio.Media.TRACK)
            add(MediaStore.Audio.Media.YEAR)
            add(MediaStore.Audio.Media.MIME_TYPE)
            add(MediaStore.Audio.Media.DATE_ADDED)
            add(MediaStore.Audio.Media.DATA)
            add(MediaStore.Audio.Media.IS_PODCAST)
            if (modern) {
                add(MediaStore.Audio.Media.ALBUM_ARTIST)
                add(MediaStore.Audio.Media.BITRATE)
                add(MediaStore.Audio.Media.GENRE)
            }
        }
        val out = ArrayList<Track>()
        context.contentResolver.query(
            MediaStore.Audio.Media.EXTERNAL_CONTENT_URI,
            columns.toTypedArray(),
            "${MediaStore.Audio.Media.IS_MUSIC} != 0 OR ${MediaStore.Audio.Media.IS_PODCAST} != 0",
            null,
            null,
        )?.use { c ->
            fun col(name: String) = c.getColumnIndex(name)
            val id = col(MediaStore.Audio.Media._ID)
            val title = col(MediaStore.Audio.Media.TITLE)
            val artist = col(MediaStore.Audio.Media.ARTIST)
            val album = col(MediaStore.Audio.Media.ALBUM)
            val albumId = col(MediaStore.Audio.Media.ALBUM_ID)
            val duration = col(MediaStore.Audio.Media.DURATION)
            val track = col(MediaStore.Audio.Media.TRACK)
            val year = col(MediaStore.Audio.Media.YEAR)
            val mime = col(MediaStore.Audio.Media.MIME_TYPE)
            val added = col(MediaStore.Audio.Media.DATE_ADDED)
            val data = col(MediaStore.Audio.Media.DATA)
            val podcast = col(MediaStore.Audio.Media.IS_PODCAST)
            val albumArtist = if (modern) col(MediaStore.Audio.Media.ALBUM_ARTIST) else -1
            val bitrate = if (modern) col(MediaStore.Audio.Media.BITRATE) else -1
            val genre = if (modern) col(MediaStore.Audio.Media.GENRE) else -1
            while (c.moveToNext()) {
                val path = c.getString(data) ?: ""
                var titleText = c.getString(title).orUnknown(path.substringAfterLast('/').substringBeforeLast('.'))
                var artistName = c.getString(artist).orUnknown("")
                // Sin etiquetas, Android usa el nombre del archivo: «Artista - Título»
                val dash = listOf(" - ", " – ", " — ").firstOrNull { it in titleText }
                if (artistName.isEmpty() && dash != null) {
                    artistName = titleText.substringBefore(dash).trim()
                    titleText = titleText.substringAfter(dash).trim()
                }
                if (artistName.isEmpty()) artistName = "Artista desconocido"
                out += Track(
                    id = c.getLong(id),
                    title = titleText,
                    artist = artistName,
                    album = c.getString(album).orUnknown("Álbum desconocido"),
                    albumId = c.getLong(albumId),
                    albumArtist = (if (albumArtist >= 0) c.getString(albumArtist) else null).orUnknown(artistName),
                    durationMs = c.getLong(duration),
                    trackNumber = c.getInt(track),
                    year = c.getInt(year),
                    mime = c.getString(mime) ?: "",
                    bitrate = if (bitrate >= 0) c.getInt(bitrate) else 0,
                    folder = path.substringBeforeLast('/', ""),
                    dateAdded = c.getLong(added),
                    path = path,
                    genre = (if (genre >= 0) c.getString(genre) else null).orUnknown("Sin género"),
                    isPodcast = podcast >= 0 && c.getInt(podcast) != 0,
                )
            }
        }
        return out
    }

    private fun group(everything: List<Track>, chosen: Set<String>?, profile: Profile, seasonsBy: String): LibraryData {
        val collator = Collator.getInstance(Locale.forLanguageTag("es")).apply { strength = Collator.PRIMARY }
        val allFolders = everything.groupBy { it.folder }
            .map { (path, list) -> MusicFolder(path, list.size, list.count { it.isPodcast }) }
            .sortedWith { a, b -> collator.compare(a.name, b.name) }
        // Mientras no se elijan: en música se ocultan las de audios de WhatsApp, grabaciones, llamadas y
        // podcasts; en Podcast solo se ven las de podcasts
        fun podcastFolder(f: MusicFolder) = f.podcasts > 0 || PODCAST_FOLDER.containsMatchIn(f.path)
        val hidden = chosen ?: if (profile.podcast) allFolders.filterNot(::podcastFolder).map { it.path }.toSet()
        else allFolders.filter { AUTO_HIDDEN.containsMatchIn(it.path) || (it.podcasts == it.count) }.map { it.path }.toSet()
        val tracks = if (hidden.isEmpty()) everything else everything.filter { it.folder !in hidden }
        val sorted = tracks.sortedWith { a, b -> collator.compare(a.title, b.title) }
        val albums = tracks.groupBy { it.albumId }.map { (id, list) ->
            val songs = list.sortedWith(compareBy<Track> { it.trackNumber }.thenBy { it.title })
            val first = songs.first()
            Album(id, first.album, first.albumArtist, songs.maxOf { it.year }, songs)
        }.sortedWith { a, b -> collator.compare(a.title, b.title) }
        val byAlbum = compareBy<Track> { it.album }.thenBy { it.trackNumber }
        fun groups(kind: GroupKind, key: (Track) -> String) = tracks.groupBy(key).map { (name, list) ->
            Group(kind, name, list.sortedWith(byAlbum))
        }
        val artists = groups(GroupKind.Artist) { it.artist }.sortedWith { a, b -> collator.compare(a.name, b.name) }
        val genres = groups(GroupKind.Genre) { it.genre }.sortedWith { a, b -> collator.compare(a.name, b.name) }
        val years = groups(GroupKind.Year) { if (it.year > 0) it.year.toString() else "Sin año" }
            .sortedByDescending { it.name.toIntOrNull() ?: 0 }
        val folders = groups(GroupKind.Folder) { it.folder }.sortedWith { a, b -> collator.compare(a.label, b.label) }
        val seasons = if (profile.podcast) seasonsOf(tracks, seasonsBy) else emptyList()
        return LibraryData(sorted, albums, artists, genres, years, folders, allFolders, hidden, loaded = true, profileId = profile.id, seasons = seasons)
    }
}

private val AUTO_HIDDEN = Regex(
    "(^|/)(whatsapp|telegram|recordings?|grabaciones|grabadora|callrecord|call|llamadas|voice ?recorder|voice notes)([ ._/-]|$)",
    RegexOption.IGNORE_CASE,
)

private val PODCAST_FOLDER = Regex("(^|/)podcasts?([ ._/-]|$)", RegexOption.IGNORE_CASE)

private fun String?.orUnknown(fallback: String): String =
    if (this.isNullOrBlank() || this == "<unknown>") fallback else this
