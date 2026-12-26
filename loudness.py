"""Igualar volumen sin etiquetas: Nómada mide el volumen percibido de cada canción.

Mide como ReplayGain 2.0 (ITU-R BS.1770 / EBU R128): filtro K, bloques de 400 ms con 75 % de
solape, compuerta absoluta (-70 LUFS) y relativa (-10 LU). También el True Peak (BS.1770-4: el pico
entre muestras, sobremuestreando a 192 kHz o más). La ganancia lleva la canción a -18 LUFS y el
True Peak la limita para no saturar. `LoudnessScanner` analiza la biblioteca en su propio hilo y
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

import decoding
from audio_engine import CHANNELS, _float_format
from metadata import is_remote
from tag_cache import is_complete

RATE = 48000             # en el escritorio se decodifica a 48 kHz, la frecuencia de referencia de BS.1770
REFERENCE_LUFS = -18.0   # ReplayGain 2.0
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
def _layout(rate: int) -> tuple[int, int, int, int]:
    """(segmento de 100 ms, trama de 1 s, contexto, tamaño de la FFT) a esta frecuencia.

    Cada FFT filtra 1 s de audio con al menos 24 ms de contexto (fuera queda ~1e-6 dB de la respuesta
    del filtro), redondeado a un tamaño rápido. A 48 kHz: 1152 de contexto y 49152 = 2^14·3."""
    seg = rate // 10
    frame = 10 * seg
    nfft = decoding.fast_len(frame + -(-24 * rate // 1000))
    return seg, frame, nfft - frame, nfft


@functools.cache
def _spectrum(rate: int = RATE) -> np.ndarray:
    """Respuesta en frecuencia del filtro K para filtrar por FFT (solapar-y-guardar)."""
    _, _, ctx, nfft = _layout(rate)
    x = np.zeros(ctx + 1)
    x[0] = 1.0
    for b0, b1, b2, a1, a2 in k_filter(rate):
        y = np.empty_like(x)
        x1 = x2 = y1 = y2 = 0.0
        for i, v in enumerate(x):  # una sola vez por frecuencia: ~1200 muestras
            out = b0 * v + b1 * x1 + b2 * x2 - a1 * y1 - a2 * y2
            x2, x1, y2, y1 = x1, v, y1, out
            y[i] = out
        x = y
    return np.fft.rfft(x, nfft)


class LoudnessMeter:
    """Recibe el audio en trozos (float32, N×2 a `rate`) y da el volumen integrado y el True Peak al final."""

    def __init__(self, rate: int = RATE):
        self._rate = rate
        self._seg, self._frame, self._ctx, self._nfft = _layout(rate)
        # Por canal (canales × muestras) y en float64: así la FFT de numpy es más rápida que intercalada o en float32
        self._data = [np.zeros((CHANNELS, self._ctx))]  # el filtro arranca en reposo
        self._frames = self._ctx
        self._energy: list[np.ndarray] = []  # energía filtrada de cada segmento de 100 ms
        self.peak = 0.0  # pico de muestra (lineal)
        self._oversampler = decoding.oversampler(rate)
        self._interpolated = 0.0  # mayor punto intermedio (lineal)
        # Antes de la canción hay silencio: las primeras ventanas del filtro empiezan con ceros
        self._tp_data = [np.zeros((decoding.TP_TAPS - 1, CHANNELS), np.float32)]
        self._tp_frames = decoding.TP_TAPS - 1
        self._tp_done = False

    def feed(self, samples: np.ndarray):
        if len(samples) == 0:
            return
        self.peak = max(self.peak, float(np.abs(samples).max()))
        self._data.append(samples.T.astype(np.float64))
        self._frames += len(samples)
        if self._frames >= self._ctx + _BATCH * self._frame:
            self._process()
        if self._oversampler is not None:
            self._tp_data.append(samples.astype(np.float32))  # copia: el búfer del decodificador se reutiliza
            self._tp_frames += len(samples)
            if self._tp_frames >= self._rate:
                self._interpolate()

    def _interpolate(self, final: bool = False):
        """Anota el mayor punto intermedio de lo acumulado (~1 s de audio: ~2 ms de cálculo a 48 kHz)."""
        taps = decoding.TP_TAPS
        if final:  # y después, silencio
            self._tp_data.append(np.zeros((taps - 1, CHANNELS), np.float32))
        x = np.concatenate(self._tp_data)
        self._tp_data, self._tp_frames = [x[len(x) - taps + 1:]], taps - 1  # contexto del siguiente trozo
        if len(x) < taps:
            return
        for c in range(CHANNELS):  # una ventana por muestra; por canal, el producto va mucho más rápido
            level = np.abs(sliding_window_view(x[:, c], taps) @ self._oversampler).max()
            self._interpolated = max(self._interpolated, float(level))

    def true_peak(self) -> float:
        """True Peak lineal (1.0 = 0 dBTP). Llámalo al terminar de alimentarlo."""
        if self._oversampler is not None and not self._tp_done:
            self._tp_done = True  # las últimas muestras, con el silencio de después
            self._interpolate(final=True)
        return max(self.peak, self._interpolated)

    def _process(self, final: bool = False):
        """Filtra por solapar-y-guardar y anota la energía de cada segmento de 100 ms."""
        seg, frame, ctx, nfft = self._seg, self._frame, self._ctx, self._nfft
        data = np.concatenate(self._data, axis=1)
        segments = (data.shape[1] - ctx) // seg
        if final:  # completar la última trama con ceros y quedarse solo con sus segmentos enteros
            data = np.pad(data, ((0, 0), (0, (ctx - data.shape[1]) % frame)))
        n = (data.shape[1] - ctx) // frame
        if n > 0:
            frames = sliding_window_view(data, nfft, axis=1)[:, ::frame][:, :n]  # (canales, n, NFFT)
            y = np.fft.irfft(np.fft.rfft(frames, axis=-1) * _spectrum(self._rate), nfft, axis=-1)[..., ctx:]
            y = y.reshape(CHANNELS, n, 10, seg)
            energy = np.einsum("cisk,cisk->is", y, y).ravel()  # suma de canales y muestras
            self._energy.append(energy[:segments] if final else energy)
            data = data[:, n * frame:]
        self._data, self._frames = [data], data.shape[1]

    def loudness(self, mono: bool = False) -> float | None:
        """LUFS integrados (None si dura menos de 400 ms o es silencio). `mono`: el canal se duplicó al decodificar."""
        self._process(final=True)
        e = np.concatenate(self._energy) if self._energy else np.zeros(0)
        if len(e) < 4:
            return None
        z = (e[:-3] + e[1:-2] + e[2:-1] + e[3:]) / (4 * self._seg) / (2 if mono else 1)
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


# (ganancia dB, sonoridad LUFS, True Peak dBTP o None si es silencio digital)
Analysis = tuple[float, float, float | None]


def _analysis(meter: LoudnessMeter, mono: bool) -> Analysis | None:
    lufs = meter.loudness(mono)
    if lufs is None:
        return None
    peak = meter.true_peak()
    return track_gain(lufs, peak), round(lufs, 2), round(20 * math.log10(peak), 2) if peak > 0 else None


def analyze(path: str) -> Analysis | None:
    """Análisis de volumen de un archivo. Bloquea y retiene el GIL a ratos: va en el proceso hijo."""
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
    return _analysis(meter, mono)


def analyze_stream(stream: decoding.Stream, stop: threading.Event | None = None):
    """Como `analyze`, con el audio que decodifica la plataforma (Android): mide a la frecuencia del
    archivo, sin convertirla. Va en un hilo. False si se pidió parar; None si no se pudo."""
    try:
        meter = LoudnessMeter(stream.rate)
        for block in stream:
            if stop is not None and stop.is_set():
                return False
            meter.feed(block)
    except decoding.DecodeError:
        return None
    finally:
        stream.close()
    return _analysis(meter, mono=stream.channels == 1)


def _child(tasks, results):
    """Proceso hijo: `QAudioDecoder.start()` retiene el GIL hasta 100 ms por canción; en un hilo
    paraba la interfaz y el hilo de audio. En otro proceso no les afecta."""
    from PySide6.QtCore import QCoreApplication
    app = QCoreApplication([])  # noqa: F841 (el decodificador necesita una aplicación Qt)
    while (path := tasks.get()) is not None:
        results.put((path, analyze(path)))


class _ScanJob(QRunnable):
    """Hilo que reparte las canciones pendientes al proceso hijo y espera cada resultado (en Android,
    sin proceso hijo: ver `decoding`)."""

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
        """Análisis de `path` (ver `Analysis`); None si falla. Devuelve False si se pidió parar."""
        if decoding.available():  # Android: decodifica Java y se mide en este hilo
            try:
                stream = decoding.open_stream(path)
            except decoding.DecodeError:
                return None
            except OSError:  # el decodificador aún no está: se para, sin dar la canción por mala
                return False
            return analyze_stream(stream, self._stop)
        if self._proc is None or not self._proc.is_alive():
            self._spawn()
        self._tasks.put(path)
        while not self._stop.is_set():
            try:
                done, result = self._results.get(timeout=0.2)
                return result if done == path else None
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
                if entry and entry[0] == st.st_mtime_ns and entry[1] == st.st_size and is_complete(entry):
                    continue  # ya analizada y sin cambios
                result = self._analyze(path)
                if result is False:
                    break
                self._result.emit(path, st.st_mtime_ns, st.st_size, result)  # None = no se pudo: no se reintenta
        finally:
            if self._proc is not None:
                self._proc.terminate()  # a mitad de canción al parar: no hay nada que guardar
                self._proc.join(2)
            self._finished.emit()


class LoudnessScanner(QObject):
    """Analiza en segundo plano las canciones de la lista que no tienen análisis válido."""
    changed = Signal()
    analyzed_path = Signal(str)  # ya está en la caché el análisis de esa canción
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

    def _on_result(self, path: str, mtime: int, size: int, result):
        self._tags.set_gain(path, mtime, size, *(result or (None, None, None)))
        self.analyzed_path.emit(path)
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
        """Las de un análisis anterior sin sonoridad ni True Peak cuentan como pendientes (su ganancia
        se sigue usando hasta que se vuelvan a analizar)."""
        gains = self._tags.gains()
        return sum(is_complete(gains[p]) for p in self._model.paths() if p in gains)

    def _total(self) -> int:
        """Las de Navidrome no se analizan: traen el ReplayGain del servidor (si lo tienen)."""
        return sum(not is_remote(p) for p in self._model.paths())

    running = Property(bool, lambda self: self._running, notify=changed)
    analyzed = Property(int, _analyzed, notify=changed)
    total = Property(int, _total, notify=changed)
