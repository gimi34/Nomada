import time
from collections import deque

import numpy as np
from numpy.lib.stride_tricks import sliding_window_view
from PySide6.QtCore import QObject, QTimer, Property, Signal, Slot

BANDS = 32            # ~1/4 de octava: el panel ocupa todo el ancho de la vista
LOW_HZ, HIGH_HZ = 50.0, 16000.0  # centros de la primera y la última banda (escala logarítmica)
CENTERS = LOW_HZ * (HIGH_HZ / LOW_HZ) ** (np.arange(BANDS) / (BANDS - 1))
FFT_SIZE = 4096       # ~85 ms a 48 kHz: bins de 12 Hz, para que cada banda grave caiga en su frecuencia
HOP = 1024            # una medida cada ~21 ms
TOP_DB = -7.0         # nivel de banda (ya inclinada) que enciende todos los segmentos
RANGE_DB = 40.0       # lo que cabe entre el segmento más bajo y el más alto
# La música pierde energía en los agudos: sin compensar, la mitad derecha casi no se movería.
# Medido en 6 canciones de la biblioteca: sin inclinar, percentil 90 de -14 dB en medios y -35 dB a 16 kHz (16 bandas);
# con 32 bandas e inclinación, percentil 90 ~ -17 dB y 99 ~ -11 dB en todas.
TILT_FROM_HZ = 500.0
TILT_DB_PER_OCT = 3.0
FALL_PER_S = 1.8      # caída de las barras, en alturas por segundo
HOLD_S = 0.6          # tiempo que se queda la marca de pico
PEAK_FALL_PER_S = 0.9


def _label(hz: float) -> str:
    if hz < 1000:
        return f"{round(hz, -1 if hz >= 100 else 0):.0f}"
    return f"{hz / 1000:.0f}K" if hz >= 9500 else f"{hz / 1000:.1f}K".replace(".0K", "K")


# Una etiqueta cada cuatro bandas y en la última: 50, 110, 220, 470, 980, 2.1K, 4.3K, 9.2K, 16K
LABELS = [_label(hz) if i % 4 == 0 or i == BANDS - 1 else "" for i, hz in enumerate(CENTERS)]


class Spectrum(QObject):
    """Nivel de 32 bandas de frecuencia de lo que suena, para el visualizador.

    Como `LevelMeter`: solo analiza mientras `active` es verdadero (algún
    visualizador está a la vista: `addViewer`/`removeViewer`). `feed()` llega desde el hilo de audio con el audio ya
    ecualizado; cada medida guarda cuándo se oirá y se muestra en ese momento.
    """

    changed = Signal()
    activeChanged = Signal()
    _frames = Signal(object)  # del hilo de audio a este (en cola)

    def __init__(self, parent=None):
        super().__init__(parent)
        self._active = False
        self._viewers = 0
        self._pending: deque[tuple[float, np.ndarray]] = deque()  # (cuándo suena, bandas 0..1)
        self._level = np.zeros(BANDS)
        self._peak = np.zeros(BANDS)
        self._peak_time = np.zeros(BANDS)
        self._last_tick = time.monotonic()
        self._timer = QTimer(self, interval=33)
        self._timer.timeout.connect(self._tick)
        self._frames.connect(self._on_frames)
        # Solo los usa el hilo de audio
        self._rate = 0
        self._carry = np.zeros(0, np.float32)
        self._window = np.hanning(FFT_SIZE).astype(np.float32)
        # Potencia de un seno a escala completa: con ella, 0 dB = una banda con un seno de pico 1
        self._ref = FFT_SIZE * float(np.sum(self._window.astype(np.float64) ** 2)) / 4
        self._edges = np.zeros(BANDS + 1, int)
        self._tilt = np.zeros(BANDS)

    # ---------------------------------------------------------------- análisis
    def wants_audio(self) -> bool:
        return self._active

    def _setup(self, rate: int):
        """Bins de la FFT de cada banda: bordes en el punto medio (geométrico) entre centros."""
        self._rate = rate
        self._carry = np.zeros(0, np.float32)
        centers = CENTERS
        step = np.sqrt(centers[1] / centers[0])
        edges_hz = np.append(centers / step, centers[-1] * step)
        edges = np.round(edges_hz * FFT_SIZE / rate).astype(int)
        edges[0] = max(1, edges[0])  # sin la continua
        for i in range(1, len(edges)):  # al menos un bin por banda (en los graves caben pocos)
            edges[i] = max(edges[i], edges[i - 1] + 1)
        self._edges = np.minimum(edges, FFT_SIZE // 2 + 1)
        self._tilt = TILT_DB_PER_OCT * np.log2(np.maximum(centers, TILT_FROM_HZ) / TILT_FROM_HZ)

    def feed(self, samples: np.ndarray, rate: int, sounds_at: float):
        """Analiza un bloque (frames × 2, float) que empezará a oírse en `sounds_at` (time.monotonic).

        Se llama desde el hilo de audio; el resultado viaja en cola al hilo de la interfaz.
        """
        if rate != self._rate:
            self._setup(rate)
        mono = samples.mean(axis=1, dtype=np.float32) if samples.ndim == 2 else samples
        carried = len(self._carry)
        buf = np.concatenate([self._carry, mono])
        count = (len(buf) - FFT_SIZE) // HOP + 1
        if count <= 0:
            self._carry = buf
            return
        frames = sliding_window_view(buf, FFT_SIZE)[::HOP][:count]
        spec = np.fft.rfft(frames * self._window, axis=1)
        power = spec.real ** 2 + spec.imag ** 2
        bands = np.add.reduceat(power[:, :self._edges[-1]], self._edges[:-1], axis=1)
        db = 10 * np.log10(bands / self._ref + 1e-12) + self._tilt
        levels = np.clip((db - (TOP_DB - RANGE_DB)) / RANGE_DB, 0.0, 1.0)
        # Cada medida se muestra cuando suena el centro de su ventana
        when = sounds_at + (np.arange(count) * HOP + FFT_SIZE / 2 - carried) / rate
        self._carry = buf[count * HOP:]
        self._frames.emit(list(zip(when.tolist(), levels)))

    @Slot(object)
    def _on_frames(self, frames):
        if not self._active:
            return
        self._pending.extend(frames)
        if not self._timer.isActive():
            self._last_tick = time.monotonic()
            self._timer.start()

    def _tick(self):
        now = time.monotonic()
        dt, self._last_tick = now - self._last_tick, now
        due = np.zeros(BANDS)
        while self._pending and self._pending[0][0] <= now:
            due = np.maximum(due, self._pending.popleft()[1])

        self._level = np.maximum(due, self._level - FALL_PER_S * dt).clip(0.0, 1.0)
        rising = due >= self._peak
        self._peak_time[rising] = now
        self._peak = np.where(rising, due, self._peak)
        falling = ~rising & (now - self._peak_time > HOLD_S)
        self._peak[falling] = np.maximum(0.0, self._peak[falling] - PEAK_FALL_PER_S * dt)
        self.changed.emit()

        # En pausa o al terminar: parar el temporizador cuando todo bajó a cero
        if not self._pending and not self._level.any() and not self._peak.any():
            self._timer.stop()

    def _reset(self):
        self._pending.clear()
        self._level[:] = 0
        self._peak[:] = 0
        self._timer.stop()
        self.changed.emit()

    # ------------------------------------------------- quién lo está mirando
    # Puede haber varios visualizadores a la vez (bajo la carátula y en su ventana):
    # cada uno avisa cuando empieza y deja de verse, y se analiza mientras quede alguno.
    @Slot()
    def addViewer(self):
        self._viewers += 1
        self._update_active()

    @Slot()
    def removeViewer(self):
        self._viewers = max(0, self._viewers - 1)
        self._update_active()

    def _update_active(self):
        active = self._viewers > 0
        if active == self._active:
            return
        self._active = active
        if not active:
            self._reset()
        self.activeChanged.emit()

    # -------------------------------------------------------------- propiedades
    active = Property(bool, lambda self: self._active, notify=activeChanged)
    levels = Property("QVariantList", lambda self: self._level.tolist(), notify=changed)
    peaks = Property("QVariantList", lambda self: self._peak.tolist(), notify=changed)
    bands = Property(int, lambda self: BANDS, constant=True)
    labels = Property("QVariantList", lambda self: LABELS, constant=True)
