import QtQuick
import QtQuick.Controls
import QtCore
import "spectrum_themes.js" as SpectrumThemes

// Visualizador en su propia ventana, como las de foobar2000: se puede mover a otro monitor,
// cambiar de tamaño (salen más segmentos), dejar siempre visible, poner a pantalla completa o cambiar los colores (C).
// No es transitoria de la ventana grande: sigue abierta en el mini reproductor y no se esconde detrás de ella.
Window {
    id: vis
    required property var mainWindow

    // Guardados entre sesiones
    property bool onTop: false
    property bool reopen: false   // estaba abierta al cerrar Nómada
    property bool placed: false   // ya tiene posición propia (si no, se centra sobre la ventana grande)

    transientParent: null
    width: 760
    height: 300
    minimumWidth: 360
    minimumHeight: 160
    title: "Visualizador — Nómada"
    color: display.color
    palette: mainWindow.palette
    flags: Qt.Window | (onTop ? Qt.WindowStaysOnTopHint : 0)

    Settings {
        category: "visualizerWindow"
        property alias x: vis.x
        property alias y: vis.y
        property alias width: vis.width
        property alias height: vis.height
        property alias onTop: vis.onTop
        property alias reopen: vis.reopen
        property alias placed: vis.placed
    }

    function open() {
        if (visible) {
            if (visibility === Window.Minimized) showNormal()
            raise()
            requestActivate()
            return
        }
        placeOnScreen()
        show()
        requestActivate()
        reopen = true
    }
    function toggle() {
        if (visible && visibility !== Window.Minimized) close(); else open()
    }
    function toggleFullScreen() {
        if (visibility === Window.FullScreen) showNormal(); else showFullScreen()
    }
    // La primera vez, o si su monitor ya no está: centrada sobre la ventana grande
    function placeOnScreen() {
        const screens = Qt.application.screens
        for (let i = 0; placed && i < screens.length; ++i) {
            const s = screens[i]
            if (x >= s.virtualX - 40 && x < s.virtualX + s.width - 80
                    && y >= s.virtualY - 10 && y < s.virtualY + s.height - 80)
                return
        }
        x = mainWindow.x + (mainWindow.width - width) / 2
        y = mainWindow.y + (mainWindow.height - height) / 2
        placed = true
    }

    onClosing: reopen = false  // la cierra el usuario (Main la oculta con hide() al salir, sin pasar por aquí)

    Shortcut { sequence: "Space"; onActivated: player.togglePlay() }
    Shortcut { sequence: "Ctrl+Right"; onActivated: player.next() }
    Shortcut { sequence: "Ctrl+Left"; onActivated: player.previous() }
    Shortcut { sequences: ["F11", "Alt+Return"]; onActivated: vis.toggleFullScreen() }
    Shortcut { sequence: "Escape"; enabled: vis.visibility === Window.FullScreen; onActivated: vis.showNormal() }
    Shortcut { sequences: ["Ctrl+5", "Ctrl+W"]; onActivated: vis.close() }
    Shortcut { sequence: "C"; onActivated: appSettings.visualizerTheme = SpectrumThemes.next(appSettings.visualizerTheme) }

    SpectrumDisplay {
        id: display
        anchors.fill: parent
        accent: vis.mainWindow.accent
        radius: 0
        border.width: 0
        showInfo: true

        TapHandler { onDoubleTapped: vis.toggleFullScreen() }
        TapHandler {
            acceptedButtons: Qt.RightButton
            onTapped: (point) => contextMenu.popup(point.position.x, point.position.y)
        }
    }

    Menu {
        id: contextMenu
        SpectrumThemeMenu { title: "Colores (C)" }
        MenuSeparator {}
        MenuItem {
            text: "Siempre visible"
            checkable: true
            checked: vis.onTop
            onTriggered: vis.onTop = !vis.onTop
        }
        MenuItem {
            text: vis.visibility === Window.FullScreen ? "Salir de pantalla completa" : "Pantalla completa"
            onTriggered: vis.toggleFullScreen()
        }
        MenuSeparator {}
        MenuItem {
            text: "Cerrar"
            onTriggered: vis.close()
        }
    }
}
