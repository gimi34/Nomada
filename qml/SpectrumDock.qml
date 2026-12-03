import QtQuick
import QtQuick.Controls
import QtCore

// Panel del visualizador al pie de Canciones, Álbumes y Letra, acoplado como el espectro de foobar2000.
// El borde de arriba se arrastra para cambiar la altura (se recuerda); al pasar el ratón aparecen
// los botones para abrirlo en su ventana o esconderlo. Doble clic: a su ventana. Clic derecho: colores y lo demás.
Item {
    id: dock
    signal detachRequested()

    property real panelHeight: 130   // la que eligió el usuario
    readonly property real minHeight: 96
    property real maxHeight: 360     // Main la limita según la altura de la ventana

    implicitHeight: Math.max(minHeight, Math.min(maxHeight, panelHeight)) + grip.height

    Settings {
        category: "visualizerDock"
        property alias height: dock.panelHeight
    }

    // Asa para cambiar la altura: se marca al pasar por encima
    Item {
        id: grip
        anchors.top: parent.top
        width: parent.width
        height: 10

        Rectangle {
            anchors.centerIn: parent
            width: 40
            height: 4
            radius: 2
            color: dock.palette.windowText
            opacity: resize.active ? 0.6 : gripHover.hovered ? 0.35 : 0
            Behavior on opacity { NumberAnimation { duration: 120 } }
        }
        HoverHandler { id: gripHover; cursorShape: Qt.SizeVerCursor }
        DragHandler {
            id: resize
            target: null
            xAxis.enabled: false
            cursorShape: Qt.SizeVerCursor
            property real startHeight
            onActiveChanged: if (active) startHeight = dock.implicitHeight - grip.height
            onTranslationChanged: {
                if (active)
                    dock.panelHeight = Math.max(dock.minHeight, Math.min(dock.maxHeight, startHeight - translation.y))
            }
        }
        ToolTip.text: "Arrastra para cambiar la altura"
        ToolTip.visible: gripHover.hovered && !resize.active
        ToolTip.delay: 800
    }

    SpectrumDisplay {
        id: screen
        anchors.top: grip.bottom
        anchors.left: parent.left
        anchors.right: parent.right
        anchors.bottom: parent.bottom

        accent: ApplicationWindow.window ? ApplicationWindow.window.accent : "#ff7a1a"

        HoverHandler { id: hover }
        TapHandler { onDoubleTapped: dock.detachRequested() }
        TapHandler {
            acceptedButtons: Qt.RightButton
            onTapped: (point) => dockMenu.popup(point.position.x, point.position.y)
        }

        Menu {
            id: dockMenu
            SpectrumThemeMenu {}
            MenuSeparator {}
            MenuItem { text: "Abrir en una ventana"; onTriggered: dock.detachRequested() }
            MenuItem { text: "Ocultar el panel"; onTriggered: appSettings.visualizer = false }
        }

        Row {
            anchors.top: parent.top
            anchors.right: parent.right
            anchors.margins: 4
            spacing: 2
            opacity: hover.hovered ? 1 : 0
            visible: opacity > 0
            Behavior on opacity { NumberAnimation { duration: 120 } }

            IconButton {
                glyph: "\uE8A7"
                size: 13
                tip: "Abrir en una ventana (Ctrl+5)"
                palette.buttonText: screen.low
                Accessible.name: "Abrir el visualizador en una ventana"
                onClicked: dock.detachRequested()
            }
            IconButton {
                glyph: "\uE711"
                size: 12
                tip: "Ocultar (vuelve desde Configuración → Personalización)"
                palette.buttonText: screen.low
                Accessible.name: "Ocultar el visualizador"
                onClicked: appSettings.visualizer = false
            }
        }
    }
}
