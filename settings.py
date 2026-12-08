from PySide6.QtCore import QObject, QSettings, Qt, Property, Signal
from PySide6.QtGui import QGuiApplication

# nombre -> (valor por defecto, valores permitidos)
OPTIONS = {
    "theme": ("orange", ("orange", "midnight", "forest", "sunset", "arctic", "burgundy", "monochrome",
                         "dynamic", "system","Purple Haze")),
    "lyricsSize": ("large", ("small", "medium", "large", "xlarge")),
    "lyricsAlign": ("center", ("left", "center", "right")),
    "lyricsAnchor": ("center", ("top", "center", "bottom")),
    "crossfade": ("0", ("0", "2", "4", "6", "8", "10", "12", "auto")),  # segundos; "0" = sin fundido; "auto" = al ritmo
    # Colores del visualizador: los define qml/spectrum_themes.js
    "visualizerTheme": ("vfd", ("vfd", "phosphor", "led", "traffic", "ice", "sunset", "vu", "accent")),
}

# Interruptores: nombre -> valor por defecto
FLAGS = {
    "resumePosition": False,  # al abrir, seguir en el segundo donde se quedó
    "autoplay": False,        # al abrir, reproducir sin pulsar nada
    "replayGain": False,      # igualar el volumen con las etiquetas ReplayGain
    "listeningStats": True,   # guardar estadísticas de escucha (solo en este equipo)
    "visualizer": True,       # panel del visualizador al pie de Canciones, Álbumes y Letra
}


def _flag(name: str, notify: Signal):
    def setter(self, value):
        if bool(value) != self._values[name]:
            self._values[name] = bool(value)
            QSettings().setValue(name, bool(value))
            self.changed.emit()

    return Property(bool, lambda self: self._values[name], setter, notify=notify)


def _option(name: str, notify: Signal):
    def getter(self):
        return self._values[name]

    def setter(self, value):
        self._set(name, value)

    return Property(str, getter, setter, notify=notify)


class AppSettings(QObject):
    """Preferencias de la aplicación expuestas a QML como `appSettings`."""

    changed = Signal()

    def __init__(self, parent=None):
        super().__init__(parent)
        s = QSettings()
        self._values = {}
        for name, (default, allowed) in OPTIONS.items():
            value = s.value(name, default, type=str)
            self._values[name] = value if value in allowed else default
        for name, default in FLAGS.items():
            self._values[name] = s.value(name, default, type=bool)
        self._apply_theme()

    def _set(self, name: str, value: str):
        if value in OPTIONS[name][1] and value != self._values[name]:
            self._values[name] = value
            QSettings().setValue(name, value)
            if name == "theme":
                self._apply_theme()
            self.changed.emit()

    def _apply_theme(self):
        # Todos los temas propios (también "dynamic") son oscuros; "system" sigue el modo de Windows.
        dark = self._values["theme"] != "system"
        QGuiApplication.styleHints().setColorScheme(Qt.ColorScheme.Dark if dark else Qt.ColorScheme.Unknown)

    theme = _option("theme", changed)
    lyricsSize = _option("lyricsSize", changed)
    lyricsAlign = _option("lyricsAlign", changed)
    lyricsAnchor = _option("lyricsAnchor", changed)
    resumePosition = _flag("resumePosition", changed)
    autoplay = _flag("autoplay", changed)
    crossfade = _option("crossfade", changed)
    replayGain = _flag("replayGain", changed)
    listeningStats = _flag("listeningStats", changed)
    visualizer = _flag("visualizer", changed)
    visualizerTheme = _option("visualizerTheme", changed)
