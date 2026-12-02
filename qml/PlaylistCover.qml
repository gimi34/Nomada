import QtQuick
import QtQuick.Controls
import QtQuick.Effects

// Portada de playlist: imagen propia, o mosaico con las carátulas de sus canciones,
// o el corazón de Favoritas.
Item {
    id: cover
    property var info: ({})        // {image, covers, special} de player.playlists
    property string override: ""   // vista previa de una imagen aún no guardada
    property real radius: 8
    property int decodeSize: 300

    readonly property string image: override !== "" ? override : (info.image ?? "")
    readonly property var covers: info.covers ?? []
    readonly property bool special: info.special ?? false
    readonly property color accent: ApplicationWindow.window ? ApplicationWindow.window.accent : "#ff7a1a"

    // Favoritas
    Rectangle {
        anchors.fill: parent
        visible: cover.special
        radius: cover.radius
        gradient: Gradient {
            GradientStop { position: 0; color: Qt.lighter(cover.accent, 1.2) }
            GradientStop { position: 1; color: Qt.darker(cover.accent, 2.6) }
        }
        Text {
            anchors.centerIn: parent
            text: ""
            font.family: iconFont
            font.pixelSize: parent.width / 3
            color: "white"
        }
    }

    // Imagen propia, o la única portada disponible
    CoverArt {
        anchors.fill: parent
        visible: !cover.special && (cover.image !== "" || cover.covers.length < 4)
        source: cover.image !== "" ? cover.image : (cover.covers[0] ?? "")
        radius: cover.radius
        glyphSize: width / 3
        decodeSize: cover.decodeSize
    }

    // Mosaico de 4 portadas, con las esquinas redondeadas como las demás
    Item {
        id: mosaic
        anchors.fill: parent
        visible: !cover.special && cover.image === "" && cover.covers.length >= 4
        layer.enabled: visible
        layer.effect: MultiEffect {
            maskEnabled: true
            maskSource: mask
            maskThresholdMin: 0.5
            maskSpreadAtMin: 1.0
        }
        Grid {
            anchors.fill: parent
            columns: 2
            Repeater {
                model: mosaic.visible ? cover.covers : []
                Image {
                    required property string modelData
                    width: mosaic.width / 2
                    height: mosaic.height / 2
                    source: modelData
                    sourceSize: Qt.size(cover.decodeSize / 2, cover.decodeSize / 2)
                    fillMode: Image.PreserveAspectCrop
                    asynchronous: true
                }
            }
        }
    }
    Rectangle {
        id: mask
        anchors.fill: parent
        radius: cover.radius
        visible: false
        layer.enabled: true
    }
}
