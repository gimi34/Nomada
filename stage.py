"""Etapa de la cadena de audio con interruptor y controles numéricos (`limiter.py`, `crossfeed.py`): lo que
ve QML y su guardado en el perfil. El proceso de audio es su `filter`."""
import math

from PySide6.QtCore import QObject, Property, Slot

from profiles import profile_settings


def clean(limits: tuple[float, float, float], value) -> float:
    """`value` dentro de (por defecto, mínimo, máximo)."""
    default, low, high = limits
    try:
        value = float(value)
    except (TypeError, ValueError):
        return default
    return max(low, min(high, value)) if math.isfinite(value) else default


class Stage(QObject):
    """Las subclases definen `KEY` (prefijo de sus ajustes), `LIMITS`, la señal `changed`, `enabled`
    (`switch`) y una propiedad por control (`control`), y crean `filter`, con `configure(enabled, **valores)`.

    La señal va en cada subclase: PySide no enlaza una propiedad con la señal de su clase base, y QML se cae
    al leerla."""

    KEY = ""
    LIMITS: dict[str, tuple[float, float, float]] = {}

    def __init__(self, audio_filter, parent=None):
        super().__init__(parent)
        self.filter = audio_filter
        self.reload()

    @Slot()
    def reload(self):
        """Los ajustes del perfil activo."""
        s = profile_settings()
        self._enabled = s.value(f"{self.KEY}/enabled", False, type=bool)
        self._values = {name: clean(limits, s.value(f"{self.KEY}/{name}", limits[0]))
                        for name, limits in self.LIMITS.items()}
        self._apply()

    @Slot(str)
    def reset(self, name: str):
        """Devuelve un control a su valor de fábrica."""
        self.set_value(name, self.LIMITS[name][0])

    def _apply(self):
        self.filter.configure(self._enabled, **self._values)
        self.changed.emit()

    def _set_enabled(self, value):
        if bool(value) != self._enabled:
            self._enabled = bool(value)
            profile_settings().setValue(f"{self.KEY}/enabled", self._enabled)
            self._apply()

    def set_value(self, name: str, value: float):
        value = clean(self.LIMITS[name], value)
        if value != self._values[name]:
            self._values[name] = value
            profile_settings().setValue(f"{self.KEY}/{name}", value)
            self._apply()


def switch(changed) -> Property:
    return Property(bool, lambda self: self._enabled, lambda self, v: self._set_enabled(v), notify=changed)


def control(name: str, changed) -> Property:
    return Property(float, lambda self: self._values[name], lambda self, v: self.set_value(name, v), notify=changed)
