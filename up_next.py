import bisect

from PySide6.QtCore import QObject, Property, Signal, Slot

from playlist import PlaylistModel


class UpNext(QObject):
    """Cola de reproducción: canciones elegidas a mano que suenan antes de seguir con la lista.

    Guarda índices de `PlaylistModel`; `Player` la consulta al pasar a la siguiente.
    Expuesta a QML como `player.upNext`.
    """

    changed = Signal()

    def __init__(self, model: PlaylistModel, parent=None):
        super().__init__(parent)
        self._model = model
        self._rows: list[int] = []

    # ------------------------------------------------------------ para Player
    def peek(self) -> int | None:
        return self._rows[0] if self._rows else None

    def pop(self):
        if self._rows:
            del self._rows[0]
            self.changed.emit()

    def rows(self) -> list[int]:
        return list(self._rows)

    def set_rows(self, rows: list[int]):
        self._rows = [r for r in rows if isinstance(r, int) and 0 <= r < len(self._model)]
        self.changed.emit()

    def removed(self, gone: list[int]):
        """Ajusta los índices tras quitar esas filas de la lista."""
        if not self._rows or not gone:
            return
        gone_set = set(gone)
        ordered = sorted(gone)
        self._rows = [r - bisect.bisect_left(ordered, r) for r in self._rows if r not in gone_set]
        self.changed.emit()

    # ---------------------------------------------------------------- para QML
    @Slot(int)
    def playNext(self, row: int):
        if 0 <= row < len(self._model):
            self._rows.insert(0, row)
            self.changed.emit()

    @Slot(int)
    def add(self, row: int):
        if 0 <= row < len(self._model):
            self._rows.append(row)
            self.changed.emit()

    @Slot(int)
    def removeAt(self, pos: int):
        if 0 <= pos < len(self._rows):
            del self._rows[pos]
            self.changed.emit()

    @Slot(int, int)
    def move(self, pos: int, to: int):
        if 0 <= pos < len(self._rows) and 0 <= to < len(self._rows):
            self._rows.insert(to, self._rows.pop(pos))
            self.changed.emit()

    @Slot()
    def clear(self):
        if self._rows:
            self._rows.clear()
            self.changed.emit()

    def _items(self):
        items = []
        for row in self._rows:
            t = self._model.at(row)
            items.append({"row": row, "path": t.path, "title": t.title, "artist": t.artist, "duration": t.duration,
                          "cover": self._model.cover_url(t)})
        return items

    items = Property("QVariantList", _items, notify=changed)
    count = Property(int, lambda self: len(self._rows), notify=changed)
