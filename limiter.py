"""Limitador True Peak: evita que la salida pase del techo, también entre muestras.

- `LimiterFilter`: el proceso de audio. `configure()` se llama desde la interfaz y `process()` desde el
  hilo de audio, el último de la cadena (tras el ecualizador). Mira unos milisegundos por delante para bajar
  la ganancia antes de que llegue el pico: ese es su retardo. Lo que no llega al umbral sale idéntico.
- `Limiter`: el estado que ve QML (`player.limiter`) y su guardado en el perfil.
"""
import numpy as np
from numpy.lib.stride_tricks import sliding_window_view
from PySide6.QtCore import Signal, Slot

import decoding
from stage import Stage, control, switch

LOOKAHEAD_S = 0.005
RELEASE_DB = 10.0  # `release` es lo que tarda en recuperar estos dB
_HALF = decoding.TP_TAPS // 2

# nombre -> (por defecto, mínimo, máximo). El techo deja los ~0,3 dB que ×4 puede leer de menos
LIMITS = {
    "ceiling": (-0.3, -6.0, 0.0),        # dBTP: la salida no pasa de aquí
    "threshold": (0.0, -12.0, 0.0),      # dBTP: desde dónde empieza a actuar (como mucho, el techo)
    "release": (200.0, 20.0, 1000.0),    # ms
}


def _sliding_max(x: np.ndarray, width: int) -> np.ndarray:
    """Máximo de cada ventana de `width` valores seguidos (doblando la ventana: log2(width) pasadas)."""
    size = 1
    while size * 2 <= width:
        x = np.maximum(x[:-size], x[size:])
        size *= 2
    rest = width - size
    return np.maximum(x[:-rest], x[rest:]) if rest else x


class LimiterFilter:
    """Por bloques (frames × canales, float32), con la misma ganancia en todos los canales: la imagen
    estéreo no se mueve. La atenuación se calcula en dB (positiva = baja el volumen)."""

    def __init__(self):
        self._params = (False, 0.0, 0.0, 0.0)  # (activo, techo, umbral, release): se cambia de una vez
        self._peak_reduction = 0.0
        self.set_rate(48000)

    # ------------------------------------------------------- desde la interfaz
    def configure(self, enabled: bool, ceiling: float, threshold: float, release: float):
        self._params = (enabled, ceiling, min(threshold, ceiling), release)

    def take_reduction(self) -> float:
        """La mayor atenuación (dB) desde la última consulta."""
        value, self._peak_reduction = self._peak_reduction, 0.0
        return value

    # --------------------------------------------------------- hilo de audio
    def set_rate(self, rate: int):
        self._rate = rate
        self._kernel = decoding.oversampler(rate)
        self._ahead = max(_HALF, round(LOOKAHEAD_S * rate))
        self._delay = self._ahead + _HALF  # muestras que espera cada una
        self.reset()

    def reset(self):
        """Olvida lo que estaba esperando (al buscar o cambiar de canción)."""
        self._held = None  # las últimas `_delay` muestras; None = parado, paso directo
        self._skip = 0     # cuántas de ellas son el silencio con el que se arranca
        self._last = 0.0   # atenuación de la última muestra analizada
        self._needed = np.zeros(self._ahead)    # atenuación necesaria, con su recuperación
        self._advanced = np.zeros(self._ahead)  # la misma, adelantada (el máximo de lo que viene)

    def process(self, x: np.ndarray) -> np.ndarray:
        """Devuelve lo que ya puede sonar: al arrancar, `_delay` muestras menos. Puede devolver `x` sin copiar."""
        enabled = self._params[0]
        if self._held is None:
            if not enabled:
                return x
            self._held = np.zeros((self._delay, x.shape[1]), np.float32)
            self._skip = self._delay
        out = self._run(x)
        if not enabled and not self._last and not self._needed.any() and not self._advanced.any():
            out = np.concatenate([out, self._held[self._skip:]])  # ya recuperó: de vuelta al paso directo
            self.reset()
        return out

    def drain(self) -> np.ndarray | None:
        """Lo que falta por sonar, al terminar la canción."""
        if self._held is None:
            return None
        out = self._run(np.zeros_like(self._held))
        last = self._last
        self.reset()
        self._last = last  # si sigue otra canción sin hueco, la recuperación también sigue
        return out

    def _run(self, x: np.ndarray) -> np.ndarray:
        n, ahead = len(x), self._ahead
        audio = np.concatenate([self._held, x])
        needed = np.concatenate([self._needed, self._release(self._reduction(self._peaks(audio, n)))])
        # Máximo de los próximos `ahead` y después media de los últimos `ahead`: baja y sube en rampa, y
        # nunca atenúa menos de lo necesario (en cada pico, toda la ventana de la media vale al menos eso)
        advanced = np.concatenate([self._advanced, _sliding_max(needed, ahead + 1)])
        out = audio[:n]
        if advanced.any():
            total = np.cumsum(np.concatenate([[0.0], advanced]))
            reduction = (total[ahead + 1:] - total[:-ahead - 1]) / (ahead + 1)
            out = out * (10 ** (reduction / -20)).astype(np.float32)[:, None]
            self._peak_reduction = max(self._peak_reduction, float(reduction.max(initial=0.0)))
        self._held, self._needed, self._advanced = audio[n:], needed[n:], advanced[n:]
        skip = min(self._skip, n)
        self._skip -= skip
        return out[skip:]

    def _peaks(self, audio: np.ndarray, n: int) -> np.ndarray:
        """Pico de cada una de las `n` muestras recién completas (con `_HALF` más detrás): el suyo y el de
        los puntos intermedios a cada lado."""
        start = len(audio) - n - _HALF
        peaks = np.abs(audio[start:start + n]).max(axis=1)
        if self._kernel is not None:
            near = audio[start - _HALF:]
            # La ventana i cubre el hueco entre las muestras i+7 e i+8
            gaps = np.max([np.abs(sliding_window_view(near[:, c], decoding.TP_TAPS) @ self._kernel).max(axis=1)
                           for c in range(audio.shape[1])], axis=0)
            peaks = np.maximum(peaks, np.maximum(gaps[:-1], gaps[1:]))
        return peaks

    def _reduction(self, peaks: np.ndarray) -> np.ndarray:
        """Atenuación que necesita cada pico. Entre el umbral y el techo, una curva que se acerca al techo sin
        tocarlo; con el umbral en el techo, solo se recorta lo que sobra."""
        enabled, ceiling, threshold, _ = self._params
        if not enabled:
            return np.zeros(len(peaks))
        over = np.maximum(0.0, 20 * np.log10(np.maximum(peaks, 1e-9)) - threshold)
        room = ceiling - threshold
        return over + room * np.expm1(-over / room) if room > 0.01 else over

    def _release(self, reduction: np.ndarray) -> np.ndarray:
        """Baja al momento y se recupera en línea recta (dB por segundo)."""
        slope = RELEASE_DB * 1000 / self._params[3] / self._rate * np.arange(1, len(reduction) + 1)
        held = np.maximum.accumulate(np.concatenate([[self._last], reduction + slope]))[1:] - slope
        held[held < 1e-9] = 0.0  # restos del redondeo: sin atenuación, las muestras salen idénticas
        if len(held):
            self._last = float(held[-1])
        return held


class Limiter(Stage):
    KEY, LIMITS = "limiter", LIMITS
    changed = Signal()

    def __init__(self, parent=None):
        super().__init__(LimiterFilter(), parent)

    @Slot(result=float)
    def takeReduction(self) -> float:
        """Atenuación máxima (dB) desde la última consulta, para el indicador."""
        return self.filter.take_reduction()

    enabled = switch(changed)
    ceiling = control("ceiling", changed)
    threshold = control("threshold", changed)
    release = control("release", changed)
