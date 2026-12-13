import QtQuick
import QtQuick.Controls
import QtQuick.Layouts
import "util.js" as Util

// Resumen de un mes o de un año (player.stats.recap): tus cifras, lo más escuchado y tus costumbres.
Popup {
    id: recap

    property var periods: []
    property string periodKey: ""
    property var data: ({})
    readonly property var win: ApplicationWindow.window
    readonly property color accent: win ? win.accent : "#ff7a1a"
    readonly property color fg: win ? win.palette.windowText : "white"
    readonly property color bg: win ? win.palette.window : "#111"
    readonly property bool yearly: data.year ?? false
    readonly property string periodWord: yearly ? "año" : "mes"

    function openRecap() {
        periods = player.stats.recapPeriods()
        // Por defecto, el mes más reciente con escuchas
        const month = periods.find(p => !p.year)
        periodKey = month ? month.key : ""
        load()
        open()
    }
    function load() {
        data = periodKey ? player.stats.recap(periodKey) : ({})
        scroll.ScrollBar.vertical.position = 0
    }
    function minutes(ms) {
        return Math.round((ms || 0) / 60000).toLocaleString(Qt.locale("es_ES"), "f", 0)
    }
    function hours(ms) {
        const m = Math.round((ms || 0) / 60000)
        return m < 60 ? m + " min" : Math.floor(m / 60) + " h " + (m % 60) + " min"
    }
    function times(n) {
        return n === 1 ? "1 vez" : n + " veces"
    }
    // Comparación con el periodo anterior
    readonly property string change: {
        const now = data.ms ?? 0, before = data.previousMs ?? 0
        if (!now)
            return ""
        if (!before)
            return "Es tu primer " + periodWord + " con música en Nómada."
        const pct = Math.round(100 * (now - before) / before)
        if (pct === 0)
            return "Lo mismo que el " + periodWord + " anterior."
        return (pct > 0 ? "+" : "") + pct + " % respecto al " + periodWord + " anterior."
    }

    parent: Overlay.overlay
    anchors.centerIn: parent
    width: Math.min(820, parent ? parent.width - 64 : 820)
    height: parent ? parent.height - 64 : 600
    modal: true
    padding: 0

    background: Rectangle {
        radius: 16
        color: recap.bg
        border.width: 1
        border.color: Qt.rgba(recap.fg.r, recap.fg.g, recap.fg.b, 0.08)
    }

    // Tarjeta de cifra
    component Tile: Rectangle {
        id: tile
        property string label
        property string value
        property string detail
        Layout.fillWidth: true
        Layout.fillHeight: true  // las de una misma fila, igual de altas
        Layout.preferredWidth: 1
        implicitHeight: tileColumn.implicitHeight + 32
        radius: 12
        color: Qt.rgba(recap.fg.r, recap.fg.g, recap.fg.b, 0.04)
        border.width: 1
        border.color: Qt.rgba(recap.fg.r, recap.fg.g, recap.fg.b, 0.08)
        ColumnLayout {
            id: tileColumn
            anchors.left: parent.left
            anchors.right: parent.right
            anchors.verticalCenter: parent.verticalCenter
            anchors.leftMargin: 16
            anchors.rightMargin: 16
            spacing: 4
            Label { text: tile.label; opacity: 0.7; font.pixelSize: 12 }
            Label {
                Layout.fillWidth: true
                text: tile.value
                font.pixelSize: 22
                font.weight: Font.DemiBold
                elide: Text.ElideRight
            }
            Label {
                Layout.fillWidth: true
                visible: text !== ""
                text: tile.detail
                opacity: 0.7
                font.pixelSize: 12
                wrapMode: Text.WordWrap
            }
        }
    }

    ColumnLayout {
        anchors.fill: parent
        spacing: 0

        // ------------------------------------------------------------- cabecera
        RowLayout {
            Layout.fillWidth: true
            Layout.margins: 20
            Layout.leftMargin: 32
            spacing: 12
            Label {
                text: "Tu resumen"
                font.pixelSize: 22
                font.weight: Font.DemiBold
            }
            Item { Layout.fillWidth: true }
            ComboBox {
                id: periodBox
                visible: recap.periods.length > 0
                Layout.preferredWidth: 220
                model: recap.periods
                textRole: "label"
                valueRole: "key"
                currentIndex: recap.periods.findIndex(p => p.key === recap.periodKey)
                focusPolicy: Qt.NoFocus
                onActivated: (i) => { recap.periodKey = recap.periods[i].key; recap.load() }
            }
            IconButton {
                glyph: ""
                tip: "Cerrar"
                onClicked: recap.close()
            }
        }

        ScrollView {
            id: scroll
            Layout.fillWidth: true
            Layout.fillHeight: true
            contentWidth: availableWidth
            clip: true
            visible: (recap.data.plays ?? 0) > 0

            ColumnLayout {
                x: 32
                width: scroll.availableWidth - 64
                spacing: 16

                // ------------------------------------------------------ cifra grande
                ColumnLayout {
                    Layout.fillWidth: true
                    Layout.topMargin: 8
                    spacing: 0
                    Label {
                        text: "En " + (recap.data.label ?? "") + " escuchaste"
                        opacity: 0.7
                        font.pixelSize: 16
                    }
                    Label {
                        text: recap.minutes(recap.data.ms) + " minutos"
                        font.pixelSize: 56
                        font.weight: Font.DemiBold
                    }
                    Label {
                        text: recap.change
                        opacity: 0.7
                    }
                }

                RowLayout {
                    Layout.fillWidth: true
                    spacing: 12
                    Tile { label: "Reproducciones"; value: String(recap.data.plays ?? 0) }
                    Tile { label: "Canciones distintas"; value: String(recap.data.songs ?? 0) }
                    Tile { label: "Artistas"; value: String(recap.data.artists ?? 0) }
                    Tile {
                        label: "Descubrimientos"
                        value: String(recap.data.newSongs ?? 0)
                        detail: "sonaron por primera vez"
                    }
                }

                // ----------------------------------------------- canción del periodo
                Rectangle {
                    id: songCard
                    readonly property var song: (recap.data.topSongs ?? [])[0] ?? null
                    Layout.fillWidth: true
                    visible: song !== null
                    implicitHeight: 172
                    radius: 12
                    color: Qt.rgba(recap.fg.r, recap.fg.g, recap.fg.b, 0.04)
                    border.width: 1
                    border.color: Qt.rgba(recap.fg.r, recap.fg.g, recap.fg.b, 0.08)
                    RowLayout {
                        anchors.fill: parent
                        anchors.margins: 16
                        spacing: 20
                        CoverArt {
                            Layout.preferredWidth: 140
                            Layout.preferredHeight: 140
                            source: songCard.song ? songCard.song.cover : ""
                            radius: 8
                            glyphSize: 40
                            decodeSize: 280
                        }
                        ColumnLayout {
                            Layout.fillWidth: true
                            spacing: 4
                            Label {
                                text: "Tu canción del " + recap.periodWord
                                opacity: 0.7
                                font.pixelSize: 12
                                font.weight: Font.DemiBold
                            }
                            Label {
                                Layout.fillWidth: true
                                text: songCard.song ? songCard.song.title : ""
                                font.pixelSize: 28
                                font.weight: Font.DemiBold
                                elide: Text.ElideRight
                            }
                            Label {
                                Layout.fillWidth: true
                                text: songCard.song ? songCard.song.artist : ""
                                opacity: 0.7
                                elide: Text.ElideRight
                            }
                            Label {
                                text: songCard.song
                                      ? recap.times(songCard.song.plays) + " · "
                                        + recap.hours(songCard.song.ms) : ""
                                opacity: 0.7
                                font.pixelSize: 12
                            }
                            Button {
                                Layout.topMargin: 8
                                text: "Reproducir"
                                highlighted: true
                                visible: songCard.song !== null && songCard.song.row >= 0
                                onClicked: player.playIndex(songCard.song.row)
                            }
                        }
                    }
                }

                // -------------------------------------------------- lo más escuchado
                GridLayout {
                    Layout.fillWidth: true
                    columns: width > 560 ? 2 : 1
                    columnSpacing: 16
                    rowSpacing: 16

                    SettingsCard {
                        title: "Canciones más escuchadas"
                        Layout.alignment: Qt.AlignTop
                        Repeater {
                            model: recap.data.topSongs ?? []
                            RowLayout {
                                id: songRow
                                required property int index
                                required property var modelData
                                Layout.fillWidth: true
                                spacing: 10
                                Label {
                                    Layout.preferredWidth: 16
                                    text: songRow.index + 1
                                    opacity: 0.5
                                    font.pixelSize: 12
                                    horizontalAlignment: Text.AlignRight
                                }
                                CoverArt {
                                    Layout.preferredWidth: 36
                                    Layout.preferredHeight: 36
                                    source: songRow.modelData.cover
                                    radius: 4
                                    glyphSize: 12
                                    decodeSize: 72
                                }
                                ColumnLayout {
                                    Layout.fillWidth: true
                                    spacing: 0
                                    Label {
                                        Layout.fillWidth: true
                                        text: songRow.modelData.title
                                        elide: Text.ElideRight
                                    }
                                    Label {
                                        Layout.fillWidth: true
                                        visible: text !== ""
                                        text: songRow.modelData.artist
                                        elide: Text.ElideRight
                                        opacity: 0.7
                                        font.pixelSize: 12
                                    }
                                }
                                Label {
                                    text: songRow.modelData.plays + "×"
                                    opacity: 0.7
                                    font.pixelSize: 12
                                }
                            }
                        }
                    }

                    SettingsCard {
                        title: "Artistas más escuchados"
                        Layout.alignment: Qt.AlignTop
                        Repeater {
                            model: recap.data.topArtists ?? []
                            RowLayout {
                                id: artistRow
                                required property int index
                                required property var modelData
                                Layout.fillWidth: true
                                Layout.preferredHeight: 36
                                spacing: 10
                                Label {
                                    Layout.preferredWidth: 16
                                    text: artistRow.index + 1
                                    opacity: 0.5
                                    font.pixelSize: 12
                                    horizontalAlignment: Text.AlignRight
                                }
                                Label {
                                    Layout.fillWidth: true
                                    text: artistRow.modelData.name
                                    font.weight: artistRow.index === 0 ? Font.DemiBold : Font.Normal
                                    elide: Text.ElideRight
                                }
                                Label {
                                    text: recap.hours(artistRow.modelData.ms)
                                    opacity: 0.7
                                    font.pixelSize: 12
                                }
                            }
                        }
                        Label {
                            visible: (recap.data.topArtists ?? []).length === 0
                            text: "Tus canciones no tienen la etiqueta de artista."
                            opacity: 0.5
                            font.pixelSize: 12
                        }
                    }
                }

                // ------------------------------------------------------ costumbres
                GridLayout {
                    Layout.fillWidth: true
                    columns: width > 560 ? 2 : 1
                    columnSpacing: 12
                    rowSpacing: 12
                    Tile {
                        label: "Álbum favorito"
                        visible: (recap.data.topAlbum ?? {}).title !== undefined
                        value: (recap.data.topAlbum ?? {}).title ?? ""
                        detail: Util.join([(recap.data.topAlbum ?? {}).artist ?? "",
                                           recap.hours((recap.data.topAlbum ?? {}).ms)])
                    }
                    Tile {
                        label: "Día con más música"
                        value: recap.data.bestDay ?? ""
                        detail: recap.hours(recap.data.bestDayMs)
                    }
                    Tile {
                        label: "Cuándo escuchas más"
                        value: recap.data.moment ? recap.data.moment.charAt(0).toUpperCase() + recap.data.moment.slice(1) : ""
                        detail: (recap.data.momentShare ?? 0) + " % de tus minutos"
                    }
                    Tile {
                        label: "Racha más larga"
                        value: (recap.data.streak ?? 0) === 1 ? "1 día" : (recap.data.streak ?? 0) + " días seguidos"
                        detail: (recap.data.activeDays ?? 0) === 1 ? "Hubo música 1 día"
                              : "Hubo música " + (recap.data.activeDays ?? 0) + " días"
                    }
                }

                // ----------------------------------------------------------- gráfica
                SettingsCard {
                    id: chartCard
                    Layout.bottomMargin: 32
                    title: recap.yearly ? "Minutos por mes" : "Minutos por día"
                    readonly property var bars: recap.data.chart ?? []
                    readonly property int peak: Math.max(1, ...bars.map(b => b.minutes))

                    Row {
                        id: barsRow
                        Layout.fillWidth: true
                        Layout.preferredHeight: 120
                        spacing: 2
                        readonly property real barWidth: (width - spacing * (chartCard.bars.length - 1))
                                                         / Math.max(1, chartCard.bars.length)
                        Repeater {
                            model: chartCard.bars
                            Item {
                                id: bar
                                required property var modelData
                                width: barsRow.barWidth
                                height: barsRow.height
                                HoverHandler { id: barHover }
                                Rectangle {
                                    anchors.bottom: parent.bottom
                                    anchors.horizontalCenter: parent.horizontalCenter
                                    width: Math.min(parent.width, 40)
                                    height: bar.modelData.minutes > 0
                                            ? Math.max(3, bar.height * bar.modelData.minutes / chartCard.peak) : 0
                                    radius: Math.min(3, width / 2)
                                    color: recap.accent
                                    opacity: barHover.hovered ? 1 : 0.85
                                }
                                ToolTip.text: bar.modelData.label + ": " + bar.modelData.minutes + " min"
                                ToolTip.visible: barHover.hovered
                                ToolTip.delay: 0
                            }
                        }
                    }
                }
            }
        }

        EmptyState {
            Layout.alignment: Qt.AlignHCenter
            Layout.fillHeight: true
            visible: (recap.data.plays ?? 0) === 0
            glyph: ""
            text: "Nada que resumir todavía"
            detail: "Escucha música unos días y aquí verás tu resumen de cada mes y de cada año."
        }
    }
}
