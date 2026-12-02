import QtQuick
import QtQuick.Controls
import QtQuick.Layouts
import "util.js" as Util

// Favoritas y playlists del usuario: cuadrícula y, al abrir una, sus canciones.
Item {
    id: view
    property string openKey: ""
    property bool fromGrid: false  // abierta desde la cuadrícula: la flecha de Main vuelve aquí
    readonly property var win: ApplicationWindow.window
    readonly property var info: {
        player.playlists.revision
        return openKey ? player.playlists.info(openKey) : ({})
    }
    readonly property bool favorites: info.special ?? false

    // Si la playlist abierta se elimina, volver a la cuadrícula
    onInfoChanged: if (openKey && info.key === undefined) openKey = ""

    // ------------------------------------------------------------ cuadrícula
    ColumnLayout {
        anchors.fill: parent
        visible: view.openKey === ""
        spacing: 0

        RowLayout {
            Layout.fillWidth: true
            Layout.leftMargin: 28
            Layout.rightMargin: 28
            Layout.bottomMargin: 6
            Label {
                Layout.fillWidth: true
                text: (player.playlists.items.length - 1) === 1 ? "1 playlist"
                    : (player.playlists.items.length - 1) + " playlists"
                opacity: 0.6
            }
            Button {
                text: "Nueva playlist"
                highlighted: true
                focusPolicy: Qt.NoFocus
                onClicked: view.win.openPlaylistDialog("", "")
            }
        }

        GridView {
            id: grid
            Layout.fillWidth: true
            Layout.fillHeight: true
            Layout.leftMargin: 10
            Layout.rightMargin: 10
            clip: true
            model: player.playlists.items
            boundsBehavior: Flickable.StopAtBounds
            ScrollBar.vertical: ScrollBar {}

            readonly property int columns: Math.max(2, Math.floor(width / 190))
            cellWidth: Math.floor(width / columns)
            cellHeight: cellWidth + 50

            delegate: Item {
                id: card
                required property var modelData
                readonly property bool playingThis: player.albumKey === modelData.key
                width: grid.cellWidth
                height: grid.cellHeight

                HoverHandler { id: hover; cursorShape: Qt.PointingHandCursor }
                Rectangle {
                    anchors.fill: parent
                    anchors.margins: 4
                    radius: 8
                    color: hover.hovered && view.win ? view.win.hoverColor : "transparent"
                }
                MouseArea {
                    anchors.fill: parent
                    onClicked: { view.fromGrid = true; view.openKey = card.modelData.key }
                    onDoubleClicked: player.playAlbum(card.modelData.key)
                }

                Column {
                    anchors.fill: parent
                    anchors.margins: 12
                    spacing: 4

                    Item {
                        width: parent.width
                        height: width
                        PlaylistCover {
                            anchors.fill: parent
                            info: card.modelData
                            radius: 6
                            decodeSize: 320
                        }
                        RoundButton {
                            anchors.right: parent.right
                            anchors.bottom: parent.bottom
                            anchors.margins: 8
                            implicitWidth: 44
                            implicitHeight: 44
                            visible: (hover.hovered || card.playingThis) && card.modelData.count > 0
                            highlighted: true
                            focusPolicy: Qt.NoFocus
                            text: card.playingThis && player.playing ? "" : ""
                            font.family: iconFont
                            font.pixelSize: 16
                            onClicked: card.playingThis ? player.togglePlay() : player.playAlbum(card.modelData.key)
                        }
                    }
                    Label {
                        width: parent.width
                        topPadding: 4
                        text: card.modelData.name
                        font.bold: true
                        elide: Text.ElideRight
                    }
                    Label {
                        width: parent.width
                        text: Util.songs(card.modelData.count)
                        opacity: 0.6
                        font.pixelSize: 12
                    }
                }
            }
        }
    }

    // --------------------------------------------------------------- detalle
    ColumnLayout {
        anchors.fill: parent
        visible: view.openKey !== ""
        spacing: 0

        RowLayout {
            Layout.fillWidth: true
            Layout.leftMargin: 28
            Layout.rightMargin: 28
            Layout.bottomMargin: 16
            spacing: 22

            PlaylistCover {
                id: bigCover
                Layout.preferredWidth: 160
                Layout.preferredHeight: 160
                info: view.info
                radius: 8
                decodeSize: 320

                // Clic en la portada: cambiar la imagen (no en Favoritas)
                HoverHandler { id: coverHover; enabled: !view.favorites; cursorShape: Qt.PointingHandCursor }
                TapHandler { enabled: !view.favorites; onTapped: view.win.openPlaylistDialog(view.openKey, "") }
                Rectangle {
                    anchors.fill: parent
                    radius: 8
                    visible: coverHover.hovered
                    color: Qt.rgba(0, 0, 0, 0.5)
                    Column {
                        anchors.centerIn: parent
                        spacing: 4
                        Label {
                            anchors.horizontalCenter: parent.horizontalCenter
                            text: ""  // editar
                            font.family: iconFont
                            font.pixelSize: 28
                            color: "white"
                        }
                        Label {
                            text: "Editar"
                            color: "white"
                        }
                    }
                }
            }

            ColumnLayout {
                Layout.fillWidth: true
                spacing: 4
                Label {
                    text: view.favorites ? "TUS FAVORITAS" : "PLAYLIST"
                    opacity: 0.5
                    font.pixelSize: 11
                    font.bold: true
                }
                Label {
                    Layout.fillWidth: true
                    text: view.info.name ?? ""
                    font.pixelSize: 26
                    font.bold: true
                    wrapMode: Text.WordWrap
                    maximumLineCount: 2
                    elide: Text.ElideRight
                }
                Label {
                    Layout.fillWidth: true
                    text: [Util.songs(view.info.count ?? 0),
                           (view.info.count ?? 0) > 0 ? Util.minutes(view.info.duration ?? 0) : ""]
                          .filter(s => s).join("  ·  ")
                    opacity: 0.7
                }
                RowLayout {
                    Layout.topMargin: 10
                    spacing: 8
                    Button {
                        text: "Reproducir"
                        highlighted: true
                        enabled: (view.info.count ?? 0) > 0
                        onClicked: player.playAlbum(view.openKey)
                    }
                    Button {
                        text: "Aleatorio"
                        enabled: (view.info.count ?? 0) > 1
                        onClicked: player.shuffleAlbum(view.openKey)
                    }
                    Button {
                        text: "Editar"
                        flat: true
                        visible: !view.favorites
                        onClicked: view.win.openPlaylistDialog(view.openKey, "")
                    }
                }
            }
        }

        ListView {
            id: songs
            Layout.fillWidth: true
            Layout.fillHeight: true
            visible: count > 0
            clip: true
            boundsBehavior: Flickable.StopAtBounds
            ScrollBar.vertical: ScrollBar {}
            model: {
                player.playlists.revision
                return view.openKey ? player.playlists.tracks(view.openKey) : []
            }
            delegate: TrackRow {
                required property int index
                required property var modelData
                width: ListView.view.width
                number: index + 1
                title: modelData.title
                artist: modelData.album ? modelData.artist + "  ·  " + modelData.album : modelData.artist
                duration: modelData.duration
                cover: modelData.cover
                path: modelData.path
                playlistRow: modelData.index
                current: modelData.index === player.currentIndex
                // En Favoritas se quita con el corazón; en las demás, desde el menú
                removable: !view.favorites
                removeText: "Quitar de esta playlist"
                movable: !view.favorites
                onActivated: player.playAlbumFrom(view.openKey, modelData.index)
                onRemoveRequested: player.playlists.removeTrack(view.openKey, modelData.path)
                onMoveRequested: (delta) => player.playlists.moveTrack(view.openKey, modelData.path, delta)
            }
        }

        EmptyState {
            Layout.alignment: Qt.AlignHCenter
            Layout.fillHeight: true
            visible: songs.count === 0
            glyph: view.favorites ? "" : ""
            text: view.favorites ? "Todavía no tienes favoritas" : "Esta playlist está vacía"
            detail: view.favorites
                    ? "Pulsa el corazón de una canción para guardarla aquí."
                    : "Clic derecho en una canción (o «⋯») → «Añadir a playlist»."
        }
    }
}
