"""Color de acento sacado de la portada que suena (tema «Dinámico»).

Decodificar una carátula (a veces de 3000×3000) cuesta decenas de ms: se hace en `QThreadPool`,
y solo mientras el tema dinámico está elegido (`active`).
"""
import colorsys

import numpy as np
from PySide6.QtCore import QBuffer, QByteArray, QObject, QRunnable, QSize, Qt, QThreadPool, Property, Signal
from PySide6.QtGui import QImage, QImageReader

from metadata import read_cover

SAMPLE = 64  # la portada se analiza reducida a 64×64


def accent_from_image(image: QImage) -> str:
    """El color más vivo y abundante de la imagen, aclarado para leerse sobre fondo oscuro.
    Devuelve "" si la imagen es casi gris (se usa el acento por defecto)."""
    image = image.convertToFormat(QImage.Format.Format_RGB32)
    h, w = image.height(), image.width()
    if not h or not w:
        return ""
    raw = np.frombuffer(image.constBits(), np.uint8, count=image.sizeInBytes())
    bgr = raw.reshape(h, image.bytesPerLine() // 4, 4)[:, :w, :3].reshape(-1, 3).astype(np.float32) / 255
    rgb = bgr[:, ::-1]
    high, low = rgb.max(axis=1), rgb.min(axis=1)
    sat = np.where(high > 0, (high - low) / np.maximum(high, 1e-6), 0)
    weight = sat * high * (high > 0.15)  # lo vivo pesa más; lo casi negro no cuenta
    if weight.sum() < 0.02 * len(rgb):
        return ""
    # Tono predominante: histograma de 24 sectores ponderado por la viveza
    delta = np.maximum(high - low, 1e-6)
    r, g, b = rgb[:, 0], rgb[:, 1], rgb[:, 2]
    hue = np.select([high == r, high == g], [((g - b) / delta) % 6, (b - r) / delta + 2], (r - g) / delta + 4) / 6
    bins = np.minimum((hue * 24).astype(int), 23)
    best = np.bincount(bins, weights=weight, minlength=24).argmax()
    chosen = bins == best
    mean = (rgb[chosen] * weight[chosen, None]).sum(axis=0) / weight[chosen].sum()
    hh, ll, ss = colorsys.rgb_to_hls(*mean)
    r, g, b = colorsys.hls_to_rgb(hh, min(max(ll, 0.58), 0.72), max(ss, 0.55))
    return "#%02x%02x%02x" % (round(r * 255), round(g * 255), round(b * 255))


def accent_from_bytes(data: bytes) -> str:
    buffer = QBuffer()
    buffer.setData(QByteArray(data))
    reader = QImageReader(buffer)
    size = reader.size()
    if size.isValid() and size.width() > SAMPLE:
        # El decodificador de JPEG reduce al decodificar: mucho más rápido que decodificar entero
        reader.setScaledSize(size.scaled(QSize(SAMPLE, SAMPLE), Qt.AspectRatioMode.KeepAspectRatio))
    image = reader.read()
    return accent_from_image(image) if not image.isNull() else ""



class _Job(QRunnable):
    def __init__(self, path: str, token: int, done):
        super().__init__()
        self._path, self._token, self._done = path, token, done

    def run(self):
        data = read_cover(self._path)
        self._done.emit(self._token, accent_from_bytes(data) if data else "")


class CoverAccent(QObject):
    """Expuesto a QML como `player.coverAccent`: `color` es "" si no hay portada o es gris."""

    changed = Signal()
    activeChanged = Signal()
    _done = Signal(int, str)

    def __init__(self, current_track, parent=None):
        """`current_track()`: el Track que suena (o None)."""
        super().__init__(parent)
        self._current_track = current_track
        self._active = False
        self._color = ""
        self._token = 0
        self._done.connect(self._on_done)

    def refresh(self):
        self._token += 1  # un resultado viejo que llegue tarde se ignora
        track = self._current_track() if self._active else None
        if track is None or not track.has_cover:
            self._set("")
            return
        QThreadPool.globalInstance().start(_Job(track.path, self._token, self._done))

    def _on_done(self, token: int, color: str):
        if token == self._token:
            self._set(color)

    def _set(self, color: str):
        if color != self._color:
            self._color = color
            self.changed.emit()

    def _set_active(self, value):
        if bool(value) != self._active:
            self._active = bool(value)
            self.activeChanged.emit()
            self.refresh()

    color = Property(str, lambda self: self._color, notify=changed)
    active = Property(bool, lambda self: self._active, _set_active, notify=activeChanged)
