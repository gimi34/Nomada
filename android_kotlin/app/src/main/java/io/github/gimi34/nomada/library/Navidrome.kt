package io.github.gimi34.nomada.library

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.security.MessageDigest
import java.security.SecureRandom
import java.time.OffsetDateTime
import java.util.Collections

/**
 * Navidrome (o cualquier servidor con la API de Subsonic), como navidrome.py: sus canciones entran en la
 * biblioteca del perfil y suenan por streaming, sin descargarlas.
 *
 * Cada canción del servidor tiene su «ruta», `navidrome:<álbum>/<canción>` (los id del servidor), que hace
 * de clave igual que la de un archivo: favoritas, playlists, cola, historial y estadísticas funcionan sin
 * cambios. Todas van en la carpeta «Navidrome», que se puede ocultar como cualquier otra.
 *
 * Cada perfil tiene su servidor (o ninguno), en `navidrome.json` de su carpeta. La contraseña no se guarda:
 * solo el token de la API (md5 de contraseña + sal). Ahí van también las canciones conocidas, para mostrar
 * la lista al abrir sin esperar a la red; luego se sincroniza en segundo plano.
 */
object Navidrome {
    const val PREFIX = "navidrome:"
    const val FOLDER = "Navidrome"
    private const val API_VERSION = "1.16.1"
    private const val CLIENT = "Nomada"
    private const val TIMEOUT_MS = 20_000
    private const val PAGE = 500
    private val KEEP = listOf(
        "id", "albumId", "title", "artist", "album", "displayAlbumArtist", "year", "track", "discNumber",
        "duration", "coverArt", "suffix", "bitRate", "samplingRate", "bitDepth", "channelCount", "size",
        "replayGain", "created", "path", "genre",
    )
    private val MIMES = mapOf(
        "mp3" to "audio/mpeg", "flac" to "audio/flac", "ogg" to "audio/ogg", "oga" to "audio/ogg",
        "opus" to "audio/opus", "m4a" to "audio/mp4", "mp4" to "audio/mp4", "aac" to "audio/aac",
        "wav" to "audio/wav", "alac" to "audio/alac",
    )

    data class Server(val url: String, val user: String, val salt: String, val token: String)

    data class State(val server: Server? = null, val busy: Boolean = false, val error: String = "", val count: Int = 0)

    class NavidromeException(message: String) : Exception(message)

    private val _state = MutableStateFlow(State())
    val state: StateFlow<State> = _state
    private val _songs = MutableStateFlow<List<Track>>(emptyList())
    /** Las canciones del servidor del perfil activo. */
    val songs: StateFlow<List<Track>> = _songs
    @Volatile private var raw: List<JSONObject> = emptyList()
    @Volatile private var byId: Map<Long, JSONObject> = emptyMap()
    @Volatile private var profileId = ""
    @Volatile private var generation = 0  // sube al cambiar de perfil o de servidor: lo que siga en marcha se descarta
    private val noCover = Collections.synchronizedSet(HashSet<String>())

    // ---------------------------------------------------------------- perfil
    /** El servidor del perfil y las canciones que ya se conocían (sin red). */
    @Synchronized
    fun switchTo(context: Context, id: String) {
        if (id == profileId) return
        profileId = id
        generation++
        val json = runCatching { JSONObject(file(context, id).readText()) }.getOrNull()
        val server = json?.optJSONObject("server")?.let(::serverOf)
        val songs = if (server != null) json.optJSONArray("songs")?.objects() ?: emptyList() else emptyList()
        publish(server, songs)
        _state.value = State(server, count = songs.size)
    }

    fun init(context: Context) {
        Profiles.init(context)
        if (profileId.isEmpty()) switchTo(context, Profiles.active.value.id)
    }

    private fun file(context: Context, id: String) = File(Profiles.dir(context, id), "navidrome.json")

    private fun serverOf(o: JSONObject): Server? {
        val s = Server(o.optString("url"), o.optString("user"), o.optString("salt"), o.optString("token"))
        return s.takeIf { it.url.isNotEmpty() && it.user.isNotEmpty() && it.salt.isNotEmpty() && it.token.isNotEmpty() }
    }

    private fun publish(server: Server?, songs: List<JSONObject>) {
        raw = songs
        val tracks = if (server == null) emptyList() else songs.mapNotNull { trackOf(server, it) }
        byId = if (server == null) emptyMap() else songs.associateBy { idOf(it.optString("id")) }
        _songs.value = tracks
    }

    private fun save(context: Context, server: Server?, songs: List<JSONObject>) {
        val f = file(context, profileId)
        if (server == null) { f.delete(); return }
        val json = JSONObject()
            .put("server", JSONObject().put("url", server.url).put("user", server.user).put("salt", server.salt).put("token", server.token))
            .put("songs", JSONArray(songs))
        runCatching {
            val tmp = File(f.parentFile, f.name + ".tmp")
            tmp.writeText(json.toString())
            if (!tmp.renameTo(f)) { f.delete(); tmp.renameTo(f) }
        }
    }

    // ---------------------------------------------------------------- acciones
    /** Conecta con un servidor (o con otra cuenta) y trae sus canciones. */
    suspend fun connect(context: Context, url: String, user: String, password: String) {
        if (normalizeUrl(url).isEmpty() || user.isBlank() || password.isEmpty()) {
            _state.value = _state.value.copy(error = "Escribe la dirección del servidor, el usuario y la contraseña.")
            return
        }
        run(context, makeServer(url, user, password))
    }

    /** Vuelve a pedir la lista al servidor del perfil (entran las nuevas, salen las que ya no están). */
    suspend fun sync(context: Context) {
        val s = _state.value
        if (s.server != null && !s.busy) run(context, s.server)
    }

    private suspend fun run(context: Context, server: Server) {
        val gen = ++generation
        _state.value = _state.value.copy(busy = true, error = "")
        val result = withContext(Dispatchers.IO) {
            runCatching { call(server, "ping"); fetchSongs(server) }
        }
        if (gen != generation) return
        result.onSuccess { songs ->
            noCover.clear()
            publish(server, songs)
            withContext(Dispatchers.IO) { save(context, server, songs) }
            _state.value = State(server, count = songs.size)
            Library.get(context).setRemote(_songs.value)
        }.onFailure { e ->
            val message = (e as? NavidromeException)?.message ?: "Error inesperado: ${e.message}"
            _state.value = _state.value.copy(busy = false, error = message)
        }
    }

    /** Quita el servidor del perfil: sus canciones salen de la lista (en el servidor no se toca nada). */
    suspend fun forget(context: Context) {
        generation++
        publish(null, emptyList())
        withContext(Dispatchers.IO) { save(context, null, emptyList()) }
        _state.value = State()
        Library.get(context).setRemote(emptyList())
    }

    // ---------------------------------------------------------------- API
    /** «192.168.1.10:4533/app/#/album» → «http://192.168.1.10:4533». */
    fun normalizeUrl(text: String): String {
        var t = text.trim()
        if (t.isEmpty()) return ""
        if ("://" !in t) t = "http://$t"
        val uri = Uri.parse(t)
        val host = uri.encodedAuthority ?: return ""
        val path = (uri.encodedPath ?: "").replace(Regex("/(app|rest)(/.*)?$"), "").trimEnd('/')
        return "${uri.scheme}://$host$path"
    }

    private fun makeServer(url: String, user: String, password: String): Server {
        val salt = ByteArray(8).also { SecureRandom().nextBytes(it) }.joinToString("") { "%02x".format(it) }
        return Server(normalizeUrl(url), user.trim(), salt, md5(password + salt))
    }

    private fun md5(text: String) =
        MessageDigest.getInstance("MD5").digest(text.toByteArray()).joinToString("") { "%02x".format(it) }

    fun apiUrl(server: Server, method: String, vararg params: Pair<String, Any>): String {
        val query = listOf("u" to server.user, "t" to server.token, "s" to server.salt, "v" to API_VERSION, "c" to CLIENT, "f" to "json") +
            params.map { it.first to it.second.toString() }
        return "${server.url}/rest/$method?" + query.joinToString("&") { (k, v) -> "$k=${URLEncoder.encode(v, "UTF-8")}" }
    }

    private fun call(server: Server, method: String, vararg params: Pair<String, Any>): JSONObject {
        val text = try {
            val c = URL(apiUrl(server, method, *params)).openConnection() as HttpURLConnection
            c.connectTimeout = TIMEOUT_MS; c.readTimeout = TIMEOUT_MS
            try {
                if (c.responseCode !in 200..299) throw NavidromeException("El servidor respondió con un error (${c.responseCode}). ¿Es la dirección de Navidrome?")
                c.inputStream.bufferedReader().use { it.readText() }
            } finally { c.disconnect() }
        } catch (e: NavidromeException) {
            throw e
        } catch (e: IOException) {
            throw NavidromeException("No se pudo conectar con el servidor. Revisa la dirección y que esté encendido.")
        } catch (e: IllegalArgumentException) {
            throw NavidromeException("Esa dirección no es válida.")
        }
        val response = runCatching { JSONObject(text).optJSONObject("subsonic-response") }.getOrNull()
            ?: throw NavidromeException("Esa dirección no es de un servidor Navidrome.")
        if (response.optString("status") != "ok") {
            val error = response.optJSONObject("error")
            if (error?.optInt("code") == 40) throw NavidromeException("Usuario o contraseña incorrectos.")
            throw NavidromeException("El servidor no aceptó la petición: ${error?.optString("message")?.ifEmpty { null } ?: "error desconocido"}.")
        }
        return response
    }

    private fun keep(song: JSONObject): JSONObject {
        val o = JSONObject()
        for (k in KEEP) if (song.has(k)) o.put(k, song.get(k))
        return o
    }

    private fun fetchSongs(server: Server): List<JSONObject> {
        val songs = ArrayList<JSONObject>()
        var offset = 0
        while (true) {
            // Navidrome devuelve todo con la búsqueda vacía (lo usan los clientes que sincronizan)
            val page = call(server, "search3", "query" to "\"\"", "songCount" to PAGE, "songOffset" to offset, "artistCount" to 0, "albumCount" to 0)
                .optJSONObject("searchResult3")?.optJSONArray("song")?.objects() ?: emptyList()
            songs += page.filter { !it.optBoolean("isVideo") }.map(::keep)
            if (page.size < PAGE) break
            offset += PAGE
        }
        return songs.ifEmpty { songsByAlbum(server) }
    }

    /** Servidores que no aceptan la búsqueda vacía: álbum por álbum. */
    private fun songsByAlbum(server: Server): List<JSONObject> {
        val songs = ArrayList<JSONObject>()
        var offset = 0
        while (true) {
            val albums = call(server, "getAlbumList2", "type" to "alphabeticalByName", "size" to PAGE, "offset" to offset)
                .optJSONObject("albumList2")?.optJSONArray("album")?.objects() ?: emptyList()
            for (album in albums) {
                songs += (call(server, "getAlbum", "id" to album.optString("id")).optJSONObject("album")?.optJSONArray("song")?.objects()
                    ?: emptyList()).map(::keep)
            }
            if (albums.size < PAGE) break
            offset += PAGE
        }
        return songs
    }

    // ---------------------------------------------------------------- canciones
    /** Id negativo (los de Android son positivos), estable para la misma canción del servidor. */
    fun idOf(key: String): Long {
        val d = MessageDigest.getInstance("SHA-1").digest(key.toByteArray())
        var v = 0L
        for (i in 0 until 8) v = (v shl 8) or (d[i].toLong() and 0xff)
        return -((v and Long.MAX_VALUE) % 4_000_000_000_000_000_000L) - 1
    }

    fun isRemote(id: Long) = id < 0

    private fun trackOf(server: Server, s: JSONObject): Track? {
        val id = s.optString("id").ifEmpty { return null }
        val albumKey = s.optString("albumId").ifEmpty { "_" }
        val suffix = s.optString("suffix").lowercase()
        val artist = s.optString("artist").ifEmpty { "Artista desconocido" }
        val title = s.optString("title").ifEmpty {
            s.optString("path").substringAfterLast('/').substringBeforeLast('.').ifEmpty { id }
        }
        val created = runCatching { OffsetDateTime.parse(s.optString("created")).toEpochSecond() }.getOrDefault(0L)
        return Track(
            id = idOf(id),
            title = title,
            artist = artist,
            album = s.optString("album").ifEmpty { "Álbum desconocido" },
            albumId = idOf("album:$albumKey"),
            albumArtist = s.optString("displayAlbumArtist").ifEmpty { artist },
            durationMs = s.optLong("duration") * 1000,
            trackNumber = s.optInt("discNumber") * 1000 + s.optInt("track"),
            year = s.optInt("year"),
            mime = MIMES[suffix] ?: "audio/$suffix",
            bitrate = s.optInt("bitRate") * 1000,
            folder = FOLDER,
            dateAdded = created,
            path = "$PREFIX$albumKey/$id",
            genre = s.optString("genre").ifEmpty { "Sin género" },
            stream = apiUrl(server, "stream", "id" to id, "format" to "raw"),  // el original, sin recodificar
        )
    }

    /** Carátula del servidor (guardada en disco tras pedirla la primera vez). Bloquea. */
    fun cover(context: Context, trackId: Long, px: Int): Bitmap? {
        val server = _state.value.server ?: return null
        val coverArt = byId[trackId]?.optString("coverArt")?.ifEmpty { null } ?: return null
        val key = md5("${server.url}|$coverArt|$px")
        val f = File(context.cacheDir, "navidrome-portadas/$key")
        if (f.exists()) return BitmapFactory.decodeFile(f.path)
        if (key in noCover) return null
        val bytes = runCatching {
            val c = URL(apiUrl(server, "getCoverArt", "id" to coverArt, "size" to px)).openConnection() as HttpURLConnection
            c.connectTimeout = 6000; c.readTimeout = 6000
            try {
                if (c.contentType?.startsWith("image/") != true) null  // un error llega como JSON
                else c.inputStream.use { it.readBytes() }
            } finally { c.disconnect() }
        }.getOrNull()
        val bitmap = bytes?.let { BitmapFactory.decodeByteArray(it, 0, it.size) }
        if (bitmap == null) { noCover += key; return null }
        runCatching {
            f.parentFile?.mkdirs()
            val tmp = File(f.parentFile, "$key.${System.nanoTime()}.tmp")
            tmp.writeBytes(bytes)
            tmp.renameTo(f)
        }
        return bitmap
    }

    /** La letra que tiene el servidor (de las etiquetas o de un .lrc junto al archivo), o null. Bloquea. */
    fun lyrics(track: Track): Lyrics? {
        val server = _state.value.server ?: return null
        val id = track.path.substringAfterLast('/')
        val found = runCatching {
            call(server, "getLyricsBySongId", "id" to id).optJSONObject("lyricsList")?.optJSONArray("structuredLyrics")?.objects()
        }.getOrNull()?.takeIf { it.isNotEmpty() } ?: return null
        val best = found.firstOrNull { it.optBoolean("synced") } ?: found.first()
        val lines = best.optJSONArray("line")?.objects() ?: return null
        return if (best.optBoolean("synced")) {
            val offset = best.optLong("offset")
            Lyrics(lines.map { LyricLine(maxOf(0, it.optLong("start") - offset), it.optString("value").trim()) }.sortedBy { it.timeMs }, true)
        } else Lyrics(lines.map { LyricLine(-1, it.optString("value").trimEnd()) }, false)
    }

    private fun JSONArray.objects(): List<JSONObject> = (0 until length()).mapNotNull { optJSONObject(it) }
}
