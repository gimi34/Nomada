import QtQuick
import QtQuick.Controls
import QtQuick.Layouts

// Pestaña Sonido: dispositivo de salida, ecualizador, intensidad de los canales y calidad.
ColumnLayout {
    id: sound
    spacing: 16

    readonly property var info: player.audioInfo
    readonly property bool hasTrack: player.currentIndex >= 0
    readonly property bool podcast: profiles.activeType === "podcast"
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
            opacity: 0.6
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
        subtitle: "Elige por qué dispositivo suena la música."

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
        Label {
            Layout.fillWidth: true
            text: "Si el dispositivo elegido se desconecta, la música sigue por la salida predeterminada y vuelve a él cuando se reconecte."
            opacity: 0.5
            font.pixelSize: 11
            wrapMode: Text.WordWrap
        }
    }

    // ------------------------------------------------------------- ecualizador
    EqualizerCard {}

    // ------------------------------------------------------------ reproducción
    SettingsCard {
        title: "Reproducción"

        // Perfil Podcast: velocidad en lugar del fundido (los episodios no se mezclan)
        RowLayout {
            Layout.fillWidth: true
            visible: sound.podcast
            spacing: 12
            ColumnLayout {
                Layout.fillWidth: true
                spacing: 2
                Label { text: "Velocidad" }
                Label {
                    Layout.fillWidth: true
                    text: "Más rápido o más lento sin cambiar el tono de la voz. También desde el botón junto a "
                        + "los controles. En los perfiles de tipo Podcast no hay fundido entre episodios."
                    opacity: 0.55
                    font.pixelSize: 12
                    wrapMode: Text.WordWrap
                }
            }
            ComboBox {
                readonly property var values: ["0.75", "1", "1.25", "1.5", "2"]
                model: values.map(v => v.replace(".", ",") + "x")
                currentIndex: values.indexOf(appSettings.speed)
                focusPolicy: Qt.NoFocus
                onActivated: appSettings.speed = values[currentIndex]
                Accessible.name: "Velocidad"
            }
        }
        RowLayout {
            Layout.fillWidth: true
            visible: !sound.podcast
            spacing: 12
            ColumnLayout {
                Layout.fillWidth: true
                spacing: 2
                Label { text: "Fundido entre canciones (crossfade)" }
                Label {
                    Layout.fillWidth: true
                    text: appSettings.crossfade === "auto"
                        ? "Iguala el tempo de las dos canciones y hace coincidir sus compases, como un DJ. "
                          + "Si sus ritmos son muy distintos, hace un fundido corto que entra a compás."
                        : "El final de una canción se mezcla con el principio de la siguiente."
                    opacity: 0.55
                    font.pixelSize: 12
                    wrapMode: Text.WordWrap
                }
            }
            ComboBox {
                id: fadeBox
                readonly property var values: ["0", "auto", "2", "4", "6", "8", "10", "12"]
                model: values.map(v => v === "0" ? "Desactivado" : v === "auto" ? "Al ritmo" : v + " s")
                currentIndex: values.indexOf(appSettings.crossfade)
                focusPolicy: Qt.NoFocus
                onActivated: appSettings.crossfade = values[currentIndex]
                Accessible.name: "Fundido entre canciones"
            }
        }
        SwitchRow {
            name: "Igualar volumen (ReplayGain)"
            hint: "Usa las etiquetas ReplayGain de cada canción para que todas suenen igual de fuerte. "
                + "Las que no tienen etiquetas usan el análisis de Nómada (abajo); sin análisis, no cambian."
            settingKey: "replayGain"
        }
        RowLayout {
            id: scan
            readonly property var scanner: player.loudness
            readonly property int pending: scanner.total - scanner.analyzed
            Layout.fillWidth: true
            spacing: 12
            ColumnLayout {
                Layout.fillWidth: true
                spacing: 4
                Label { text: "Analizar el volumen de la biblioteca" }
                Label {
                    Layout.fillWidth: true
                    text: scan.scanner.running ? "Analizando… " + scan.scanner.analyzed + " de " + scan.scanner.total
                                                 + " canciones. Puedes seguir escuchando; si cierras, sigue donde se quedó."
                        : scan.pending > 0 ? scan.scanner.analyzed + " de " + scan.scanner.total + " canciones analizadas. "
                                             + "Tarda alrededor de un segundo por canción, en segundo plano."
                        : "Todas las canciones están analizadas."
                    opacity: 0.55
                    font.pixelSize: 12
                    wrapMode: Text.WordWrap
                }
                ProgressBar {
                    Layout.fillWidth: true
                    visible: scan.scanner.running
                    value: scan.scanner.total > 0 ? scan.scanner.analyzed / scan.scanner.total : 0
                }
            }
            Button {
                text: scan.scanner.running ? "Detener" : "Analizar"
                enabled: scan.scanner.running || scan.pending > 0
                focusPolicy: Qt.NoFocus
                onClicked: scan.scanner.running ? scan.scanner.stop() : scan.scanner.start()
            }
        }
        RowLayout {
            Layout.fillWidth: true
            spacing: 12
            Label { text: "Balance" }
            Label { text: "I"; opacity: 0.6 }
            Slider {
                Layout.fillWidth: true
                from: -1
                to: 1
                value: player.balance
                focusPolicy: Qt.NoFocus
                onMoved: player.balance = value
                TapHandler { onDoubleTapped: player.balance = 0 }
                Accessible.name: "Balance izquierda derecha"
            }
            Label { text: "D"; opacity: 0.6 }
            Label {
                Layout.preferredWidth: 70
                text: Math.abs(player.balance) < 0.01 ? "Centro"
                    : Math.round(Math.abs(player.balance) * 100) + " % " + (player.balance < 0 ? "I" : "D")
                opacity: 0.7
            }
        }
    }

    // ------------------------------------------------------------ temporizador
    SettingsCard {
        title: "Temporizador de apagado"
        readonly property int secondsLeft: player.sleepTimer.remaining
        subtitle: secondsLeft > 0 ? "La música se pausará en " + Math.floor(secondsLeft / 60) + ":" + String(secondsLeft % 60).padStart(2, "0")
                           : "Pausa la música al cabo de un rato."

        Flow {
            Layout.fillWidth: true
            spacing: 8
            Repeater {
                model: [15, 30, 45, 60, 90]
                Button {
                    required property int modelData
                    text: modelData + " min"
                    focusPolicy: Qt.NoFocus
                    onClicked: player.sleepTimer.start(modelData)
                }
            }
            Button {
                text: "Cancelar"
                flat: true
                visible: player.sleepTimer.remaining > 0
                focusPolicy: Qt.NoFocus
                onClicked: player.sleepTimer.start(0)
            }
        }
    }

    // --------------------------------------------------------------- al abrir
    SettingsCard {
        title: "Al abrir Nómada"

        SwitchRow {
            visible: !sound.podcast  // en Podcast cada episodio sigue siempre donde se quedó
            name: "Continuar donde se quedó"
            hint: "La canción sigue desde el segundo en que la dejaste, no desde el principio."
            settingKey: "resumePosition"
        }
        SwitchRow {
            name: "Reproducir automáticamente"
            hint: "La música empieza a sonar sola al abrir la aplicación."
            settingKey: "autoplay"
        }
    }

    // ------------------------------------------------------------- intensidad
    SettingsCard {
        title: "Intensidad de los canales"
        subtitle: "Nivel de pico de los canales izquierdo (I) y derecho (D) de lo que está sonando. "
                + "Si llega a 0 dB, el audio está al máximo y puede saturar."

        ChannelMeter {
            Layout.fillWidth: true
            opacity: player.playing ? 1 : 0.5
            Behavior on opacity { NumberAnimation { duration: 200 } }
        }
        Label {
            visible: !player.playing
            text: sound.hasTrack ? "En pausa: reproduce la canción para ver los niveles." : "No hay ninguna canción cargada."
            opacity: 0.5
            font.pixelSize: 11
        }
    }

    // ---------------------------------------------------------------- calidad
    SettingsCard {
        title: "Calidad del audio"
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
        InfoRow {
            visible: sound.hasTrack
            label: "Salida"
            value: player.outputFormat || "—"
        }
    }
}
