import QtQuick
import QtQuick.Controls
import QtQuick.Effects

// Carátula con esquinas redondeadas y un marcador de posición si no hay imagen.
Item {
    id: art
    property string source
    property real radius: 8
    property int glyphSize: 24
    property int decodeSize: 128
    property bool asynchronous: true

    Rectangle {
        anchors.fill: parent
        radius: art.radius
        visible: img.status !== Image.Ready
        color: ApplicationWindow.window ? ApplicationWindow.window.palette.button : "#2a2a2e"
        Text {
            anchors.centerIn: parent
            text: ""
            font.family: iconFont
            font.pixelSize: art.glyphSize
            color: ApplicationWindow.window ? ApplicationWindow.window.palette.windowText : "white"
            opacity: 0.5
        }
    }
    Image {
        id: img
        anchors.fill: parent
        source: art.source
        sourceSize: Qt.size(art.decodeSize, art.decodeSize)
        fillMode: Image.PreserveAspectCrop
        asynchronous: art.asynchronous
        visible: false
    }
    Rectangle {
        id: mask
        anchors.fill: parent
        radius: art.radius
        visible: false
        layer.enabled: true
    }
    MultiEffect {
        anchors.fill: parent
        source: img
        visible: img.status === Image.Ready
        maskEnabled: true
        maskSource: mask
        maskThresholdMin: 0.5
        maskSpreadAtMin: 1.0
    }
}
