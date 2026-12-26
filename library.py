"""Carpetas de la biblioteca: se escanean al abrir y se vigilan para añadir solas las canciones nuevas.

El escaneo (recorrer carpetas y leer etiquetas) va en `QThreadPool`: con muchas canciones nuevas
pasaría con creces de los 50 ms que puede bloquearse la interfaz.
"""
import json
import os
import time
from pathlib import Path

from PySide6.QtCore import QFileSystemWatcher, QObject, QRunnable, QThreadPool, QTimer, Property, Signal, Slot

from metadata import AUDIO_EXTENSIONS, is_remote, read_track
from profiles import profile_settings

RESCAN_DELAY_MS = 2000  # tras un cambio en disco: esperar a que termine de copiarse


def path_key(path: str) -> str:
    """Forma comparable de una ruta (en Windows no distingue mayúsculas ni barras)."""
    return os.path.normcase(os.path.abspath(path))


def collect_audio_files(path: str) -> list[str]:
    if os.path.isdir(path):
        found = []
        for root, dirs, files in os.walk(path):
            dirs.sort()
            found += [os.path.join(root, f) for f in sorted(files)
                      if Path(f).suffix.lower() in AUDIO_EXTENSIONS]
        return found
    if os.path.isfile(path) and Path(path).suffix.lower() in AUDIO_EXTENSIONS:
        return [path]
    return []


def top_folders(paths) -> list[str]:
    """Las carpetas que contienen esas rutas, sin las que ya están dentro de otra."""
    dirs = sorted({os.path.dirname(os.path.abspath(p)) for p in paths}, key=path_key)
    result = []
    for d in dirs:
        if not any(path_key(d).startswith(path_key(r).rstrip("\\/") + os.sep) for r in result):
            result.append(d)
    return result


def _inside(path_k: str, folder_k: str) -> bool:
    return path_k.startswith(folder_k.rstrip("\\/") + os.sep)


class _ScanJob(QRunnable):
    def __init__(self, generation: int, folders: list[str], known: set[str], done):
        super().__init__()
        self._generation, self._folders, self._known, self._done = generation, folders, known, done

    def run(self):
        new, seen, dirs = [], set(), []
        for folder in self._folders:
            for root, subdirs, _files in os.walk(folder):
                dirs.append(root)
            for p in collect_audio_files(folder):
                k = path_key(p)
                seen.add(k)
                if k not in self._known:
                    new.append(p)
        folder_keys = [path_key(f) for f in self._folders]
        # Canciones de estas carpetas que ya no están en disco
        missing = [k for k in self._known if k not in seen and any(_inside(k, f) for f in folder_keys)
                   and not os.path.exists(k)]
        self._done.emit(self._generation, [read_track(p) for p in new], missing, dirs)


class Library(QObject):
    """Expuesta a QML como `player.library`."""

    foldersChanged = Signal()
    scanningChanged = Signal()
    found = Signal(list)          # Track nuevos
    missing = Signal(list)        # claves (`path_key`) de canciones borradas del disco
    folderRemoved = Signal(str)   # carpeta que se quitó: sus canciones salen de la lista
    # Al terminar cada escaneo: cuántas canciones entraron y cuántas salieron (para avisarlo)
    scanFinished = Signal(int, int, arguments=["added", "removed"])
    _done = Signal(int, object, object, object)  # desde el hilo del escaneo (en cola)

    def __init__(self, known_paths, parent=None):
        """`known_paths()`: rutas que ya están en la lista."""
        super().__init__(parent)
        self._known_paths = known_paths
        self._folders = self._read_folders()
        self._generation = 0  # sube al cambiar de perfil: el escaneo que siga en marcha se descarta
        self._scanning = False
        self._again = False
        self._last_scan = 0.0  # time.monotonic() del último escaneo terminado
        self._watcher = QFileSystemWatcher(self)
        self._watcher.directoryChanged.connect(lambda _path: self._rescan_timer.start())
        self._rescan_timer = QTimer(self, singleShot=True, interval=RESCAN_DELAY_MS)
        self._rescan_timer.timeout.connect(self.rescan)
        self._done.connect(self._on_done)

    @staticmethod
    def _read_folders() -> list[str] | None:
        raw = profile_settings().value("folders", None, type=str)
        try:
            return json.loads(raw) if raw else None  # None = nunca se configuró
        except ValueError:
            return None

    def reload(self):
        """Otro perfil: deja de vigilar las carpetas del anterior y escanea las suyas."""
        self._rescan_timer.stop()
        self._generation += 1
        self._again = False
        if self._watcher.directories():
            self._watcher.removePaths(self._watcher.directories())
        self._folders = self._read_folders()
        self.foldersChanged.emit()
        self.start()

    def start(self):
        """Al abrir: la primera vez adopta las carpetas de la música que ya había en la lista."""
        if self._folders is None:
            self._folders = top_folders([p for p in self._known_paths() if not is_remote(p)])
            self._save()
        self.rescan()

    def _save(self):
        profile_settings().setValue("folders", json.dumps(self._folders))
        self.foldersChanged.emit()

    # ------------------------------------------------------------- acciones
    def add_folder(self, path: str):
        path = os.path.abspath(path)
        if not os.path.isdir(path):
            return
        k = path_key(path)
        if any(k == path_key(f) or _inside(k, path_key(f)) for f in self._folders or []):
            self.rescan()  # ya está dentro de una carpeta vigilada
            return
        # Una carpeta que contiene a otras ya vigiladas las sustituye
        self._folders = [f for f in (self._folders or []) if not _inside(path_key(f), k)] + [path]
        self._save()
        self.rescan()

    @Slot(str)
    def removeFolder(self, path: str):
        if path in (self._folders or []):
            self._folders.remove(path)
            self._save()
            self.folderRemoved.emit(path)
            self.rescan()

    def disk_changed(self):
        """Aviso de fuera de que algo cambió (en Android, el índice de música del sistema: ve lo que
        copia el PC por USB o guardan otras apps, que el vigilante de carpetas no siempre ve).
        Se espera un poco, como con el vigilante: los avisos llegan en ráfagas mientras se copia."""
        if self._folders:
            self._rescan_timer.start()

    def rescan_if_stale(self, max_age_s: float):
        """Escanea si el último escaneo tiene más de `max_age_s` segundos (al volver a la app)."""
        if self._folders and not self._scanning and time.monotonic() - self._last_scan > max_age_s:
            self.rescan()

    @Slot()
    def rescan(self):
        if self._folders is None:
            return
        if self._scanning:
            self._again = True
            return
        self._scanning = True
        self.scanningChanged.emit()
        known = {path_key(p) for p in self._known_paths() if not is_remote(p)}  # las de Navidrome no son archivos
        QThreadPool.globalInstance().start(_ScanJob(self._generation, list(self._folders), known, self._done))

    def _on_done(self, generation, tracks, missing, dirs):
        if generation == self._generation:  # si no, es de las carpetas de otro perfil
            watched = set(self._watcher.directories())
            wanted = set(dirs)
            if watched - wanted:
                self._watcher.removePaths(list(watched - wanted))
            if wanted - watched:
                self._watcher.addPaths(list(wanted - watched))
            if missing:
                self.missing.emit(missing)
            if tracks:
                self.found.emit(tracks)
            self._last_scan = time.monotonic()
            self.scanFinished.emit(len(tracks), len(missing))
        self._scanning = False
        self.scanningChanged.emit()
        if self._again:
            self._again = False
            self.rescan()

    folders = Property("QVariantList", lambda self: list(self._folders or []), notify=foldersChanged)
    scanning = Property(bool, lambda self: self._scanning, notify=scanningChanged)

    @staticmethod
    def contains(folder: str, path: str) -> bool:
        return _inside(path_key(path), path_key(folder))
