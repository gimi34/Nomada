package io.github.gimi34.nomada.library

import android.content.Context
import io.github.gimi34.nomada.audio.SoundStore
import org.json.JSONObject

/**
 * Cambia de perfil: datos, ajustes de sonido y carpetas de la biblioteca del nuevo, y por último el
 * perfil activo (el servicio lo sigue: guarda la cola del anterior y deja lista la del nuevo).
 */
suspend fun switchProfile(context: Context, id: String) {
    val profile = Profiles.of(id)
    if (profile.id == Profiles.active.value.id) return
    val user = UserData.get(context)
    user.switchTo(profile.id)
    SoundStore.get(context).switchTo(profile.id)
    Navidrome.switchTo(context, profile.id)
    val settings = user.settings.value
    Library.get(context).setProfile(profile, settings.hiddenFolders?.toSet(), settings.seasonsBy)
    Profiles.switchTo(context, profile.id)
}

/** Ajustes de un perfil (los de la app y los de sonido): lo que se duplica, se exporta y se importa. */
class ProfileSettings(val app: JSONObject?, val sound: JSONObject?)

/** Un perfil leído de un archivo, aún sin crear. */
class ImportedProfile(val name: String, val type: ProfileType, val settings: ProfileSettings)

/** Gestión de perfiles, como en Configuración › Perfiles de la versión de escritorio. */
object ProfileManager {
    private const val FORMAT = "nomada-perfil"
    private const val VERSION = 1

    fun settingsOf(context: Context, id: String) =
        ProfileSettings(UserData.get(context).profileSettings(id), SoundStore.get(context).profileSound(id))

    /** Crea un perfil (desde cero si `settings` es null) y devuelve su id. */
    fun create(context: Context, name: String, type: ProfileType, settings: ProfileSettings? = null): String {
        val profile = Profiles.create(context, name, type)
        if (settings != null) {
            UserData.get(context).setProfileSettings(profile.id, settings.app)
            SoundStore.get(context).setProfileSound(profile.id, settings.sound)
        }
        return profile.id
    }

    /** Ajustes a los de fábrica; se quedan el nombre (salvo en los de fábrica), el tipo y la biblioteca. */
    suspend fun restore(context: Context, id: String) {
        val user = UserData.get(context)
        user.setProfileSettings(id, null)
        SoundStore.get(context).setProfileSound(id, null)
        Profiles.restoreName(context, id)
        if (id == Profiles.active.value.id) Library.get(context).setSeasonsBy(user.settings.value.seasonsBy)
    }

    /** Borra un perfil propio con su lista, playlists, historial y ajustes (las canciones no se tocan). */
    suspend fun remove(context: Context, id: String) {
        if (id == Profiles.active.value.id) switchProfile(context, Profiles.NORMAL)
        Profiles.remove(context, id)
    }

    /** Nombre, tipo y ajustes en JSON (sin carpetas ni cola: no servirían en otro teléfono). */
    fun export(context: Context, id: String): String {
        val profile = Profiles.of(id)
        val s = settingsOf(context, id)
        return JSONObject()
            .put("format", FORMAT).put("version", VERSION)
            .put("name", profile.name).put("type", if (profile.podcast) "podcast" else "music")
            .put("settings", s.app).put("sound", s.sound)
            .toString(2)
    }

    /** Lee un perfil exportado; el texto de error si no se puede. */
    fun read(text: String?): Result<ImportedProfile> {
        val data = runCatching { JSONObject(text ?: "") }.getOrNull()
            ?: return Result.failure(IllegalArgumentException("El archivo no es un JSON válido."))
        if (data.optString("format") != FORMAT) return Result.failure(IllegalArgumentException("El archivo no es un perfil de Nómada."))
        if (data.optInt("version", Int.MAX_VALUE) > VERSION) return Result.failure(IllegalArgumentException("El perfil es de una versión más nueva de Nómada."))
        val type = when (data.optString("type")) {
            "music" -> ProfileType.Music
            "podcast" -> ProfileType.Podcast
            else -> return Result.failure(IllegalArgumentException("El tipo del perfil no es válido."))
        }
        val name = Profiles.cleanName(data.optString("name")).ifEmpty { "Perfil importado" }
        return Result.success(ImportedProfile(name, type, ProfileSettings(data.optJSONObject("settings"), data.optJSONObject("sound"))))
    }
}
