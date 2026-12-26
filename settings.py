import re
from pathlib import Path

from PySide6.QtCore import QObject, QSettings, Qt, Property, Signal
from PySide6.QtGui import QGuiApplication

from profiles import PODCAST_TYPE, active_type, profile_settings


def _read_themes() -> dict:
    """Temas de qml/themes.js: clave -> True si es claro (misma regla que `isLight` allí)."""
    here = Path(__file__).parent
    # En el APK está en qml_android/ (android/build.sh lo copia ahí)
    path = here / "qml" / "themes.js"
    if not path.exists():
        path = here / "qml_android" / "themes.js"
    text = path.read_text(encoding="utf-8")
    themes = {}
    for key, window in re.findall(r'key:\s*"(\w+)".*?window:\s*"#([0-9a-fA-F]{6})"', text):
        r, g, b = (int(window[i:i + 2], 16) for i in (0, 2, 4))
        themes[key] = (0.299 * r + 0.587 * g + 0.114 * b) / 255 > 0.5
    return themes


THEMES = _read_themes()

# nombre -> (valor por defecto, valores permitidos)
OPTIONS = {
    "theme": ("orange", (*THEMES, "dynamic", "system")),
    "coverStyle": ("square", ("square", "vinyl", "cd")),  # portada: cuadrada, como un vinilo o como un CD
    # «Colores a juego»: el tema de cada estilo de portada, para recuperarlo al volver a él. El de la portada
    # cuadrada se llama así por compatibilidad (antes solo se guardaba ese).
    "themeBeforeDisc": ("orange", (*THEMES, "dynamic", "system")),
    "themeVinyl": ("turntable", (*THEMES, "dynamic", "system")),
    "themeCd": ("compactdisc", (*THEMES, "dynamic", "system")),
    "lyricsSize": ("large", ("small", "medium", "large", "xlarge")),
    "lyricsAlign": ("center", ("left", "center", "right")),
    "lyricsAnchor": ("center", ("top", "center", "bottom")),
    "crossfade": ("0", ("0", "2", "4", "6", "8", "10", "12", "auto")),  # segundos; "0" = sin fundido; "auto" = al ritmo
    # Colores del visualizador: los define qml/spectrum_themes.js
    "visualizerTheme": ("vfd", ("vfd", "phosphor", "led", "traffic", "ice", "sunset", "vu", "accent")),
    "speed": ("1", ("0.75", "1", "1.25", "1.5", "2")),  # velocidad; solo en perfiles de tipo Podcast
    "seasonsBy": ("folder", ("folder", "name")),  # temporadas (Podcast): por carpeta o por el nombre del archivo
}

# Interruptores: nombre -> valor por defecto
FLAGS = {
    "resumePosition": False,  # al abrir, seguir en el segundo donde se quedó
    "autoplay": False,        # al abrir, reproducir sin pulsar nada
    "replayGain": False,      # igualar el volumen con las etiquetas ReplayGain
    "listeningStats": True,   # guardar estadísticas de escucha (solo en este equipo)
    "visualizer": True,       # panel del visualizador al pie de Canciones, Álbumes y Letra
    # Secciones que muestra el perfil
    "showAlbums": True,
    "showLyrics": True,
    "showStats": True,
    "showUnsorted": True,  # «Sin clasificar» en Álbumes: las canciones sin etiqueta de álbum
    # Pantalla completa de reproducción
    "fullLyrics": True,    # la letra a la derecha de la portada, si la canción tiene
    "fullAutoHide": True,  # mientras suena, ocultar controles y cursor tras unos segundos sin mover el ratón
    "closeToTray": True,   # cerrar la ventana la deja en la bandeja del sistema (la música sigue)
    "discColors": True,    # con la portada en vinilo o CD, el tema a juego (Tocadiscos o Disco compacto)
    "discSpin": True,      # el vinilo o el CD giran mientras suena
    "discAnimation": False,  # al abrir un álbum, la caja o la funda se abren poco a poco (si no, al instante)
}

DISC_THEMES = {"vinyl": "turntable", "cd": "compactdisc"}  # estilo de portada -> su tema a juego
STYLE_THEME = {"square": "themeBeforeDisc", "vinyl": "themeVinyl", "cd": "themeCd"}  # dónde se guarda el de cada uno

# En los perfiles de tipo Podcast cambian estos valores por defecto: una interfaz más sencilla
PODCAST_DEFAULTS = {"showLyrics": False, "visualizer": False}  # «Álbumes» es Temporadas: se ve

GLOBAL = {"listeningStats", "fullLyrics", "fullAutoHide", "closeToTray"}  # iguales en todos los perfiles; el resto es de cada perfil


def _store(name: str) -> QSettings:
    return QSettings() if name in GLOBAL else profile_settings()


def _flag(name: str, notify: Signal):
    def setter(self, value):
        if bool(value) != self._values[name]:
            if name == "discColors":
                self._remember_theme()
            self._values[name] = bool(value)
            _store(name).setValue(name, bool(value))
            if name == "discColors":
                self._match_disc_theme()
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
        self._values = {}
        self._read()

    def _read(self):
        defaults = PODCAST_DEFAULTS if active_type() == PODCAST_TYPE else {}
        for name, (default, allowed) in OPTIONS.items():
            value = _store(name).value(name, default, type=str)
            self._values[name] = value if value in allowed else default
        for name, default in FLAGS.items():
            self._values[name] = _store(name).value(name, defaults.get(name, default), type=bool)
        self._apply_theme()

    def reload(self):
        """Otro perfil: sus preferencias."""
        self._read()
        self.changed.emit()

    def _set(self, name: str, value: str):
        if value in OPTIONS[name][1] and value != self._values[name]:
            if name == "coverStyle":
                self._remember_theme()  # el del estilo que se deja
            self._values[name] = value
            _store(name).setValue(name, value)
            if name == "theme":
                self._apply_theme()
                self._remember_theme()
            elif name == "coverStyle":
                self._match_disc_theme()
            self.changed.emit()

    def _theme_slot(self) -> str:
        """Dónde se guarda el tema del estilo actual. Sin «Colores a juego», uno para todos (el de la cuadrada)."""
        return STYLE_THEME[self._values["coverStyle"] if self._values["discColors"] else "square"]

    def _remember_theme(self):
        slot, theme = self._theme_slot(), self._values["theme"]
        if self._values[slot] != theme:
            self._values[slot] = theme
            _store(slot).setValue(slot, theme)

    def _match_disc_theme(self):
        """«Colores a juego»: cada estilo de portada tiene su tema. El vinilo empieza con Tocadiscos y el CD con
        Disco compacto; si se elige otro con ese estilo, se queda para él, y al volver a un estilo vuelve el
        suyo. Al apagarlo, el de la portada cuadrada para todos."""
        theme = self._values[self._theme_slot()]
        if theme != self._values["theme"]:
            self._set("theme", theme)

    def _apply_theme(self):
        # "dynamic" es oscuro; los de themes.js, según su fondo; "system" sigue el modo de Windows.
        theme = self._values["theme"]
        scheme = (Qt.ColorScheme.Unknown if theme == "system"
                  else Qt.ColorScheme.Light if THEMES.get(theme) else Qt.ColorScheme.Dark)
        QGuiApplication.styleHints().setColorScheme(scheme)

    theme = _option("theme", changed)
    coverStyle = _option("coverStyle", changed)
    discColors = _flag("discColors", changed)
    discSpin = _flag("discSpin", changed)
    discAnimation = _flag("discAnimation", changed)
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
    speed = _option("speed", changed)
    seasonsBy = _option("seasonsBy", changed)
    showAlbums = _flag("showAlbums", changed)
    showLyrics = _flag("showLyrics", changed)
    showStats = _flag("showStats", changed)
    showUnsorted = _flag("showUnsorted", changed)
    fullLyrics = _flag("fullLyrics", changed)
    fullAutoHide = _flag("fullAutoHide", changed)
    closeToTray = _flag("closeToTray", changed)
