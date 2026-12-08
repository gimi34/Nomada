import QtQuick
import QtQuick.Controls

// Todas las canciones de la lista (filtradas por el buscador).
Item {
    id: view
    signal addFolderRequested()
    signal songChosen()  // elegida con el buscador escrito: Main lo limpia
    readonly property bool podcast: profiles.activeType === "podcast"

    function folderOf(path) {
        return path.replace(/[\\/][^\\/]*$/, "")
    }

    ListView {
        id: list
        anchors.fill: parent
        clip: true
        model: songSearch
        boundsBehavior: Flickable.StopAtBounds
        ScrollBar.vertical: ScrollBar {}

        delegate: TrackRow {
            required property var model
            // model.row = posición en la lista completa, aunque haya un filtro
            width: list.width
            number: model.row + 1
            title: model.title
            // Episodio: el programa (si la etiqueta lo dice) y la carpeta donde está el archivo
            artist: view.podcast ? (model.artist ? model.artist + "  ·  " : "") + view.folderOf(model.path)
                                 : model.artist
            subtitleElide: view.podcast ? Text.ElideMiddle : Text.ElideRight
            progress: {
                if (!view.podcast)
                    return 0
                if (current)  // el que suena: al momento, sin esperar a que se guarde
                    return player.duration > 0 ? player.position / player.duration : 0
                player.episodes.revision
                return player.episodes.progress(model.path)
            }
            listened: {
                player.episodes.revision
                return view.podcast && player.episodes.listened(model.path)
            }
            duration: model.duration
            cover: model.cover
            path: model.path
            playlistRow: model.row
            current: model.row === player.currentIndex
            removable: true
            onActivated: view.choose(model.row)
            onRemoveRequested: player.removeAt(model.row)
        }
    }

    EmptyState {
        anchors.centerIn: parent
        visible: player.playlist.count === 0
        logo: true
        text: view.podcast ? "Arrastra episodios o carpetas aquí" : "Arrastra canciones o carpetas aquí"
        actionText: "Agregar carpeta…"
        onAction: view.addFolderRequested()
    }

    EmptyState {
        anchors.centerIn: parent
        visible: player.playlist.count > 0 && list.count === 0
        glyph:""
        text: "No hay " + (view.podcast ? "episodios" : "canciones") + " que coincidan con «" + songSearch.filterText + "»"
        detail: "Prueba con otra palabra: se busca en el título, el artista y el álbum."
    }

    function choose(row) {
        player.playIndex(row)
        if (songSearch.filterText !== "")
            // Después de este evento: limpiar el filtro destruye la fila que lo emitió
            Qt.callLater(() => { view.songChosen(); view.showCurrent(ListView.Center) })
    }

    function showCurrent(mode) {
        const row = player.currentIndex >= 0 ? songSearch.proxyRow(player.currentIndex) : -1
        if (row >= 0)
            list.positionViewAtIndex(row, mode)
    }

    Connections {
        target: player
        function onTrackChanged() { view.showCurrent(ListView.Contain) }
    }

    // Al abrir la app, mostrar la canción que quedó seleccionada
    Component.onCompleted: Qt.callLater(() => view.showCurrent(ListView.Center))
}
