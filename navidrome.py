"""Navidrome (o cualquier servidor con la API de Subsonic): sus canciones entran en la biblioteca del
perfil y suenan por streaming, sin descargarlas.

Cada canción del servidor tiene su propia «ruta», `navidrome:<álbum>/<canción>` (los id del servidor),
que hace de clave igual que la de un archivo: favoritas, playlists, cola y estadísticas funcionan sin
cambios. La «carpeta» de esa ruta es el álbum, así que las canciones se agrupan bien aunque no tengan
artista del álbum.

Cada perfil tiene su servidor (o ninguno). La contraseña no se guarda: solo el token de la API
(md5 de contraseña + sal), que es lo que se envía en cada petición. Las canciones conocidas se guardan
en `navidrome/<perfil>.json` para mostrar la lista al abrir sin esperar a la red; luego se sincroniza
en segundo plano: entran las nuevas, se actualizan las cambiadas y salen las que ya no están.
"""
import hashlib
import json
import os
import re
import secrets
import threading
import urllib.parse  # urllib.request y urllib.error, al conectar: traen http.client y email (~45 ms al abrir)
from datetime import datetime

from PySide6.QtCore import QObject, QRunnable, QStandardPaths, QThreadPool, QUrl, Property, Signal, Slot

from metadata import REMOTE_PREFIX, Track, audio_info_dict, is_remote
from profiles import active_id, profile_settings

API_VERSION = "1.16.1"
CLIENT = "Nomada"
TIMEOUT_S = 20
COVER_TIMEOUT_S = 6  # una carátula puede pedirse desde la interfaz: que no la congele mucho rato
PAGE = 500
COVER_SIZE = 1000    # px: suficiente para la pantalla completa
_KEEP = ("id", "albumId", "title", "artist", "album", "displayAlbumArtist", "year", "track", "discNumber",
         "duration", "coverArt", "suffix", "bitRate", "samplingRate", "bitDepth", "channelCount", "size",
         "replayGain", "created", "path", "genre")
_FORMATS = {"mp3": "MP3", "flac": "FLAC", "ogg": "Vorbis", "oga": "Vorbis", "opus": "Opus", "m4a": "AAC",
            "mp4": "AAC", "aac": "AAC", "wav": "WAV", "wma": "WMA", "aif": "AIFF", "aiff": "AIFF",
            "wv": "WavPack", "ape": "APE", "tta": "TTA", "alac": "ALAC", "dsf": "DSD", "dff": "DSD"}

# Servidor del perfil activo y sus canciones (ruta -> datos). Se leen desde otros hilos (carátulas,
# letras): nunca se modifican, se sustituyen enteros.
_server: dict = {}
_songs: dict[str, dict] = {}
_no_cover: set[str] = set()  # carátulas que el servidor no dio en esta sesión: no se vuelven a pedir


class NavidromeError(Exception):
    pass


# ------------------------------------------------------------------- API
def normalize_url(text: str) -> str:
    """«192.168.1.10:4533/app/#/album» -> «http://192.168.1.10:4533»."""
    text = text.strip()
    if not text:
        return ""
    if "://" not in text:
        text = "http://" + text
    parts = urllib.parse.urlsplit(text)
    path = re.sub(r"/(app|rest)(/.*)?$", "", parts.path).rstrip("/")
    return urllib.parse.urlunsplit((parts.scheme, parts.netloc, path, "", ""))


def make_server(url: str, user: str, password: str) -> dict:
    salt = secrets.token_hex(8)
    token = hashlib.md5((password + salt).encode("utf-8")).hexdigest()
    return {"url": normalize_url(url), "user": user.strip(), "salt": salt, "token": token}


def api_url(server: dict, method: str, **params) -> str:
    query = {"u": server["user"], "t": server["token"], "s": server["salt"],
             "v": API_VERSION, "c": CLIENT, "f": "json", **params}
    return f"{server['url']}/rest/{method}?{urllib.parse.urlencode(query)}"


def call(server: dict, method: str, **params) -> dict:
    import urllib.error
    import urllib.request
    try:
        with urllib.request.urlopen(api_url(server, method, **params), timeout=TIMEOUT_S) as r:
            data = json.load(r)
    except urllib.error.HTTPError as e:
        raise NavidromeError(f"El servidor respondió con un error ({e.code}). ¿Es la dirección de Navidrome?") from e
    except (urllib.error.URLError, OSError) as e:
        raise NavidromeError("No se pudo conectar con el servidor. Revisa la dirección y que esté encendido.") from e
    except ValueError as e:
        raise NavidromeError("Esa dirección no es de un servidor Navidrome.") from e
    response = data.get("subsonic-response") if isinstance(data, dict) else None
    if not isinstance(response, dict):
        raise NavidromeError("Esa dirección no es de un servidor Navidrome.")
    if response.get("status") != "ok":
        error = response.get("error") or {}
        if error.get("code") == 40:
            raise NavidromeError("Usuario o contraseña incorrectos.")
        raise NavidromeError(f"El servidor no aceptó la petición: {error.get('message') or 'error desconocido'}.")
    return response


def _keep(song: dict) -> dict:
    return {k: song[k] for k in _KEEP if k in song}


def fetch_songs(server: dict) -> list[dict]:
    """Todas las canciones del servidor. Bloquea: va en otro hilo."""
    songs, offset = [], 0
    while True:
        # Navidrome devuelve todo con la búsqueda vacía (lo usan los clientes que sincronizan)
        page = (call(server, "search3", query='""', songCount=PAGE, songOffset=offset, artistCount=0,
                     albumCount=0).get("searchResult3") or {}).get("song") or []
        songs += [_keep(s) for s in page if not s.get("isVideo")]
        if len(page) < PAGE:
            break
        offset += PAGE
    return songs or _songs_by_album(server)


def _songs_by_album(server: dict) -> list[dict]:
    """Servidores que no aceptan la búsqueda vacía: álbum por álbum."""
    songs, offset = [], 0
    while True:
        albums = (call(server, "getAlbumList2", type="alphabeticalByName", size=PAGE, offset=offset)
                  .get("albumList2") or {}).get("album") or []
        for album in albums:
            songs += [_keep(s) for s in (call(server, "getAlbum", id=album["id"]).get("album") or {}).get("song") or []]
        if len(albums) < PAGE:
            break
        offset += PAGE
    return songs


# -------------------------------------------------------------- canciones
def song_path(song: dict) -> str:
    return f"{REMOTE_PREFIX}{song.get('albumId') or '_'}/{song['id']}"


def _song_id(path: str) -> str:
    return path.rsplit("/", 1)[-1]


def _int(value) -> int:
    try:
        return int(value or 0)
    except (TypeError, ValueError):
        return 0


def to_track(path: str, song: dict) -> Track:
    title = song.get("title") or os.path.splitext(os.path.basename(song.get("path") or ""))[0] or song["id"]
    return Track(path=path, title=title, artist=song.get("artist") or "", album=song.get("album") or "",
                 album_artist=song.get("displayAlbumArtist") or "", year=str(song.get("year") or "")[:4],
                 track_no=_int(song.get("track")), disc_no=_int(song.get("discNumber")),
                 duration=_int(song.get("duration")) * 1000, has_cover=bool(song.get("coverArt")),
                 genre=song.get("genre") or "")


def track(path: str) -> Track | None:
    song = _songs.get(path)
    return to_track(path, song) if song else None


def media_url(path: str) -> QUrl:
    """Lo que se le da a QMediaPlayer / QAudioDecoder: el archivo o, si es del servidor, su stream."""
    if not is_remote(path):
        return QUrl.fromLocalFile(path)
    if not _server:
        return QUrl()
    return QUrl(api_url(_server, "stream", id=_song_id(path), format="raw"))  # el original, sin recodificar


def source(path: str) -> str:
    """Como `media_url`, en texto (para el proceso hijo de la mezcla al ritmo)."""
    return media_url(path).toString() if is_remote(path) else path


def created_at(path: str) -> float:
    """Cuándo entró en el servidor (playlist «Agregadas recientemente»)."""
    text = (_songs.get(path) or {}).get("created") or ""
    try:
        return datetime.fromisoformat(text.replace("Z", "+00:00")).timestamp()
    except ValueError:
        return 0.0


def _covers_dir() -> str:
    base = QStandardPaths.writableLocation(QStandardPaths.StandardLocation.AppDataLocation)
    return os.path.join(base, "navidrome", "portadas")


def read_cover(path: str) -> bytes | None:
    """Carátula del servidor (guardada en disco tras pedirla la primera vez)."""
    server, song = _server, _songs.get(path)
    cover = song.get("coverArt") if song else None
    if not server or not cover:
        return None
    key = hashlib.sha1(f"{server['url']}|{cover}".encode("utf-8")).hexdigest()
    file = os.path.join(_covers_dir(), key)
    try:
        with open(file, "rb") as f:
            return f.read()
    except OSError:
        pass
    if key in _no_cover:
        return None
    import urllib.request
    try:
        with urllib.request.urlopen(api_url(server, "getCoverArt", id=cover, size=COVER_SIZE),
                                    timeout=COVER_TIMEOUT_S) as r:
            kind, data = r.headers.get_content_type(), r.read()
    except (OSError, ValueError):
        _no_cover.add(key)
        return None
    if not kind.startswith("image/") or not data:  # un error llega como JSON
        _no_cover.add(key)
        return None
    try:
        os.makedirs(os.path.dirname(file), exist_ok=True)
        tmp = f"{file}.{threading.get_ident()}.tmp"  # varias hebras pueden pedir la misma a la vez
        with open(tmp, "wb") as f:
            f.write(data)
        os.replace(tmp, file)
    except OSError:
        pass
    return data


def fetch_lyrics(path: str) -> tuple[list, bool]:
    """Letra que tiene el servidor (de las etiquetas o de un .lrc junto al archivo). Bloquea: va en otro hilo."""
    server = _server
    if not server:
        return [], False
    try:
        found = (call(server, "getLyricsBySongId", id=_song_id(path)).get("lyricsList") or {}).get("structuredLyrics")
    except NavidromeError:
        return [], False
    if not found:
        return [], False
    best = next((item for item in found if item.get("synced")), found[0])
    lines = best.get("line") or []
    if best.get("synced"):
        offset = _int(best.get("offset"))
        return sorted((max(0, _int(line.get("start")) - offset), (line.get("value") or "").strip())
                      for line in lines), True
    return [(-1, (line.get("value") or "").rstrip()) for line in lines], False


def audio_info(track_: Track) -> dict:
    song = _songs.get(track_.path) or {}
    suffix = (song.get("suffix") or "").lower()
    bits = _int(song.get("bitDepth"))
    fmt = _FORMATS.get(suffix, suffix.upper() or "Desconocido")
    if fmt == "AAC" and bits:  # en un M4A, solo ALAC tiene profundidad de bits
        fmt = "ALAC"
    rg = song.get("replayGain") or {}
    gain = float(rg["trackGain"]) if rg.get("trackGain") is not None else None
    peak = float(rg["trackPeak"]) if rg.get("trackPeak") else None
    where = f"Navidrome · {song['path']}" if song.get("path") else f"Navidrome · {_server.get('url', '')}"
    return audio_info_dict(track_, fmt, "", _int(song.get("samplingRate")), bits, _int(song.get("channelCount")),
                           _int(song.get("bitRate")) * 1000, "", _int(song.get("size")), gain, where, "", peak)


# ---------------------------------------------------------------- objeto
class _Job(QRunnable):
    def __init__(self, generation: int, server: dict, done):
        super().__init__()
        self._generation, self._server, self._done = generation, server, done

    def run(self):
        try:
            call(self._server, "ping")
            songs, error = fetch_songs(self._server), ""
        except NavidromeError as e:
            songs, error = None, str(e)
        except Exception as e:  # respuesta rara del servidor: que no se quede «sincronizando» para siempre
            songs, error = None, f"Error inesperado: {e}"
        self._done.emit(self._generation, self._server, songs, error)


class Navidrome(QObject):
    """Expuesto a QML como `player.navidrome`."""

    changed = Signal()
    songsArrived = Signal(list)  # Track de todas las canciones del servidor (tras sincronizar)
    signedOut = Signal()         # se quitó el servidor: sus canciones salen de la lista
    _done = Signal(int, object, object, str)

    def __init__(self, parent=None):
        super().__init__(parent)
        self._generation = 0  # sube al cambiar de perfil o de servidor: lo que siga en marcha se descarta
        self._busy = False
        self._error = ""
        self._done.connect(self._on_done)

    @staticmethod
    def _cache_file() -> str:
        base = QStandardPaths.writableLocation(QStandardPaths.StandardLocation.AppDataLocation)
        return os.path.join(base, "navidrome", f"{active_id()}.json")

    def load(self):
        """Perfil activo: su servidor y las canciones que ya se conocían (sin red)."""
        global _server, _songs
        self._generation += 1
        self._busy, self._error = False, ""
        try:
            server = json.loads(profile_settings().value("navidrome", "", type=str) or "{}")
        except ValueError:
            server = {}
        _server = server if isinstance(server, dict) and all(server.get(k) for k in ("url", "user", "salt", "token")) else {}
        _songs = {}
        if _server:
            try:
                with open(self._cache_file(), encoding="utf-8") as f:
                    data = json.load(f)
                if data.get("url") == _server["url"]:
                    _songs = {song_path(s): s for s in data["songs"] if s.get("id")}
            except (OSError, ValueError, KeyError, TypeError, AttributeError):
                pass
        self.changed.emit()

    def track(self, path: str) -> Track | None:
        return track(path)

    def _save_cache(self):
        file = self._cache_file()
        try:
            os.makedirs(os.path.dirname(file), exist_ok=True)
            with open(file + ".tmp", "w", encoding="utf-8") as f:
                json.dump({"url": _server["url"], "songs": list(_songs.values())}, f,
                          ensure_ascii=False, separators=(",", ":"))
            os.replace(file + ".tmp", file)
        except OSError:
            pass  # sin caché, al abrir solo tarda más en aparecer la lista

    @Slot()
    def sync(self):
        if _server and not self._busy:
            self._start(dict(_server))

    @Slot(str, str, str)
    def connectTo(self, url: str, user: str, password: str):
        if not normalize_url(url) or not user.strip() or not password:
            self._error = "Escribe la dirección del servidor, el usuario y la contraseña."
            self.changed.emit()
            return
        self._start(make_server(url, user, password))

    def _start(self, server: dict):
        self._generation += 1
        self._busy, self._error = True, ""
        self.changed.emit()
        QThreadPool.globalInstance().start(_Job(self._generation, server, self._done))

    def _on_done(self, generation: int, server: dict, songs, error: str):
        global _server, _songs
        if generation != self._generation:
            return
        self._busy = False
        if songs is None:
            self._error = error
            self.changed.emit()
            return
        if server != _server:  # recién conectado (o a otro servidor / con otra contraseña)
            _server = server
            profile_settings().setValue("navidrome", json.dumps(server))
        _songs = {song_path(s): s for s in songs if s.get("id")}
        _no_cover.clear()
        self._save_cache()
        self.changed.emit()
        self.songsArrived.emit([to_track(p, s) for p, s in _songs.items()])

    @Slot()
    def forget(self):
        """Quitar el servidor del perfil: sus canciones salen de la lista (en el servidor no se toca nada)."""
        global _server, _songs
        if not _server and not self._busy:
            return
        self._generation += 1
        self._busy, self._error = False, ""
        _server, _songs = {}, {}
        profile_settings().remove("navidrome")
        try:
            os.remove(self._cache_file())
        except OSError:
            pass
        self.changed.emit()
        self.signedOut.emit()

    configured = Property(bool, lambda self: bool(_server), notify=changed)
    url = Property(str, lambda self: _server.get("url", ""), notify=changed)
    user = Property(str, lambda self: _server.get("user", ""), notify=changed)
    busy = Property(bool, lambda self: self._busy, notify=changed)
    error = Property(str, lambda self: self._error, notify=changed)
    count = Property(int, lambda self: len(_songs), notify=changed)
