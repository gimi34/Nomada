import QtQuick
import QtQuick.Controls
import QtQuick.Layouts
import QtQuick.Dialogs

// ¿Dónde están los archivos de un perfil? Las carpetas del perfil actual u otra carpeta.
// Los archivos nunca se mueven, copian ni borran.
ColumnLayout {
    id: picker
    property string profileName: ""
    property bool keep: true
    property url chosenFolder: ""

    readonly property string chosenPath: chosenFolder.toString() === "" ? ""
        : decodeURIComponent(chosenFolder.toString().replace(/^file:\/{3}/, "")).replace(/\//g, "\\")
    readonly property bool ready: keep || chosenPath !== ""
    // Lo que esperan profiles.switchWithLocation y profiles.createProfile: "" = la ubicación actual
    readonly property string folderArg: keep ? "" : chosenFolder.toString()
    signal folderPicked()

    function reset() {
        keep = true
        chosenFolder = ""
    }

    spacing: 8

    component Note: Label {
        Layout.fillWidth: true
        Layout.leftMargin: 32
        opacity: 0.6
        font.pixelSize: 12
        wrapMode: Text.WrapAnywhere
    }

    RadioButton {
        text: "Conservar la ubicación actual"
        checked: picker.keep
        onToggled: picker.keep = true
    }
    Note {
        text: player.library.folders.length > 0 ? player.library.folders.join("\n")
            : "El perfil actual no tiene carpetas: «" + picker.profileName + "» empezará vacío."
    }
    RadioButton {
        Layout.topMargin: 6
        text: "Seleccionar otra carpeta"
        checked: !picker.keep
        onToggled: picker.keep = false
    }
    RowLayout {
        Layout.fillWidth: true
        Layout.leftMargin: 32
        spacing: 10
        Label {
            Layout.fillWidth: true
            text: picker.chosenPath !== "" ? picker.chosenPath : "Ninguna carpeta elegida"
            opacity: picker.chosenPath !== "" ? 1 : 0.6
            elide: Text.ElideMiddle
        }
        Button {
            text: "Examinar…"
            onClicked: folderDialog.open()
        }
    }
    Label {
        Layout.fillWidth: true
        Layout.topMargin: 6
        text: "Los archivos no se mueven, ni se copian, ni se borran. Podrás cambiar las carpetas del perfil "
            + "en Configuración › Biblioteca."
        opacity: 0.55
        font.pixelSize: 11
        wrapMode: Text.WordWrap
    }

    FolderDialog {
        id: folderDialog
        title: "Carpeta de «" + picker.profileName + "»"
        onAccepted: {
            picker.chosenFolder = selectedFolder
            picker.keep = false
            picker.folderPicked()
        }
    }
}
