import QtQuick
import QtQuick.Controls
import QtQuick.Layouts

// Crossfeed para auriculares (player.crossfeed): perfil, intensidad y frecuencia.
SettingsCard {
    id: card
    title: "Crossfeed"
    subtitle: "Solo para auriculares: deja pasar un poco de cada canal al otro, como al escuchar con altavoces. Cansa "
            + "menos en canciones con instrumentos en un solo lado. Lo que suena en el centro no cambia."

    readonly property var crossfeed: player.crossfeed

    RowLayout {
        Layout.fillWidth: true
        spacing: 12
        Switch {
            text: card.crossfeed.enabled ? "Activado" : "Desactivado"
            checked: card.crossfeed.enabled
            focusPolicy: Qt.NoFocus
            onToggled: card.crossfeed.enabled = checked
            Accessible.name: "Crossfeed"
        }
        Item { Layout.fillWidth: true }
        ComboBox {
            Layout.preferredWidth: 180
            model: card.crossfeed.profiles
            currentIndex: card.crossfeed.profiles.indexOf(card.crossfeed.profile)
            displayText: card.crossfeed.profile
            enabled: card.crossfeed.enabled
            focusPolicy: Qt.NoFocus
            onActivated: card.crossfeed.applyProfile(currentText)
            Accessible.name: "Perfil de crossfeed"
        }
    }

    ColumnLayout {
        Layout.fillWidth: true
        spacing: 8
        enabled: card.crossfeed.enabled
        opacity: enabled ? 1 : 0.45
        Behavior on opacity { NumberAnimation { duration: 150 } }

        SliderRow {
            label: "Intensidad"
            from: -15; to: -3; step: 0.5
            value: card.crossfeed.level
            valueText: value.toFixed(1).replace("-", "−").replace(".", ",") + " dB"
            onMoved: v => card.crossfeed.level = v
            onReset: card.crossfeed.reset("level")
        }
        SliderRow {
            label: "Frecuencia"
            from: 300; to: 2000; step: 10
            value: card.crossfeed.cutoff
            valueText: value.toFixed(0) + " Hz"
            onMoved: v => card.crossfeed.cutoff = v
            onReset: card.crossfeed.reset("cutoff")
        }
    }
    Label {
        Layout.fillWidth: true
        text: "Intensidad: cuánto más bajo que el canal directo llega el otro. Frecuencia: por encima, se mezclan cada "
            + "vez menos."
        opacity: 0.5
        font.pixelSize: 11
        wrapMode: Text.WordWrap
    }
}
