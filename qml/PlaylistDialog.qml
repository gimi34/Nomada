import QtQuick
import QtQuick.Controls
import QtQuick.Layouts
import QtQuick.Dialogs

// Crear o editar una playlist: nombre e imagen propia. `key` vacío = nueva.
Dialog {
    id: dialog
    property string key: ""
    property string pendingPath: ""   // canción que se añade al crearla («Nueva playlist…» desde una canción)
    property var pendingPaths: []     // varias (guardar la cola como playlist)
    property string chosenImage: ""   // URL elegida y aún no guardada; "-" = quitar la imagen
    signal created(string key)

    readonly property bool editing: key !== ""
    readonly property var info: {
        player.playlists.revision
        return editing ? player.playlists.info(key) : ({})
    }

    parent: Overlay.overlay
    anchors.centerIn: parent
    modal: true
    width: 460
    title: editing ? "Editar playlist" : "Nueva playlist"

    onAboutToShow: {
        chosenImage = ""
        nameField.text = editing ? (info.name ?? "") : ""
        nameField.forceActiveFocus()
        nameField.selectAll()
    }

    onAccepted: {
        let k = key
        if (editing)
            player.playlists.rename(k, nameField.text)
        else
            k = player.playlists.create(nameField.text)
        if (chosenImage === "-")
            player.playlists.clearImage(k)
        else if (chosenImage !== "")
            player.playlists.setImage(k, chosenImage)
        if (pendingPath !== "")
            player.playlists.addTrack(k, pendingPath)
        if (pendingPaths.length > 0)
            player.playlists.addTracks(k, pendingPaths)
        if (!editing)
            created(k)
    }

    RowLayout {
        width: parent.width
        spacing: 16

        PlaylistCover {
            Layout.preferredWidth: 140
            Layout.preferredHeight: 140
            Layout.alignment: Qt.AlignTop
            info: dialog.chosenImage === "-" ? Object.assign({}, dialog.info, { image: "" }) : dialog.info
            override: dialog.chosenImage !== "-" ? dialog.chosenImage : ""
            radius: 8
        }

        ColumnLayout {
            Layout.fillWidth: true
            Layout.alignment: Qt.AlignTop
            spacing: 8

            Label { text: "Nombre" }
            TextField {
                id: nameField
                Layout.fillWidth: true
                placeholderText: "Mi playlist"
                onAccepted: dialog.accept()
            }
            Button {
                Layout.topMargin: 8
                text: "Elegir imagen…"
                onClicked: imageDialog.open()
            }
            Button {
                text: "Quitar imagen"
                flat: true
                visible: dialog.chosenImage !== "-" && (dialog.chosenImage !== "" || (dialog.info.image ?? "") !== "")
                onClicked: dialog.chosenImage = dialog.editing && (dialog.info.image ?? "") !== "" ? "-" : ""
            }
            Label {
                Layout.fillWidth: true
                text: "Sin imagen, la portada es un mosaico con las carátulas de sus canciones."
                opacity: 0.5
                font.pixelSize: 11
                wrapMode: Text.WordWrap
            }
            Button {
                Layout.topMargin: 8
                text: "Eliminar playlist…"
                flat: true
                visible: dialog.editing
                onClicked: confirmDelete.open()
            }
        }
    }

    footer: DialogButtonBox {
        Button {
            text: "Guardar"
            highlighted: true
            DialogButtonBox.buttonRole: DialogButtonBox.AcceptRole
        }
        Button {
            text: "Cancelar"
            DialogButtonBox.buttonRole: DialogButtonBox.RejectRole
        }
    }

    FileDialog {
        id: imageDialog
        title: "Elegir imagen de la playlist"
        nameFilters: ["Imágenes (*.jpg *.jpeg *.png *.webp *.bmp *.gif)", "Todos los archivos (*)"]
        onAccepted: dialog.chosenImage = selectedFile.toString()
    }

    Dialog {
        id: confirmDelete
        parent: Overlay.overlay
        anchors.centerIn: parent
        modal: true
        title: "¿Eliminar «" + (dialog.info.name ?? "") + "»?"
        standardButtons: Dialog.Ok | Dialog.Cancel
        Label { text: "Se borra la playlist. Las canciones siguen en tu biblioteca." }
        onAccepted: {
            player.playlists.remove(dialog.key)
            dialog.reject()
        }
    }
}
