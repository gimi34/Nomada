import QtQuick
import QtQuick.Controls
import QtQuick.Layouts

// Limitador True Peak (player.limiter): techo, umbral, recuperación y cuánto está atenuando.
SettingsCard {
    id: card
    title: "Limitador"
    subtitle: "Evita que la música sature: baja el volumen un instante solo en los picos que pasan del techo, "
            + "también entre muestras (True Peak). Lo demás suena igual. Útil con el ecualizador o con "
            + "canciones grabadas muy alto. Doble clic en un control lo devuelve a su valor inicial."

    readonly property var limiter: player.limiter
    property real reduction: 0  // dB que está atenuando

    function number(v, decimals) { return v.toFixed(decimals).replace("-", "−").replace(".", ",") }

    Switch {
        text: card.limiter.enabled ? "Activado" : "Desactivado"
        checked: card.limiter.enabled
        focusPolicy: Qt.NoFocus
        onToggled: card.limiter.enabled = checked
        Accessible.name: "Limitador"
    }

    ColumnLayout {
        Layout.fillWidth: true
        spacing: 8
        enabled: card.limiter.enabled
        opacity: enabled ? 1 : 0.45
        Behavior on opacity { NumberAnimation { duration: 150 } }

        SliderRow {
            label: "Techo"
            from: -6; to: 0; step: 0.1
            value: card.limiter.ceiling
            valueText: card.number(value, 1) + " dBTP"
            onMoved: v => card.limiter.ceiling = v
            onReset: card.limiter.reset("ceiling")
        }
        SliderRow {
            label: "Umbral"
            from: -12; to: 0; step: 0.5
            value: card.limiter.threshold
            // Por encima del techo no cambia nada: solo se recorta lo que sobra
            valueText: value >= card.limiter.ceiling ? "Techo" : card.number(value, 1) + " dBTP"
            onMoved: v => card.limiter.threshold = v
            onReset: card.limiter.reset("threshold")
        }
        SliderRow {
            label: "Recuperación"
            from: 20; to: 1000; step: 10
            value: card.limiter.release
            valueText: card.number(value, 0) + " ms"
            onMoved: v => card.limiter.release = v
            onReset: card.limiter.reset("release")
        }

        RowLayout {
            Layout.fillWidth: true
            spacing: 12
            Label {
                Layout.preferredWidth: 110
                text: "Atenuación"
            }
            Rectangle {
                id: track
                Layout.fillWidth: true
                implicitHeight: 8
                radius: 4
                color: Qt.rgba(card.fg.r, card.fg.g, card.fg.b, 0.08)
                Rectangle {
                    width: track.width * Math.min(1, card.reduction / 12)
                    height: parent.height
                    radius: 4
                    color: card.win ? card.win.accent : "orange"
                }
            }
            Label {
                Layout.preferredWidth: 80
                horizontalAlignment: Text.AlignRight
                text: card.reduction < 0.05 ? "0 dB" : "−" + card.number(card.reduction, 1) + " dB"
                font.features: { "tnum": 1 }
                opacity: 0.7
            }
        }
    }
    Label {
        Layout.fillWidth: true
        text: "Con el umbral por debajo del techo empieza a actuar antes, de forma más suave. La recuperación es "
            + "lo que tarda en devolver 10 dB."
        opacity: 0.5
        font.pixelSize: 11
        wrapMode: Text.WordWrap
    }

    // El audio llega en bloques de ~100 ms: entre uno y otro la barra cae poco a poco
    Timer {
        interval: 50
        repeat: true
        running: card.visible && card.limiter.enabled && (player.playing || card.reduction > 0)
        onTriggered: {
            const falling = card.reduction - 0.75
            card.reduction = Math.max(card.limiter.takeReduction(), falling, 0)
        }
        onRunningChanged: if (!running) card.reduction = 0
    }
}
