"""Progreso de los episodios (perfiles de tipo Podcast): dónde se quedó cada uno y si ya se escuchó.

Se guarda en `episodios.json`, en la carpeta de datos de la app: {ruta: [posición ms, duración ms, escuchado]}.
Expuesto a QML como `player.episodes`. Las vistas leen `revision` en sus bindings para refrescarse.
"""
import json
import os

from PySide6.QtCore import QObject, QStandardPaths, QTimer, Property, Signal, Slot

LISTENED_AT = 0.95       # pasado este punto cuenta como escuchado
MIN_RESUME_MS = 10_000   # más cerca del principio, empieza desde cero
END_MARGIN_MS = 15_000   # más cerca del final, también (ya casi terminó)


class Episodes(QObject):
    changed = Signal()

    def __init__(self, folder: str | None = None, parent=None):
        super().__init__(parent)
        if folder is None:
            folder = QStandardPaths.writableLocation(QStandardPaths.StandardLocation.AppDataLocation)
        self._file = os.path.join(folder, "episodios.json")
        self._data: dict[str, list] = {}
        try:
            with open(self._file, encoding="utf-8") as f:
                self._data = {p: v for p, v in json.load(f).items() if isinstance(v, list) and len(v) == 3}
        except (OSError, ValueError, AttributeError):
            pass
        self._revision = 0
        self._dirty = False
        self._save_timer = QTimer(self, singleShot=True, interval=2000)
        self._save_timer.timeout.connect(self.save)

    def _touch(self):
        self._dirty = True
        self._revision += 1
        self.changed.emit()
        self._save_timer.start()

    @Slot()
    def save(self):
        """Escribe el archivo si hay cambios (se llama a menudo: al guardar el estado y al salir)."""
        self._save_timer.stop()
        if not self._dirty:
            return
        self._dirty = False
        os.makedirs(os.path.dirname(self._file), exist_ok=True)
        tmp = self._file + ".tmp"
        with open(tmp, "w", encoding="utf-8") as f:
            json.dump(self._data, f, ensure_ascii=False)
        os.replace(tmp, self._file)  # nunca queda un archivo a medio escribir

    # ---------------------------------------------------------------- reproductor
    def resume_at(self, path: str) -> int:
        """Desde dónde seguir: 0 si nunca se empezó, si ya se escuchó o si estaba casi al final."""
        pos, duration, listened = self._data.get(path, (0, 0, False))
        if listened or pos < MIN_RESUME_MS or (duration and pos > duration - END_MARGIN_MS):
            return 0
        return int(pos)

    def update(self, path: str, position: int, duration: int):
        """Dónde va: pasado el 95 % queda como escuchado."""
        if not path or duration <= 0:
            return
        _, _, listened = self._data.get(path, (0, 0, False))
        listened = listened or position >= duration * LISTENED_AT
        self._data[path] = [int(position), int(duration), listened]
        self._touch()

    def finished(self, path: str, duration: int):
        if path:
            self._data[path] = [0, int(duration), True]
            self._touch()

    # ------------------------------------------------------------------------ QML
    @Slot(str, result=float)
    def progress(self, path: str) -> float:
        """De 0 a 1 (0 = sin empezar o ya escuchado)."""
        pos, duration, listened = self._data.get(path, (0, 0, False))
        return 0.0 if listened or not duration else min(1.0, pos / duration)

    @Slot(str, result=bool)
    def listened(self, path: str) -> bool:
        return self._data.get(path, (0, 0, False))[2]

    @Slot(str, bool)
    def setListened(self, path: str, listened: bool):
        """Marcar a mano. Al marcarlo (o desmarcarlo) vuelve a empezar desde el principio."""
        if path:
            _, duration, _ = self._data.get(path, (0, 0, False))
            self._data[path] = [0, duration, bool(listened)]
            self._touch()

    revision = Property(int, lambda self: self._revision, notify=changed)
