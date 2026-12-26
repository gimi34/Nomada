import QtQuick
import QtQuick.Controls
import QtQuick.Layouts

// Busca un modelo de audífonos en los perfiles de AutoEQ incluidos (autoeq.py) y aplica su corrección.
Dialog {
    id: dialog
    signal picked(string name)

    title: "Buscar mis audífonos"
    parent: Overlay.overlay
    anchors.centerIn: parent
    width: Math.min(520, parent ? parent.width - 48 : 520)
    height: Math.min(620, parent ? parent.height - 48 : 620)
    modal: true
    standardButtons: Dialog.Close

    property int available: 0
    property var found: ({ items: [], total: 0 })
    onAboutToShow: {
        available = player.parametric.headphonesCount()
        field.forceActiveFocus()
        field.selectAll()
    }

    function pick(id) {
        const name = player.parametric.applyHeadphones(id)
        close()
        if (name !== "")
            picked(name)
    }

    ColumnLayout {
        anchors.fill: parent
        spacing: 10

        SearchField {
            id: field
            Layout.fillWidth: true
            placeholderText: "Marca o modelo, p. ej. HD 600"
            onTextChanged: {
                dialog.found = player.parametric.searchHeadphones(text)
                list.currentIndex = -1
                list.positionViewAtBeginning()
            }
            Keys.onDownPressed: if (list.count > 0) { list.currentIndex = 0; list.forceActiveFocus() }
            Accessible.name: "Buscar audífonos"
        }
        ListView {
            id: list
            Layout.fillWidth: true
            Layout.fillHeight: true
            clip: true
            model: dialog.found.items
            currentIndex: -1
            ScrollBar.vertical: ScrollBar {}
            Keys.onReturnPressed: if (currentIndex >= 0) dialog.pick(dialog.found.items[currentIndex].id)
            delegate: ItemDelegate {
                id: row
                required property int index
                required property var modelData
                readonly property string detail: ["Medición de " + modelData.source, modelData.rig, modelData.form]
                    .filter(s => s !== "").join(" · ")
                width: list.width
                highlighted: ListView.isCurrentItem
                contentItem: RowLayout {
                    spacing: 12
                    ColumnLayout {
                        Layout.fillWidth: true
                        spacing: 2
                        Label { Layout.fillWidth: true; text: row.modelData.name; elide: Text.ElideRight }
                        Label {
                            Layout.fillWidth: true
                            text: row.detail
                            opacity: 0.6
                            font.pixelSize: 12
                            elide: Text.ElideRight
                        }
                    }
                    Label {
                        visible: row.modelData.recommended
                        text: "Recomendada"
                        font.pixelSize: 12
                        color: ApplicationWindow.window ? ApplicationWindow.window.accent : "orange"
                    }
                }
                onClicked: dialog.pick(modelData.id)
                Accessible.name: modelData.name + ". " + detail + (modelData.recommended ? ". Recomendada" : "")
            }
            Label {
                anchors.centerIn: parent
                width: parent.width - 48
                visible: list.count === 0
                horizontalAlignment: Text.AlignHCenter
                wrapMode: Text.WordWrap
                opacity: 0.6
                text: field.text.trim() === "" ? "Escribe el modelo de tus audífonos. Al elegirlo, Nómada corrige su "
                                                 + "respuesta para acercarla a un sonido equilibrado."
                                               : "No hay ningún modelo con ese nombre. Prueba solo con el número o la marca."
            }
        }
        Label {
            Layout.fillWidth: true
            wrapMode: Text.WordWrap
            opacity: 0.5
            font.pixelSize: 11
            text: (dialog.found.total > list.count ? "Se muestran " + list.count + " de " + dialog.found.total
                                                     + ": escribe algo más. " : "")
                  + dialog.available + " mediciones del proyecto AutoEQ, de Jaakko Pasanen (licencia MIT). Incluidas en "
                  + "Nómada: no se consulta internet."
        }
    }
}
