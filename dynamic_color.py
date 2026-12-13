"""Colores sacados de la portada que suena (tema «Dinámico»).

De la portada salen dos colores: el **fondo** (el tono que más superficie ocupa, con la saturación
que de verdad tiene) y el **acento** (el color vivo que más pesa). Una portada en blanco y negro da
un tema gris, no el naranja por defecto; una apagada da un acento apagado.

Decodificar una carátula (a veces de 3000×3000) cuesta decenas de ms: se hace en `QThreadPool`,
y solo mientras el tema dinámico está elegido (`active`).
"""
import colorsys

import numpy as np
from PySide6.QtCore import QBuffer, QByteArray, QObject, QRunnable, QSize, Qt, QThreadPool, Property, Signal
from PySide6.QtGui import QImage, QImageReader

from metadata import read_cover

SAMPLE = 64          # la portada se analiza reducida a 64×64
BINS = 36            # sectores de 10° del círculo de tonos
COLORFUL = 0.10      # croma mínima para que un píxel cuente como «de color»
NEUTRAL_ACCENT = "#c2c2c2"
NEUTRAL_BASE = "#4d4d4d"


def _hex(rgb) -> str:
    return "#%02x%02x%02x" % tuple(round(min(max(c, 0), 1) * 255) for c in rgb)


def _dominant(bins: np.ndarray, weight: np.ndarray) -> np.ndarray:
    """Máscara de los píxeles del tono que más pesa. El histograma se suaviza con sus vecinos para
    que un color repartido entre dos sectores no pierda contra otro que cae entero en uno."""
    hist = np.bincount(bins, weights=weight, minlength=BINS)
    best = (hist + 0.5 * (np.roll(hist, 1) + np.roll(hist, -1))).argmax()
    return (bins - best + 1) % BINS <= 2  # el sector ganador y sus dos vecinos


def palette_from_image(image: QImage) -> tuple[str, str]:
    """(acento, fondo) de la imagen, como "#rrggbb". El acento ya viene aclarado para leerse sobre
    fondo oscuro; del fondo solo importan tono y saturación. ("", "") si la imagen está vacía."""
    image = image.convertToFormat(QImage.Format.Format_RGB32)
    h, w = image.height(), image.width()
    if not h or not w:
        return "", ""
    raw = np.frombuffer(image.constBits(), np.uint8, count=image.sizeInBytes())
    bgr = raw.reshape(h, image.bytesPerLine() // 4, 4)[:, :w, :3].reshape(-1, 3).astype(np.float32) / 255
    rgb = bgr[:, ::-1]
    high, low = rgb.max(axis=1), rgb.min(axis=1)
    chroma = high - low
    delta = np.maximum(chroma, 1e-6)
    r, g, b = rgb[:, 0], rgb[:, 1], rgb[:, 2]
    hue = np.select([high == r, high == g], [((g - b) / delta) % 6, (b - r) / delta + 2], (r - g) / delta + 4) / 6
    bins = np.minimum((hue * BINS).astype(int), BINS - 1)
    colorful = (chroma > COLORFUL) & (high > 0.12)
    share = colorful.mean()

    # Fondo: el tono con más superficie; cuanto menos color tenga la portada, más gris
    if share >= 0.15:
        pixels = rgb[colorful][_dominant(bins[colorful], np.ones(colorful.sum()))]
        hh, _, ss = colorsys.rgb_to_hls(*pixels.mean(axis=0))
        base = _hex(colorsys.hls_to_rgb(hh, 0.3, min(ss, 0.7) * min(1.0, share / 0.5)))
    else:
        base = NEUTRAL_BASE

    # Acento: superficie × viveza, así un detalle chillón diminuto no le gana a lo que domina
    weight = np.where(colorful & (high > 0.2), chroma, 0)
    if weight.sum() < 0.015 * len(rgb):
        return NEUTRAL_ACCENT, base
    chosen = _dominant(bins, weight) & (weight > 0)
    mean = (rgb[chosen] * weight[chosen, None]).sum(axis=0) / weight[chosen].sum()
    hh, ll, ss = colorsys.rgb_to_hls(*mean)
    # Aclarar para que se lea sobre fondo oscuro, pero respetando lo apagado o lo vivo que era
    # (un poco más saturado: promediar píxeles parecidos siempre lo apaga algo)
    accent = _hex(colorsys.hls_to_rgb(hh, min(max(ll, 0.6), 0.74), min(max(ss * 1.2, 0.3), 0.9)))
    return accent, base


def palette_from_bytes(data: bytes) -> tuple[str, str]:
    buffer = QBuffer()
    buffer.setData(QByteArray(data))
    reader = QImageReader(buffer)
    size = reader.size()
    if size.isValid() and size.width() > SAMPLE:
        # El decodificador de JPEG reduce al decodificar: mucho más rápido que decodificar entero
        reader.setScaledSize(size.scaled(QSize(SAMPLE, SAMPLE), Qt.AspectRatioMode.KeepAspectRatio))
    image = reader.read()
    return palette_from_image(image) if not image.isNull() else ("", "")



class _Job(QRunnable):
    def __init__(self, path: str, token: int, done):
        super().__init__()
        self._path, self._token, self._done = path, token, done

    def run(self):
        data = read_cover(self._path)
        self._done.emit(self._token, *(palette_from_bytes(data) if data else ("", "")))


class CoverAccent(QObject):
    """Expuesto a QML como `player.coverAccent`: `color` (acento) y `base` (tono del fondo);
    los dos son "" si no hay portada."""

    changed = Signal()
    activeChanged = Signal()
    _done = Signal(int, str, str)

    def __init__(self, current_track, parent=None):
        """`current_track()`: el Track que suena (o None)."""
        super().__init__(parent)
        self._current_track = current_track
        self._active = False
        self._color = ""
        self._base = ""
        self._token = 0
        self._done.connect(self._on_done)

    def refresh(self):
        self._token += 1  # un resultado viejo que llegue tarde se ignora
        track = self._current_track() if self._active else None
        if track is None or not track.has_cover:
            self._set("", "")
            return
        QThreadPool.globalInstance().start(_Job(track.path, self._token, self._done))

    def _on_done(self, token: int, color: str, base: str):
        if token == self._token:
            self._set(color, base)

    def _set(self, color: str, base: str):
        if (color, base) != (self._color, self._base):
            self._color, self._base = color, base
            self.changed.emit()

    def _set_active(self, value):
        if bool(value) != self._active:
            self._active = bool(value)
            self.activeChanged.emit()
            self.refresh()

    color = Property(str, lambda self: self._color, notify=changed)
    base = Property(str, lambda self: self._base, notify=changed)
    active = Property(bool, lambda self: self._active, _set_active, notify=activeChanged)
