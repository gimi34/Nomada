import QtQuick
import QtQuick.Controls
import QtQuick.Effects
import QtQuick.Layouts

// Información técnica de una canción: la que suena (Ctrl+I, la insignia de calidad) o cualquiera desde
// su menú. Si es la que suena, añade «Salida»: qué le pasa a la señal hasta llegar al dispositivo.
Dialog {
    id: dialog
    title: "Información de la canción"
    modal: true
    anchors.centerIn: Overlay.overlay
    width: Math.min(540, Overlay.overlay ? Overlay.overlay.width - 48 : 540)
    height: Math.min(implicitHeight, Overlay.overlay ? Overlay.overlay.height - 48 : implicitHeight)
    standardButtons: Dialog.Close

    // "" = la que suena, y la sigue si cambia de canción con la ventana abierta
    property string path: ""
    property var picked: ({})

    function openFor(p) {
        path = p
        picked = p !== "" ? player.trackInfo(p) : ({})
        open()
    }

    readonly property bool followsPlayer: path === ""
    readonly property bool isCurrent: followsPlayer || path === player.currentPath
    // La que suena, al día (p. ej., si termina de analizarse con la ventana abierta)
    readonly property var info: isCurrent ? player.audioInfo : picked
    readonly property string songTitle: followsPlayer ? player.title : (picked.title ?? "")
    readonly property string cover: followsPlayer ? player.coverSource : (picked.cover ?? "")
    property OutputInfo output: OutputInfo { active: dialog.visible && dialog.isCurrent }
    readonly property color accent: ApplicationWindow.window ? ApplicationWindow.window.accent : "orange"

    // Fondo modal: el resto de la ventana desenfocado y oscurecido
    Overlay.modal: Item {
        ShaderEffectSource {
            id: snapshot
            anchors.fill: parent
            sourceItem: ApplicationWindow.window ? ApplicationWindow.window.contentItem : null
            visible: false
        }
        // El contenido no incluye el fondo de la ventana: sin esto se vería la versión nítida debajo
        Rectangle {
            anchors.fill: parent
            color: ApplicationWindow.window ? ApplicationWindow.window.palette.window : "black"
        }
        MultiEffect {
            anchors.fill: parent
            source: snapshot
            blurEnabled: true
            blur: 1.0
            blurMax: 48
        }
        Rectangle {
            anchors.fill: parent
            color: Qt.rgba(0, 0, 0, 0.35)
        }
    }

    // Etiqueta | valor (seleccionable para copiarlo)
    component InfoGrid: GridLayout {
        id: grid
        property var rows: []
        Layout.fillWidth: true
        columns: 2
        columnSpacing: 18
        rowSpacing: 7

        Repeater {
            model: grid.rows
            delegate: Label {
                required property int index
                required property var modelData
                text: modelData.label
                opacity: 0.7
                Layout.minimumWidth: 150  // las dos secciones, alineadas
                Layout.alignment: Qt.AlignTop
                Layout.row: index
                Layout.column: 0
            }
        }
        Repeater {
            model: grid.rows
            delegate: TextEdit {
                required property int index
                required property var modelData
                text: modelData.value
                readOnly: true
                selectByMouse: true
                // Una ruta no tiene espacios: se corta donde haga falta
                wrapMode: modelData.label === "Ubicación" ? TextEdit.WrapAnywhere : TextEdit.Wrap
                color: dialog.palette.windowText
                selectionColor: dialog.accent
                selectedTextColor: "#111111"
                font: dialog.font
                Layout.fillWidth: true
                Layout.row: index
                Layout.column: 1
            }
        }
    }

    ScrollView {
        id: scroll
        anchors.fill: parent
        contentWidth: availableWidth
        // Explícito: deducido del hijo se queda corto y la ventana cortaba «Salida»
        contentHeight: content.implicitHeight
        implicitHeight: content.implicitHeight
        clip: true

        ColumnLayout {
            id: content
            width: scroll.availableWidth
            spacing: 12

            RowLayout {
                spacing: 12
                CoverArt {
                    Layout.preferredWidth: 72
                    Layout.preferredHeight: 72
                    source: dialog.cover
                    radius: 8
                    glyphSize: 26
                    decodeSize: 144
                }
                ColumnLayout {
                    Layout.fillWidth: true
                    spacing: 4
                    Label {
                        Layout.fillWidth: true
                        text: dialog.songTitle
                        font.pixelSize: 16
                        font.weight: Font.DemiBold
                        elide: Text.ElideRight
                    }
                    // La insignia lee la canción que suena: para otra, solo su texto
                    QualityBadge {
                        visible: dialog.isCurrent && (player.audioInfo.badge ?? "") !== ""
                        interactive: false
                    }
                    Label {
                        Layout.fillWidth: true
                        elide: Text.ElideRight
                        visible: !dialog.isCurrent && text !== ""
                        text: [dialog.info.tag ?? "", dialog.info.badge ?? ""].filter(s => s !== "").join("  ·  ")
                        opacity: 0.8
                    }
                }
            }

            GroupLabel { text: "Archivo" }
            InfoGrid { rows: dialog.info.rows ?? [] }

            GroupLabel {
                visible: dialog.output.rows.length > 0
                text: "Salida"
            }
            InfoGrid {
                visible: dialog.output.rows.length > 0
                rows: dialog.output.rows
            }
            Label {
                Layout.fillWidth: true
                visible: dialog.output.rows.length > 0
                text: "Bit-perfect significa que el dispositivo recibe exactamente las muestras del archivo. "
                      + "Por ahora Nómada siempre convierte la señal antes de entregarla al sistema."
                opacity: 0.5
                font.pixelSize: 11
                wrapMode: Text.WordWrap
            }

            Button {
                text: "Abrir carpeta"
                visible: (dialog.info.folder ?? "") !== ""
                onClicked: Qt.openUrlExternally("file:///" + dialog.info.folder.replace(/\\/g, "/"))
            }
        }
    }
}
