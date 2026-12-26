import QtQuick
import QtQuick.Controls
import QtQuick.Layouts
import "util.js" as Util

// Mini reproductor: ventana pequeña, sin marco y siempre encima. Se arrastra desde cualquier parte
// menos la barra de progreso, que sirve para saltar dentro de la canción.
Window {
    id: mini
    required property var mainWindow  // la ventana grande, para heredar colores y volver a ella

    readonly property bool podcast: profiles.activeType === "podcast"
    readonly property color fg: palette.windowText
    readonly property color accent: mainWindow.accent
    readonly property bool favorite: {
        player.favorites.revision
        return player.currentPath !== "" && player.favorites.isFavorite(player.currentPath)
    }
    property bool placed: false  // ya tiene posición (la primera vez va a la esquina de la pantalla)

    width: 440
    height: 120
    flags: Qt.Window | Qt.FramelessWindowHint | Qt.WindowStaysOnTopHint
    title: "Nómada"
    color: mainWindow.palette.window
    palette: mainWindow.palette

    function open() {
        if (!placed) {
            // Primera vez: esquina inferior derecha de la pantalla de la ventana grande (sobre la barra de tareas)
            const s = mainWindow.screen
            x = s.virtualX + s.width - width - 24
            y = s.virtualY + s.height - height - 72
            placed = true
        }
        show()
        requestActivate()
    }

    DragHandler {
        target: null
        enabled: !seekArea.containsMouse && !seekArea.pressed  // la barra de progreso no mueve la ventana
        onActiveChanged: if (active) mini.startSystemMove()
    }

    // Tamaño explícito: en esta ventana sin marco el contentItem se queda en 0×0
    Item {
        width: mini.width
        height: mini.height

        Rectangle {
            anchors.fill: parent
            color: "transparent"
            border.width: 1
            border.color: Qt.rgba(mini.fg.r, mini.fg.g, mini.fg.b, 0.08)
        }

        RowLayout {
            anchors.fill: parent
            anchors.margins: 12
            anchors.bottomMargin: 18
            spacing: 12

            DiscCover {
                Layout.preferredWidth: 84
                Layout.preferredHeight: 84
                arm: false  // a este tamaño el brazo no se distingue: solo el disco
                source: player.coverSource
                radius: 8
                glyphSize: 30
                decodeSize: 168
            }

            ColumnLayout {
                Layout.fillWidth: true
                spacing: 0
                Label {
                    Layout.fillWidth: true
                    text: player.currentIndex >= 0 ? player.title : "Nada en reproducción"
                    font.weight: Font.DemiBold
                    elide: Text.ElideRight
                }
                Label {
                    Layout.fillWidth: true
                    visible: text !== ""
                    text: Util.join([player.artist, player.album])
                    opacity: 0.7
                    font.pixelSize: 12
                    elide: Text.ElideRight
                }
                Item { Layout.fillHeight: true }
                RowLayout {
                    spacing: 0
                    // Aleatorio (en Podcast no tiene sentido: se escucha en orden)
                    IconButton {
                        visible: !mini.podcast
                        glyph: ""
                        tip: "Aleatorio"
                        checked: player.shuffle
                        onClicked: player.shuffle = !player.shuffle
                        Accessible.name: tip
                    }
                    // Anterior / siguiente, o retroceder 15 s / avanzar 30 s en los perfiles de tipo Podcast
                    IconButton {
                        glyph: mini.podcast ? "" : ""
                        tip: mini.podcast ? "Retroceder 15 s" : "Anterior"
                        enabled: !mini.podcast || player.currentIndex >= 0
                        onClicked: mini.podcast ? player.skip(-15000) : player.previous()
                        Accessible.name: tip
                    }
                    IconButton {
                        glyph: player.playing ? "" : ""
                        size: 20
                        tip: player.playing ? "Pausar" : "Reproducir"
                        onClicked: player.togglePlay()
                        Accessible.name: tip
                    }
                    IconButton {
                        glyph: mini.podcast ? "" : ""
                        tip: mini.podcast ? "Avanzar 30 s" : "Siguiente"
                        enabled: !mini.podcast || player.currentIndex >= 0
                        onClicked: mini.podcast ? player.skip(30000) : player.next()
                        Accessible.name: tip
                    }
                    IconButton {
                        glyph: player.repeatMode === 2 ? "" : ""
                        tip: ["Repetir: desactivado", "Repetir: todo", "Repetir: una"][player.repeatMode]
                        checked: player.repeatMode > 0
                        onClicked: player.cycleRepeat()
                        Accessible.name: tip
                    }
                    IconButton {
                        glyph: mini.favorite ? "" : ""
                        tip: mini.favorite ? "Quitar de favoritas" : "Añadir a favoritas"
                        enabled: player.currentPath !== ""
                        palette.buttonText: mini.favorite ? mini.accent : mini.fg
                        onClicked: player.favorites.toggle(player.currentPath)
                        Accessible.name: tip
                    }
                    // Silenciar; con la rueda del ratón encima, subir o bajar el volumen
                    IconButton {
                        glyph: player.muted || player.volume === 0 ? ""
                             : player.volume < 0.34 ? ""
                             : player.volume < 0.67 ? "" : ""
                        tip: (player.muted ? "Activar sonido" : "Silenciar")
                             + " · Volumen " + Math.round(player.volume * 100) + " (rueda del ratón)"
                        onClicked: player.muted = !player.muted
                        Accessible.name: player.muted ? "Activar sonido" : "Silenciar"
                        WheelHandler {
                            onWheel: (event) => player.volume = Math.max(0, Math.min(1,
                                         player.volume + (event.angleDelta.y > 0 ? 0.05 : -0.05)))
                        }
                    }
                }
            }

            IconButton {
                Layout.alignment: Qt.AlignTop
                glyph: ""
                tip: "Volver al reproductor completo (Ctrl+M)"
                onClicked: mini.mainWindow.exitMini()
                Accessible.name: "Volver al reproductor completo"
            }
        }

        // Progreso de la canción: clic o arrastre para saltar (zona más alta que la línea visible)
        MouseArea {
            id: seekArea
            anchors.left: parent.left
            anchors.right: parent.right
            anchors.bottom: parent.bottom
            height: 12
            enabled: player.currentIndex >= 0 && player.duration > 0
            hoverEnabled: true
            cursorShape: enabled ? Qt.PointingHandCursor : Qt.ArrowCursor
            property real dragRatio: -1  // mientras se arrastra: dónde quedará (se aplica al soltar)
            function ratioAt(x) { return Math.max(0, Math.min(1, x / width)) }
            onPressed: (mouse) => dragRatio = ratioAt(mouse.x)
            onPositionChanged: (mouse) => { if (pressed) dragRatio = ratioAt(mouse.x) }
            onReleased: {
                player.seek(dragRatio * player.duration)
                dragRatio = -1
            }
            onCanceled: dragRatio = -1

            readonly property real shown: dragRatio >= 0 ? dragRatio
                                        : player.duration > 0 ? player.position / player.duration : 0
            Rectangle {  // pista
                anchors.left: parent.left
                anchors.right: parent.right
                anchors.bottom: parent.bottom
                height: seekArea.containsMouse || seekArea.pressed ? 5 : 3
                color: Qt.rgba(mini.fg.r, mini.fg.g, mini.fg.b, seekArea.containsMouse ? 0.12 : 0)
                Rectangle {  // lo reproducido
                    height: parent.height
                    width: parent.width * seekArea.shown
                    color: mini.accent
                }
            }
            ToolTip {
                visible: seekArea.containsMouse || seekArea.pressed
                text: Util.fmt((seekArea.dragRatio >= 0 ? seekArea.dragRatio : seekArea.ratioAt(seekArea.mouseX))
                               * player.duration) + " / " + Util.fmt(player.duration)
                x: Math.max(0, Math.min(seekArea.width - width, seekArea.mouseX - width / 2))
                y: -height - 4
                delay: 0
            }
        }
    }
}
