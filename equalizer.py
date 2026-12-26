"""Ecualizador gráfico de 24 bandas (y el filtro de audio que comparte con el paramétrico, `parametric.py`).

- `EqualizerFilter`: el filtro de audio (FIR de fase mínima aplicado por FFT, overlap-add).
  `configure()` se llama desde la interfaz y `process()` desde el hilo de audio.
- `Equalizer`: el estado que ve QML (bandas, preamplificación, presets) y su guardado.
"""
import json
import math
import threading

import numpy as np
from PySide6.QtCore import QObject, QTimer, Property, Signal, Slot

import parametric
from profiles import profile_settings

# 24 bandas de 20 Hz a 20 kHz, separadas por igual en escala logarítmica, con 1 kHz exacto
FREQUENCIES = tuple(1000 * 10 ** ((k - 13) * 3 / 23) for k in range(24))
MAX_GAIN_DB = 12.0
STEP_DB = 0.5
CUSTOM = "Personalizado"

# Presets: puntos (Hz -> dB) de una curva; las bandas se interpolan entre ellos
PRESETS = {
    "Plano": {},
    "Más graves": {20: 6, 60: 6, 150: 3, 400: 0},
    "Menos graves": {20: -6, 60: -6, 150: -3, 400: 0},
    "Más agudos": {2000: 0, 6000: 4, 12000: 6, 20000: 6},
    "Menos agudos": {2000: 0, 6000: -4, 12000: -6, 20000: -6},
    "Voces": {20: -3, 150: -2, 400: 0, 1000: 2, 2500: 4, 5000: 2, 10000: 0},
    "Rock": {20: 4, 80: 4, 250: 0, 800: -2, 2500: 1, 6000: 4, 20000: 4},
    "Pop": {20: -1, 100: 1, 400: 3, 1500: 3, 5000: 1, 20000: -1},
    "Electrónica": {20: 6, 60: 5, 200: 0, 1000: -1, 5000: 2, 10000: 4, 20000: 4},
    "Acústica": {20: 2, 100: 2, 300: 0, 1000: 1, 4000: 3, 12000: 2, 20000: 1},
    "Volumen bajo (noche)": {20: 6, 80: 4, 300: 0, 3000: 0, 10000: 3, 20000: 4},
}


def _label(freq: float) -> str:
    """'20', '540', '1k', '1.4k', '20k' (dos cifras significativas)."""
    value = float(f"{freq:.2g}")
    return f"{value / 1000:g}k" if value >= 1000 else f"{value:g}"


def _snap(db: float) -> float:
    db = max(-MAX_GAIN_DB, min(MAX_GAIN_DB, float(db)))
    return round(db / STEP_DB) * STEP_DB


def preset_gains(name: str) -> tuple[float, ...]:
    anchors = PRESETS[name]
    if not anchors:
        return (0.0,) * len(FREQUENCIES)
    points = sorted(anchors.items())
    curve = np.interp(np.log2(FREQUENCIES), np.log2([f for f, _ in points]), [g for _, g in points])
    return tuple(_snap(g) for g in curve)


def _curve_db(freqs: np.ndarray, gains, preamp: float, bands, rate: int) -> np.ndarray:
    """La curva (dB) de las 24 bandas, interpolada sobre la escala logarítmica de frecuencia y plana fuera
    de la primera y la última, más la de los filtros paramétricos."""
    db = np.interp(np.log2(np.maximum(freqs, 1.0)), np.log2(FREQUENCIES), gains) + preamp
    return db + parametric.response_db(freqs, bands, rate) if bands else db


def design_kernel(gains, preamp: float, rate: int, bands=()) -> np.ndarray:
    """Respuesta al impulso (fase mínima) que sigue la curva de las bandas y de los filtros paramétricos.

    Fase mínima: sin retardo añadido, y la misma fase que tendrían los filtros paramétricos por separado.
    """
    high = rate > 50000
    length = 16384 if high else 8192  # suficiente para separar las bandas graves
    # Un filtro estrecho en graves resuena más: hasta ×4 (Q 10 a 30 Hz: ~0,2 dB de error en su pico)
    while length < (65536 if high else 32768) and length < 12 * parametric.ring_s(bands) * rate:
        length *= 2
    n = 4 * length
    db = _curve_db(np.fft.rfftfreq(n, 1 / rate), gains, preamp, bands, rate)
    # Cepstro real -> espectro de fase mínima con la misma magnitud
    cepstrum = np.fft.irfft(db * (math.log(10) / 20), n)
    cepstrum[1:n // 2] *= 2
    cepstrum[n // 2 + 1:] = 0
    kernel = np.fft.ifft(np.exp(np.fft.fft(cepstrum))).real[:length]
    fade = length // 8
    kernel[-fade:] *= 0.5 * (1 + np.cos(np.linspace(0, math.pi, fade)))
    return kernel.astype(np.float32)


class EqualizerFilter:
    """Filtro de audio estéreo por bloques. Seguro entre hilos.

    Al cambiar las bandas, el bloque siguiente hace un fundido entre el filtro viejo
    y el nuevo, para que mover un control no produzca chasquidos.
    """

    def __init__(self):
        self._lock = threading.Lock()
        self._params = (False, 0.0, (0.0,) * len(FREQUENCIES))
        self._parametric = (False, 0.0, [])
        self._rate = 48000
        self._kernel = (0, None)  # (versión, respuesta o None = paso directo)
        # Estado del hilo de audio
        self._used = (0, None)
        self._tail = None  # cola de la convolución que se suma al bloque siguiente
        self._spectra = {}  # (versión, tamaño FFT) -> espectro del filtro

    # ------------------------------------------------------- desde la interfaz
    def configure(self, enabled: bool, preamp: float, gains) -> None:
        with self._lock:
            self._params = (bool(enabled), float(preamp), tuple(gains))
            self._rebuild()

    def set_parametric(self, enabled: bool, preamp: float, bands) -> None:
        params = (bool(enabled), float(preamp), parametric.active(bands))
        with self._lock:
            if params != self._parametric:
                self._parametric = params
                self._rebuild()

    def curve_db(self, freqs: np.ndarray) -> np.ndarray:
        """Lo que hace el filtro (dB) en esas frecuencias."""
        return _curve_db(freqs, *self._active(), self._rate)

    @property
    def rate(self) -> int:
        return self._rate

    def set_rate(self, rate: int) -> None:
        with self._lock:
            if rate != self._rate:
                self._rate = rate
                self._rebuild()

    def _active(self) -> tuple:
        """(24 bandas, preamplificación, filtros paramétricos) de los ecualizadores activados."""
        enabled, preamp, gains = self._params
        if not enabled:
            preamp, gains = 0.0, (0.0,) * len(FREQUENCIES)
        extra, extra_preamp, bands = self._parametric
        return (gains, preamp + extra_preamp, bands) if extra else (gains, preamp, [])

    def _rebuild(self):
        gains, preamp, bands = self._active()
        flat = preamp == 0 and not any(gains) and not bands
        kernel = None if flat else design_kernel(gains, preamp, self._rate, bands)
        self._kernel = (self._kernel[0] + 1, kernel)

    # --------------------------------------------------------- hilo de audio
    def reset(self) -> None:
        """Olvida la cola del bloque anterior (al buscar o cambiar de canción)."""
        self._tail = None

    def _convolve(self, x: np.ndarray, version: int, kernel, size: int) -> np.ndarray:
        if kernel is None:
            y = np.zeros((size, x.shape[1]), np.float32)
            y[:len(x)] = x
            return y
        fft_size = 1 << (len(x) + len(kernel) - 2).bit_length()
        spectrum = self._spectra.get((version, fft_size))
        if spectrum is None:
            spectrum = np.fft.rfft(kernel, fft_size)[:, None]
            self._spectra[(version, fft_size)] = spectrum
        y = np.fft.irfft(np.fft.rfft(x, fft_size, axis=0) * spectrum, fft_size, axis=0)
        if fft_size < size:  # la cola pendiente es más larga que este resultado
            y = np.concatenate([y, np.zeros((size - fft_size, x.shape[1]))])
        return y[:size].astype(np.float32, copy=False)

    def process(self, x: np.ndarray) -> np.ndarray:
        """Filtra un bloque (frames × canales, float32). Puede devolver `x` sin copiar."""
        current = self._kernel  # sin el cerrojo: se cambia de una vez, y diseñar otro tarda decenas de ms
        old = self._used
        if current[1] is None and old[1] is None and self._tail is None:
            return x
        n = len(x)
        lengths = [len(k) - 1 for _, k in (current, old) if k is not None]
        size = n + max(lengths + [0 if self._tail is None else len(self._tail) - n, 0])

        y = self._convolve(x, *current, size)
        if self._tail is not None:
            y[:len(self._tail)] += self._tail
        if old[0] != current[0]:
            if old[1] is not None or current[1] is not None:
                prev = self._convolve(x, *old, n)
                if self._tail is not None:
                    prev[:min(n, len(self._tail))] += self._tail[:n]
                ramp = np.linspace(0, 1, n, dtype=np.float32)[:, None]
                y[:n] = prev * (1 - ramp) + y[:n] * ramp
            self._used = current
            self._spectra = {key: s for key, s in self._spectra.items() if key[0] == current[0]}

        tail = y[n:]
        self._tail = tail if len(tail) and np.abs(tail).max() > 1e-6 else None
        return y[:n]


class Equalizer(QObject):
    """Ecualizador expuesto a QML como `player.equalizer`."""

    changed = Signal()

    def __init__(self, parent=None):
        super().__init__(parent)
        self._read()
        self.filter = EqualizerFilter()
        self.filter.configure(self._enabled, self._preamp, self._gains)

        # Mientras se arrastra un control: rediseñar el filtro como mucho cada 30 ms
        self._apply_timer = QTimer(self, singleShot=True, interval=30)
        self._apply_timer.timeout.connect(
            lambda: self.filter.configure(self._enabled, self._preamp, self._gains))
        self._save_timer = QTimer(self, singleShot=True, interval=500)
        self._save_timer.timeout.connect(self.save)

    def _read(self):
        s = profile_settings()
        self._enabled = s.value("eq/enabled", False, type=bool)
        self._preamp = _snap(s.value("eq/preamp", 0.0, type=float))
        try:
            gains = [_snap(g) for g in json.loads(s.value("eq/gains", "[]", type=str))]
        except (ValueError, TypeError):
            gains = []
        self._gains = gains if len(gains) == len(FREQUENCIES) else [0.0] * len(FREQUENCIES)

    def reload(self):
        """Otro perfil: su ecualización (lo pendiente de guardar ya se guardó en el anterior)."""
        self._save_timer.stop()
        self._apply_timer.stop()
        self._read()
        self.filter.configure(self._enabled, self._preamp, self._gains)
        self.changed.emit()

    def _touch(self):
        self.changed.emit()
        if not self._apply_timer.isActive():
            self._apply_timer.start()
        self._save_timer.start()

    @Slot()
    def save(self):
        s = profile_settings()
        s.setValue("eq/enabled", self._enabled)
        s.setValue("eq/preamp", self._preamp)
        s.setValue("eq/gains", json.dumps(self._gains))

    # ------------------------------------------------------------------ acciones
    @Slot(int, float)
    def setGain(self, band: int, db: float):
        if 0 <= band < len(self._gains) and _snap(db) != self._gains[band]:
            self._gains[band] = _snap(db)
            self._touch()

    @Slot(str)
    def applyPreset(self, name: str):
        if name not in PRESETS:
            return
        self._gains = list(preset_gains(name))
        self._preamp = _snap(-max(0.0, *self._gains))  # margen para que los realces no saturen
        self._enabled = True
        self._touch()

    @Slot()
    def reset(self):
        self._gains = [0.0] * len(FREQUENCIES)
        self._preamp = 0.0
        self._touch()

    # -------------------------------------------------------------- propiedades
    def _set_enabled(self, value):
        if bool(value) != self._enabled:
            self._enabled = bool(value)
            self._touch()

    def _set_preamp(self, value):
        if _snap(value) != self._preamp:
            self._preamp = _snap(value)
            self._touch()

    def _get_preset(self):
        gains = tuple(self._gains)
        return next((name for name in PRESETS if preset_gains(name) == gains), CUSTOM)

    enabled = Property(bool, lambda self: self._enabled, _set_enabled, notify=changed)
    preamp = Property(float, lambda self: self._preamp, _set_preamp, notify=changed)
    gains = Property("QVariantList", lambda self: list(self._gains), notify=changed)
    preset = Property(str, _get_preset, notify=changed)
    presets = Property("QVariantList", lambda self: list(PRESETS), constant=True)
    labels = Property("QVariantList", lambda self: [_label(f) for f in FREQUENCIES], constant=True)
    maxGain = Property(float, lambda self: MAX_GAIN_DB, constant=True)
