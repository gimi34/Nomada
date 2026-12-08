import QtQuick
import QtQuick.Controls
import QtQuick.Layouts

// Primera vez que se usa un perfil: ¿con las carpetas del perfil actual o con otra?
// Los archivos nunca se mueven, copian ni borran.
Dialog {
    id: dialog
    property string profileId: ""
    property bool failed: false

    readonly property var info: profiles.items.find(p => p.id === profileId) ?? ({ name: "" })

    function ask(id) {
        profileId = id
        failed = false
        picker.reset()
        open()
    }

    parent: Overlay.overlay
    anchors.centerIn: parent
    modal: true
    width: 500
    title: "Ubicación de «" + info.name + "»"

    ColumnLayout {
        width: parent.width
        spacing: 8

        Label {
            Layout.fillWidth: true
            Layout.bottomMargin: 4
            text: "Es la primera vez que usas este perfil. ¿Dónde están sus archivos?"
            wrapMode: Text.WordWrap
        }
        ProfileLocationPicker {
            id: picker
            Layout.fillWidth: true
            profileName: dialog.info.name
            onFolderPicked: dialog.failed = false
        }
        Label {
            Layout.fillWidth: true
            visible: dialog.failed
            text: "No se puede leer esa carpeta. Elige otra."
            color: "#ff6b6b"
            wrapMode: Text.WordWrap
        }
    }

    footer: DialogButtonBox {
        Button {
            text: "Cambiar a «" + dialog.info.name + "»"
            highlighted: true
            enabled: picker.ready
            DialogButtonBox.buttonRole: DialogButtonBox.ApplyRole  // no cierra: puede fallar
        }
        Button {
            text: "Cancelar"
            DialogButtonBox.buttonRole: DialogButtonBox.RejectRole
        }
    }
    onApplied: {
        if (profiles.switchWithLocation(profileId, picker.folderArg))
            close()
        else
            failed = true
    }
}
