import QtQuick
import QtQuick.Controls
import QtQuick.Layouts
import "util.js" as Util

// Historial: lo que sonó en el perfil activo, de lo más reciente a lo más antiguo, agrupado por día.
// Sale de las estadísticas (player.stats): cuenta lo mismo que ellas (al menos 30 s o la mitad).
Item {
    id: view

    property int limit: 300  // «Ver más» suma otras tantas
    property var items: []
    readonly property var win: ApplicationWindow.window
    readonly property color accent: win ? win.accent : "#ff7a1a"
    readonly property color fg: win ? win.palette.windowText : "white"

    function refresh() {
        if (visible)
            items = player.stats.history(limit)
    }
    onVisibleChanged: refresh()
    onLimitChanged: refresh()
    Connections {
        target: player.stats
        function onChanged() { view.refresh() }
    }
    // Otra biblioteca (cambio de perfil, canciones nuevas): cambian las filas y las carátulas
    Connections {
        target: player.playlist
        function onCountChanged() { view.refresh() }
    }

    ColumnLayout {
        anchors.fill: parent
        spacing: 8

        // Desactivadas: lo guardado se sigue viendo, pero no se añade nada
        Rectangle {
            Layout.fillWidth: true
            Layout.leftMargin: 28
            Layout.rightMargin: 28
            visible: !appSettings.listeningStats
            implicitHeight: offRow.implicitHeight + 24
            radius: 8
            color: Qt.rgba(view.accent.r, view.accent.g, view.accent.b, 0.16)
            RowLayout {
                id: offRow
                anchors.fill: parent
                anchors.margins: 12
                anchors.leftMargin: 16
                Label {
                    Layout.fillWidth: true
                    text: "Las estadísticas están desactivadas: el historial no guarda lo que escuchas."
                    wrapMode: Text.WordWrap
                }
                Button {
                    text: "Activar"
                    highlighted: true
                    onClicked: appSettings.listeningStats = true
                }
            }
        }

        ListView {
            id: list
            Layout.fillWidth: true
            Layout.fillHeight: true
            visible: count > 0
            clip: true
            boundsBehavior: Flickable.StopAtBounds
            ScrollBar.vertical: ScrollBar {}
            model: view.items

            section.property: "day"
            section.delegate: Label {
                required property string section
                width: ListView.view.width
                leftPadding: 28
                topPadding: 16
                bottomPadding: 4
                text: section
                font.pixelSize: 16
                font.weight: Font.DemiBold
            }

            delegate: Item {
                id: entry
                required property var modelData
                readonly property bool inLibrary: modelData.row >= 0
                readonly property bool current: inLibrary && modelData.row === player.currentIndex
                width: ListView.view.width
                height: 56

                HoverHandler { id: hover }
                Rectangle {
                    anchors.fill: parent
                    anchors.leftMargin: 12
                    anchors.rightMargin: 12
                    radius: 8
                    color: entry.current ? Qt.rgba(view.accent.r, view.accent.g, view.accent.b, 0.16)
                         : hover.hovered && view.win ? view.win.hoverColor : "transparent"
                }
                MouseArea {
                    anchors.fill: parent
                    enabled: entry.inLibrary
                    onDoubleClicked: player.playIndex(entry.modelData.row)
                }
                RowLayout {
                    anchors.fill: parent
                    anchors.leftMargin: 28
                    anchors.rightMargin: 28
                    spacing: 12
                    opacity: entry.inLibrary ? 1 : 0.5
                    Label {
                        Layout.preferredWidth: 40
                        text: entry.modelData.time
                        opacity: 0.5
                        font.pixelSize: 12
                        font.features: { "tnum": 1 }
                    }
                    CoverArt {
                        Layout.preferredWidth: 40
                        Layout.preferredHeight: 40
                        source: entry.modelData.cover
                        radius: 4
                        glyphSize: 14
                        decodeSize: 84
                    }
                    ColumnLayout {
                        Layout.fillWidth: true
                        spacing: 0
                        Label {
                            Layout.fillWidth: true
                            text: entry.modelData.title
                            elide: Text.ElideRight
                        }
                        Label {
                            Layout.fillWidth: true
                            text: entry.inLibrary ? Util.join([entry.modelData.artist, entry.modelData.album])
                                                  : Util.join([entry.modelData.artist, "Ya no está en tu biblioteca"])
                            elide: Text.ElideRight
                            opacity: 0.7
                            font.pixelSize: 12
                        }
                    }
                    Label {
                        text: Util.fmt(entry.modelData.ms)
                        opacity: 0.5
                        font.pixelSize: 12
                        font.features: { "tnum": 1 }
                        ToolTip.text: "Tiempo que sonó"
                        ToolTip.visible: msHover.hovered
                        ToolTip.delay: 600
                        HoverHandler { id: msHover }
                    }
                    IconButton {
                        glyph: ""
                        size: 12
                        tip: "Reproducir"
                        visible: entry.inLibrary && hover.hovered
                        onClicked: player.playIndex(entry.modelData.row)
                    }
                }
            }

            footer: Item {
                width: ListView.view.width
                height: more.visible ? 64 : 24
                Button {
                    id: more
                    anchors.centerIn: parent
                    visible: view.items.length >= view.limit
                    text: "Ver más"
                    flat: true
                    onClicked: view.limit += 300
                }
            }
        }

        EmptyState {
            Layout.alignment: Qt.AlignHCenter
            Layout.fillHeight: true
            visible: list.count === 0
            glyph: ""
            text: "Todavía no hay nada en el historial"
            detail: "Las canciones aparecen aquí cuando suenan al menos 30 segundos (o la mitad, si son más cortas)."
        }
    }
}
