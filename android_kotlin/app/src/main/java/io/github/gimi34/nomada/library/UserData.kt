package io.github.gimi34.nomada.library

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.UUID
import java.util.concurrent.Executors
import java.util.concurrent.ScheduledFuture
import java.util.concurrent.TimeUnit

data class Playlist(val id: String, val name: String, val paths: List<String>) {
    val key: String get() = PLAYLIST_PREFIX + id
}

data class Play(val path: String, val at: Long)

/** Por dónde va un episodio (perfil Podcast). */
data class Episode(val position: Long, val duration: Long, val listened: Boolean) {
    /** De 0 a 1; 0 si no se empezó o ya se escuchó. */
    val progress: Float get() = if (listened || duration <= 0) 0f else (position.toFloat() / duration).coerceIn(0f, 1f)
    val started: Boolean get() = !listened && progress > 0.01f
}

const val LISTENED_AT = 0.95f       // pasado este punto cuenta como escuchado
const val MIN_RESUME_MS = 10_000L   // más cerca del principio, empieza desde cero
const val END_MARGIN_MS = 15_000L   // más cerca del final, también (ya casi terminó)
val SPEEDS = listOf(0.75f, 1f, 1.25f, 1.5f, 2f)

/** «1×», «1,25×»… */
fun speedLabel(speed: Float): String =
    (if (speed % 1f == 0f) speed.toInt().toString() else speed.toString().trimEnd('0').replace('.', ',')) + "×"

/** Lo que se elige en Ajustes. */
data class Settings(
    val theme: String = "orange",        // clave de THEMES, o "dynamic" (color de la carátula)
    val hiddenFolders: List<String>? = null,  // null: aún no se eligió (se ocultan WhatsApp, grabaciones…)
    val songOrder: String = "title",     // title, artist, album, added, duration
    val lyricsSize: String = "large",    // small, medium, large, xlarge
    val lyricsAlign: String = "center",  // left, center, right
    val lyricsAnchor: String = "center", // top, center, bottom: dónde queda la línea que suena
    val seasonsBy: String = "folder",    // Podcast: temporadas por carpeta («folder») o por el nombre («name»)
    val speed: Float = 1f,               // Podcast: velocidad
)

const val FAVORITES_KEY = "favorites"
const val PLAYLIST_PREFIX = "playlist:"
const val SMART_PREFIX = "smart:"

/** Playlists automáticas, como en la versión de escritorio: clave → (nombre, qué contiene). */
val SMART = linkedMapOf(
    "top" to ("Más escuchadas" to "Las 50 que más has escuchado."),
    "recent" to ("Agregadas recientemente" to "Las 50 últimas que llegaron al teléfono."),
    "never" to ("Nunca escuchadas" to "Las que todavía no has escuchado ni una vez."),
    "forgotten" to ("Olvidadas" to "Las que escuchaste varias veces y llevan más de 30 días sin sonar."),
)
private const val SMART_SIZE = 50
private const val FORGOTTEN_DAYS = 30
private const val FORGOTTEN_MIN_PLAYS = 2
private const val HISTORY_MAX = 5000

/**
 * Favoritas, playlists, historial, ajustes y episodios, guardados en un JSON en la carpeta del perfil
 * activo ([Profiles]); las favoritas son de todos los perfiles y van en el de Normal.
 * Las canciones se guardan por su ruta (el id de Android cambia si se vuelve a indexar).
 */
class UserData private constructor(private val context: Context) {
    companion object {
        @Volatile private var instance: UserData? = null
        fun get(context: Context): UserData = instance ?: synchronized(this) {
            instance ?: UserData(context.applicationContext).also { instance = it }
        }
    }

    private val base = File(context.filesDir, "nomada.json")
    @Volatile private var profileId = Profiles.NORMAL
    private var file = base
    private val writer = Executors.newSingleThreadScheduledExecutor()
    private var pendingSave: ScheduledFuture<*>? = null

    private val _favorites = MutableStateFlow<List<String>>(emptyList())
    private val _playlists = MutableStateFlow<List<Playlist>>(emptyList())
    private val _history = MutableStateFlow<List<Play>>(emptyList())  // la más reciente primero
    private val _settings = MutableStateFlow(Settings())
    val favorites: StateFlow<List<String>> = _favorites
    val playlists: StateFlow<List<Playlist>> = _playlists
    val history: StateFlow<List<Play>> = _history
    val settings: StateFlow<Settings> = _settings
    private val _episodes = MutableStateFlow<Map<String, Episode>>(emptyMap())
    val episodes: StateFlow<Map<String, Episode>> = _episodes

    init {
        Profiles.init(context)
        open(Profiles.active.value.id)
    }

    /** Pasa a los datos de otro perfil (lo pendiente del anterior se guarda antes en su archivo). */
    @Synchronized
    fun switchTo(id: String) {
        if (id == profileId) return
        pendingSave?.let { if (it.cancel(false)) save() }
        open(id)
    }

    private fun open(id: String) {
        profileId = id
        file = File(Profiles.dir(context, id), "nomada.json")
        _playlists.value = emptyList(); _history.value = emptyList(); _episodes.value = emptyMap()
        _settings.value = defaultSettings(id)
        read()
    }

    private fun defaultSettings(id: String) = Settings()

    // ---------------------------------------------------------------- episodios
    fun episode(path: String): Episode? = _episodes.value[path]

    /** Desde dónde seguir: 0 si nunca se empezó, si ya se escuchó o si estaba casi al final. */
    fun resumeAt(path: String): Long {
        val e = _episodes.value[path] ?: return 0
        if (e.listened || e.position < MIN_RESUME_MS || (e.duration > 0 && e.position > e.duration - END_MARGIN_MS)) return 0
        return e.position
    }

    /** Dónde va (lo llama el servicio mientras suena): pasado el 95 % queda como escuchado. */
    fun updateEpisode(path: String, position: Long, duration: Long) {
        if (path.isEmpty() || duration <= 0) return
        val listened = (_episodes.value[path]?.listened ?: false) || position >= duration * LISTENED_AT
        _episodes.value = _episodes.value + (path to Episode(position, duration, listened))
        saveSoon()
    }

    fun finishEpisode(path: String, duration: Long) {
        if (path.isEmpty()) return
        _episodes.value = _episodes.value + (path to Episode(0, duration, true))
        saveSoon()
    }

    /** Marcar a mano. Al marcarlo (o desmarcarlo) vuelve a empezar desde el principio. */
    fun setListened(path: String, listened: Boolean) {
        val duration = _episodes.value[path]?.duration ?: 0
        _episodes.value = _episodes.value + (path to Episode(0, duration, listened))
        save()
    }

    // ---------------------------------------------------------------- favoritas
    fun isFavorite(path: String) = path in _favorites.value

    /** Devuelve si quedó como favorita. */
    fun toggleFavorite(path: String): Boolean {
        val now = _favorites.value
        val added = path !in now
        _favorites.value = if (added) now + path else now - path
        save()
        return added
    }

    // ---------------------------------------------------------------- playlists
    fun createPlaylist(name: String): String {
        val p = Playlist(UUID.randomUUID().toString().take(12), name.trim().ifEmpty { "Nueva playlist" }, emptyList())
        _playlists.value = _playlists.value + p
        save()
        return p.key
    }

    fun renamePlaylist(key: String, name: String) = editPlaylist(key) { it.copy(name = name.trim().ifEmpty { it.name }) }

    fun deletePlaylist(key: String) {
        _playlists.value = _playlists.value.filterNot { it.key == key }
        save()
    }

    fun addToPlaylist(key: String, path: String) = editPlaylist(key) {
        if (path in it.paths) it else it.copy(paths = it.paths + path)
    }

    fun removeFromPlaylist(key: String, path: String) = editPlaylist(key) { it.copy(paths = it.paths - path) }

    fun moveInPlaylist(key: String, path: String, delta: Int) = editPlaylist(key) {
        val list = it.paths.toMutableList()
        val from = list.indexOf(path)
        val to = (from + delta).coerceIn(0, list.lastIndex)
        if (from < 0 || from == to) it else it.copy(paths = list.apply { add(to, removeAt(from)) })
    }

    fun playlist(key: String): Playlist? = _playlists.value.firstOrNull { it.key == key }

    private fun editPlaylist(key: String, change: (Playlist) -> Playlist) {
        _playlists.value = _playlists.value.map { if (it.key == key) change(it) else it }
        save()
    }

    /** Rutas de cualquier playlist: favoritas, automáticas o del usuario. */
    fun paths(key: String, library: LibraryData): List<String> = when {
        key == FAVORITES_KEY -> _favorites.value.asReversed()  // la última que se marcó, arriba
        key.startsWith(SMART_PREFIX) -> smartPaths(key.removePrefix(SMART_PREFIX), library)
        else -> playlist(key)?.paths ?: emptyList()
    }

    fun playlistName(key: String): String = when {
        key == FAVORITES_KEY -> "Favoritas"
        key.startsWith(SMART_PREFIX) -> SMART[key.removePrefix(SMART_PREFIX)]?.first ?: ""
        else -> playlist(key)?.name ?: ""
    }

    private fun smartPaths(id: String, library: LibraryData): List<String> {
        val tracks = library.tracks
        if (id == "recent") return tracks.sortedByDescending { it.dateAdded }.take(SMART_SIZE).map { it.path }
        val counts = playCounts()
        if (id == "never") return tracks.filter { it.path !in counts }.map { it.path }
        val heard = tracks.filter { it.path in counts }
        if (id == "top") {
            return heard.sortedWith(compareByDescending<Track> { counts[it.path]!!.first }
                .thenByDescending { counts[it.path]!!.second }).take(SMART_SIZE).map { it.path }
        }
        val limit = System.currentTimeMillis() - FORGOTTEN_DAYS * 86_400_000L
        return heard.filter { counts[it.path]!!.first >= FORGOTTEN_MIN_PLAYS && counts[it.path]!!.second < limit }
            .sortedByDescending { counts[it.path]!!.first }.take(SMART_SIZE).map { it.path }
    }

    /** ruta → (veces, última vez). */
    fun playCounts(): Map<String, Pair<Int, Long>> {
        val out = HashMap<String, Pair<Int, Long>>()
        for (p in _history.value) {
            val old = out[p.path]
            out[p.path] = if (old == null) 1 to p.at else (old.first + 1) to maxOf(old.second, p.at)
        }
        return out
    }

    // ---------------------------------------------------------------- historial
    fun recordPlay(path: String) {
        _history.value = (listOf(Play(path, System.currentTimeMillis())) + _history.value).take(HISTORY_MAX)
        save()
    }

    fun clearHistory() {
        _history.value = emptyList()
        save()
    }

    // ------------------------------------------------------------------ ajustes
    fun updateSettings(change: (Settings) -> Settings) {
        _settings.value = change(_settings.value)
        save()
    }

    // ----------------------------------------------------------------- archivo
    private fun read() {
        _favorites.value = runCatching { JSONObject(base.readText()) }.getOrNull()
            ?.optJSONArray("favorites")?.strings() ?: emptyList()
        val json = runCatching { JSONObject(file.readText()) }.getOrNull() ?: return
        _playlists.value = json.optJSONArray("playlists")?.let { arr ->
            (0 until arr.length()).mapNotNull { i ->
                val o = arr.optJSONObject(i) ?: return@mapNotNull null
                Playlist(o.optString("id"), o.optString("name"), o.optJSONArray("paths")?.strings() ?: emptyList())
            }
        } ?: emptyList()
        _history.value = json.optJSONArray("history")?.let { arr ->
            (0 until arr.length()).mapNotNull { i ->
                val o = arr.optJSONObject(i) ?: return@mapNotNull null
                Play(o.optString("p"), o.optLong("t"))
            }
        } ?: emptyList()
        json.optJSONObject("settings")?.let { _settings.value = settingsFrom(it) }
        _episodes.value = json.optJSONObject("episodes")?.let { o ->
            o.keys().asSequence().mapNotNull { path ->
                val a = o.optJSONArray(path) ?: return@mapNotNull null
                path to Episode(a.optLong(0), a.optLong(1), a.optBoolean(2))
            }.toMap()
        } ?: emptyMap()
    }

    /** Guarda dentro de unos segundos (el progreso de los episodios cambia a menudo). */
    @Synchronized
    private fun saveSoon() {
        if (pendingSave?.isDone == false) return
        pendingSave = writer.schedule({ synchronized(this) { pendingSave = null }; save() }, 5, TimeUnit.SECONDS)
    }

    private fun save() {
        val target = file
        val favorites = _favorites.value
        val playlists = _playlists.value
        val history = _history.value
        val settings = _settings.value
        val episodes = _episodes.value
        writer.execute {
            val json = JSONObject()
                .put("playlists", JSONArray(playlists.map {
                    JSONObject().put("id", it.id).put("name", it.name).put("paths", JSONArray(it.paths))
                }))
                .put("history", JSONArray(history.map { JSONObject().put("p", it.path).put("t", it.at) }))
                .put("settings", settingsJson(settings))
                .put("episodes", JSONObject().apply {
                    for ((path, e) in episodes) put(path, JSONArray().put(e.position).put(e.duration).put(e.listened))
                })
            runCatching { writeProfileJson(target, json, base, mapOf("favorites" to JSONArray(favorites))) }
        }
    }

    // ------------------------------------------------------- ajustes de un perfil
    /** Los ajustes de un perfil (sin sus carpetas), para duplicarlo o exportarlo. */
    @Synchronized
    fun profileSettings(id: String): JSONObject {
        val json = if (id == profileId) settingsJson(_settings.value)
        else runCatching { JSONObject(File(Profiles.dir(context, id), "nomada.json").readText()).optJSONObject("settings") }.getOrNull() ?: JSONObject()
        json.remove("hiddenFolders")
        return json
    }

    /** Cambia los ajustes de un perfil (null: los de fábrica). Sus carpetas, playlists e historial se quedan. */
    @Synchronized
    fun setProfileSettings(id: String, json: JSONObject?) {
        if (id == profileId) {
            _settings.value = settingsFrom(json ?: JSONObject()).copy(hiddenFolders = _settings.value.hiddenFolders)
            save()
            return
        }
        val target = File(Profiles.dir(context, id), "nomada.json")
        writer.execute {
            val data = runCatching { JSONObject(target.readText()) }.getOrDefault(JSONObject())
            val hidden = data.optJSONObject("settings")?.optJSONArray("hiddenFolders")
            data.put("settings", settingsJson(settingsFrom(json ?: JSONObject())).put("hiddenFolders", hidden))
            runCatching { writeProfileJson(target, data, base, emptyMap()) }
        }
    }
}

private fun settingsFrom(s: JSONObject) = Settings(
    theme = s.optString("theme", "orange"),
    hiddenFolders = s.optJSONArray("hiddenFolders")?.strings(),
    songOrder = s.optString("songOrder", "title"),
    lyricsSize = s.optString("lyricsSize", "large"),
    lyricsAlign = s.optString("lyricsAlign", "center"),
    lyricsAnchor = s.optString("lyricsAnchor", "center"),
    seasonsBy = s.optString("seasonsBy", "folder"),
    speed = s.optDouble("speed", 1.0).toFloat().takeIf { it in SPEEDS } ?: 1f,
)

private fun settingsJson(settings: Settings): JSONObject = JSONObject()
    .put("theme", settings.theme)
    .put("hiddenFolders", settings.hiddenFolders?.let { JSONArray(it) })
    .put("songOrder", settings.songOrder)
    .put("lyricsSize", settings.lyricsSize)
    .put("lyricsAlign", settings.lyricsAlign)
    .put("lyricsAnchor", settings.lyricsAnchor)
    .put("seasonsBy", settings.seasonsBy)
    .put("speed", settings.speed.toDouble())

private fun JSONArray.strings(): List<String> = (0 until length()).map { optString(it) }
