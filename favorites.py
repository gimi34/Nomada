import json

from PySide6.QtCore import QObject, QSettings, Property, Signal, Slot


class Favorites(QObject):
    """Canciones favoritas (por ruta), de la más reciente a la más antigua.
    Expuesto a QML como `player.favorites`.

    `revision` cambia con cada marca: las vistas la leen en sus bindings para refrescarse.
    """

    changed = Signal()
    toggled = Signal(str)  # ruta

    def __init__(self, parent=None):
        super().__init__(parent)
        try:
            order = [p for p in json.loads(QSettings().value("favorites", "[]", type=str)) if isinstance(p, str)]
        except (ValueError, TypeError):
            order = []
        self._order = list(dict.fromkeys(order))  # sin repetidas, en el orden guardado
        self._paths = set(self._order)
        self._revision = 0

    def contains(self, path: str) -> bool:
        return path in self._paths

    def paths(self) -> list[str]:
        return list(self._order)

    @Slot(str, result=bool)
    def isFavorite(self, path: str) -> bool:
        return path in self._paths

    @Slot(str)
    def toggle(self, path: str):
        if not path:
            return
        if path in self._paths:
            self._paths.discard(path)
            self._order.remove(path)
        else:
            self._paths.add(path)
            self._order.insert(0, path)  # la última marcada, primero
        QSettings().setValue("favorites", json.dumps(self._order))
        self._revision += 1
        self.toggled.emit(path)
        self.changed.emit()

    count = Property(int, lambda self: len(self._paths), notify=changed)
    revision = Property(int, lambda self: self._revision, notify=changed)
