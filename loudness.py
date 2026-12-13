"""Igualar volumen sin etiquetas: Nómada mide el volumen percibido de cada canción.

Mide como ReplayGain 2.0 (ITU-R BS.1770 / EBU R128): filtro K, bloques de 400 ms con 75 % de
solape, compuerta absoluta (-70 LUFS) y relativa (-10 LU). La ganancia lleva la canción a -18 LUFS
y el pico la limita para no saturar. `LoudnessScanner` analiza la biblioteca en su propio hilo y
guarda cada resultado en `TagCache` (junto a las etiquetas, con la misma validez por archivo).
"""
import functools
import math
import multiprocessing
import os
import queue
import threading

import numpy as np
from numpy.lib.stride_tricks import sliding_window_view
from PySide6.QtCore import QEventLoop, QObject, QRunnable, QThreadPool, QTimer, QUrl, Property, Signal, Slot
from PySide6.QtMultimedia import QAudioDecoder

from audio_engine import CHANNELS, _float_format
from metadata import is_remote

RATE = 48000             # se decodifica a 48 kHz, la frecuencia de referencia de BS.1770
REFERENCE_LUFS = -18.0   # ReplayGain 2.0
_SEG = RATE // 10        # 100 ms: los bloques de 400 ms avanzan de 100 en 100
_FRAME = 10 * _SEG       # cada FFT filtra 1 s de audio...
_CTX = 1152              # ...con 24 ms de contexto (fuera queda ~1e-6 dB de la respuesta del filtro)
_NFFT = _FRAME + _CTX    # 49152 = 2^14·3: FFT rápida
_BATCH = 2               # tramas por lote: ~2 s de audio (~5 ms de cálculo cada vez)
_SAVE_EVERY = 25         # canciones analizadas entre guardados
_TIMEOUT_MS = 5 * 60_000  # una canción que no termina de decodificarse no frena el resto


def k_filter(rate: int = RATE):
    """Coeficientes (b0, b1, b2, a1, a2) de las dos etapas del filtro K (fórmulas de libebur128)."""
    k = math.tan(math.pi * 1681.974450955533 / rate)
    q = 0.7071752369554196
    vh = 10 ** (3.999843853973347 / 20)
    vb = vh ** 0.4996667741545416
    a0 = 1 + k / q + k * k
    shelf = ((vh + vb * k / q + k * k) / a0, 2 * (k * k - vh) / a0, (vh - vb * k / q + k * k) / a0,
             2 * (k * k - 1) / a0, (1 - k / q + k * k) / a0)
    k = math.tan(math.pi * 38.13547087602444 / rate)
    q = 0.5003270373238773
    a0 = 1 + k / q + k * k
    highpass = (1.0, -2.0, 1.0, 2 * (k * k - 1) / a0, (1 - k / q + k * k) / a0)
    return shelf, highpass


@functools.cache
def _spectrum() -> np.ndarray:
    """Respuesta en frecuencia del filtro K para filtrar por FFT (solapar-y-guardar)."""
    x = np.zeros(_CTX + 1)
    x[0] = 1.0
    for b0, b1, b2, a1, a2 in k_filter():
        y = np.empty_like(x)
        x1 = x2 = y1 = y2 = 0.0
        for i, v in enumerate(x):  # una sola vez: 1153 muestras
            out = b0 * v + b1 * x1 + b2 * x2 - a1 * y1 - a2 * y2
            x2, x1, y2, y1 = x1, v, y1, out
            y[i] = out
        x = y
    return np.fft.rfft(x, _NFFT)


class LoudnessMeter:
    """Recibe el audio en trozos (float32, N×2 a 48 kHz) y da el volumen integrado al final."""

    def __init__(self):
        # Por canal (canales × muestras) y en float64: así la FFT de numpy es más rápida que intercalada o en float32
        self._data = [np.zeros((CHANNELS, _CTX))]  # el filtro arranca en reposo
        self._frames = _CTX
        self._energy: list[np.ndarray] = []  # energía filtrada de cada segmento de 100 ms
        self.peak = 0.0

    def feed(self, samples: np.ndarray):
        if len(samples) == 0:
            return
        self.peak = max(self.peak, float(np.abs(samples).max()))
        self._data.append(samples.T.astype(np.float64))
        self._frames += len(samples)
        if self._frames >= _CTX + _BATCH * _FRAME:
            self._process()

    def _process(self, final: bool = False):
        """Filtra por solapar-y-guardar y anota la energía de cada segmento de 100 ms."""
        data = np.concatenate(self._data, axis=1)
        segments = (data.shape[1] - _CTX) // _SEG
        if final:  # completar la última trama con ceros y quedarse solo con sus segmentos enteros
            data = np.pad(data, ((0, 0), (0, (_CTX - data.shape[1]) % _FRAME)))
        n = (data.shape[1] - _CTX) // _FRAME
        if n > 0:
            frames = sliding_window_view(data, _NFFT, axis=1)[:, ::_FRAME][:, :n]  # (canales, n, NFFT)
            y = np.fft.irfft(np.fft.rfft(frames, axis=-1) * _spectrum(), _NFFT, axis=-1)[..., _CTX:]
            y = y.reshape(CHANNELS, n, 10, _SEG)
            energy = np.einsum("cisk,cisk->is", y, y).ravel()  # suma de canales y muestras
            self._energy.append(energy[:segments] if final else energy)
            data = data[:, n * _FRAME:]
        self._data, self._frames = [data], data.shape[1]

    def loudness(self, mono: bool = False) -> float | None:
        """LUFS integrados (None si dura menos de 400 ms o es silencio). `mono`: el canal se duplicó al decodificar."""
        self._process(final=True)
        e = np.concatenate(self._energy) if self._energy else np.zeros(0)
        if len(e) < 4:
            return None
        z = (e[:-3] + e[1:-2] + e[2:-1] + e[3:]) / (4 * _SEG) / (2 if mono else 1)
        with np.errstate(divide="ignore"):
            level = -0.691 + 10 * np.log10(z)
        z, level = z[level > -70], level[level > -70]
        if not len(z):
            return None
        relative = -0.691 + 10 * math.log10(z.mean()) - 10
        return -0.691 + 10 * math.log10(z[level > relative].mean())


def track_gain(lufs: float, peak: float) -> float:
    gain = REFERENCE_LUFS - lufs
    if peak > 0:
        gain = min(gain, -20 * math.log10(peak))
    return round(gain, 2)


def analyze(path: str) -> float | None:
    """Ganancia ReplayGain (dB) de un archivo. Bloquea y retiene el GIL a ratos: va en el proceso hijo."""
    from mutagen import File as MutagenFile
    try:
        mono = getattr(MutagenFile(path).info, "channels", 2) == 1
    except Exception:
        mono = False
    decoder = QAudioDecoder()
    decoder.setAudioFormat(_float_format(RATE))
    decoder.setSource(QUrl.fromLocalFile(path))
    meter = LoudnessMeter()
    loop = QEventLoop()
    state = {"done": False, "ok": True}

    def finish(ok=True):
        state["done"], state["ok"] = True, state["ok"] and ok
        loop.quit()

    def on_buffer():
        while decoder.bufferAvailable():
            buffer = decoder.read()
            if buffer.isValid():
                meter.feed(np.frombuffer(buffer.constData(), np.float32).reshape(-1, CHANNELS))  # feed copia

    decoder.bufferReady.connect(on_buffer)
    decoder.finished.connect(finish)
    decoder.error.connect(lambda *_: finish(False))
    QTimer.singleShot(_TIMEOUT_MS, loop, lambda: finish(False))
    decoder.start()
    if not state["done"]:  # el error pudo llegar dentro de start()
        loop.exec()
    decoder.stop()
    if not state["ok"]:
        return None
    lufs = meter.loudness(mono)
    return None if lufs is None else track_gain(lufs, meter.peak)


def _child(tasks, results):
    """Proceso hijo: `QAudioDecoder.start()` retiene el GIL hasta 100 ms por canción; en un hilo
    paraba la interfaz y el hilo de audio. En otro proceso no les afecta."""
    from PySide6.QtCore import QCoreApplication
    app = QCoreApplication([])  # noqa: F841 (el decodificador necesita una aplicación Qt)
    while (path := tasks.get()) is not None:
        results.put((path, analyze(path)))


class _ScanJob(QRunnable):
    """Hilo que reparte las canciones pendientes al proceso hijo y espera cada resultado."""

    def __init__(self, paths: list[str], known: dict, result, finished, stop: threading.Event):
        super().__init__()
        self._paths, self._known, self._result, self._finished, self._stop = paths, known, result, finished, stop
        self._proc = None

    def _spawn(self):
        ctx = multiprocessing.get_context("spawn")
        self._tasks, self._results = ctx.Queue(), ctx.Queue()
        self._proc = ctx.Process(target=_child, args=(self._tasks, self._results), daemon=True)
        self._proc.start()

    def _analyze(self, path: str):
        """Ganancia de `path`; None si falla. Devuelve False si se pidió parar."""
        if self._proc is None or not self._proc.is_alive():
            self._spawn()
        self._tasks.put(path)
        while not self._stop.is_set():
            try:
                done, gain = self._results.get(timeout=0.2)
                return gain if done == path else None
            except queue.Empty:
                if not self._proc.is_alive():  # el decodificador se cayó con este archivo
                    self._proc = None
                    return None
        return False

    def run(self):
        try:
            for path in self._paths:
                if self._stop.is_set():
                    break
                try:
                    st = os.stat(path)
                except OSError:
                    continue
                entry = self._known.get(path)
                if entry and entry[0] == st.st_mtime_ns and entry[1] == st.st_size:
                    continue  # ya analizada y sin cambios
                gain = self._analyze(path)
                if gain is False:
                    break
                self._result.emit(path, st.st_mtime_ns, st.st_size, gain)  # None = no se pudo: no se reintenta
        finally:
            if self._proc is not None:
                self._proc.terminate()  # a mitad de canción al parar: no hay nada que guardar
                self._proc.join(2)
            self._finished.emit()


class LoudnessScanner(QObject):
    """Analiza en segundo plano las canciones de la lista que no tienen análisis válido."""
    changed = Signal()
    _result = Signal(str, "qint64", "qint64", object)
    _finished = Signal()

    def __init__(self, model, tags, parent=None):
        super().__init__(parent)
        self._model, self._tags = model, tags
        self._pool = QThreadPool(self)
        self._pool.setMaxThreadCount(1)  # un solo proceso hijo, una canción a la vez
        self._stop = threading.Event()
        self._running = False
        self._unsaved = 0
        self._result.connect(self._on_result)
        self._finished.connect(self._on_finished)
        model.countChanged.connect(self.changed)

    @Slot()
    def start(self):
        if self._running:
            return
        self._stop = threading.Event()
        self._running = True
        self.changed.emit()
        self._pool.start(_ScanJob(self._model.paths(), dict(self._tags.gains()), self._result, self._finished, self._stop))

    @Slot()
    def stop(self):
        self._stop.set()

    def shutdown(self):
        """Al cerrar: parar el proceso hijo y guardar lo analizado."""
        self._stop.set()
        self._pool.waitForDone(3000)
        self._tags.save()

    def _on_result(self, path: str, mtime: int, size: int, gain):
        self._tags.set_gain(path, mtime, size, gain)
        self._unsaved += 1
        if self._unsaved >= _SAVE_EVERY:
            self._unsaved = 0
            self._tags.save()
        self.changed.emit()

    def _on_finished(self):
        self._running = False
        self._unsaved = 0
        self._tags.save()
        self.changed.emit()

    def _analyzed(self) -> int:
        gains = self._tags.gains()
        return sum(p in gains for p in self._model.paths())

    def _total(self) -> int:
        """Las de Navidrome no se analizan: traen el ReplayGain del servidor (si lo tienen)."""
        return sum(not is_remote(p) for p in self._model.paths())

    running = Property(bool, lambda self: self._running, notify=changed)
    analyzed = Property(int, _analyzed, notify=changed)
    total = Property(int, _total, notify=changed)
