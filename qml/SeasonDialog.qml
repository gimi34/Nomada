import QtQuick
import QtQuick.Controls
import QtQuick.Layouts

// «Mover a temporada…» (perfil Podcast): Nómada recuerda la temporada; el archivo no cambia.
Dialog {
    id: dialog
    property var paths: []
    property string label: ""          // el episodio, o «N episodios»
    readonly property int assigned: paths.length > 0 ? player.seasons.assigned(paths[0]) : 0

    // Propone la asignada, la que dice el nombre del archivo o la 1
    function ask(paths, label) {
        dialog.paths = paths
        dialog.label = label
        const first = paths.length > 0 ? paths[0] : ""
        number.value = player.seasons.assigned(first) || player.seasons.detected(first) || 1
        open()
    }

    parent: Overlay.overlay
    anchors.centerIn: parent
    modal: true
    width: 440
    title: "Mover a temporada"

    ColumnLayout {
        width: parent.width
        spacing: 8

        Label {
            Layout.fillWidth: true
            text: dialog.label
            font.weight: Font.DemiBold
            elide: Text.ElideRight
        }
        RowLayout {
            spacing: 12
            Label { text: "Temporada" }
            SpinBox {
                id: number
                from: 1
                to: 999
                editable: true
            }
        }
        Label {
            Layout.fillWidth: true
            text: "Nómada lo recuerda; el archivo no se cambia ni se mueve. Esto manda sobre la carpeta y el nombre."
            opacity: 0.7
            font.pixelSize: 12
            wrapMode: Text.WordWrap
        }
    }

    footer: DialogButtonBox {
        Button {
            text: "Mover"
            highlighted: true
            DialogButtonBox.buttonRole: DialogButtonBox.AcceptRole
        }
        Button {
            // Vuelve a lo que digan la carpeta o el nombre
            visible: dialog.assigned > 0
            text: "Quitar asignación"
            DialogButtonBox.buttonRole: DialogButtonBox.ResetRole
        }
        Button {
            text: "Cancelar"
            DialogButtonBox.buttonRole: DialogButtonBox.RejectRole
        }
    }
    onAccepted: player.seasons.assign(paths, number.value)
    onReset: {
        player.seasons.assign(paths, 0)
        close()
    }
}
