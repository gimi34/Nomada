import QtQuick
import QtQuick.Controls
import QtQuick.Layouts

// Pestaña Reproducción: paso entre canciones (o velocidad), volumen y temporizador de apagado.
ColumnLayout {
    id: playback
    spacing: 16

    readonly property bool podcast: profiles.activeType === "podcast"

    // ------------------------------------------------------- entre canciones
    SettingsCard {
        title: playback.podcast ? "Velocidad" : "Entre canciones"

        // Perfil Podcast: velocidad en lugar del fundido (los episodios no se mezclan)
        SettingRow {
            visible: playback.podcast
            name: "Velocidad de reproducción"
            hint: "Sin cambiar el tono de la voz. También desde el botón junto a los controles."
            ComboBox {
                readonly property var values: ["0.75", "1", "1.25", "1.5", "2"]
                model: values.map(v => v.replace(".", ",") + "x")
                currentIndex: values.indexOf(appSettings.speed)
                focusPolicy: Qt.NoFocus
                onActivated: appSettings.speed = values[currentIndex]
                Accessible.name: "Velocidad"
            }
        }
        SettingRow {
            visible: !playback.podcast
            name: "Fundido (crossfade)"
            hint: appSettings.crossfade === "auto"
                ? "Iguala el tempo y hace coincidir los compases, como un DJ. Si los ritmos son muy distintos, "
                  + "hace un fundido corto a compás."
                : "El final de una canción se mezcla con el principio de la siguiente."
            ComboBox {
                readonly property var values: ["0", "auto", "2", "4", "6", "8", "10", "12"]
                model: values.map(v => v === "0" ? "Desactivado" : v === "auto" ? "Al ritmo" : v + " s")
                currentIndex: values.indexOf(appSettings.crossfade)
                focusPolicy: Qt.NoFocus
                onActivated: appSettings.crossfade = values[currentIndex]
                Accessible.name: "Fundido entre canciones"
            }
        }
    }

    // ---------------------------------------------------------------- volumen
    SettingsCard {
        title: "Volumen"

        SwitchRow {
            name: "Igualar volumen (ReplayGain)"
            hint: "Que todas suenen igual de fuerte. Usa las etiquetas de cada canción o, si no tiene, el "
                + "análisis de Nómada."
            settingKey: "replayGain"
        }
        SettingRow {
            id: scan
            readonly property var scanner: player.loudness
            readonly property int pending: scanner.total - scanner.analyzed
            name: "Analizar el volumen de la biblioteca"
            hint: scanner.running ? "Analizando… " + scanner.analyzed + " de " + scanner.total
                                    + ". Puedes seguir escuchando; si cierras, sigue donde se quedó."
                : pending > 0 ? scanner.analyzed + " de " + scanner.total + " analizadas. "
                                + "Alrededor de un segundo por canción, en segundo plano."
                : "Todas las canciones están analizadas."
            Button {
                text: scan.scanner.running ? "Detener" : "Analizar"
                enabled: scan.scanner.running || scan.pending > 0
                focusPolicy: Qt.NoFocus
                onClicked: scan.scanner.running ? scan.scanner.stop() : scan.scanner.start()
            }
        }
        ProgressBar {
            Layout.fillWidth: true
            visible: scan.scanner.running
            value: scan.scanner.total > 0 ? scan.scanner.analyzed / scan.scanner.total : 0
        }
        RowLayout {
            Layout.fillWidth: true
            spacing: 12
            Label { text: "Balance" }
            Label { text: "I"; opacity: 0.7 }
            Slider {
                Layout.fillWidth: true
                from: -1
                to: 1
                value: player.balance
                focusPolicy: Qt.NoFocus
                onMoved: player.balance = value
                TapHandler { onDoubleTapped: Qt.callLater(() => player.balance = 0) }
                Accessible.name: "Balance izquierda derecha"
            }
            Label { text: "D"; opacity: 0.7 }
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
        subtitle: secondsLeft > 0 ? "La música se pausará en " + Math.floor(secondsLeft / 60) + ":"
                                    + String(secondsLeft % 60).padStart(2, "0")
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
}
