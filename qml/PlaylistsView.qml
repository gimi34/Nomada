import QtCore
import QtQuick
import QtQuick.Controls
import QtQuick.Layouts
import QtQuick.Dialogs
import "util.js" as Util

// Favoritas, las automáticas y las playlists del usuario: cuadrícula y, al abrir una, sus canciones.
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
    readonly property bool smart: info.smart ?? false  // automática: se arma sola, no se edita
    // Portada en vinilo o CD: fundas o cajas en la cuadrícula; abierta, su contraportada (si tiene canciones)
    readonly property bool discStyle: appSettings.coverStyle !== "square"
    readonly property bool backView: discStyle && (info.count ?? 0) > 0
    // Lo impreso en el disco: su imagen, o la portada de su primera canción
    function discImage(i) { return i.image || ((i.covers ?? [])[0] ?? "") }

    // Si la playlist abierta se elimina, volver a la cuadrícula
    onInfoChanged: if (openKey && info.key === undefined) openKey = ""
    // Una automática se abre con lo último (si es la que suena, se rehízo y se ve como la oye)
    onOpenKeyChanged: {
        if (openKey.startsWith("smart:"))
            player.playlists.refreshSmart(openKey)
        if (openKey)
            Qt.callLater(() => { if (backLoader.item) backLoader.item.open() })  // la portada se da la vuelta
    }

    // ------------------------------------------------------------------ M3U
    function exportOpen() {
        const name = (info.name ?? "playlist").replace(/[\\/:*?"<>|]/g, "_")
        exportDialog.selectedFile = StandardPaths.writableLocation(StandardPaths.MusicLocation) + "/" + name + ".m3u8"
        exportDialog.open()
    }
    FileDialog {
        id: importDialog
        title: "Importar playlist"
        nameFilters: ["Playlists (*.m3u *.m3u8)", "Todos los archivos (*)"]
        currentFolder: StandardPaths.writableLocation(StandardPaths.MusicLocation)
        onAccepted: {
            const r = player.playlists.importM3u(selectedFile.toString())
            if (r.error) {
                notice.show("No se pudo importar", r.error)
                return
            }
            view.fromGrid = true
            view.openKey = r.key
            notice.show("Playlist importada",
                        "«" + r.name + "»: " + Util.songs(r.added) + "."
                        + (r.missing > 0 ? " " + (r.missing === 1 ? "1 no se encontró" : r.missing + " no se encontraron")
                                           + " en el equipo (se movieron, se borraron o son de internet)." : ""))
        }
    }
    FileDialog {
        id: exportDialog
        title: "Exportar playlist"
        fileMode: FileDialog.SaveFile
        defaultSuffix: "m3u8"
        nameFilters: ["Playlist M3U8 (*.m3u8)", "Playlist M3U (*.m3u)"]
        onAccepted: {
            const n = player.playlists.exportM3u(view.openKey, selectedFile.toString())
            if (n < 0)
                notice.show("No se pudo exportar", "No se pudo escribir el archivo. Prueba en otra carpeta.")
            else
                notice.show("Playlist exportada", Util.songs(n) + " en " + decodeURIComponent(
                                selectedFile.toString().replace(/^file:\/{3}/, "")) + ".")
        }
    }
    Dialog {
        id: notice
        function show(title, text) {
            notice.title = title
            noticeText.text = text
            open()
        }
        parent: Overlay.overlay
        anchors.centerIn: parent
        modal: true
        width: 420
        standardButtons: Dialog.Ok
        Label {
            id: noticeText
            width: parent.width
            wrapMode: Text.WordWrap
        }
    }

    // ------------------------------------------------------------ cuadrícula
    ColumnLayout {
        anchors.fill: parent
        visible: view.openKey === ""
        spacing: 0

        RowLayout {
            Layout.fillWidth: true
            Layout.leftMargin: 28
            Layout.rightMargin: 28
            Layout.bottomMargin: 8
            Label {
                Layout.fillWidth: true
                text: player.playlists.userPlaylists.length === 1 ? "1 playlist"
                    : player.playlists.userPlaylists.length + " playlists"
                opacity: 0.7
            }
            Button {
                text: "Importar…"
                flat: true
                focusPolicy: Qt.NoFocus
                onClicked: importDialog.open()
                ToolTip.text: "Crear una playlist desde un archivo M3U o M3U8"
                ToolTip.visible: hovered
                ToolTip.delay: 600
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
            Layout.leftMargin: 12
            Layout.rightMargin: 12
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
                        // Cuadrada, o la funda (la caja) con el disco asomando, como los álbumes
                        AlbumSleeve {
                            id: tile
                            size: view.discStyle ? parent.width * 0.8 : parent.width
                            y: (parent.height - size) / 2
                            out: hover.hovered ? 0.55 : 0.36
                            source: view.discImage(card.modelData)
                            spinning: card.playingThis && player.playing
                            cover: Component {
                                PlaylistCover {
                                    info: card.modelData
                                    radius: view.discStyle ? 2 : 8
                                    decodeSize: 320
                                }
                            }
                        }
                        RoundButton {
                            x: tile.x + tile.size - width - 8
                            y: tile.y + tile.size - height - 8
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
                        font.weight: Font.DemiBold
                        elide: Text.ElideRight
                    }
                    Label {
                        width: parent.width
                        text: Util.songs(card.modelData.count) + (card.modelData.smart ? "  ·  Automática" : "")
                        opacity: 0.7
                        font.pixelSize: 12
                        elide: Text.ElideRight
                    }
                }
            }
        }
    }

    // ---------------------------------------------------- detalle: contraportada
    ColumnLayout {
        anchors.fill: parent
        visible: view.openKey !== "" && view.backView
        spacing: 0

        RowLayout {
            Layout.fillWidth: true
            Layout.leftMargin: 28
            Layout.rightMargin: 28
            spacing: 8
            Item { Layout.fillWidth: true }
            Button {
                text: "Reproducir"
                highlighted: true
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
                visible: !view.favorites && !view.smart
                onClicked: view.win.openPlaylistDialog(view.openKey, "")
            }
            Button {
                text: "Exportar…"
                flat: true
                onClicked: view.exportOpen()
                ToolTip.text: "Guardar como archivo M3U8, para usarla en otros reproductores"
                ToolTip.visible: hovered
                ToolTip.delay: 600
            }
        }

        Loader {
            id: backLoader
            Layout.fillWidth: true
            Layout.fillHeight: true
            Layout.margins: 28
            Layout.topMargin: 12
            active: view.backView && view.openKey !== ""
            sourceComponent: BackCover {
                readonly property bool playingThis: player.albumKey === view.openKey
                source: view.discImage(view.info)
                cover: Component {
                    PlaylistCover {
                        info: view.info
                        radius: 2
                        decodeSize: 600
                    }
                }
                kicker: view.favorites ? "Tus favoritas" : view.smart ? "Playlist automática" : "Playlist"
                title: view.info.name ?? ""
                note: view.smart ? (view.info.description ?? "") : ""
                details: Util.join([Util.songs(view.info.count ?? 0), Util.minutes(view.info.duration ?? 0)])
                tracks: {
                    player.playlists.revision
                    return view.openKey ? player.playlists.tracks(view.openKey) : []
                }
                spinning: playingThis && player.playing
                // En Favoritas se quita con el corazón; en las del usuario, desde el menú; las automáticas no
                removable: !view.favorites && !view.smart
                movable: !view.favorites && !view.smart
                removeText: "Quitar de esta playlist"
                onTrackActivated: (track) => player.playAlbumFrom(view.openKey, track.index)
                onTrackRemoveRequested: (track) => player.playlists.removeTrack(view.openKey, track.path)
                onTrackMoveRequested: (track, delta) => player.playlists.moveTrack(view.openKey, track.path, delta)
                onDiscClicked: playingThis ? player.togglePlay() : player.playAlbum(view.openKey)
                Component.onCompleted: open()
            }
        }
    }

    // --------------------------------------------------------------- detalle
    ColumnLayout {
        anchors.fill: parent
        visible: view.openKey !== "" && !view.backView
        spacing: 0

        RowLayout {
            Layout.fillWidth: true
            Layout.leftMargin: 28
            Layout.rightMargin: 28
            Layout.bottomMargin: 16
            spacing: 24

            PlaylistCover {
                id: bigCover
                Layout.preferredWidth: 160
                Layout.preferredHeight: 160
                info: view.info
                radius: 8
                decodeSize: 320

                // Clic en la portada: cambiar la imagen (no en Favoritas ni en las automáticas)
                HoverHandler { id: coverHover; enabled: !view.favorites && !view.smart; cursorShape: Qt.PointingHandCursor }
                TapHandler { enabled: !view.favorites && !view.smart; onTapped: view.win.openPlaylistDialog(view.openKey, "") }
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
                    text: view.favorites ? "Tus favoritas" : view.smart ? "Playlist automática" : "Playlist"
                    opacity: 0.5
                    font.pixelSize: 12
                    font.weight: Font.DemiBold
                }
                Label {
                    Layout.fillWidth: true
                    text: view.info.name ?? ""
                    font.pixelSize: 28
                    font.weight: Font.DemiBold
                    wrapMode: Text.WordWrap
                    maximumLineCount: 2
                    elide: Text.ElideRight
                }
                Label {
                    Layout.fillWidth: true
                    visible: view.smart
                    text: (view.info.description ?? "") + " Se actualiza sola mientras escuchas."
                    opacity: 0.7
                    font.pixelSize: 12
                    wrapMode: Text.WordWrap
                }
                Label {
                    Layout.fillWidth: true
                    text: [Util.songs(view.info.count ?? 0),
                           (view.info.count ?? 0) > 0 ? Util.minutes(view.info.duration ?? 0) : ""]
                          .filter(s => s).join("  ·  ")
                    opacity: 0.7
                }
                RowLayout {
                    Layout.topMargin: 12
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
                        visible: !view.favorites && !view.smart
                        onClicked: view.win.openPlaylistDialog(view.openKey, "")
                    }
                    Button {
                        text: "Exportar…"
                        flat: true
                        enabled: (view.info.count ?? 0) > 0
                        onClicked: view.exportOpen()
                        ToolTip.text: "Guardar como archivo M3U8, para usarla en otros reproductores"
                        ToolTip.visible: hovered
                        ToolTip.delay: 600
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
                artist: Util.join([modelData.artist, modelData.album])
                duration: modelData.duration
                cover: modelData.cover
                path: modelData.path
                playlistRow: modelData.index
                current: modelData.index === player.currentIndex
                // En Favoritas se quita con el corazón; en las del usuario, desde el menú; las automáticas
                // no se tocan
                removable: !view.favorites && !view.smart
                removeText: "Quitar de esta playlist"
                movable: !view.favorites && !view.smart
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
            text: view.favorites ? "Todavía no tienes favoritas"
                : view.smart ? "Nada por ahora" : "Esta playlist está vacía"
            detail: view.favorites
                    ? "Pulsa el corazón de una canción para guardarla aquí."
                    : view.smart ? (view.info.description ?? "")
                    : "Clic derecho en una canción (o «⋯») → «Añadir a playlist»."
        }
    }
}
