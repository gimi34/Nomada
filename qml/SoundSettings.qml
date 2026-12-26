import QtQuick
import QtQuick.Controls
import QtQuick.Layouts

// Pestaña Sonido: dispositivo de salida, ecualizadores, crossfeed, limitador y lo que está sonando (calidad e intensidad).
ColumnLayout {
    id: sound
    spacing: 16

    readonly property var info: player.audioInfo
    readonly property bool hasTrack: player.currentIndex >= 0
    // Solo los datos de calidad (el resto ya está en «Información de la canción»)
    readonly property var qualityLabels: ["Formato", "Tipo", "Calidad", "Bitrate", "Canales", "ReplayGain"]
    readonly property var qualityRows: (info.rows ?? []).filter(r => qualityLabels.indexOf(r.label) >= 0)

    component InfoRow: RowLayout {
        property string label
        property string value
        Layout.fillWidth: true
        spacing: 12
        Label {
            Layout.preferredWidth: 150
            text: parent.label
            opacity: 0.7
        }
        Label {
            Layout.fillWidth: true
            text: parent.value
            wrapMode: Text.WrapAnywhere
        }
    }

    // ------------------------------------------------------------ dispositivo
    SettingsCard {
        title: "Salida de audio"
        subtitle: "Si el elegido se desconecta, suena por el predeterminado y vuelve a él al reconectarse."

        ComboBox {
            id: outputBox
            Layout.fillWidth: true
            model: player.audioDevices
            textRole: "name"
            valueRole: "id"
            focusPolicy: Qt.NoFocus
            onActivated: player.audioDevice = currentValue

            // Recolocar la selección cuando cambia la lista o la preferencia
            function sync() {
                currentIndex = Math.max(0, player.audioDevices.findIndex(d => d.id === player.audioDevice))
            }
            Component.onCompleted: sync()
            Connections {
                target: player
                // callLater: esperar a que el ComboBox cargue el modelo nuevo
                function onAudioDevicesChanged() { Qt.callLater(outputBox.sync) }
                function onAudioDeviceChanged() { Qt.callLater(outputBox.sync) }
            }
        }
        InfoRow {
            label: "Sonando por"
            value: player.outputDeviceName + (player.outputFormat ? "  ·  " + player.outputFormat : "")
        }
    }

    // ------------------------------------------------------------- ecualizador
    EqualizerCard {}
    ParametricCard {}

    // ---------------------------------------------------- crossfeed y limitador
    CrossfeedCard {}
    LimiterCard {}

    // ----------------------------------------------------------- lo que suena
    SettingsCard {
        title: "Lo que suena"
        subtitle: sound.hasTrack ? player.title + (player.artist ? " — " + player.artist : "")
                                 : "No hay ninguna canción cargada."

        QualityBadge {
            visible: sound.hasTrack && (sound.info.badge ?? "") !== ""
            interactive: false
        }
        Repeater {
            model: sound.hasTrack ? sound.qualityRows : []
            InfoRow {
                required property var modelData
                label: modelData.label
                value: modelData.value
            }
        }

        GroupLabel {
            visible: sound.hasTrack
            text: "Intensidad de los canales"
        }
        ChannelMeter {
            Layout.fillWidth: true
            visible: sound.hasTrack
            opacity: player.playing ? 1 : 0.5
            Behavior on opacity { NumberAnimation { duration: 200 } }
        }
        Label {
            Layout.fillWidth: true
            visible: sound.hasTrack
            text: player.playing ? "Pico de los canales izquierdo (I) y derecho (D). Si llega a 0 dB, puede saturar."
                                 : "En pausa: reproduce la canción para ver los niveles."
            opacity: 0.5
            font.pixelSize: 11
            wrapMode: Text.WordWrap
        }
    }
}
