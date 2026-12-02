"""Playlists del usuario (nombre, imagen propia opcional y canciones por ruta) y la de Favoritas.

Se guardan en `playlists.json`, en la carpeta de datos de la app. La imagen elegida se copia allí,
recortada a un cuadrado de 600 px, para que no dependa del archivo original.
Expuestas a QML como `player.playlists`. Claves: "favorites" y "playlist:<id>".
"""
import json
import os
import uuid

from PySide6.QtCore import QObject, QStandardPaths, Qt, QUrl, Property, Signal, Slot
from PySide6.QtGui import QImage

from favorites import Favorites
from playlist import PlaylistModel

FAVORITES_KEY = "favorites"
PREFIX = "playlist:"
COVER_PX = 600
MOSAIC = 4  # portadas del mosaico cuando no hay imagen propia


def _local(url: str) -> str:
    u = QUrl(url)
    return u.toLocalFile() if u.isLocalFile() else url


class Playlists(QObject):
    changed = Signal()

    def __init__(self, model: PlaylistModel, favorites: Favorites, folder: str | None = None, parent=None):
        super().__init__(parent)
        self._model = model
        self._favorites = favorites
        if folder is None:
            folder = QStandardPaths.writableLocation(QStandardPaths.StandardLocation.AppDataLocation)
        self._file = os.path.join(folder, "playlists.json")
        self._images = os.path.join(folder, "portadas-playlists")
        self._lists: list[dict] = []  # {"id", "name", "image" (ruta o ""), "paths": [...]}
        try:
            with open(self._file, encoding="utf-8") as f:
                self._lists = [p for p in json.load(f) if isinstance(p, dict) and "id" in p]
        except (OSError, ValueError):
            pass
        self._revision = 0
        # Lo que muestran (cuántas hay, portadas) depende de la biblioteca y de las favoritas
        model.countChanged.connect(self._bump)
        favorites.changed.connect(self._bump)

    # ------------------------------------------------------------- guardar
    def _bump(self):
        self._revision += 1
        self.changed.emit()

    def _save(self):
        os.makedirs(os.path.dirname(self._file), exist_ok=True)
        tmp = self._file + ".tmp"
        with open(tmp, "w", encoding="utf-8") as f:
            json.dump(self._lists, f, ensure_ascii=False, indent=1)
        os.replace(tmp, self._file)  # nunca queda un archivo a medio escribir
        self._bump()

    def _find(self, key: str) -> dict | None:
        if not key.startswith(PREFIX):
            return None
        pid = key[len(PREFIX):]
        return next((p for p in self._lists if p["id"] == pid), None)

    def _paths(self, key: str) -> list[str]:
        if key == FAVORITES_KEY:
            return self._favorites.paths()
        pl = self._find(key)
        return list(pl["paths"]) if pl else []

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
        pl = {"id": uuid.uuid4().hex[:12], "name": name.strip() or "Nueva playlist", "image": "", "paths": []}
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
        return {"key": key, "name": name, "image": QUrl.fromLocalFile(image).toString() if image else "",
                "covers": covers, "count": len(tracks), "duration": sum(t.duration for t in tracks),
                "special": key == FAVORITES_KEY}

    def _items(self):
        row_of = self._row_of()
        result = [self._summary(FAVORITES_KEY, "Favoritas", "", row_of)]
        result += [self._summary(PREFIX + p["id"], p["name"], p["image"], row_of) for p in self._lists]
        return result

    @Slot(str, result="QVariantMap")
    def info(self, key: str):
        row_of = self._row_of()
        if key == FAVORITES_KEY:
            return self._summary(key, "Favoritas", "", row_of)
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
                                                           for p in self._lists], notify=changed)
    revision = Property(int, lambda self: self._revision, notify=changed)
