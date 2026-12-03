import hashlib

from PySide6.QtCore import QBuffer, QByteArray, QIODevice, Qt
from PySide6.QtGui import QImage, QImageReader
from PySide6.QtQuick import QQuickImageProvider

from metadata import Track, read_cover


class CoverProvider(QQuickImageProvider):
    """Sirve carátulas embebidas a QML como image://cover/<clave>."""

    def __init__(self):
        super().__init__(QQuickImageProvider.ImageType.Image)
        self._paths: dict[str, str] = {}

    def url_for(self, track: Track | None) -> str:
        if track is None or not track.has_cover:
            return ""
        key = hashlib.sha1(track.path.encode("utf-8")).hexdigest()
        self._paths[key] = track.path
        return f"image://cover/{key}"

    def requestImage(self, id, size, requestedSize):
        path = self._paths.get(id)
        data = read_cover(path) if path else None
        if not data:
            return QImage()
        # Decodifica ya al tamaño pedido: el JPEG se reduce al descomprimir (hay carátulas de 4000 px
        # y la fila pide 105). ~3 veces más rápido que decodificar entera y escalar; ver el registro de optimizaciones.
        buffer = QBuffer()
        buffer.setData(QByteArray(data))
        buffer.open(QIODevice.OpenModeFlag.ReadOnly)
        reader = QImageReader(buffer)
        full = reader.size()
        if full.isValid() and requestedSize.width() > 0 and requestedSize.height() > 0:
            reader.setScaledSize(full.scaled(requestedSize, Qt.AspectRatioMode.KeepAspectRatioByExpanding))
        return reader.read()
