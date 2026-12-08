import QtQuick
import QtQuick.Controls
import QtQuick.Layouts
import "util.js" as Util

// Panel lateral derecho con la cola de reproducción («A continuación»).
Drawer {
    id: panel
    edge: Qt.RightEdge
    width: Math.min(380, parent ? parent.width * 0.9 : 380)

    readonly property var win: ApplicationWindow.window
    readonly property var up: player.upNext

    ColumnLayout {
        anchors.fill: parent
        anchors.topMargin: 14
        spacing: 6

        RowLayout {
            Layout.fillWidth: true
            Layout.leftMargin: 20
            Layout.rightMargin: 10
            Label {
                Layout.fillWidth: true
                text: "A continuación"
                font.pixelSize: 18
                font.bold: true
            }
            Button {
                text: "Vaciar"
                flat: true
                visible: panel.up.count > 0
                focusPolicy: Qt.NoFocus
                onClicked: panel.up.clear()
            }
            IconButton {
                glyph: ""
                tip: "Cerrar"
                onClicked: panel.close()
            }
        }

        Label {
            Layout.fillWidth: true
            Layout.leftMargin: 20
            Layout.rightMargin: 20
            text: panel.up.count > 0
                  ? Util.songs(panel.up.count) + " en la cola. Después sigue la lista donde estaba."
                  : ""
            visible: text !== ""
            opacity: 0.55
            font.pixelSize: 12
            wrapMode: Text.WordWrap
        }

        ListView {
            id: list
            Layout.fillWidth: true
            Layout.fillHeight: true
            visible: panel.up.count > 0
            clip: true
            model: panel.up.items
            boundsBehavior: Flickable.StopAtBounds
            ScrollBar.vertical: ScrollBar {}

            delegate: Item {
                id: item
                required property int index
                required property var modelData
                width: list.width
                height: 58

                HoverHandler { id: hover }
                Rectangle {
                    anchors.fill: parent
                    anchors.leftMargin: 8
                    anchors.rightMargin: 8
                    radius: 6
                    color: hover.hovered && panel.win ? panel.win.hoverColor : "transparent"
                }
                MouseArea {
                    anchors.fill: parent
                    onDoubleClicked: player.playFromQueue(item.index)
                }
                RowLayout {
                    anchors.fill: parent
                    anchors.leftMargin: 18
                    anchors.rightMargin: 12
                    spacing: 10
                    CoverArt {
                        Layout.preferredWidth: 40
                        Layout.preferredHeight: 40
                        source: item.modelData.cover
                        radius: 4
                        glyphSize: 14
                        decodeSize: 84
                    }
                    ColumnLayout {
                        Layout.fillWidth: true
                        spacing: 0
                        Label {
                            Layout.fillWidth: true
                            text: item.modelData.title
                            elide: Text.ElideRight
                        }
                        Label {
                            Layout.fillWidth: true
                            text: Util.join([item.modelData.artist, Util.fmt(item.modelData.duration)])
                            elide: Text.ElideRight
                            opacity: 0.6
                            font.pixelSize: 12
                        }
                    }
                    IconButton {
                        glyph: ""  // subir
                        size: 11
                        tip: "Subir"
                        visible: hover.hovered && item.index > 0
                        onClicked: panel.up.move(item.index, item.index - 1)
                    }
                    IconButton {
                        glyph: ""
                        size: 11
                        tip: "Quitar de la cola"
                        visible: hover.hovered
                        onClicked: panel.up.removeAt(item.index)
                    }
                }
            }
        }

        EmptyState {
            Layout.alignment: Qt.AlignHCenter
            Layout.fillHeight: true
            Layout.preferredWidth: panel.width - 40
            visible: panel.up.count === 0
            glyph: ""
            text: "La cola está vacía"
            detail: "Clic derecho en una canción → «Reproducir a continuación» o «Añadir a la cola»."
        }
    }
}
