from PySide6.QtCore import QObject, QTimer, Property, Signal, Slot
from PySide6.QtMultimedia import QMediaPlayer


class SleepTimer(QObject):
    """Pausa la música al cabo de unos minutos. Expuesto a QML como `player.sleepTimer`."""

    changed = Signal()

    def __init__(self, media: QMediaPlayer, parent=None):
        super().__init__(parent)
        self._media = media
        self._left = 0  # segundos; 0 = apagado
        self._timer = QTimer(self, interval=1000)
        self._timer.timeout.connect(self._tick)

    @Slot(int)
    def start(self, minutes: int):
        """0 lo cancela."""
        self._left = max(0, minutes) * 60
        self._timer.start() if self._left else self._timer.stop()
        self.changed.emit()

    def _tick(self):
        self._left -= 1
        if self._left <= 0:
            self._timer.stop()
            self._media.pause()
        self.changed.emit()

    remaining = Property(int, lambda self: self._left, notify=changed)
