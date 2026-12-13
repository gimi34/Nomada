"""Icono de Nómada en la bandeja del sistema (junto al reloj).

Clic: muestra la ventana. Clic con la rueda: reproducir o pausar. Clic derecho: menú con los controles.
Con `closeToTray` (Configuración → Personalización), cerrar la ventana la esconde aquí y la música
sigue sonando; para salir del todo, «Salir» en el menú del icono.
Expuesto a QML como `tray`.
"""
from PySide6.QtCore import QObject, QSettings, Property, Signal, Slot
from PySide6.QtGui import QIcon
from PySide6.QtWidgets import QApplication, QMenu, QSystemTrayIcon


class Tray(QObject):
    showRequested = Signal()  # volver a la ventana grande (también desde el mini reproductor)
    miniRequested = Signal()

    def __init__(self, player, icon_path: str, parent=None):
        super().__init__(parent)
        self._player = player
        self._icon = QSystemTrayIcon(QIcon(icon_path), self)
        self._available = QSystemTrayIcon.isSystemTrayAvailable()

        menu = QMenu()
        self._menu = menu  # QMenu no tiene padre QObject aquí: guardar la referencia
        menu.addAction("Mostrar Nómada", self.showRequested.emit)
        menu.addSeparator()
        self._now = menu.addAction("")
        self._now.setEnabled(False)  # solo informa qué suena
        self._play = menu.addAction("Reproducir", player.togglePlay)
        menu.addAction("Anterior", player.previous)
        menu.addAction("Siguiente", player.next)
        menu.addSeparator()
        menu.addAction("Mini reproductor", self.miniRequested.emit)
        menu.addSeparator()
        menu.addAction("Salir", QApplication.quit)
        self._icon.setContextMenu(menu)
        self._icon.activated.connect(self._on_activated)

        player.trackChanged.connect(self._refresh)
        player.playingChanged.connect(self._refresh)
        self._refresh()
        if self._available:
            self._icon.show()

    def _refresh(self):
        p = self._player
        song = " — ".join(x for x in (p.title, p.artist) if x) if p.currentIndex >= 0 else ""
        self._icon.setToolTip(f"Nómada\n{song}" if song else "Nómada")
        self._now.setText(song or "Nada en reproducción")
        self._play.setText("Pausar" if p.playing else "Reproducir")
        self._play.setEnabled(p.currentIndex >= 0 or p.playlist.count > 0)

    def _on_activated(self, reason):
        if reason == QSystemTrayIcon.ActivationReason.Trigger:
            self.showRequested.emit()
        elif reason == QSystemTrayIcon.ActivationReason.MiddleClick:
            self._player.togglePlay()

    @Slot()
    def hiddenToTray(self):
        """La ventana se cerró a la bandeja: la primera vez, un aviso de que Nómada sigue abierto."""
        settings = QSettings()
        if settings.value("trayHintShown", False, type=bool):
            return
        settings.setValue("trayHintShown", True)
        self._icon.showMessage("Nómada sigue abierto",
                               "La música sigue sonando aquí. Haz clic en el icono para volver; "
                               "para salir, clic derecho → Salir.",
                               QSystemTrayIcon.MessageIcon.Information, 6000)

    def hide(self):
        self._icon.hide()

    available = Property(bool, lambda self: self._available, constant=True)
