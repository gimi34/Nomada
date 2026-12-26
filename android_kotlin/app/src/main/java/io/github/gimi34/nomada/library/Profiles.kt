package io.github.gimi34.nomada.library

import android.content.Context
import android.os.Build
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.UUID

enum class ProfileType { Music, Podcast }

data class Profile(val id: String, val name: String, val type: ProfileType) {
    val podcast: Boolean get() = type == ProfileType.Podcast
    val builtin: Boolean get() = id == Profiles.NORMAL || id == Profiles.PODCAST
    val typeName: String get() = if (podcast) "Podcast" else "Música"
    val detail: String get() = if (podcast) "Episodios, temporadas y velocidad" else "Canciones, álbumes y letras"
}

/**
 * Perfiles, como en la versión de escritorio: Normal (música) y Podcast de fábrica (se pueden renombrar y
 * restaurar, no borrar) y los que cree el usuario («p-…», de tipo Música o Podcast). Cada uno tiene su
 * biblioteca (carpetas y servidor), su cola, sus playlists, su historial y sus ajustes (también los de
 * sonido); las favoritas y los presets del paramétrico son de todos.
 *
 * Normal guarda sus cosas donde siempre (la carpeta de la app); los demás, en `perfiles/<id>/`.
 * La lista (nombre y tipo de cada uno) va en las preferencias «perfiles».
 */
object Profiles {
    const val NORMAL = "normal"
    const val PODCAST = "podcast"
    const val NAME_MAX = 40
    private val BUILTIN = listOf(
        Profile(NORMAL, "Normal", ProfileType.Music),
        Profile(PODCAST, "Podcast", ProfileType.Podcast),
    )

    private val _items = MutableStateFlow(BUILTIN)
    /** Todos, en orden: los de fábrica primero. */
    val items: StateFlow<List<Profile>> = _items
    private val _active = MutableStateFlow(BUILTIN.first())
    /** El perfil activo. La pantalla, el servicio y los almacenes lo siguen. */
    val active: StateFlow<Profile> = _active
    private val _default = MutableStateFlow("")
    /** El que se abre al iniciar; "" = el último que se usó. */
    val defaultProfile: StateFlow<String> = _default
    @Volatile private var loaded = false

    fun of(id: String): Profile = _items.value.firstOrNull { it.id == id } ?: _items.value.first()
    fun exists(id: String) = _items.value.any { it.id == id }

    /** Lee la lista y cuál abrir (una vez; lo llaman los almacenes al crearse). */
    fun init(context: Context) {
        if (loaded) return
        synchronized(this) {
            if (loaded) return
            val prefs = prefs(context)
            val stored = runCatching { JSONArray(prefs.getString("list", "[]")) }.getOrDefault(JSONArray())
            val saved = (0 until stored.length()).mapNotNull { i ->
                val o = stored.optJSONObject(i) ?: return@mapNotNull null
                val id = o.optString("id").ifEmpty { return@mapNotNull null }
                Profile(id, cleanName(o.optString("name")).ifEmpty { "Perfil" }, if (o.optString("type") == "podcast") ProfileType.Podcast else ProfileType.Music)
            }
            _items.value = BUILTIN.map { b -> saved.firstOrNull { it.id == b.id }?.copy(type = b.type) ?: b } +
                saved.filter { s -> BUILTIN.none { it.id == s.id } }
            _default.value = prefs.getString("default", "")?.takeIf { exists(it) } ?: ""
            val start = _default.value.ifEmpty { prefs.getString("active", NORMAL) ?: NORMAL }
            _active.value = of(start)
            loaded = true
        }
    }

    fun switchTo(context: Context, id: String) {
        init(context)
        val profile = of(id)
        if (profile.id == _active.value.id) return
        prefs(context).edit().putString("active", profile.id).apply()
        _active.value = profile
    }

    // ----------------------------------------------------------------- gestión
    fun cleanName(name: String) = name.replace(Regex("\\s+"), " ").trim().take(NAME_MAX)

    fun nameTaken(name: String, except: String = "") =
        _items.value.any { it.id != except && it.name.equals(cleanName(name), ignoreCase = true) }

    /** «Música (copia)», «Música (copia 2)»… el primero libre. */
    fun freeName(name: String, suffix: String): String {
        val base = cleanName(name).take(NAME_MAX - suffix.length - 6)
        var candidate = "$base ($suffix)"
        var n = 2
        while (nameTaken(candidate)) candidate = "$base ($suffix ${n++})"
        return candidate
    }

    fun create(context: Context, name: String, type: ProfileType): Profile {
        init(context)
        val profile = Profile("p-" + UUID.randomUUID().toString().take(8), cleanName(name), type)
        store(context, _items.value + profile)
        return profile
    }

    fun rename(context: Context, id: String, name: String): Boolean {
        val clean = cleanName(name)
        if (!exists(id) || clean.isEmpty() || nameTaken(clean, id)) return false
        store(context, _items.value.map { if (it.id == id) it.copy(name = clean) else it })
        return true
    }

    /** Quita un perfil propio de la lista y borra sus archivos (el que estaba en uso ya se cambió antes). */
    fun remove(context: Context, id: String) {
        val profile = _items.value.firstOrNull { it.id == id } ?: return
        if (profile.builtin || id == _active.value.id) return
        store(context, _items.value - profile)
        if (_default.value == id) setDefault(context, "")
        File(context.filesDir, "perfiles/$id").deleteRecursively()
        if (Build.VERSION.SDK_INT >= 24) context.deleteSharedPreferences(playbackPrefs(id))
    }

    /** El nombre de fábrica (si está libre), al restaurar los valores. */
    fun restoreName(context: Context, id: String) {
        val original = BUILTIN.firstOrNull { it.id == id } ?: return
        if (!nameTaken(original.name, id)) rename(context, id, original.name)
    }

    fun setDefault(context: Context, id: String) {
        val value = id.takeIf { exists(it) } ?: ""
        prefs(context).edit().putString("default", value).apply()
        _default.value = value
    }

    private fun store(context: Context, list: List<Profile>) {
        val json = JSONArray(list.map {
            JSONObject().put("id", it.id).put("name", it.name).put("type", if (it.podcast) "podcast" else "music")
        })
        prefs(context).edit().putString("list", json.toString()).apply()
        _items.value = list
        list.firstOrNull { it.id == _active.value.id }?.let { _active.value = it }
    }

    /** Carpeta de los archivos de ese perfil. */
    fun dir(context: Context, id: String): File =
        if (id == NORMAL) context.filesDir else File(context.filesDir, "perfiles/$id").apply { mkdirs() }

    /** Nombre de las preferencias con la cola guardada de ese perfil. */
    fun playbackPrefs(id: String) = if (id == NORMAL) "playback" else "playback-$id"

    private fun prefs(context: Context) = context.getSharedPreferences("perfiles", Context.MODE_PRIVATE)
}

/**
 * Escribe `file` sin dejarlo nunca a medias. Con `shared` (lo que es de todos los perfiles) y un perfil
 * que no es Normal, esas claves van además al archivo de Normal, sin tocar el resto.
 */
internal fun writeProfileJson(file: File, json: org.json.JSONObject, base: File, shared: Map<String, Any?>) {
    fun atomic(target: File, text: String) {
        target.parentFile?.mkdirs()
        val tmp = File(target.parentFile, target.name + ".tmp")
        tmp.writeText(text)
        if (!tmp.renameTo(target)) { target.delete(); tmp.renameTo(target) }
    }
    if (file == base) {
        shared.forEach { (k, v) -> json.put(k, v) }
        atomic(file, json.toString())
        return
    }
    atomic(file, json.toString())
    if (shared.isEmpty()) return
    val baseJson = runCatching { org.json.JSONObject(base.readText()) }.getOrDefault(org.json.JSONObject())
    shared.forEach { (k, v) -> baseJson.put(k, v) }
    atomic(base, baseJson.toString())
}
