"""Caché en disco de las etiquetas de cada canción, para no abrir los 1500 archivos al arrancar,
y del volumen que analiza Nómada (`loudness.py`) para las que no traen ReplayGain.

Una entrada vale mientras el archivo conserve su tamaño y su fecha de modificación (editar las
etiquetas cambia la fecha). Se guarda en `etiquetas.json`, en la carpeta de datos de la app.
"""
import dataclasses
import json
import os
import stat

from PySide6.QtCore import QStandardPaths

from metadata import Track, is_remote, read_track

VERSION = 3  # súbelo si cambia lo que read_track extrae: invalida toda la caché (2: sin «Artista desconocido», 3: género)
_FIELDS = [f.name for f in dataclasses.fields(Track)][1:]  # todos menos la ruta


def is_complete(entry: list) -> bool:
    """Un análisis de volumen con sonoridad y True Peak (los anteriores solo guardaban la ganancia)."""
    return len(entry) >= 5


class TagCache:
    def __init__(self, folder: str | None = None):
        if folder is None:
            folder = QStandardPaths.writableLocation(QStandardPaths.StandardLocation.AppDataLocation)
        self._file = os.path.join(folder, "etiquetas.json")
        self._old: dict[str, list] = {}
        self._new: dict[str, list] = {}  # las leídas en esta sesión y las de `retain`: las borradas se van solas
        self._old_gains: dict[str, list] = {}
        # ruta -> [fecha, tamaño, ganancia dB, LUFS, True Peak dBTP]; todo None si no se pudo analizar.
        # Las de versiones anteriores solo traen [fecha, tamaño, ganancia]: valen hasta volver a analizarlas
        self._gains: dict[str, list] = {}
        try:
            with open(self._file, encoding="utf-8") as f:
                data = json.load(f)
            if data.get("version") == VERSION:
                self._old = data["tracks"]
                self._old_gains = data.get("gains", {})
        except (OSError, ValueError, AttributeError, KeyError):
            pass
        self._dirty = False

    def read(self, path: str) -> Track | None:
        """Las etiquetas de `path` (None si no existe o no es un archivo)."""
        try:
            st = os.stat(path)
        except OSError:
            return None
        if not stat.S_ISREG(st.st_mode):
            return None
        entry = self._old.get(path)
        if entry and entry[0] == st.st_mtime_ns and entry[1] == st.st_size and len(entry) == 2 + len(_FIELDS):
            track = Track(path, *entry[2:])
        else:
            track = read_track(path)
            entry = [st.st_mtime_ns, st.st_size] + [getattr(track, f) for f in _FIELDS]
            self._dirty = True
        self._new[path] = entry
        gain = self._old_gains.get(path)
        if gain and gain[0] == st.st_mtime_ns and gain[1] == st.st_size:
            self._gains[path] = gain
        elif gain:
            self._dirty = True  # el archivo cambió: hay que volver a analizarlo
        return track

    def missing(self, paths) -> int:
        """Cuántas de esas rutas no están en la caché (leerlas abre cada archivo). Sin tocar el disco."""
        return sum(1 for path in paths if path not in self._new and path not in self._old and not is_remote(path))

    def retain(self, paths):
        """Conserva sin leerlas las entradas de esas rutas (las listas de los otros perfiles): si no,
        al guardar saldrían de la caché y cambiar de perfil volvería a abrir todos sus archivos.
        Siguen valiendo solo mientras el archivo no cambie: eso se comprueba al leerlas."""
        for path in paths:
            if path not in self._new and path in self._old:
                self._new[path] = self._old[path]
            if path not in self._gains and path in self._old_gains:
                self._gains[path] = self._old_gains[path]

    # ------------------------------------------------------------ volumen
    def gains(self) -> dict[str, list]:
        """Análisis de volumen válidos (no lo modifiques: usa set_gain)."""
        return self._gains

    def gain(self, path: str) -> float | None:
        entry = self._gains.get(path)
        return entry[2] if entry else None

    def loudness(self, path: str) -> tuple[float | None, float | None]:
        """(LUFS, True Peak dBTP) analizados; None los que no se conocen."""
        entry = self._gains.get(path)
        return (entry[3], entry[4]) if entry and is_complete(entry) else (None, None)

    def set_gain(self, path: str, mtime_ns: int, size: int, gain: float | None,
                 lufs: float | None = None, true_peak: float | None = None):
        self._gains[path] = [mtime_ns, size, gain, lufs, true_peak]
        self._dirty = True

    def save(self):
        """Escribe la caché si algo cambió (incluido que ya no esté alguna canción)."""
        if not self._dirty and self._new.keys() == self._old.keys():
            return
        try:
            os.makedirs(os.path.dirname(self._file), exist_ok=True)
            tmp = self._file + ".tmp"
            with open(tmp, "w", encoding="utf-8") as f:
                json.dump({"version": VERSION, "tracks": self._new, "gains": self._gains}, f,
                          ensure_ascii=False, separators=(",", ":"))
            os.replace(tmp, self._file)  # nunca queda a medio escribir
        except OSError:
            return  # sin caché el próximo arranque solo es más lento
        self._old, self._dirty = dict(self._new), False
