import QtCore
import QtQuick
import QtQuick.Controls
import QtQuick.Layouts
import QtQuick.Dialogs

// Crear, duplicar, renombrar, exportar, importar, restaurar y eliminar perfiles (Configuración › Perfiles).
// Solo diálogos: la lógica está en profiles.py.
Item {
    id: manager
    readonly property var win: ApplicationWindow.window

    function typeName(kind) {
        return kind === "podcast" ? "Podcast" : "Música"
    }

    function newProfile() {
        editor.start("new", "", "music", {})
    }
    function duplicate(info) {
        editor.start("duplicate", info.name, info.type, profiles.settingsOf(info.id))
    }
    function importProfile() {
        importDialog.open()
    }
    function exportProfile(info) {
        exportDialog.info = info
        // Sugerido: Documentos\<nombre>.json (sin caracteres que Windows no admite)
        exportDialog.selectedFile = exportDialog.currentFolder + "/"
            + (info.name.replace(/[\\/:*?"<>|]/g, "").trim() || "perfil") + ".json"
        exportDialog.open()
    }
    function rename(info) {
        renameDialog.info = info
        renameField.text = info.name
        renameDialog.open()
        renameField.selectAll()
        renameField.forceActiveFocus()
    }
    function restore(info) {
        confirm.ask("restore", info)
    }
    function remove(info) {
        confirm.ask("remove", info)
    }
    function notify(title, text) {
        notice.title = title
        noticeText.text = text
        notice.open()
    }

    component ErrorLabel: Label {
        Layout.fillWidth: true
        color: "#ff6b6b"
        wrapMode: Text.WordWrap
    }

    // ------------------------------------------------- nuevo, duplicado o importado
    Dialog {
        id: editor
        property string mode: "new"  // "new", "duplicate" o "import"
        property string sourceName: ""
        property string kind: "music"
        property var settings: ({})
        property bool failed: false
        readonly property string name: nameField.text.trim()
        readonly property bool taken: name !== "" && profiles.nameTaken(name, "")

        function start(mode, sourceName, kind, settings) {
            editor.mode = mode
            editor.sourceName = sourceName
            editor.kind = kind
            editor.settings = settings
            failed = false
            nameField.text = mode === "duplicate" ? profiles.freeName(sourceName, "copia")
                           : mode === "import" ? profiles.freeName(sourceName, "importado") : ""
            useNow.checked = true
            picker.reset()
            open()
            nameField.forceActiveFocus()
        }

        parent: Overlay.overlay
        anchors.centerIn: parent
        modal: true
        width: 520
        title: mode === "duplicate" ? "Duplicar «" + sourceName + "»"
             : mode === "import" ? "Importar perfil" : "Nuevo perfil"

        ColumnLayout {
            width: parent.width
            spacing: 8

            Label { text: "Nombre"; font.weight: Font.DemiBold }
            TextField {
                id: nameField
                Layout.fillWidth: true
                maximumLength: profiles.nameMax
                placeholderText: "Por ejemplo: Audiolibros, Trabajo, Fiesta…"
                onAccepted: if (createButton.enabled) editor.applied()
            }
            ErrorLabel {
                visible: editor.taken
                text: "Ya hay un perfil con ese nombre."
            }

            Label { Layout.topMargin: 8; text: "Tipo"; font.weight: Font.DemiBold }
            RowLayout {
                visible: editor.mode === "new"
                spacing: 16
                RadioButton {
                    text: "Música"
                    checked: editor.kind === "music"
                    onToggled: editor.kind = "music"
                }
                RadioButton {
                    text: "Podcast"
                    checked: editor.kind === "podcast"
                    onToggled: editor.kind = "podcast"
                }
            }
            Label {
                Layout.fillWidth: true
                text: (editor.mode === "new" ? "" : manager.typeName(editor.kind) + ". ")
                    + (editor.kind === "podcast"
                       ? "Episodios con su progreso, velocidad y saltos de 15 y 30 s; cada uno sigue donde se quedó."
                       : "Canciones, álbumes, letra y fundido entre canciones.")
                    + (editor.mode === "duplicate"
                       ? " Se copian sus ajustes: tema, ecualizador, reproducción, visualizador, letra y secciones."
                       : editor.mode === "import"
                       ? " Del archivo se toman el nombre, el tipo y los ajustes."
                       : " Empieza con los ajustes de su tipo; luego podrás cambiarlos.")
                opacity: 0.7
                font.pixelSize: 12
                wrapMode: Text.WordWrap
            }

            Label { Layout.topMargin: 8; text: "¿Dónde están sus archivos?"; font.weight: Font.DemiBold }
            ProfileLocationPicker {
                id: picker
                Layout.fillWidth: true
                profileName: editor.name || "el perfil nuevo"
                onFolderPicked: editor.failed = false
            }
            CheckBox {
                id: useNow
                text: "Usar este perfil ahora"
            }
            ErrorLabel {
                visible: editor.failed
                text: "No se puede leer esa carpeta. Elige otra."
            }
        }

        footer: DialogButtonBox {
            Button {
                id: createButton
                text: editor.mode === "import" ? "Importar" : "Crear"
                highlighted: true
                enabled: editor.name !== "" && !editor.taken && picker.ready
                DialogButtonBox.buttonRole: DialogButtonBox.ApplyRole  // no cierra: puede fallar
            }
            Button {
                text: "Cancelar"
                DialogButtonBox.buttonRole: DialogButtonBox.RejectRole
            }
        }
        onApplied: {
            const id = profiles.createProfile(name, kind, settings, picker.folderArg)
            if (id === "") {
                failed = true
                return
            }
            close()
            if (useNow.checked)
                profiles.switchTo(id)
        }
    }

    // ------------------------------------------------------------- renombrar
    Dialog {
        id: renameDialog
        property var info: ({ id: "", name: "" })
        readonly property string name: renameField.text.trim()
        readonly property bool taken: name !== "" && profiles.nameTaken(name, info.id)

        parent: Overlay.overlay
        anchors.centerIn: parent
        modal: true
        width: 420
        title: "Renombrar «" + info.name + "»"

        ColumnLayout {
            width: parent.width
            spacing: 8
            TextField {
                id: renameField
                Layout.fillWidth: true
                maximumLength: profiles.nameMax
                onAccepted: if (renameButton.enabled) renameDialog.accept()
            }
            ErrorLabel {
                visible: renameDialog.taken
                text: "Ya hay un perfil con ese nombre."
            }
        }
        footer: DialogButtonBox {
            Button {
                id: renameButton
                text: "Renombrar"
                highlighted: true
                enabled: renameDialog.name !== "" && !renameDialog.taken
                DialogButtonBox.buttonRole: DialogButtonBox.AcceptRole
            }
            Button {
                text: "Cancelar"
                DialogButtonBox.buttonRole: DialogButtonBox.RejectRole
            }
        }
        onAccepted: profiles.rename(info.id, name)
    }

    // ---------------------------------------------------- restaurar o eliminar
    Dialog {
        id: confirm
        property string action: "restore"
        property var info: ({ id: "", name: "", type: "music", builtin: true })

        function ask(action, info) {
            confirm.action = action
            confirm.info = info
            open()
        }

        parent: Overlay.overlay
        anchors.centerIn: parent
        modal: true
        width: 460
        title: (action === "remove" ? "¿Eliminar «" : "¿Restaurar «") + info.name + "»?"

        Label {
            width: parent.width
            wrapMode: Text.WordWrap
            text: confirm.action === "remove"
                ? "Se borran sus ajustes, su lista de " + (confirm.info.type === "podcast" ? "episodios" : "canciones")
                  + ", su cola, sus playlists y sus estadísticas. Los archivos no se borran, y las favoritas, "
                  + "que son comunes, se conservan."
                  + (confirm.info.id === profiles.active ? "\n\nAhora está en uso: se cambiará a «Normal»." : "")
                : (confirm.info.builtin
                   ? "Vuelve a los valores de fábrica"
                   : "Vuelve a los valores de un perfil nuevo de tipo " + manager.typeName(confirm.info.type))
                  + ": tema, ecualizador, reproducción, visualizador, letra y secciones."
                  + (confirm.info.builtin ? " El nombre vuelve a ser el de fábrica." : " El nombre no cambia.")
                  + " La biblioteca y las carpetas no cambian."
        }
        footer: DialogButtonBox {
            Button {
                text: confirm.action === "remove" ? "Eliminar" : "Restaurar"
                highlighted: true
                DialogButtonBox.buttonRole: DialogButtonBox.AcceptRole
            }
            Button {
                text: "Cancelar"
                DialogButtonBox.buttonRole: DialogButtonBox.RejectRole
            }
        }
        onAccepted: confirm.action === "remove" ? profiles.remove(info.id) : profiles.restore(info.id)
    }

    // ---------------------------------------------------- exportar e importar
    FileDialog {
        id: exportDialog
        property var info: ({ id: "", name: "" })
        title: "Exportar «" + info.name + "»"
        fileMode: FileDialog.SaveFile
        defaultSuffix: "json"
        nameFilters: ["Perfil de Nómada (*.json)"]
        currentFolder: StandardPaths.writableLocation(StandardPaths.DocumentsLocation)
        onAccepted: {
            if (profiles.exportProfile(info.id, selectedFile.toString()))
                manager.notify("Perfil exportado",
                               "«" + info.name + "» se guardó con su tipo y sus ajustes. No incluye carpetas ni "
                               + "listas: al importarlo se elige dónde están sus archivos.")
            else
                manager.notify("No se pudo exportar", "No se puede escribir en esa ubicación. Elige otra.")
        }
    }
    FileDialog {
        id: importDialog
        title: "Importar perfil"
        fileMode: FileDialog.OpenFile
        nameFilters: ["Perfil de Nómada (*.json)", "Todos los archivos (*)"]
        currentFolder: StandardPaths.writableLocation(StandardPaths.DocumentsLocation)
        onAccepted: {
            const data = profiles.readProfileFile(selectedFile.toString())
            if (data.error)
                manager.notify("No se pudo importar", data.error)
            else
                editor.start("import", data.name, data.type, data.settings)
        }
    }

    Dialog {
        id: notice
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
}
