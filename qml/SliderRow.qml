import QtQuick
import QtQuick.Controls
import QtQuick.Layouts

// Control deslizante con su nombre a la izquierda y su valor a la derecha. Doble clic: `reset`.
RowLayout {
    id: row
    property string label
    property string valueText
    property real value
    property real from
    property real to
    property real step
    signal moved(real value)
    signal reset()
    Layout.fillWidth: true
    spacing: 12

    Label {
        Layout.preferredWidth: 110
        text: row.label
    }
    Slider {
        Layout.fillWidth: true
        from: row.from
        to: row.to
        value: row.value
        focusPolicy: Qt.NoFocus
        onMoved: row.moved(Math.round(value / row.step) * row.step)  // stepSize dibujaría una marca por paso
        Accessible.name: row.label
        TapHandler { onDoubleTapped: Qt.callLater(row.reset) }  // después: al soltar, Slider vuelve a poner su valor
    }
    Label {
        Layout.preferredWidth: 80
        horizontalAlignment: Text.AlignRight
        text: row.valueText
        font.features: { "tnum": 1 }
        opacity: 0.7
    }
}
