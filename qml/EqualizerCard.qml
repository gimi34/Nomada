import QtQuick
import QtQuick.Controls
import QtQuick.Layouts

// Ecualizador gráfico de 24 bandas (player.equalizer) con preamplificación y presets.
SettingsCard {
    id: card
    title: "Ecualizador"
    subtitle: "24 bandas de 20 Hz a 20 kHz, ±12 dB. Doble clic en un control lo devuelve a 0 dB. "
            + "Si subes muchas bandas, baja el preamplificador para que no sature."

    readonly property var eq: player.equalizer

    function formatDb(v) {
        const text = Math.abs(v).toFixed(v % 1 !== 0 ? 1 : 0)
        return v > 0 ? "+" + text : v < 0 ? "−" + text : "0"
    }

    // --------------------------------------------------------------- controles
    RowLayout {
        Layout.fillWidth: true
        spacing: 12

        Switch {
            text: card.eq.enabled ? "Activado" : "Desactivado"
            checked: card.eq.enabled
            focusPolicy: Qt.NoFocus
            onToggled: card.eq.enabled = checked
        }
        Item { Layout.fillWidth: true }
        ComboBox {
            id: presetBox
            Layout.fillWidth: true
            Layout.maximumWidth: 220
            Layout.minimumWidth: 120
            model: card.eq.presets
            currentIndex: card.eq.presets.indexOf(card.eq.preset)
            displayText: card.eq.preset
            focusPolicy: Qt.NoFocus
            onActivated: card.eq.applyPreset(currentText)
        }
        Button {
            text: "Restablecer"
            flat: true
            focusPolicy: Qt.NoFocus
            onClicked: card.eq.reset()
        }
    }

    // ---------------------------------------------------------------- bandas
    component BandSlider: ColumnLayout {
        id: band
        property string label
        property real gain
        property bool strong: false
        // Columna estrecha (ventana pequeña): los textos solo en bandas alternas
        property bool showText: true
        signal moved(real value)
        signal reset()

        Layout.fillWidth: true
        Layout.preferredWidth: 26
        Layout.minimumWidth: 16  // 25 columnas caben en la ventana mínima (860 px)
        spacing: 4

        Label {
            Layout.fillWidth: true
            Layout.preferredWidth: 1  // el ancho lo decide la columna, no el texto
            Layout.minimumWidth: 0
            horizontalAlignment: Text.AlignHCenter
            text: band.showText ? card.formatDb(band.gain) : ""
            font.pixelSize: 10
            font.bold: band.strong
            opacity: band.gain !== 0 ? 0.9 : 0.45
        }
        Slider {
            id: slider
            Layout.fillWidth: true
            Layout.preferredHeight: 170
            implicitWidth: 16
            orientation: Qt.Vertical
            from: -12
            to: 12
            value: band.gain
            focusPolicy: Qt.NoFocus
            onMoved: band.moved(value)
            Accessible.name: band.label === "Pre" ? "Preamplificador" : "Banda de " + band.label + " Hz"
            TapHandler { onDoubleTapped: Qt.callLater(band.reset) }
        }
        Label {
            Layout.fillWidth: true
            Layout.preferredWidth: 1  // el ancho lo decide la columna, no el texto
            Layout.minimumWidth: 0
            horizontalAlignment: Text.AlignHCenter
            text: band.showText ? band.label : ""
            font.pixelSize: 10
            font.bold: band.strong
            opacity: 0.6
        }
    }

    RowLayout {
        Layout.fillWidth: true
        spacing: 0
        opacity: card.eq.enabled ? 1 : 0.45
        Behavior on opacity { NumberAnimation { duration: 150 } }

        BandSlider {
            label: "Pre"
            strong: true
            gain: card.eq.preamp
            onMoved: value => {
                card.eq.preamp = value
                card.eq.enabled = true
            }
            onReset: card.eq.preamp = 0
        }
        Rectangle {
            Layout.fillHeight: true
            Layout.leftMargin: 4
            Layout.rightMargin: 4
            implicitWidth: 1
            color: Qt.rgba(card.fg.r, card.fg.g, card.fg.b, 0.12)
        }
        Repeater {
            model: card.eq.labels
            BandSlider {
                required property int index
                required property string modelData
                label: modelData
                gain: card.eq.gains[index]
                showText: width >= 22 || index % 2 === 0
                onMoved: value => {
                    card.eq.setGain(index, value)
                    card.eq.enabled = true
                }
                onReset: card.eq.setGain(index, 0)
            }
        }
    }

    Label {
        Layout.fillWidth: true
        text: "Hz · dB. Al moverlo se nota en unos 0,2 s: es el margen que evita cortes en el sonido."
        opacity: 0.5
        font.pixelSize: 11
        wrapMode: Text.WordWrap
    }
}
