import QtQuick
import QtQuick.Controls
import QtQuick.Layouts
import "util.js" as Util

// Estadísticas de escucha (player.stats): cifras, minutos por día y lo más escuchado.
Item {
    id: view

    property int days: 30  // 7, 30 o 0 (siempre)
    property var summary: ({})
    readonly property var win: ApplicationWindow.window
    readonly property color accent: win ? win.accent : "#ff7a1a"
    readonly property color fg: win ? win.palette.windowText : "white"

    function refresh() {
        if (visible)
            summary = player.stats.summary(days)
    }
    onVisibleChanged: refresh()
    onDaysChanged: refresh()
    Connections {
        target: player.stats
        function onChanged() { view.refresh() }
    }

    function hours(ms) {
        const minutes = Math.round((ms || 0) / 60000)
        return minutes < 60 ? minutes + " min" : Math.floor(minutes / 60) + " h " + (minutes % 60) + " min"
    }
    function plays(n) {
        return n === 1 ? "1 reproducción" : n + " reproducciones"
    }

    // Tarjeta de cifra principal
    component StatTile: Rectangle {
        property string label
        property string value
        Layout.fillWidth: true
        Layout.preferredWidth: 1
        implicitHeight: 84
        radius: 12
        color: Qt.rgba(view.fg.r, view.fg.g, view.fg.b, 0.04)
        border.width: 1
        border.color: Qt.rgba(view.fg.r, view.fg.g, view.fg.b, 0.08)
        Column {
            anchors.verticalCenter: parent.verticalCenter
            x: 18
            spacing: 4
            Label { text: parent.parent.label; opacity: 0.7; font.pixelSize: 12 }
            Label { text: parent.parent.value; font.pixelSize: 28; font.weight: Font.DemiBold }
        }
    }

    // Lista de «lo más escuchado»
    component TopList: SettingsCard {
        id: top
        property var items: []
        property bool songs: false
        Layout.alignment: Qt.AlignTop
        Repeater {
            model: top.items
            RowLayout {
                id: entry
                required property int index
                required property var modelData
                Layout.fillWidth: true
                spacing: 8
                Label {
                    Layout.preferredWidth: 18
                    text: entry.index + 1
                    opacity: 0.5
                    font.pixelSize: 12
                    horizontalAlignment: Text.AlignRight
                }
                ColumnLayout {
                    Layout.fillWidth: true
                    spacing: 0
                    Label {
                        Layout.fillWidth: true
                        text: entry.modelData.title ?? entry.modelData.name
                        elide: Text.ElideRight
                    }
                    Label {
                        Layout.fillWidth: true
                        visible: (entry.modelData.artist ?? "") !== ""
                        text: entry.modelData.artist ?? ""
                        elide: Text.ElideRight
                        opacity: 0.7
                        font.pixelSize: 12
                    }
                }
                Label {
                    text: entry.modelData.plays + "×"
                    opacity: 0.7
                    font.pixelSize: 12
                    ToolTip.text: view.plays(entry.modelData.plays) + " · " + view.hours(entry.modelData.ms)
                    ToolTip.visible: playsHover.hovered
                    HoverHandler { id: playsHover }
                }
            }
        }
        Label {
            visible: top.items.length === 0
            text: "Nada todavía en este periodo."
            opacity: 0.5
            font.pixelSize: 12
        }
    }

    RecapDialog { id: recapDialog }

    ScrollView {
        id: scroll
        anchors.fill: parent
        contentWidth: availableWidth
        contentHeight: column.implicitHeight + 28
        clip: true

        ColumnLayout {
            id: column
            x: 28
            width: Math.min(scroll.availableWidth - 52, 900)
            spacing: 16

            // ------------------------------------------------------- periodo
            RowLayout {
                Layout.fillWidth: true
                spacing: 8
                Repeater {
                    model: [{ days: 7, text: "7 días" }, { days: 30, text: "30 días" }, { days: 0, text: "Siempre" }]
                    Button {
                        required property var modelData
                        text: modelData.text
                        highlighted: view.days === modelData.days
                        focusPolicy: Qt.NoFocus
                        onClicked: view.days = modelData.days
                    }
                }
                Item { Layout.fillWidth: true }
                Button {
                    text: "Tu resumen"
                    highlighted: true
                    focusPolicy: Qt.NoFocus
                    enabled: player.stats.count > 0
                    onClicked: recapDialog.openRecap()
                    ToolTip.text: "Tu mes o tu año en música: lo más escuchado, tus costumbres y tus cifras"
                    ToolTip.visible: hovered
                    ToolTip.delay: 600
                }
            }

            // Desactivadas: lo guardado se sigue viendo, pero no se añade nada
            Rectangle {
                Layout.fillWidth: true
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
                        text: "Las estadísticas están desactivadas: no se guarda lo que escuchas."
                        wrapMode: Text.WordWrap
                    }
                    Button {
                        text: "Activar"
                        highlighted: true
                        onClicked: appSettings.listeningStats = true
                    }
                }
            }

            // -------------------------------------------------------- cifras
            RowLayout {
                Layout.fillWidth: true
                spacing: 12
                StatTile { label: "Tiempo escuchado"; value: view.hours(view.summary.ms) }
                StatTile { label: "Reproducciones"; value: String(view.summary.plays ?? 0) }
                StatTile { label: "Canciones distintas"; value: String(view.summary.songs ?? 0) }
            }

            // ------------------------------------------------------- gráfica
            SettingsCard {
                id: chartCard
                title: view.days > 0 ? "Minutos escuchados por día" : "Minutos escuchados por mes"
                readonly property var bars: view.summary.chart ?? []
                readonly property int peak: Math.max(1, ...bars.map(b => b.minutes))

                Item {
                    Layout.fillWidth: true
                    implicitHeight: 170

                    // Línea base y valor máximo como única referencia (ejes discretos)
                    Rectangle {
                        anchors.left: parent.left
                        anchors.right: parent.right
                        y: 140
                        height: 1
                        color: Qt.rgba(view.fg.r, view.fg.g, view.fg.b, 0.15)
                    }
                    Label {
                        anchors.right: parent.right
                        y: -4
                        text: chartCard.peak + " min"
                        opacity: 0.5
                        font.pixelSize: 11
                    }

                    Row {
                        id: barsRow
                        anchors.left: parent.left
                        anchors.right: parent.right
                        anchors.rightMargin: 48
                        y: 10
                        height: 130
                        spacing: 2
                        readonly property real barWidth: (width - spacing * (chartCard.bars.length - 1)) / Math.max(1, chartCard.bars.length)

                        Repeater {
                            model: chartCard.bars
                            Item {
                                id: bar
                                required property int index
                                required property var modelData
                                width: barsRow.barWidth
                                height: barsRow.height

                                HoverHandler { id: barHover }
                                // Zona de hover más grande que la barra
                                Rectangle {
                                    anchors.fill: parent
                                    radius: 4
                                    color: barHover.hovered && view.win ? view.win.hoverColor : "transparent"
                                }
                                Rectangle {
                                    readonly property real h: bar.modelData.minutes > 0
                                        ? Math.max(3, bar.height * bar.modelData.minutes / chartCard.peak) : 0
                                    anchors.bottom: parent.bottom
                                    anchors.horizontalCenter: parent.horizontalCenter
                                    width: Math.min(parent.width, 65)
                                    height: h
                                    radius: Math.min(4, width / 2)
                                    color: view.accent
                                    opacity: barHover.hovered ? 1 : 0.85
                                    // Solo las esquinas de arriba redondeadas: la base queda recta sobre la línea
                                    Rectangle {
                                        anchors.bottom: parent.bottom
                                        width: parent.width
                                        height: Math.min(parent.height, parent.radius)
                                        color: parent.color
                                    }
                                }
                                ToolTip.text: bar.modelData.label + ": " + bar.modelData.minutes + " min"
                                ToolTip.visible: barHover.hovered
                                ToolTip.delay: 0
                            }
                        }
                    }

                    // Etiquetas del eje: solo algunas, para que no se amontonen
                    Repeater {
                        model: chartCard.bars
                        Label {
                            required property int index
                            required property var modelData
                            readonly property int every: Math.ceil(chartCard.bars.length / 8)
                            visible: (chartCard.bars.length - 1 - index) % every === 0  // siempre la última (hoy)
                            x: barsRow.x + index * (barsRow.barWidth + barsRow.spacing) + barsRow.barWidth / 2 - width / 2
                            y: 146
                            text: modelData.label
                            opacity: 0.5
                            font.pixelSize: 11
                        }
                    }
                }
            }

            // ------------------------------------------- lo más escuchado
            GridLayout {
                Layout.fillWidth: true
                columns: width > 640 ? 2 : 1
                columnSpacing: 16
                rowSpacing: 16
                TopList { title: "Canciones más escuchadas"; items: view.summary.topSongs ?? [] }
                TopList { title: "Artistas más escuchados"; items: view.summary.topArtists ?? [] }
                TopList { title: "Álbumes más escuchados"; items: view.summary.topAlbums ?? [] }
            }

            Label {
                Layout.fillWidth: true
                Layout.bottomMargin: 24
                text: "Estadísticas del perfil «" + profiles.activeName + "»: cada perfil tiene las suyas. "
                    + "Una canción cuenta como escuchada si suena al menos 30 segundos (o la mitad, si es más corta). "
                    + "Todo se guarda solo en este equipo. Puedes desactivarlo o borrarlo en Configuración → Biblioteca."
                opacity: 0.5
                font.pixelSize: 11
                wrapMode: Text.WordWrap
            }
        }
    }
}
