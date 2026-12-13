"""Crossfade: el final de una canción se funde con el principio de la siguiente.

Solo hay un QMediaPlayer. Unos segundos antes del final, `QAudioDecoder` decodifica el
principio de la siguiente canción (la "intro"); el hilo de audio la mezcla con el final de
la actual y, al terminar esta, la siguiente se carga desde donde acaba la intro.
"""
import numpy as np
from PySide6.QtCore import QObject
from PySide6.QtMultimedia import QAudioDecoder

from audio_engine import CHANNELS, AudioEngine, _float_format
from navidrome import media_url


class Crossfade(QObject):
    def __init__(self, engine: AudioEngine, parent=None):
        super().__init__(parent)
        self._engine = engine
        self._decoder = QAudioDecoder(self)
        self._decoder.bufferReady.connect(self._on_buffer)
        self._decoder.finished.connect(self._arm)  # canción más corta que la intro
        self._decoder.error.connect(lambda *_: self._decoder.stop())  # sin intro: paso normal
        self._chunks = None
        self.index = -1    # canción preparada como siguiente (-1 = ninguna)
        self.start_ms = 0  # desde dónde sonará la siguiente (0 = la intro no llegó a tiempo)

    def prepare(self, index: int, path: str, gains, seconds: int, end_ms: int):
        self.cancel()
        self.index = index
        self._gains = np.array(gains, np.float32)
        self._fade = (end_ms - seconds * 1000, end_ms)
        self._chunks = []
        self._frames = 0
        self._need = seconds * self._engine.rate()
        self._decoder.setAudioFormat(_float_format(self._engine.rate()))
        self._decoder.setSource(media_url(path))  # también el stream de Navidrome
        self._decoder.start()

    def cancel(self):
        self._chunks = None
        self._decoder.stop()
        self.index, self.start_ms = -1, 0

    def _on_buffer(self):
        buffer = self._decoder.read()
        if self._chunks is None or not buffer.isValid():
            return
        samples = np.frombuffer(buffer.constData(), np.float32).reshape(-1, CHANNELS)
        self._chunks.append(samples * self._gains)
        self._frames += len(samples)
        if self._frames >= self._need:
            self._arm()

    def _arm(self):
        if not self._chunks:
            return
        rate = self._engine.rate()
        self.start_ms = min(self._frames, self._need) * 1000 // rate
        intro = np.concatenate(self._chunks)[:self.start_ms * rate // 1000]
        self._chunks = None
        self._decoder.stop()
        self._engine.crossfade(intro, *self._fade)
