"""Crossfeed para auriculares: un poco de cada canal pasa al otro, más bajo, sin agudos y algo más tarde,
como al escuchar con altavoces.

- `CrossfeedFilter`: el proceso de audio, después de los ecualizadores.
- `Crossfeed`: el estado que ve QML (`player.crossfeed`) y su guardado en el perfil.

Con PB un paso bajo de un polo:  I' = I - g·PB(I - D)   D' = D + g·PB(I - D)
En los graves la relación entre lo cruzado y lo directo es la de bs2b (Bauer), pero la suma I + D no se
toca: lo que suena centrado (la voz, el bajo) queda idéntico, sin el realce de graves de aquel.
"""
import math

import numpy as np
from PySide6.QtCore import Property, Signal, Slot

from stage import Stage, control, switch

# nombre -> (por defecto, mínimo, máximo)
LIMITS = {
    "level": (-6.0, -15.0, -3.0),      # dB: cuánto más bajo que el directo suena, en los graves, lo cruzado
    "cutoff": (700.0, 300.0, 2000.0),  # Hz: desde aquí hacia arriba se cruza cada vez menos
}
# Los tres ajustes clásicos de bs2b: el de J. Meier, el de Chu Moy y el suyo por defecto
PROFILES = {"Suave": (-9.5, 650.0), "Medio": (-6.0, 700.0), "Intenso": (-4.5, 700.0)}
CUSTOM = "Personalizado"
_SPAN = 14  # constantes de tiempo del paso bajo que se conservan (lo demás: menos de una millonésima)


def design_kernel(level: float, cutoff: float, rate: int) -> np.ndarray:
    """Respuesta de g·PB: un polo en `cutoff`, con g tal que cruzado / directo = `level` dB en los graves."""
    decay = 2 * math.pi * cutoff / rate
    kernel = np.exp(-decay * np.arange(math.ceil(_SPAN / decay)))
    return (kernel / kernel.sum() / (1 + 10 ** (-level / 20))).astype(np.float32)


class CrossfeedFilter:
    """Por bloques (frames × 2, float32). Al activarlo, apagarlo o mover un control, el bloque siguiente
    pasa de un ajuste al otro con un fundido."""

    def __init__(self):
        self._params = (False, *(limits[0] for limits in LIMITS.values()))
        self.set_rate(48000)

    # ------------------------------------------------------- desde la interfaz
    def configure(self, enabled: bool, level: float, cutoff: float):
        self._params = (enabled, level, cutoff)
        self._design()

    def _design(self):
        enabled, level, cutoff = self._params
        self._kernel = design_kernel(level, cutoff, self._rate) if enabled else None  # se cambia de una vez

    # --------------------------------------------------------- hilo de audio
    def set_rate(self, rate: int):
        self._rate = rate
        self._context = math.ceil(_SPAN * rate / (2 * math.pi * LIMITS["cutoff"][1]))  # el filtro más largo
        self._used = None  # el filtro del bloque anterior
        self.reset()
        self._design()

    def reset(self):
        """Olvida el bloque anterior (al buscar o cambiar de canción)."""
        self._side = np.zeros(self._context, np.float32)  # el final de I - D

    def _crossed(self, side: np.ndarray, kernel, n: int):
        return 0.0 if kernel is None else np.convolve(side[len(side) - n - len(kernel) + 1:], kernel, "valid")

    def process(self, x: np.ndarray) -> np.ndarray:
        """Puede devolver `x` sin copiar."""
        kernel, old, n = self._kernel, self._used, len(x)
        if (kernel is None and old is None) or x.shape[1] != 2 or not n:
            return x
        side = np.concatenate([self._side, x[:, 0] - x[:, 1]])
        crossed = self._crossed(side, kernel, n)
        if kernel is not old:
            ramp = np.linspace(0, 1, n, dtype=np.float32)
            crossed = crossed * ramp + self._crossed(side, old, n) * (1 - ramp)
            self._used = kernel
        self._side = side[n:] if kernel is not None else np.zeros_like(self._side)
        return x + np.stack([-crossed, crossed], 1)


class Crossfeed(Stage):
    KEY, LIMITS = "crossfeed", LIMITS
    changed = Signal()

    def __init__(self, parent=None):
        super().__init__(CrossfeedFilter(), parent)

    @Slot(str)
    def applyProfile(self, name: str):
        for key, value in zip(LIMITS, PROFILES.get(name, ())):
            self.set_value(key, value)

    def _get_profile(self) -> str:
        now = tuple(self._values[key] for key in LIMITS)
        return next((name for name, values in PROFILES.items() if values == now), CUSTOM)

    enabled = switch(changed)
    level = control("level", changed)
    cutoff = control("cutoff", changed)
    profile = Property(str, _get_profile, notify=changed)
    profiles = Property("QVariantList", lambda self: list(PROFILES), constant=True)
