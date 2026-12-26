"""Playlists del usuario (nombre, imagen propia opcional y canciones por ruta) y la de Favoritas.

Se guardan en `playlists.json`, en la carpeta de datos de la app. La imagen elegida se copia allí,
recortada a un cuadrado de 600 px, para que no dependa del archivo original.
Expuestas a QML como `player.playlists`. Claves: "favorites", "playlist:<id>" y "smart:<id>".
Cada playlist es de un perfil (campo "profile") y solo se ven las del activo; las de antes de los
perfiles son de Normal. Favoritas es común a todos (solo muestra las que están en la biblioteca).

Las inteligentes («smart:») se arman solas con las estadísticas y la fecha de los archivos. Mientras
una suena no cambia (si no, «Nunca escuchadas» perdería cada canción al acabar); se rehace al
volver a abrirla o al reproducirla otra vez.
"""
import json
import os
import time
import uuid

from PySide6.QtCore import QObject, QStandardPaths, Qt, QUrl, Property, Signal, Slot
from PySide6.QtGui import QImage

from favorites import Favorites
from library import path_key
from metadata import is_remote
from navidrome import created_at as server_created_at
from profiles import NORMAL, PODCAST_TYPE, active_id, active_type
from playlist import PlaylistModel

FAVORITES_KEY = "favorites"
PREFIX = "playlist:"
SMART_PREFIX = "smart:"
COVER_PX = 600
MOSAIC = 4  # portadas del mosaico cuando no hay imagen propia

SMART_SIZE = 50                # canciones de «Más escuchadas», «Agregadas recientemente» y «Olvidadas»
FORGOTTEN_DAYS = 30            # «Olvidadas»: sin sonar desde hace este tiempo…
FORGOTTEN_MIN_PLAYS = 2        # …pero escuchadas al menos estas veces
# clave -> (nombre, qué contiene)
SMART = {
    "top": ("Más escuchadas", f"Las {SMART_SIZE} que más has escuchado."),
    "recent": ("Agregadas recientemente", f"Las {SMART_SIZE} últimas que llegaron a tus carpetas."),
    "never": ("Nunca escuchadas", "Las que todavía no has escuchado ni una vez."),
    "forgotten": ("Olvidadas", f"Las que escuchaste varias veces y llevan más de {FORGOTTEN_DAYS} días sin sonar."),
}
M3U_EXTENSIONS = (".m3u", ".m3u8")


def _local(url: str) -> str:
    u = QUrl(url)
    return u.toLocalFile() if u.isLocalFile() else url


class Playlists(QObject):
    changed = Signal()

    def __init__(self, model: PlaylistModel, favorites: Favorites, folder: str | None = None, parent=None,
                 stats=None, playing_key=None, add_paths=None):
        super().__init__(parent)
        self._model = model
        self._favorites = favorites
        self._stats = stats                # ListeningStats: escuchas por canción (listas inteligentes)
        self._playing_key = playing_key or (lambda: "")  # la que suena no se rehace
        self._add_paths = add_paths        # añade archivos a la lista (al importar un M3U)
        self._smart: dict[str, list[str]] = {}  # rutas de cada lista inteligente ya armada
        self._smart_stale: set[str] = set()     # las que hay que rehacer la próxima vez
        self._created: dict[str, float] = {}    # ruta -> fecha de creación del archivo (no cambia)
        if folder is None:
            folder = QStandardPaths.writableLocation(QStandardPaths.StandardLocation.AppDataLocation)
        self._file = os.path.join(folder, "playlists.json")
        self._images = os.path.join(folder, "portadas-playlists")
        # Todas, de todos los perfiles: {"id", "name", "image" (ruta o ""), "paths": [...], "profile"}
        self._lists: list[dict] = []
        try:
            with open(self._file, encoding="utf-8") as f:
                self._lists = [p for p in json.load(f) if isinstance(p, dict) and "id" in p]
        except (OSError, ValueError):
            pass
        for p in self._lists:
            p.setdefault("profile", NORMAL)  # de antes de los perfiles
        self._revision = 0
        # Lo que muestran (cuántas hay, portadas) depende de la biblioteca y de las favoritas
        model.countChanged.connect(self._library_changed)
        favorites.changed.connect(self._bump)
        if stats is not None:
            stats.changed.connect(self._library_changed)  # otra escucha: las inteligentes cambian

    # ------------------------------------------------------------- guardar
    def _bump(self):
        self._revision += 1
        self.changed.emit()

    def _library_changed(self):
        self._smart_stale = set(self._smart)
        self._bump()

    def _save(self):
        os.makedirs(os.path.dirname(self._file), exist_ok=True)
        tmp = self._file + ".tmp"
        with open(tmp, "w", encoding="utf-8") as f:
            json.dump(self._lists, f, ensure_ascii=False, indent=1)
        os.replace(tmp, self._file)  # nunca queda un archivo a medio escribir
        self._bump()

    def _mine(self) -> list[dict]:
        """Las del perfil activo."""
        profile = active_id()
        return [p for p in self._lists if p["profile"] == profile]

    def _find(self, key: str) -> dict | None:
        """Solo entre las del perfil activo: la clave de otro perfil no sirve aquí."""
        if not key.startswith(PREFIX):
            return None
        pid = key[len(PREFIX):]
        return next((p for p in self._mine() if p["id"] == pid), None)

    # ------------------------------------------------------------ perfiles
    def profile_changed(self):
        """Otro perfil activo: se ven sus playlists."""
        self._smart.clear()
        self._bump()

    def remove_profile(self, profile: str):
        """Se borró un perfil: sus playlists (y sus imágenes) también."""
        gone = [p for p in self._lists if p["profile"] == profile]
        if gone:
            for pl in gone:
                self._delete_image(pl)
            self._lists = [p for p in self._lists if p["profile"] != profile]
            self._save()

    def _paths(self, key: str) -> list[str]:
        if key == FAVORITES_KEY:
            return self._favorites.paths()
        if key.startswith(SMART_PREFIX):
            return self._smart_paths(key)
        pl = self._find(key)
        return list(pl["paths"]) if pl else []

    # ------------------------------------------------------- inteligentes
    def smart_shown(self) -> bool:
        """En los perfiles de tipo Podcast no hay (los episodios ya marcan qué se escuchó)."""
        return active_type() != PODCAST_TYPE

    def _smart_paths(self, key: str) -> list[str]:
        sid = key[len(SMART_PREFIX):]
        if sid not in SMART or not self.smart_shown():
            return []
        if key not in self._smart or (key in self._smart_stale and key != self._playing_key()):
            self._smart[key] = self._build_smart(sid)
            self._smart_stale.discard(key)
        return self._smart[key]

    @Slot(str)
    def refreshSmart(self, key: str):
        """Al abrir o reproducir una inteligente: con lo último (aunque sea la que suena)."""
        if key.startswith(SMART_PREFIX) and key in self._smart_stale:
            self._smart.pop(key, None)
            self._smart_stale.discard(key)
            self._bump()

    def created_at(self, path: str) -> float:
        """Cuándo llegó el archivo (la primera vez se pregunta al disco; luego, de memoria)."""
        if path not in self._created and is_remote(path):
            self._created[path] = server_created_at(path)
        if path not in self._created:
            try:
                st = os.stat(path)
                self._created[path] = getattr(st, "st_birthtime", st.st_ctime)  # en Windows, cuándo se copió
            except OSError:
                self._created[path] = 0.0
        return self._created[path]

    def _build_smart(self, sid: str) -> list[str]:
        paths = self._model.paths()
        if sid == "recent":
            return sorted(paths, key=self.created_at, reverse=True)[:SMART_SIZE]
        counts = self._stats.play_counts() if self._stats is not None else {}
        if sid == "never":
            return [p for p in paths if p not in counts]
        heard = [p for p in paths if p in counts]
        if sid == "top":
            return sorted(heard, key=lambda p: (-counts[p][0], -counts[p][1]))[:SMART_SIZE]
        limit = time.time() - FORGOTTEN_DAYS * 86400
        forgotten = [p for p in heard if counts[p][0] >= FORGOTTEN_MIN_PLAYS and counts[p][1] < limit]
        return sorted(forgotten, key=lambda p: -counts[p][0])[:SMART_SIZE]

    def _row_of(self) -> dict[str, int]:
        return {p: i for i, p in enumerate(self._model.paths())}

    # ----------------------------------------------------------- para Player
    def indices(self, key: str) -> list[int]:
        """Filas de la lista de las canciones de la playlist que están en la biblioteca, en su orden."""
        row_of = self._row_of()
        return [row_of[p] for p in self._paths(key) if p in row_of]

    # -------------------------------------------------------------- acciones
    @Slot(str, result=str)
    def create(self, name: str) -> str:
        pl = {"id": uuid.uuid4().hex[:12], "name": name.strip() or "Nueva playlist", "image": "", "paths": [],
              "profile": active_id()}
        self._lists.append(pl)
        self._save()
        return PREFIX + pl["id"]

    @Slot(str, str)
    def rename(self, key: str, name: str):
        pl = self._find(key)
        if pl and name.strip():
            pl["name"] = name.strip()
            self._save()

    @Slot(str)
    def remove(self, key: str):
        pl = self._find(key)
        if pl:
            self._delete_image(pl)
            self._lists.remove(pl)
            self._save()

    @Slot(str, str, result=bool)
    def setImage(self, key: str, url: str) -> bool:
        """Copia la imagen (recortada al centro a un cuadrado) a la carpeta de datos."""
        pl = self._find(key)
        image = QImage(_local(url))
        if pl is None or image.isNull():
            return False
        side = min(image.width(), image.height())
        image = image.copy((image.width() - side) // 2, (image.height() - side) // 2, side, side)
        if side > COVER_PX:
            image = image.scaled(COVER_PX, COVER_PX, Qt.AspectRatioMode.IgnoreAspectRatio,
                                 Qt.TransformationMode.SmoothTransformation)
        os.makedirs(self._images, exist_ok=True)
        # Nombre nuevo en cada cambio: QML guarda en caché las imágenes por URL
        path = os.path.join(self._images, f"{pl['id']}-{uuid.uuid4().hex[:6]}.jpg")
        if not image.save(path, "JPG", 90):
            return False
        self._delete_image(pl)
        pl["image"] = path
        self._save()
        return True

    @Slot(str)
    def clearImage(self, key: str):
        pl = self._find(key)
        if pl and pl["image"]:
            self._delete_image(pl)
            pl["image"] = ""
            self._save()

    def _delete_image(self, pl: dict):
        if pl.get("image"):
            try:
                os.remove(pl["image"])
            except OSError:
                pass

    @Slot(str, str)
    def addTrack(self, key: str, path: str):
        pl = self._find(key)
        if pl and path and path not in pl["paths"]:  # sin repetidas: así la siguiente siempre es clara
            pl["paths"].append(path)
            self._save()

    @Slot(str, "QVariantList")
    def addTracks(self, key: str, paths):
        """Varias de una vez (p. ej. guardar la cola como playlist), sin repetir."""
        pl = self._find(key)
        if not pl:
            return
        added = False
        for path in paths:
            if path and path not in pl["paths"]:
                pl["paths"].append(path)
                added = True
        if added:
            self._save()

    @Slot(str, str)
    def removeTrack(self, key: str, path: str):
        pl = self._find(key)
        if pl and path in pl["paths"]:
            pl["paths"].remove(path)
            self._save()

    @Slot(str, str, int)
    def moveTrack(self, key: str, path: str, delta: int):
        """Sube (-1) o baja (+1) una canción entre las que se ven (las que están en la biblioteca)."""
        pl = self._find(key)
        if not pl or path not in pl["paths"]:
            return
        row_of = self._row_of()
        visible = [p for p in pl["paths"] if p in row_of]
        i = visible.index(path) if path in visible else -1
        j = i + delta
        if i < 0 or not 0 <= j < len(visible):
            return
        a, b = pl["paths"].index(visible[i]), pl["paths"].index(visible[j])
        pl["paths"][a], pl["paths"][b] = pl["paths"][b], pl["paths"][a]
        self._save()

    @Slot(str, str, result=bool)
    def contains(self, key: str, path: str) -> bool:
        pl = self._find(key)
        return bool(pl) and path in pl["paths"]

    # ------------------------------------------------------------------ M3U
    @Slot(str, str, result=int)
    def exportM3u(self, key: str, url: str) -> int:
        """Guarda la playlist como M3U (UTF-8). Las rutas van relativas a la carpeta del archivo cuando
        se puede (así sirve aunque se mueva todo junto). Devuelve cuántas canciones, o -1 si falló."""
        target = _local(url)
        if not target.lower().endswith(M3U_EXTENSIONS):
            target += ".m3u8"
        folder = os.path.dirname(os.path.abspath(target))
        row_of = self._row_of()
        lines = ["#EXTM3U"]
        for p in self._paths(key):
            if p not in row_of or is_remote(p):  # las de Navidrome no son archivos que otro reproductor abra
                continue
            t = self._model.at(row_of[p])
            name = " - ".join(x for x in (t.artist, t.title) if x)
            lines.append(f"#EXTINF:{round(t.duration / 1000) if t.duration else -1},{name}")
            try:
                lines.append(os.path.relpath(p, folder))
            except ValueError:  # otra unidad (D:, una red…): ruta completa
                lines.append(os.path.abspath(p))
        try:
            with open(target, "w", encoding="utf-8", newline="\r\n") as f:
                f.write("\n".join(lines) + "\n")
        except OSError:
            return -1
        return len(lines) // 2

    @Slot(str, result="QVariantMap")
    def importM3u(self, url: str):
        """Crea una playlist (con el nombre del archivo) a partir de un M3U o M3U8. Las canciones que
        existen pero no estaban en la lista se añaden a ella. Devuelve {key, name, added, missing}."""
        source = _local(url)
        text = None
        for encoding in ("utf-8-sig", "cp1252"):  # .m3u antiguos: la codificación de Windows
            try:
                with open(source, encoding=encoding) as f:
                    text = f.read()
                break
            except UnicodeDecodeError:
                continue
            except OSError:
                return {"error": "No se pudo abrir el archivo."}
        if text is None:
            return {"error": "No se pudo leer el archivo."}
        folder = os.path.dirname(os.path.abspath(source))
        found, missing = [], 0
        for line in text.splitlines():
            line = line.strip()
            if not line or line.startswith("#"):
                continue
            if line.lower().startswith("file:"):
                line = QUrl(line).toLocalFile()
            path = os.path.normpath(line if os.path.isabs(line) else os.path.join(folder, line))
            if os.path.isfile(path):
                found.append(path)
            else:
                missing += 1  # no existe, o es una dirección de internet
        known = {path_key(p): p for p in self._model.paths()}
        new = []
        for p in found:
            if path_key(p) not in known:
                known[path_key(p)] = p
                new.append(p)
        if new and self._add_paths:
            self._add_paths(new)
            known = {path_key(p): p for p in self._model.paths()}  # como quedaron en la lista
        paths = [known[path_key(p)] for p in found if path_key(p) in known]
        name = os.path.splitext(os.path.basename(source))[0]
        key = self.create(name)
        self.addTracks(key, paths)
        return {"key": key, "name": name, "added": len(self._find(key)["paths"]), "missing": missing}

    # --------------------------------------------------------------- consultas
    def _summary(self, key: str, name: str, image: str, row_of: dict) -> dict:
        tracks = [self._model.at(row_of[p]) for p in self._paths(key) if p in row_of]
        covers = []
        for t in tracks:
            url = self._model.cover_url(t)
            if url and url not in covers:
                covers.append(url)
                if len(covers) == MOSAIC:
                    break
        smart = key.startswith(SMART_PREFIX)
        return {"key": key, "name": name, "image": QUrl.fromLocalFile(image).toString() if image else "",
                "covers": covers, "count": len(tracks), "duration": sum(t.duration for t in tracks),
                "special": key == FAVORITES_KEY, "smart": smart,
                "description": SMART[key[len(SMART_PREFIX):]][1] if smart else ""}

    def _items(self):
        row_of = self._row_of()
        result = [self._summary(FAVORITES_KEY, "Favoritas", "", row_of)]
        if self.smart_shown():  # las inteligentes vacías no se muestran en la cuadrícula
            smart = [self._summary(SMART_PREFIX + sid, name, "", row_of) for sid, (name, _) in SMART.items()]
            result += [s for s in smart if s["count"] > 0]
        result += [self._summary(PREFIX + p["id"], p["name"], p["image"], row_of) for p in self._mine()]
        return result

    @Slot(str, result="QVariantMap")
    def info(self, key: str):
        row_of = self._row_of()
        if key == FAVORITES_KEY:
            return self._summary(key, "Favoritas", "", row_of)
        sid = key[len(SMART_PREFIX):] if key.startswith(SMART_PREFIX) else ""
        if sid in SMART and self.smart_shown():
            return self._summary(key, SMART[sid][0], "", row_of)
        pl = self._find(key)
        return self._summary(key, pl["name"], pl["image"], row_of) if pl else {}

    @Slot(str, result="QVariantList")
    def tracks(self, key: str):
        row_of = self._row_of()
        result = []
        for p in self._paths(key):
            if p in row_of:
                t = self._model.at(row_of[p])
                result.append({"index": row_of[p], "title": t.title, "artist": t.artist, "album": t.album,
                               "path": t.path, "duration": t.duration, "cover": self._model.cover_url(t)})
        return result

    items = Property("QVariantList", _items, notify=changed)
    userPlaylists = Property("QVariantList", lambda self: [{"key": PREFIX + p["id"], "name": p["name"]}
                                                           for p in self._mine()], notify=changed)
    revision = Property(int, lambda self: self._revision, notify=changed)
