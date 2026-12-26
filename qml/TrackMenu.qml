import QtQml
import QtQuick
import QtQuick.Controls

// Menú de una canción (clic derecho o «⋯»). Hay uno solo en la ventana: `openFor(fila)` lo muestra
// para esa TrackRow, que recibe las acciones (activated, removeRequested, moveRequested).
Menu {
    id: root  // no «menu»: dentro de un MenuItem, «menu» es su propia propiedad (el menú que lo contiene)
    width: 270
    property var target: null
    property var appWindow: null  // la ventana (ApplicationWindow.window no llega dentro de un popup)
    readonly property string path: target ? target.path : ""
    readonly property int row: target ? target.playlistRow : -1
    readonly property bool favorite: {
        player.favorites.revision
        return path !== "" && player.favorites.isFavorite(path)
    }
    // Episodios (perfil Podcast)
    readonly property bool podcast: profiles.activeType === "podcast"
    readonly property bool listened: {
        player.episodes.revision
        return path !== "" && player.episodes.listened(path)
    }

    function openFor(item) {
        target = item
        popup()
    }
    onClosed: Qt.callLater(() => { if (!visible) target = null })

    // Las entradas ocultas no deben dejar hueco
    component Entry: MenuItem {
        height: visible ? implicitHeight : 0
    }

    Entry {
        text: "Reproducir"
        onTriggered: root.target.activated()
    }
    Entry {
        text: "Reproducir a continuación"
        enabled: root.row >= 0
        onTriggered: player.upNext.playNext(root.row)
    }
    Entry {
        text: "Añadir a la cola"
        enabled: root.row >= 0
        onTriggered: player.upNext.add(root.row)
    }
    Entry {
        text: root.listened ? "Marcar como no escuchado" : "Marcar como escuchado"
        visible: root.podcast && root.path !== ""
        onTriggered: player.episodes.setListened(root.path, !root.listened)
    }
    Entry {
        text: "Mover a temporada…"
        visible: root.podcast && root.path !== ""
        onTriggered: root.appWindow.openSeasonDialog([root.path], root.target.title)
    }
    MenuSeparator {}
    Entry {
        text: root.favorite ? "Quitar de favoritas" : "Añadir a favoritas"
        enabled: root.path !== ""
        onTriggered: player.favorites.toggle(root.path)
    }
    Menu {
        id: addMenu
        title: "Añadir a playlist"
        enabled: root.path !== ""
        width: 240

        MenuItem {
            text: "Nueva playlist…"
            onTriggered: root.appWindow.openPlaylistDialog("", root.path)
        }
        MenuSeparator {}
        Instantiator {
            model: player.playlists.userPlaylists
            delegate: MenuItem {
                required property var modelData
                text: modelData.name
                // Ya está en esa playlist: se ve, pero no se puede repetir
                enabled: {
                    player.playlists.revision
                    return !player.playlists.contains(modelData.key, root.path)
                }
                onTriggered: player.playlists.addTrack(modelData.key, root.path)
            }
            onObjectAdded: (index, object) => addMenu.insertItem(index + 2, object)
            onObjectRemoved: (index, object) => addMenu.removeItem(object)
        }
    }
    Entry {
        text: "Información"
        enabled: root.path !== ""
        onTriggered: root.appWindow.openTrackInfo(root.path)
    }
    MenuSeparator {
        visible: root.target !== null && (root.target.movable || root.target.removable)
        height: visible ? implicitHeight : 0
    }
    Entry {
        text: "Subir"
        visible: root.target !== null && root.target.movable
        onTriggered: root.target.moveRequested(-1)
    }
    Entry {
        text: "Bajar"
        visible: root.target !== null && root.target.movable
        onTriggered: root.target.moveRequested(1)
    }
    Entry {
        text: root.target ? root.target.removeText : ""
        visible: root.target !== null && root.target.removable
        onTriggered: root.target.removeRequested()
    }
}
