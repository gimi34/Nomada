import QtCore
import QtQuick
import QtQuick.Controls
import QtQuick.Dialogs
import QtQuick.Layouts

// Ecualizador paramétrico (player.parametric): curva resultante, filtros, presets y archivos de AutoEQ.
SettingsCard {
    id: card
    title: "Ecualizador paramétrico"
    subtitle: "Filtros con su frecuencia, ganancia y ancho (Q: cuanto más alto, más estrecho). Se puede usar a la "
            + "vez que el de 24 bandas. Puede corregir tus audífonos: trae las mediciones de miles de modelos."

    readonly property var peq: player.parametric
    readonly property var bands: peq.bands
    readonly property color accent: win ? win.accent : "orange"
    readonly property bool full: peq.count >= peq.maxBands
    readonly property var kinds: [
        { code: "PK", name: "Campana" }, { code: "LS", name: "Graves" }, { code: "HS", name: "Agudos" },
        { code: "HP", name: "Corta graves" }, { code: "LP", name: "Corta agudos" },
        { code: "NO", name: "Muesca" }, { code: "BP", name: "Paso banda" }]

    function number(v, decimals) {
        return String(Number(v.toFixed(decimals))).replace("-", "−").replace(".", ",")
    }
    function notify(text) {
        notice.text = text
        noticeTimer.restart()
    }

    // --------------------------------------------------------------- controles
    RowLayout {
        Layout.fillWidth: true
        spacing: 8

        Switch {
            text: card.peq.enabled ? "Activado" : "Desactivado"
            checked: card.peq.enabled
            focusPolicy: Qt.NoFocus
            onToggled: card.peq.enabled = checked
            Accessible.name: "Ecualizador paramétrico"
        }
        Item { Layout.fillWidth: true }
        ComboBox {
            Layout.fillWidth: true
            Layout.maximumWidth: 260
            Layout.minimumWidth: 120
            enabled: count > 0
            model: card.peq.presets
            currentIndex: card.peq.presets.indexOf(card.peq.preset)
            displayText: count > 0 ? card.peq.preset : "Sin presets"
            focusPolicy: Qt.NoFocus
            onActivated: card.peq.applyPreset(currentText)
            Accessible.name: "Preset"
        }
        IconButton {
            glyph: "\uE712"
            tip: "Presets y archivos"
            onClicked: menu.popup(this, 0, height)

            Menu {
                id: menu
                width: 280
                MenuItem { text: "Buscar mis audífonos…"; onTriggered: headphones.open() }
                MenuItem { text: "Importar archivo…"; onTriggered: importDialog.open() }
                MenuItem { text: "Exportar archivo…"; enabled: card.peq.count > 0; onTriggered: exportDialog.open() }
                MenuSeparator {}
                MenuItem { text: "Guardar como preset…"; enabled: card.peq.count > 0; onTriggered: nameDialog.open() }
                MenuItem {
                    text: "Eliminar este preset"
                    enabled: card.peq.presets.indexOf(card.peq.preset) >= 0
                    onTriggered: card.peq.removePreset(card.peq.preset)
                }
                MenuSeparator {}
                MenuItem { text: "Quitar todos los filtros"; enabled: card.peq.count > 0; onTriggered: card.peq.clear() }
            }
        }
    }

    // ------------------------------------------------------------------- curva
    ResponseCurve {
        Layout.fillWidth: true
        values: card.peq.curve
        fg: card.fg
        accent: card.accent
    }
    Label {
        Layout.fillWidth: true
        text: "Lo que hacen juntos los dos ecualizadores activados, con sus preamplificadores."
        opacity: 0.5
        font.pixelSize: 11
        wrapMode: Text.WordWrap
    }

    // ----------------------------------------------------------------- filtros
    // Número que se escribe (con coma o punto), o se cambia con ↑ ↓ o la rueda mientras se edita
    component NumberField: TextField {
        id: field
        property real value
        property int decimals: 1
        property var stepped: (v, dir) => v + dir  // siguiente valor con ↑ (1) o ↓ (-1)
        property string name
        signal edited(real value)

        function commit() {
            const v = Number(text.replace("−", "-").replace(",", "."))
            if (text.trim() !== "" && !isNaN(v) && Math.abs(v - value) > 1e-6)
                edited(v)
            text = Qt.binding(() => card.number(value, decimals))
        }
        function nudge(dir) {
            edited(stepped(value, dir))
            text = Qt.binding(() => card.number(value, decimals))
        }

        implicitWidth: 72
        horizontalAlignment: Text.AlignRight
        text: card.number(value, decimals)
        selectByMouse: true
        onActiveFocusChanged: if (activeFocus) selectAll()
        onEditingFinished: commit()
        Keys.onUpPressed: nudge(1)
        Keys.onDownPressed: nudge(-1)
        WheelHandler {
            enabled: field.activeFocus
            onWheel: event => field.nudge(event.angleDelta.y > 0 ? 1 : -1)
        }
        Accessible.name: name
    }
    component Head: Label {
        font.pixelSize: 11
        opacity: 0.6
        horizontalAlignment: Text.AlignRight
    }

    ColumnLayout {
        id: list
        Layout.fillWidth: true
        spacing: 6
        opacity: card.peq.enabled ? 1 : 0.45
        readonly property bool wide: width > 620  // con sitio, la ganancia también tiene control deslizante
        Behavior on opacity { NumberAnimation { duration: 150 } }

        RowLayout {
            Layout.fillWidth: true
            spacing: 8
            Label { text: "Preamplificador" }
            Slider {
                Layout.fillWidth: true
                from: -24
                to: 12
                value: card.peq.preamp
                focusPolicy: Qt.NoFocus
                onMoved: card.peq.preamp = Math.round(value * 10) / 10
                TapHandler { onDoubleTapped: Qt.callLater(() => card.peq.preamp = 0) }
                Accessible.name: "Preamplificador del ecualizador paramétrico"
            }
            Label {
                Layout.preferredWidth: 60
                horizontalAlignment: Text.AlignRight
                text: card.number(card.peq.preamp, 1) + " dB"
                opacity: 0.7
            }
            Button {
                text: "Ajustar"
                flat: true
                focusPolicy: Qt.NoFocus
                enabled: card.peq.count > 0
                onClicked: card.peq.autoPreamp()
                ToolTip.text: "Bajarlo lo justo para que los realces no hagan saturar"
                ToolTip.visible: hovered
                ToolTip.delay: 600
            }
        }

        RowLayout {
            visible: card.peq.count > 0
            Layout.fillWidth: true
            spacing: 8
            Head { Layout.preferredWidth: 28 + 8 + 124; horizontalAlignment: Text.AlignLeft; text: "Filtro" }
            Head { Layout.preferredWidth: 72; text: "Hz" }
            Item { Layout.fillWidth: true }
            Head { Layout.preferredWidth: 64; text: "dB" }
            Head { Layout.preferredWidth: 56; text: "Q" }
            Item { Layout.preferredWidth: 28 }
        }
        Repeater {
            model: card.peq.count
            RowLayout {
                id: row
                required property int index
                readonly property var band: card.bands[index]
                    ?? ({ type: "PK", enabled: false, freq: 1000, gain: 0, q: 1 })  // al quitar la última
                readonly property bool hasGain: ["PK", "LS", "HS"].indexOf(band.type) >= 0
                readonly property string label: "Filtro " + (index + 1)
                function set(key, value) { card.peq.setBand(index, key, value) }
                Layout.fillWidth: true
                spacing: 8

                CheckBox {
                    Layout.preferredWidth: 28
                    checked: row.band.enabled
                    focusPolicy: Qt.NoFocus
                    onToggled: row.set("enabled", checked)
                    Accessible.name: row.label
                }
                ComboBox {
                    Layout.preferredWidth: 124
                    model: card.kinds
                    textRole: "name"
                    valueRole: "code"
                    currentIndex: card.kinds.findIndex(k => k.code === row.band.type)
                    focusPolicy: Qt.NoFocus
                    onActivated: row.set("type", currentValue)
                    Accessible.name: row.label + ": tipo"
                }
                NumberField {
                    Layout.preferredWidth: 72
                    value: row.band.freq
                    decimals: value < 100 ? 1 : 0
                    stepped: (v, dir) => v * Math.pow(2, dir / 12)
                    name: row.label + ": frecuencia en Hz"
                    onEdited: v => row.set("freq", v)
                }
                Slider {
                    Layout.fillWidth: true
                    visible: list.wide
                    enabled: row.hasGain
                    opacity: enabled ? 1 : 0
                    from: -20
                    to: 20
                    value: row.band.gain
                    focusPolicy: Qt.NoFocus
                    onMoved: row.set("gain", Math.round(value * 10) / 10)
                    TapHandler { onDoubleTapped: Qt.callLater(row.set, "gain", 0) }
                    Accessible.name: row.label + ": ganancia"
                }
                Item { Layout.fillWidth: true; visible: !list.wide }
                NumberField {
                    Layout.preferredWidth: 64
                    enabled: row.hasGain
                    opacity: enabled ? 1 : 0
                    value: row.band.gain
                    stepped: (v, dir) => v + dir * 0.5
                    name: row.label + ": ganancia en dB"
                    onEdited: v => row.set("gain", v)
                }
                NumberField {
                    Layout.preferredWidth: 56
                    value: row.band.q
                    decimals: 2
                    stepped: (v, dir) => v * Math.pow(1.1, dir)
                    name: row.label + ": Q"
                    onEdited: v => row.set("q", v)
                }
                IconButton {
                    Layout.preferredWidth: 28
                    glyph: "\uE711"
                    size: 12
                    tip: "Quitar"
                    Accessible.name: "Quitar " + row.label
                    onClicked: card.peq.removeBand(row.index)
                }
            }
        }
        RowLayout {
            spacing: 8
            Button {
                visible: card.peq.count === 0  // con filtros, está en el menú
                text: "Buscar mis audífonos…"
                highlighted: true
                focusPolicy: Qt.NoFocus
                onClicked: headphones.open()
            }
            Button {
                text: card.full ? "Máximo de " + card.peq.maxBands + " filtros" : "Añadir filtro"
                enabled: !card.full
                focusPolicy: Qt.NoFocus
                onClicked: card.peq.addBand()
            }
        }
    }
    Label {
        id: notice
        Layout.fillWidth: true
        visible: text !== ""
        wrapMode: Text.WordWrap
        color: card.accent
        Accessible.role: Accessible.AlertMessage
        Timer { id: noticeTimer; interval: 10000; onTriggered: notice.text = "" }
    }

    // ----------------------------------------------------------------- diálogos
    HeadphonesDialog {
        id: headphones
        onPicked: name => card.notify("Se activó la corrección para «" + name + "» y quedó guardada como preset.")
    }
    FileDialog {
        id: importDialog
        title: "Importar filtros"
        nameFilters: ["Equalizer APO, AutoEQ o REW (*.txt)", "Todos los archivos (*)"]
        onAccepted: {
            const r = card.peq.importFile(selectedFile.toString())
            card.notify(r.error ? r.error : "Se importó «" + r.name + "» y quedó guardado como preset."
                + (r.skipped > 0 ? " Filtros que no se pudieron usar: " + r.skipped + "; la curva puede no ser la misma." : ""))
        }
    }
    FileDialog {
        id: exportDialog
        title: "Exportar filtros"
        fileMode: FileDialog.SaveFile
        defaultSuffix: "txt"
        nameFilters: ["Equalizer APO (*.txt)"]
        currentFolder: StandardPaths.writableLocation(StandardPaths.DocumentsLocation)
        onAccepted: card.notify(card.peq.exportFile(selectedFile.toString())
                                ? "Filtros exportados." : "No se pudo escribir el archivo. Prueba en otra carpeta.")
    }
    Dialog {
        id: nameDialog
        title: "Guardar como preset"
        parent: Overlay.overlay
        anchors.centerIn: parent
        width: 360
        modal: true
        standardButtons: Dialog.Save | Dialog.Cancel
        readonly property bool exists: card.peq.presets.indexOf(nameField.text.trim()) >= 0
        onAboutToShow: {
            nameField.text = card.peq.presets.indexOf(card.peq.preset) >= 0 ? card.peq.preset : ""
            nameField.forceActiveFocus()
        }
        onAccepted: if (!card.peq.savePreset(nameField.text)) card.notify("Escribe un nombre para el preset.")
        ColumnLayout {
            anchors.fill: parent
            TextField {
                id: nameField
                Layout.fillWidth: true
                placeholderText: "Mis audífonos"
                maximumLength: 100
                onAccepted: nameDialog.accept()
            }
            Label {
                Layout.fillWidth: true
                text: nameDialog.exists ? "Ya existe: se reemplazará." : " "
                opacity: 0.6
                font.pixelSize: 12
            }
        }
    }
}
