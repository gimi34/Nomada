import QtQuick
import QtQuick.Controls
import QtQuick.Layouts
import "util.js" as Util

// Cuadrícula de álbumes y, al abrir uno, su lista de canciones.
Item {
    id: view
    signal addFolderRequested()

    property string openKey: ""
    readonly property var info: {
        player.albums.revision
        return openKey ? player.albums.info(openKey) : ({})
    }
    readonly property var win: ApplicationWindow.window
    readonly property bool unsortedOpen: openKey === "unsorted"
    // Perfil Podcast: temporadas en vez de álbumes
    readonly property bool podcast: player.albums.podcast
    // Portada en vinilo o CD: la cuadrícula con fundas o cajas; el álbum abierto, su contraportada (no en
    // Podcast, que necesita el progreso de cada episodio, ni en «Sin clasificar», que no es un disco)
    readonly property bool discStyle: appSettings.coverStyle !== "square"
    readonly property bool backView: discStyle && !podcast && !unsortedOpen

    // Episodios de una temporada sin terminar, y el siguiente (para «vas en…»)
    function pending(key) {
        player.episodes.revision
        return player.albums.tracks(key).filter(t => !player.episodes.listened(t.path))
    }

    // «Sin clasificar» al final de la cuadrícula, si el perfil lo muestra
    Binding { target: player.albums; property: "showUnsorted"; value: appSettings.showUnsorted }
    // Temporadas (Podcast): por carpeta o por lo que dice el nombre del archivo
    Binding { target: player.albums; property: "seasonsBy"; value: appSettings.seasonsBy }

    // Si el álbum abierto desaparece (se quitaron sus canciones o se cambió de perfil), volver a la
    // cuadrícula. Después, no dentro del cambio: `info` depende de `openKey` (bucle de bindings).
    // Al abrir un álbum: la portada se da la vuelta, o el disco sale de su funda
    onOpenKeyChanged: if (openKey) Qt.callLater(() => backView ? (backLoader.item && backLoader.item.open()) : sleeve.open())
    onInfoChanged: if (openKey && info.key === undefined) Qt.callLater(() => { if (view.info.key === undefined) view.openKey = "" })

    // ------------------------------------------------------------ cuadrícula
    GridView {
        id: grid
        anchors.fill: parent
        anchors.leftMargin: 12
        anchors.rightMargin: 12
        visible: view.openKey === ""
        clip: true
        model: albumSearch  // filtrado por el buscador
        boundsBehavior: Flickable.StopAtBounds
        ScrollBar.vertical: ScrollBar {}

        readonly property int columns: Math.max(2, Math.floor(width / 190))
        cellWidth: Math.floor(width / columns)
        cellHeight: cellWidth + 50

        delegate: Item {
            id: card
            required property var model
            readonly property bool playingThis: player.albumKey === model.key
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
                onClicked: view.openKey = card.model.key
                onDoubleClicked: view.podcast ? player.continueAlbum(card.model.key) : player.playAlbum(card.model.key)
            }

            Column {
                anchors.fill: parent
                anchors.margins: 12
                spacing: 4

                Item {
                    width: parent.width
                    height: width

                    // Cuadrada, o la funda (la caja) con el disco asomando: sale un poco más al pasar
                    // el ratón y gira si el álbum está sonando
                    AlbumSleeve {
                        id: tile
                        size: view.discStyle ? parent.width * 0.8 : parent.width
                        y: (parent.height - size) / 2
                        out: hover.hovered ? 0.55 : 0.36
                        source: card.model.cover
                        spinning: card.playingThis && player.playing
                    }
                    RoundButton {
                        x: tile.x + tile.size - width - 8
                        y: tile.y + tile.size - height - 8
                        implicitWidth: 44
                        implicitHeight: 44
                        visible: hover.hovered || card.playingThis
                        highlighted: true
                        focusPolicy: Qt.NoFocus
                        text: card.playingThis && player.playing ? "" : ""
                        font.family: iconFont
                        font.pixelSize: 16
                        onClicked: card.playingThis ? player.togglePlay()
                                 : view.podcast ? player.continueAlbum(card.model.key) : player.playAlbum(card.model.key)
                    }
                }
                Label {
                    width: parent.width
                    topPadding: 4
                    text: card.model.title
                    font.weight: Font.DemiBold
                    elide: Text.ElideRight
                }
                Label {
                    width: parent.width
                    text: {
                        if (view.podcast) {
                            const left = view.pending(card.model.key)
                            return Util.join([Util.episodes(card.model.count),
                                              left.length === 0 ? "Escuchada"
                                              : left.length === card.model.count ? "Sin empezar"
                                              : "Vas en " + (left[0].trackNo > 0 ? "el EP." + left[0].trackNo
                                                                                 : "«" + left[0].title + "»")])
                        }
                        return card.model.key === "unsorted" ? Util.songs(card.model.count) + " sin álbum"
                             : Util.join([card.model.artist, card.model.year])
                    }
                    elide: Text.ElideRight
                    opacity: 0.7
                    font.pixelSize: 12
                }
            }
        }
    }

    EmptyState {
        anchors.centerIn: parent
        visible: player.playlist.count === 0 && view.openKey === ""
        logo: true
        glyph: ""
        text: view.podcast ? "Todavía no hay temporadas" : "Todavía no hay álbumes"
        detail: view.podcast
            ? (appSettings.seasonsBy === "folder" ? "Cada carpeta con episodios es una temporada."
               : "Los episodios se agrupan por su subcarpeta o por lo que diga su nombre («T3», «Temporada 3»).")
            : "Las canciones se agrupan por su etiqueta de álbum. Las que no la tienen quedan en «Sin clasificar»."
        actionText: "Agregar carpeta…"
        onAction: view.addFolderRequested()
    }

    EmptyState {
        anchors.centerIn: parent
        visible: player.playlist.count > 0 && grid.count === 0 && view.openKey === ""
        glyph: ""
        text: (view.podcast ? "No hay temporadas" : "No hay álbumes") + " que coincidan con «"
            + albumSearch.filterText + "»"
        detail: view.podcast ? "Se busca en el nombre de la temporada y en los títulos de sus episodios."
            : "Se busca en el nombre del álbum, el artista y los títulos de sus canciones."
    }

    // ---------------------------------------------------- detalle: contraportada
    ColumnLayout {
        anchors.fill: parent
        visible: view.openKey !== "" && view.backView
        spacing: 0

        RowLayout {
            Layout.fillWidth: true
            Layout.leftMargin: 16
            Layout.rightMargin: 28
            spacing: 8
            IconButton {
                glyph: "\uE72B"
                tip: "Volver a álbumes"
                onClicked: view.openKey = ""
            }
            Item { Layout.fillWidth: true }
            Button {
                text: "Reproducir"
                highlighted: true
                onClicked: player.playAlbum(view.openKey)
            }
            Button {
                text: "Aleatorio"
                onClicked: player.shuffleAlbum(view.openKey)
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
                source: view.info.cover ?? ""
                kicker: "Álbum"
                title: view.info.title ?? ""
                artist: view.info.artist ?? ""
                details: Util.join([view.info.year, Util.songs(view.info.count ?? 0), Util.minutes(view.info.duration ?? 0)])
                tracks: {
                    player.albums.revision
                    return view.openKey ? player.albums.tracks(view.openKey) : []
                }
                spinning: playingThis && player.playing
                onTrackActivated: (track) => player.playAlbumFrom(view.openKey, track.index)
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

        IconButton {
            Layout.leftMargin: 16
            glyph: ""
            tip: view.podcast ? "Volver a temporadas" : "Volver a álbumes"
            onClicked: view.openKey = ""
        }

        RowLayout {
            Layout.fillWidth: true
            Layout.leftMargin: 28
            Layout.rightMargin: 28
            Layout.bottomMargin: 16
            spacing: 24

            // Cuadrada, o el disco que sale de su funda o de su caja (Configuración → Apariencia)
            AlbumSleeve {
                id: sleeve
                Layout.preferredWidth: implicitWidth
                Layout.preferredHeight: 160
                source: view.info.cover ?? ""
                spinning: player.playing && player.albumKey === view.openKey && view.openKey !== ""
            }

            ColumnLayout {
                Layout.fillWidth: true
                spacing: 4
                Label {
                    text: view.podcast ? (view.unsortedOpen ? "Episodios" : "Temporada") : view.unsortedOpen ? "Lista" : "Álbum"
                    opacity: 0.5
                    font.pixelSize: 12
                    font.weight: Font.DemiBold
                }
                Label {
                    Layout.fillWidth: true
                    text: view.info.title ?? ""
                    font.pixelSize: 28
                    font.weight: Font.DemiBold
                    wrapMode: Text.WordWrap
                    maximumLineCount: 2
                    elide: Text.ElideRight
                }
                Label {
                    Layout.fillWidth: true
                    text: Util.join([view.info.artist, view.info.year,
                                     (view.podcast ? Util.episodes : Util.songs)(view.info.count ?? 0),
                                     Util.minutes(view.info.duration ?? 0)])
                    opacity: 0.7
                    elide: Text.ElideRight
                }
                Label {
                    Layout.fillWidth: true
                    visible: view.unsortedOpen
                    text: view.podcast
                        ? "Episodios sin subcarpeta ni temporada en el nombre. Usa «Mover a temporada…» en su menú, "
                          + "o asígnalos todos a la vez."
                        : "Canciones sin etiqueta de álbum. Sin título, se muestran con el nombre del archivo."
                    opacity: 0.5
                    font.pixelSize: 12
                    wrapMode: Text.WordWrap
                }
                RowLayout {
                    Layout.topMargin: 12
                    spacing: 8
                    Button {
                        // Temporada: el primer episodio sin terminar, donde se quedó
                        text: view.podcast ? "Continuar" : "Reproducir"
                        highlighted: true
                        onClicked: view.podcast ? player.continueAlbum(view.openKey) : player.playAlbum(view.openKey)
                    }
                    Button {
                        text: view.podcast ? "Desde el primero" : "Aleatorio"
                        onClicked: view.podcast ? player.playAlbum(view.openKey) : player.shuffleAlbum(view.openKey)
                    }
                    Button {
                        visible: view.podcast
                        text: view.unsortedOpen ? "Asignar todos a temporada…" : "Mover todos a temporada…"
                        onClicked: view.win.openSeasonDialog(player.albums.tracks(view.openKey).map(t => t.path),
                                                             Util.episodes(view.info.count ?? 0) + " de «"
                                                             + (view.info.title ?? "") + "»")
                    }
                }
            }
        }

        ListView {
            Layout.fillWidth: true
            Layout.fillHeight: true
            clip: true
            boundsBehavior: Flickable.StopAtBounds
            ScrollBar.vertical: ScrollBar {}
            model: {
                player.albums.revision
                return view.openKey ? player.albums.tracks(view.openKey) : []
            }
            delegate: TrackRow {
                required property int index
                required property var modelData
                width: ListView.view.width
                number: modelData.trackNo > 0 ? modelData.trackNo : index + 1
                title: modelData.title
                artist: modelData.artist
                duration: modelData.duration
                path: modelData.path
                playlistRow: modelData.index
                showCover: false
                current: modelData.index === player.currentIndex
                // Episodios: por dónde va cada uno
                progress: {
                    if (!view.podcast)
                        return 0
                    player.episodes.revision
                    return current && player.duration > 0 ? player.position / player.duration
                                                           : player.episodes.progress(modelData.path)
                }
                listened: {
                    player.episodes.revision
                    return view.podcast && player.episodes.listened(modelData.path)
                }
                onActivated: player.playAlbumFrom(view.openKey, modelData.index)
            }
        }
    }
}
