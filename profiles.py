"""Perfiles: cada uno tiene su biblioteca y sus ajustes.

Lo de un perfil se guarda en `QSettings` dentro del grupo `profiles/<id>/`; lo común a todos
(volumen, dispositivo de salida y favoritas) sigue fuera. Las estadísticas y las playlists también
son de cada perfil, pero se guardan aparte (ver stats.py y playlists.py).
Los dos de fábrica, Normal y Podcast, se pueden renombrar y restaurar, pero no borrar.
Los demás («p-…») se crean desde cero, duplicando otro o importando un archivo JSON.
"""
import json
import math
import os
import uuid

from PySide6.QtCore import QObject, QSettings, QUrl, Property, Signal, Slot

NORMAL, PODCAST = "normal", "podcast"
MUSIC_TYPE, PODCAST_TYPE = "music", "podcast"
TYPES = (MUSIC_TYPE, PODCAST_TYPE)
BUILTIN = {NORMAL: ("Normal", MUSIC_TYPE), PODCAST: ("Podcast", PODCAST_TYPE)}
NAME_MAX = 40

# Biblioteca y lo que estaba sonando: no se exporta, ni se duplica, ni se restaura
LIBRARY_KEYS = ("folders", "navidrome", "playlist", "index", "position", "album", "upNext")
# Ajustes del perfil: lo que se exporta, se duplica y se restaura
SETTING_KEYS = (
    # reproducción
    "shuffle", "repeat", "crossfade", "replayGain", "resumePosition", "autoplay",
    # ecualizadores, crossfeed, limitador y balance
    "eq/enabled", "eq/preamp", "eq/gains", "balance",
    "peq/enabled", "peq/preamp", "peq/bands",
    "crossfeed/enabled", "crossfeed/level", "crossfeed/cutoff",
    "limiter/enabled", "limiter/ceiling", "limiter/threshold", "limiter/release",
    # tema, portada, visualizador y letra
    "theme", "coverStyle", "discColors", "discSpin", "discAnimation", "themeBeforeDisc", "themeVinyl", "themeCd", "visualizer", "visualizerTheme", "lyricsSize", "lyricsAlign", "lyricsAnchor",
    # secciones visibles y velocidad (perfiles de tipo Podcast)
    "showAlbums", "showLyrics", "showStats", "showUnsorted", "speed", "seasonsBy",
)
PROFILE_KEYS = LIBRARY_KEYS + SETTING_KEYS  # todo lo que guarda cada perfil por separado

EXPORT_FORMAT, EXPORT_VERSION = "nomada-perfil", 1
SLOW_SWITCH_SONGS = 150  # sin caché, abrir cada archivo cuesta ~4 ms: desde aquí se nota (más de ½ s)
EQ_BANDS, EQ_LIMIT_DB = 24, 12.0


def active_id() -> str:
    return QSettings().value("profiles/active", NORMAL, type=str)


def active_type() -> str:
    pid = active_id()
    return profile_settings(pid).value("type", BUILTIN.get(pid, ("", MUSIC_TYPE))[1], type=str)


def profile_settings(profile_id: str = "") -> QSettings:
    """`QSettings` de un perfil (por defecto, el activo): sus claves se leen y escriben en su grupo."""
    s = QSettings()
    s.beginGroup(f"profiles/{profile_id or active_id()}")
    return s


def profile_ids() -> list[str]:
    try:
        ids = json.loads(QSettings().value("profiles/order", "[]", type=str))
    except ValueError:
        ids = []
    return [i for i in ids if isinstance(i, str)] or list(BUILTIN)


def profile_paths(pid: str) -> set[str]:
    """Las canciones guardadas en la lista de ese perfil."""
    try:
        return set(json.loads(profile_settings(pid).value("playlist", "[]", type=str)))
    except (ValueError, TypeError):
        return set()


def other_profiles_paths() -> set[str]:
    """Las canciones guardadas en las listas de los perfiles que no están activos."""
    paths, active = set(), active_id()
    for pid in profile_ids():
        if pid != active:
            paths |= profile_paths(pid)
    return paths


def migrate():
    """La primera vez con perfiles crea Normal y Podcast, y lo que ya había pasa a Normal.

    Las claves antiguas se quedan donde estaban: una versión anterior de Nómada las sigue leyendo.
    `profiles/order` se escribe al final, así que si se corta a medias se repite entera.
    """
    s = QSettings()
    if s.contains("profiles/order"):
        return
    for key in PROFILE_KEYS:
        if s.contains(key):
            s.setValue(f"profiles/{NORMAL}/{key}", s.value(key))
    for pid, (name, kind) in BUILTIN.items():
        s.setValue(f"profiles/{pid}/name", name)
        s.setValue(f"profiles/{pid}/type", kind)
    s.setValue("profiles/active", NORMAL)
    s.setValue("profiles/default", "")  # "" = al abrir, el último usado
    s.setValue("profiles/order", json.dumps(list(BUILTIN)))


def apply_default():
    """Al abrir: el perfil predeterminado, si se eligió uno (si no, el último usado)."""
    s = QSettings()
    default = s.value("profiles/default", "", type=str)
    if default in profile_ids():
        s.setValue("profiles/active", default)


def usable_folder(path: str) -> bool:
    """La carpeta existe y se puede leer."""
    try:
        with os.scandir(path):
            return True
    except OSError:
        return False


# ------------------------------------------------------------------ ajustes
def _bool(value) -> bool | None:
    if isinstance(value, bool):
        return value
    text = str(value).strip().lower()
    return True if text in ("true", "1") else False if text in ("false", "0") else None


def _number(value, low: float, high: float) -> float | None:
    if isinstance(value, bool):
        return None
    try:
        x = float(value)
    except (TypeError, ValueError):
        return None
    return max(low, min(high, x)) if math.isfinite(x) else None


def _gains(value) -> str | None:
    """Las 24 bandas del ecualizador, como las guarda `equalizer.py` (texto JSON)."""
    if isinstance(value, str):
        try:
            value = json.loads(value)
        except ValueError:
            return None
    if not isinstance(value, list) or len(value) != EQ_BANDS:
        return None
    gains = [_number(g, -EQ_LIMIT_DB, EQ_LIMIT_DB) for g in value]
    return None if None in gains else json.dumps(gains)


def clean_settings(raw) -> dict:
    """Solo los ajustes conocidos, con su tipo y dentro de sus valores. Lo demás se descarta:
    así un archivo importado (o editado a mano) no puede dejar el perfil en un estado raro."""
    from crossfeed import Crossfeed  # aquí: estos módulos importan este
    from limiter import Limiter
    from parametric import clean_bands, clean_preamp
    from settings import FLAGS, OPTIONS

    if not isinstance(raw, dict):
        return {}
    limits = {f"{stage.KEY}/{name}": values[1:] for stage in (Crossfeed, Limiter)
              for name, values in stage.LIMITS.items()}
    out = {}
    for key in SETTING_KEYS:
        if key not in raw:
            continue
        value = raw[key]
        if key in OPTIONS:
            value = str(value) if str(value) in OPTIONS[key][1] else None
        elif key in FLAGS or key in ("shuffle", "eq/enabled", "peq/enabled", "crossfeed/enabled", "limiter/enabled"):
            value = _bool(value)
        elif key == "repeat":
            value = _number(value, 0, 2)
            value = None if value is None else int(value)
        elif key == "balance":
            value = _number(value, -1.0, 1.0)
        elif key == "eq/preamp":
            value = _number(value, -EQ_LIMIT_DB, EQ_LIMIT_DB)
        elif key == "eq/gains":
            value = _gains(value)
        elif key == "peq/preamp":
            value = clean_preamp(value)
        elif key == "peq/bands":
            value = json.dumps(clean_bands(value))
        elif key in limits:
            value = _number(value, *limits[key])
        else:
            value = None  # clave sin regla: mejor no importarla
        if value is not None:
            out[key] = value
    return out


def _clean_name(name) -> str:
    return " ".join(str(name or "").split())[:NAME_MAX]


def _local(url_or_path: str) -> str:
    return os.path.abspath(QUrl(url_or_path).toLocalFile() or url_or_path)


class Profiles(QObject):
    """Expuesto a QML como `profiles`. Cambiar de perfil guarda el actual y recarga ajustes,
    ecualizador y biblioteca sin reiniciar."""

    changed = Signal()

    def __init__(self, settings, player, parent=None):
        super().__init__(parent)
        self._settings, self._player = settings, player

    def _info(self, pid: str) -> dict:
        s = profile_settings(pid)
        name, kind = BUILTIN.get(pid, (pid, MUSIC_TYPE))
        return {"id": pid, "name": s.value("name", name, type=str), "type": s.value("type", kind, type=str),
                "builtin": pid in BUILTIN}

    def _get_items(self):
        return [self._info(pid) for pid in profile_ids()]

    def _name_taken(self, name: str, except_pid: str = "") -> bool:
        """Otro perfil ya se llama así (sin distinguir mayúsculas): en el selector no se distinguirían."""
        key = _clean_name(name).casefold()
        return any(p["name"].casefold() == key for p in self._get_items() if p["id"] != except_pid)

    @Slot(str, str, result=bool)
    def nameTaken(self, name: str, except_pid: str) -> bool:
        return self._name_taken(name, except_pid)

    @Slot(str, str, result=str)
    def freeName(self, name: str, suffix: str) -> str:
        """`name` si está libre; si no, «name (suffix)», «name (suffix 2)»…"""
        base = _clean_name(name) or "Perfil"
        candidates = [base] + [f"{base} ({suffix}{'' if n == 1 else f' {n}'})" for n in range(1, 100)]
        return next((c[:NAME_MAX] for c in candidates if not self._name_taken(c[:NAME_MAX])), base)

    def _folders(self, folder: str) -> list[str] | None:
        """Ubicación elegida: "" = las carpetas del perfil actual; si no, esa carpeta (None si no sirve)."""
        if not folder:
            return list(self._player.library.folders)
        path = _local(folder)
        return [path] if usable_folder(path) else None

    # ------------------------------------------------------------- cambiar
    @Slot(str, result=bool)
    def needsLocation(self, pid: str) -> bool:
        """Nunca se ha usado: hay que preguntar dónde están sus archivos."""
        s = profile_settings(pid)
        return not s.contains("folders") and not s.contains("playlist")

    @Slot(str, result=bool)
    def slowSwitch(self, pid: str) -> bool:
        """Cambiar a él tardará: muchas de sus canciones no están en la caché de etiquetas (pasa la
        primera vez) y habrá que abrir cada archivo. La interfaz avisa antes, porque mientras tanto
        no puede dibujar."""
        try:
            paths = json.loads(profile_settings(pid).value("playlist", "[]", type=str))
        except (ValueError, TypeError):
            return False
        return self._player.uncached(paths) >= SLOW_SWITCH_SONGS

    @Slot(str)
    def switchTo(self, pid: str):
        if pid == active_id() or pid not in profile_ids():
            return
        self._player.save()
        self._player.equalizer.save()
        QSettings().setValue("profiles/active", pid)
        self._settings.reload()
        self._player.equalizer.reload()
        self._player.parametric.reload()
        self._player.crossfeed.reload()
        self._player.limiter.reload()
        self._player.reload_profile()
        self.changed.emit()

    @Slot(str, str, result=bool)
    def switchWithLocation(self, pid: str, folder: str) -> bool:
        """Fija la ubicación del perfil y cambia a él. `folder` vacío = las carpetas del perfil actual.
        Devuelve False si la carpeta no existe o no se puede leer. Nunca toca los archivos."""
        folders = self._folders(folder)
        if pid not in profile_ids() or folders is None:
            return False
        profile_settings(pid).setValue("folders", json.dumps(folders))
        self.switchTo(pid)
        return True

    # ----------------------------------------------------------- gestionar
    @Slot(str, str, "QVariantMap", str, result=str)
    def createProfile(self, name: str, kind: str, settings: dict, folder: str) -> str:
        """Perfil nuevo con esos ajustes (vacíos = los de su tipo) y esa ubicación (ver `_folders`).
        Devuelve su id, o "" si el nombre está vacío, el tipo no existe o la carpeta no sirve."""
        name, folders = _clean_name(name), self._folders(folder)
        if not name or self._name_taken(name) or kind not in TYPES or folders is None:
            return ""
        pid = "p-" + uuid.uuid4().hex[:8]
        s = profile_settings(pid)
        s.setValue("name", name)
        s.setValue("type", kind)
        for key, value in clean_settings(settings).items():
            s.setValue(key, value)
        s.setValue("folders", json.dumps(folders))
        QSettings().setValue("profiles/order", json.dumps(profile_ids() + [pid]))
        self.changed.emit()
        return pid

    @Slot(str, result="QVariantMap")
    def settingsOf(self, pid: str) -> dict:
        """Los ajustes guardados de un perfil (sin su biblioteca): para duplicarlo o exportarlo."""
        if pid == active_id():
            self._player.save()  # lo que aún no se escribió (orden aleatorio, repetir…)
            self._player.equalizer.save()
        s = profile_settings(pid)
        return clean_settings({key: s.value(key) for key in SETTING_KEYS if s.contains(key)})

    @Slot(str, str, result=bool)
    def rename(self, pid: str, name: str) -> bool:
        name = _clean_name(name)
        if pid not in profile_ids() or not name or self._name_taken(name, pid):
            return False
        profile_settings(pid).setValue("name", name)
        self.changed.emit()
        return True

    @Slot(str, result=bool)
    def remove(self, pid: str) -> bool:
        """Borra un perfil propio (los de fábrica no). Si estaba en uso, antes se pasa a Normal.
        Se borran sus ajustes, su lista, sus playlists y sus estadísticas: los archivos no se tocan."""
        if pid in BUILTIN or pid not in profile_ids():
            return False
        if pid == active_id():
            self.switchTo(NORMAL)
        s = QSettings()
        s.remove(f"profiles/{pid}")
        self._player.stats.remove_profile(pid)
        self._player.playlists.remove_profile(pid)
        s.setValue("profiles/order", json.dumps([i for i in profile_ids() if i != pid]))
        if s.value("profiles/default", "", type=str) == pid:
            s.setValue("profiles/default", "")
        self.changed.emit()
        return True

    @Slot(str, result=bool)
    def restore(self, pid: str) -> bool:
        """Devuelve los ajustes a los de su tipo (Normal y Podcast: los de fábrica). Conserva el
        nombre, el tipo y la biblioteca."""
        if pid not in profile_ids():
            return False
        s = profile_settings(pid)
        for key in SETTING_KEYS:
            s.remove(key)
        if pid in BUILTIN and not self._name_taken(BUILTIN[pid][0], pid):
            s.setValue("name", BUILTIN[pid][0])
        if pid == active_id():
            self._settings.reload()
            self._player.equalizer.reload()
            self._player.parametric.reload()
            self._player.crossfeed.reload()
            self._player.limiter.reload()
            self._player.reload_playback()
        self.changed.emit()
        return True

    # -------------------------------------------------- importar y exportar
    @Slot(str, str, result=bool)
    def exportProfile(self, pid: str, url: str) -> bool:
        """Nombre, tipo y ajustes en un JSON (sin rutas ni lista: no servirían en otro equipo)."""
        if pid not in profile_ids():
            return False
        info = self._info(pid)
        data = {"format": EXPORT_FORMAT, "version": EXPORT_VERSION, "name": info["name"],
                "type": info["type"], "settings": self.settingsOf(pid)}
        try:
            with open(_local(url), "w", encoding="utf-8") as f:
                json.dump(data, f, ensure_ascii=False, indent=2)
        except OSError:
            return False
        return True

    @Slot(str, result="QVariantMap")
    def readProfileFile(self, url: str) -> dict:
        """Lee un perfil exportado: {name, type, settings} o {error: motivo}. Aún no crea nada."""
        try:
            with open(_local(url), encoding="utf-8") as f:
                data = json.load(f)
        except (OSError, UnicodeDecodeError):
            return {"error": "No se pudo leer el archivo."}
        except ValueError:
            return {"error": "El archivo no es un JSON válido."}
        if not isinstance(data, dict) or data.get("format") != EXPORT_FORMAT:
            return {"error": "El archivo no es un perfil de Nómada."}
        version = data.get("version")
        if not isinstance(version, int) or isinstance(version, bool) or version > EXPORT_VERSION:
            return {"error": "El perfil es de una versión más nueva de Nómada."}
        kind = data.get("type")
        if kind not in TYPES:
            return {"error": "El tipo del perfil no es válido."}
        return {"name": _clean_name(data.get("name")) or "Perfil importado", "type": kind,
                "settings": clean_settings(data.get("settings"))}

    # ------------------------------------------------------- predeterminado
    def _get_default(self):
        default = QSettings().value("profiles/default", "", type=str)
        return default if default in profile_ids() else ""

    def _set_default(self, pid):
        if pid != self._get_default() and (pid == "" or pid in profile_ids()):
            QSettings().setValue("profiles/default", pid)
            self.changed.emit()

    items = Property("QVariantList", _get_items, notify=changed)
    active = Property(str, lambda self: active_id(), notify=changed)
    activeName = Property(str, lambda self: self._info(active_id())["name"], notify=changed)
    activeType = Property(str, lambda self: self._info(active_id())["type"], notify=changed)
    defaultProfile = Property(str, _get_default, _set_default, notify=changed)  # "" = el último usado
    nameMax = Property(int, lambda self: NAME_MAX, constant=True)
