import QtQuick
import QtQuick.Controls
import QtQuick.Layouts
import "util.js" as Util

// Fila de canción reutilizada en la lista completa, el detalle de álbum y el de playlist.
// Su menú (clic derecho o «⋯») es el TrackMenu único de la ventana.
Item {
    id: row
    property int number
    property string title
    property string artist
    property int duration
    property string cover
    property string path            // para el menú (favoritas, playlists)
    property int playlistRow: -1    // índice en la lista completa (para la cola); -1 = sin acciones
    property bool showCover: true
    property bool current: false
    property bool removable: false
    property string removeText: "Quitar de la lista"
    property bool movable: false     // «Subir» / «Bajar» en el menú (playlists)
    // Episodios (perfil Podcast): cuánto se escuchó (0 a 1; 0 = no se muestra) y si ya se terminó
    property real progress: 0
    property bool listened: false
    property int subtitleElide: Text.ElideRight  // la ubicación del episodio se recorta por el medio
    signal activated()
    signal removeRequested()
    signal moveRequested(int delta)

    readonly property var win: ApplicationWindow.window
    readonly property color accent: win ? win.accent : "gray"
    readonly property var menu: win ? win.trackMenu : null
    readonly property bool active: hover.hovered || (menu !== null && menu.visible && menu.target === row)

    height: 60

    HoverHandler { id: hover }

    Rectangle {
        anchors.fill: parent
        anchors.leftMargin: 12
        anchors.rightMargin: 12
        radius: 8
        color: row.current ? Qt.rgba(row.accent.r, row.accent.g, row.accent.b, 0.16)
             : row.active && row.win ? row.win.hoverColor : "transparent"
    }

    MouseArea {
        anchors.fill: parent
        acceptedButtons: Qt.LeftButton | Qt.RightButton
        onDoubleClicked: (mouse) => { if (mouse.button === Qt.LeftButton) row.activated() }
        onClicked: (mouse) => { if (mouse.button === Qt.RightButton && row.menu) row.menu.openFor(row) }
    }


    RowLayout {
        anchors.fill: parent
        anchors.leftMargin: 20
        anchors.rightMargin: 20
        spacing: 12

        Item {
            Layout.preferredWidth: 26
            Layout.fillHeight: true
            Label {
                anchors.centerIn: parent
                visible: !row.current
                text: row.number
                opacity: 0.5
                font.pixelSize: 12
            }
            Label {
                anchors.centerIn: parent
                visible: row.current
                text: player.playing ? "" : ""  // sonando / en pausa
                font.family: iconFont
                color: row.accent
            }
        }

        // Cuadrada, o un vinilo o un CD pequeños (Configuración → Apariencia); el de la que suena gira
        DiscCover {
            visible: row.showCover
            Layout.preferredWidth: 42
            Layout.preferredHeight: 42
            source: row.cover
            radius: 4
            glyphSize: 16
            decodeSize: 84
            arm: false
            playing: row.current && player.playing
        }

        ColumnLayout {
            Layout.fillWidth: true
            spacing: 1
            Label {
                Layout.fillWidth: true
                text: row.title
                elide: Text.ElideRight
            }
            Label {
                Layout.fillWidth: true
                visible: row.artist !== ""  // sin artista, el título queda centrado
                text: row.artist
                elide: row.subtitleElide
                opacity: 0.7
                font.pixelSize: 12
            }
            // Por dónde va el episodio
            Rectangle {
                Layout.preferredWidth: 160
                Layout.topMargin: 4
                visible: row.progress > 0 && !row.listened
                implicitHeight: 3
                radius: 1.5
                color: row.win ? Qt.rgba(row.win.palette.windowText.r, row.win.palette.windowText.g,
                                         row.win.palette.windowText.b, 0.15) : "gray"
                Accessible.name: "Escuchado el " + Math.round(row.progress * 100) + " %"
                Rectangle {
                    width: parent.width * Math.min(1, row.progress)
                    height: parent.height
                    radius: parent.radius
                    color: row.accent
                }
            }
        }

        Label {
            visible: row.listened
            text: "Escuchado"
            opacity: 0.5  // estado, no acento: en una lista de episodios se repetiría en muchas filas
            font.pixelSize: 12
        }
        Label {
            text: Util.fmt(row.duration)
            opacity: 0.7
            font.pixelSize: 12
            font.features: { "tnum": 1 }
        }

        IconButton {
            glyph: ""  // «Más»
            size: 13
            tip: "Más opciones"
            opacity: row.active ? 1 : 0
            enabled: row.active
            onClicked: if (row.menu) row.menu.openFor(row)
        }
    }
}
