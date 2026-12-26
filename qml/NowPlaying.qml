import QtQuick
import QtQuick.Controls
import QtQuick.Layouts
import QtQuick.Effects
import "util.js" as Util

// Panel izquierdo: carátula, información y controles.
Item {
    id: nowPlaying
    clip: true
    signal infoRequested()
    signal lyricsToggled()
    signal queueRequested()
    readonly property bool favorite: {
        player.favorites.revision
        return player.currentPath !== "" && player.favorites.isFavorite(player.currentPath)
    }
    property bool lyricsShown: false
    property bool fullScreen: false  // pantalla completa de reproducción: el contenido, centrado y más ancho
    property real sideReserve: 0     // ancho que ocupa a la derecha la letra de la pantalla completa
    property bool controlsHidden: false  // pantalla completa sin mover el ratón: solo portada, título y letra
    // Al mostrar u ocultar la letra de al lado, la columna se desliza a su nuevo centro
    Behavior on sideReserve { NumberAnimation { duration: 450; easing.type: Easing.InOutCubic } }
    // Controles ocultos: portada y título bajan hasta quedar centrados en la pantalla. Sube o baja la mitad
    // de lo que ocupan los controles (que se desvanecen sin dejar su sitio en la columna).
    readonly property real centerShift: controlsHidden
        ? (volumeRow.y + volumeRow.height - titleBlock.y - titleBlock.height) / 2 : 0
    Translate {
        id: slide
        y: nowPlaying.centerShift
        Behavior on y { NumberAnimation { duration: 600; easing.type: Easing.InOutCubic } }
    }
    readonly property bool podcast: profiles.activeType === "podcast"
    property bool menuOpen: false  // el menú lateral está desplegado encima del panel
    // Letra en lugar de la portada (clic en la portada); la lista de la derecha sigue a la vista.
    // Solo en la ventana normal: en pantalla completa la letra va al lado y se abre con su botón.
    property bool coverLyrics: false
    readonly property bool coverTappable: appSettings.showLyrics && !fullScreen && !menuOpen
    onFullScreenChanged: if (fullScreen) coverLyrics = false

    // El perfil oculta la letra: tampoco en lugar de la portada
    Connections {
        target: appSettings
        function onChanged() { if (!appSettings.showLyrics) nowPlaying.coverLyrics = false }
    }

    // Retroceder o avanzar dentro del episodio (perfil Podcast), en lugar de anterior y siguiente
    component SkipButton: IconButton {
        id: skipButton
        property int seconds
        glyph: seconds < 0 ? "" : ""  // flecha curva hacia atrás / hacia delante
        size: 24
        tip: (seconds < 0 ? "Retroceder " : "Avanzar ") + Math.abs(seconds) + " s"
        enabled: player.currentIndex >= 0
        onClicked: player.skip(seconds * 1000)
        Accessible.name: tip
        Label {
            anchors.horizontalCenter: parent.horizontalCenter
            anchors.bottom: parent.bottom
            anchors.bottomMargin: -2
            text: Math.abs(skipButton.seconds)
            font.pixelSize: 11
            font.weight: Font.DemiBold
            opacity: skipButton.enabled ? 0.85 : 0.4
        }
    }
    component SleepItem: MenuItem {
        required property int minutes
        text: minutes + " minutos"
        onTriggered: player.sleepTimer.start(minutes)
    }
    component SpeedItem: MenuItem {
        required property string value
        text: value.replace(".", ",") + "x"
        checkable: true
        checked: appSettings.speed === value
        onTriggered: appSettings.speed = value
    }

    // Ancho del contenido: todo el panel, o en pantalla completa una columna centrada
    // (en lo que deja libre la letra, si está a la derecha)
    readonly property real contentWidth: fullScreen ? Math.min(width - sideReserve - 80, 720) : width - 80
    readonly property real coverSize: Math.max(140, Math.min(contentWidth, height - 400))
    readonly property color accent: ApplicationWindow.window ? ApplicationWindow.window.accent : "#ff7a1a"

    // Fondo difuminado con la carátula
    Image {
        id: bgCover
        anchors.centerIn: parent
        width: parent.width + 160   // más grande que el panel: sin bordes transparentes
        height: parent.height + 160
        source: player.coverSource
        sourceSize: Qt.size(64, 64)
        fillMode: Image.PreserveAspectCrop
        asynchronous: true
        visible: false
    }
    MultiEffect {
        anchors.fill: bgCover
        autoPaddingEnabled: false
        source: bgCover
        blurEnabled: true
        blur: 1.0
        blurMax: 64
        blurMultiplier: 1.0
        saturation: 0.3
        opacity: bgCover.status === Image.Ready ? 0.4 : 0
        Behavior on opacity { NumberAnimation { duration: 400 } }
    }

    ColumnLayout {
        anchors.fill: parent
        anchors.margins: 40
        anchors.leftMargin: (nowPlaying.width - nowPlaying.sideReserve - nowPlaying.contentWidth) / 2
        anchors.rightMargin: anchors.leftMargin + nowPlaying.sideReserve
        anchors.topMargin: nowPlaying.coverLyrics ? 60 : 40  // deja libres los botones de las esquinas
        spacing: 12

        Item { Layout.fillHeight: true; visible: !nowPlaying.coverLyrics }

        // Cuadrada, vinilo o CD (Configuración → Apariencia)
        DiscCover {
            Layout.alignment: Qt.AlignHCenter
            Layout.preferredWidth: nowPlaying.coverSize
            Layout.preferredHeight: nowPlaying.coverSize
            transform: slide
            Layout.bottomMargin: 12
            visible: !nowPlaying.coverLyrics
            source: player.coverSource
            radius: 16
            glyphSize: nowPlaying.coverSize / 3
            decodeSize: 600

            HoverHandler {
                id: coverHover
                enabled: nowPlaying.coverTappable
                cursorShape: Qt.PointingHandCursor
            }
            TapHandler {
                enabled: nowPlaying.coverTappable
                onTapped: nowPlaying.coverLyrics = true
            }
            ToolTip.text: "Ver letra"
            ToolTip.visible: coverHover.hovered
            ToolTip.delay: 600
        }

        // Con la letra: portada en miniatura y título en una fila; clic en la miniatura para volver
        RowLayout {
            Layout.fillWidth: true
            visible: nowPlaying.coverLyrics
            spacing: 12

            CoverArt {
                Layout.preferredWidth: 56
                Layout.preferredHeight: 56
                source: player.coverSource
                radius: 8
                glyphSize: 20
                decodeSize: 600  // el mismo tamaño que la grande: reutiliza la imagen ya cargada

                HoverHandler { id: thumbHover; enabled: !nowPlaying.menuOpen; cursorShape: Qt.PointingHandCursor }
                TapHandler { enabled: !nowPlaying.menuOpen; onTapped: nowPlaying.coverLyrics = false }
                ToolTip.text: "Ver portada"
                ToolTip.visible: thumbHover.hovered
                ToolTip.delay: 600
            }
            ColumnLayout {
                Layout.fillWidth: true
                spacing: 0
                Label {
                    Layout.fillWidth: true
                    text: player.currentIndex >= 0 ? player.title : "Nada en reproducción"
                    font.pixelSize: 16
                    font.weight: Font.DemiBold
                    elide: Text.ElideRight
                }
                Label {
                    Layout.fillWidth: true
                    text: Util.join([player.artist, player.album])
                    opacity: 0.7
                    elide: Text.ElideRight
                }
            }
        }

        // Se crea solo mientras se ve
        Loader {
            Layout.fillWidth: true
            Layout.fillHeight: true
            visible: nowPlaying.coverLyrics
            active: nowPlaying.coverLyrics
            sourceComponent: LyricsView { compact: true }
        }

        // Título y artista juntos: menos espacio entre ellos que con el resto
        ColumnLayout {
            id: titleBlock
            Layout.fillWidth: true
            visible: !nowPlaying.coverLyrics
            spacing: 4
            transform: slide
            Label {
                Layout.fillWidth: true
                text: player.currentIndex >= 0 ? player.title : "Nada en reproducción"
                font.pixelSize: 22
                font.weight: Font.DemiBold
                elide: Text.ElideRight
                horizontalAlignment: Text.AlignHCenter
            }
            Label {
                Layout.fillWidth: true
                text: player.currentIndex >= 0
                      ? Util.join([player.artist, player.album])
                      : nowPlaying.podcast ? "Agrega episodios para empezar" : "Agrega canciones para empezar"
                opacity: 0.7
                elide: Text.ElideRight
                horizontalAlignment: Text.AlignHCenter
            }
        }

        QualityBadge {
            Layout.alignment: Qt.AlignHCenter
            Layout.topMargin: 2
            Layout.maximumWidth: nowPlaying.contentWidth
            opacity: nowPlaying.controlsHidden ? 0 : 1
            Behavior on opacity { NumberAnimation { duration: 300 } }
            onClicked: nowPlaying.infoRequested()
        }

        // Barra de progreso
        ColumnLayout {
            Layout.fillWidth: true
            Layout.topMargin: 8
            spacing: 0
            opacity: nowPlaying.controlsHidden ? 0 : 1  // ocultos sin cambiar de sitio lo demás
            Behavior on opacity { NumberAnimation { duration: 300 } }

            Slider {
                id: seek
                Layout.fillWidth: true
                from: 0
                to: Math.max(1, player.duration)
                enabled: player.currentIndex >= 0
                focusPolicy: Qt.NoFocus
                Binding on value {
                    when: !seek.pressed
                    value: player.position
                    restoreMode: Binding.RestoreNone
                }
                onPressedChanged: if (!pressed) player.seek(value)
            }
            // Alineados con los extremos de la barra, no con los del control
            RowLayout {
                Layout.fillWidth: true
                Layout.leftMargin: seek.leftPadding
                Layout.rightMargin: seek.rightPadding
                Label { text: Util.fmt(seek.value); opacity: 0.7; font.pixelSize: 12; font.features: { "tnum": 1 } }
                Item { Layout.fillWidth: true }
                Label { text: Util.fmt(player.duration); opacity: 0.7; font.pixelSize: 12; font.features: { "tnum": 1 } }
            }
        }

        // Controles
        RowLayout {
            Layout.alignment: Qt.AlignHCenter
            spacing: 8
            opacity: nowPlaying.controlsHidden ? 0 : 1
            Behavior on opacity { NumberAnimation { duration: 300 } }

            IconButton {
                glyph: ""; tip: "Aleatorio"
                checked: player.shuffle
                onClicked: player.shuffle = !player.shuffle
                visible: !nowPlaying.podcast
            }
            ToolButton {
                id: speedButton
                visible: nowPlaying.podcast
                leftPadding: 8
                rightPadding: 8
                text: appSettings.speed.replace(".", ",") + "x"
                font.pixelSize: 12
                checked: appSettings.speed !== "1"
                focusPolicy: Qt.NoFocus
                ToolTip.text: "Velocidad"
                ToolTip.visible: hovered && !speedMenu.visible
                ToolTip.delay: 600
                Accessible.name: "Velocidad: " + text
                onClicked: speedMenu.popup(speedButton, 0, speedButton.height)

                Menu {
                    id: speedMenu
                    SpeedItem { value: "0.75" }
                    SpeedItem { value: "1" }
                    SpeedItem { value: "1.25" }
                    SpeedItem { value: "1.5" }
                    SpeedItem { value: "2" }
                }
            }
            IconButton {
                glyph: ""; size: 20; tip: "Anterior (Ctrl+←)"
                onClicked: player.previous()
                visible: !nowPlaying.podcast
            }
            SkipButton { seconds: -15; visible: nowPlaying.podcast }
            RoundButton {
                implicitWidth: 64
                implicitHeight: 64
                highlighted: true
                focusPolicy: Qt.NoFocus
                text: player.playing ? "" : ""
                font.family: iconFont
                font.pixelSize: 24
                onClicked: player.togglePlay()
            }
            IconButton {
                glyph: ""; size: 20; tip: "Siguiente (Ctrl+→)"
                onClicked: player.next()
                visible: !nowPlaying.podcast
            }
            SkipButton { seconds: 30; visible: nowPlaying.podcast }
            IconButton {
                glyph: player.repeatMode === 2 ? "" : ""
                tip: ["Repetir: desactivado", "Repetir: todo", "Repetir: una"][player.repeatMode]
                checked: player.repeatMode > 0
                onClicked: player.cycleRepeat()
            }
        }

        // Volumen
        RowLayout {
            id: volumeRow
            Layout.alignment: Qt.AlignHCenter
            Layout.preferredWidth: 320
            opacity: nowPlaying.controlsHidden ? 0 : 1
            Behavior on opacity { NumberAnimation { duration: 300 } }
            IconButton {
                glyph: player.muted || player.volume === 0 ? ""
                     : player.volume < 0.34 ? ""
                     : player.volume < 0.67 ? "" : ""
                tip: player.muted ? "Activar sonido (M)" : "Silenciar (M)"
                onClicked: player.muted = !player.muted
            }
            Slider {
                id: volumeSlider
                Layout.fillWidth: true
                from: 0; to: 1
                value: player.volume
                focusPolicy: Qt.NoFocus
                onMoved: player.volume = value
            }
            Label {
                text: Math.round(player.volume * 100)
                opacity: 0.7
                font.pixelSize: 12
                font.features: { "tnum": 1 }
                Layout.preferredWidth: 28
            }
            IconButton {
                Layout.leftMargin: 8
                glyph: nowPlaying.favorite ? "\uE00B" : "\uE006"
                tip: nowPlaying.favorite ? "Quitar de favoritas" : "Añadir a favoritas"
                enabled: player.currentIndex >= 0
                palette.buttonText: nowPlaying.favorite ? nowPlaying.accent
                                  : (ApplicationWindow.window ? ApplicationWindow.window.palette.windowText : "white")
                onClicked: player.favorites.toggle(player.currentPath)
            }
            // Temporizador de apagado (también en Configuración → Sonido)
            IconButton {
                id: sleepButton
                readonly property int secondsLeft: player.sleepTimer.remaining
                glyph: ""  // luna; en el color de acento mientras cuenta
                palette.buttonText: secondsLeft > 0 ? nowPlaying.accent
                                  : (ApplicationWindow.window ? ApplicationWindow.window.palette.windowText : "white")
                tip: secondsLeft > 0 ? "La música se pausará en " + Util.fmt(secondsLeft * 1000) : "Temporizador de apagado"
                ToolTip.visible: hovered && !sleepMenu.visible
                onClicked: sleepMenu.popup(sleepButton, 0, sleepButton.height)

                // Minutos que faltan, debajo de la luna (como los segundos de los saltos de Podcast)
                Label {
                    visible: sleepButton.secondsLeft > 0
                    anchors.horizontalCenter: parent.horizontalCenter
                    anchors.bottom: parent.bottom
                    anchors.bottomMargin: -7  // por debajo de la luna, sin taparla
                    text: Math.ceil(sleepButton.secondsLeft / 60)
                    // La de la ventana, no la de iconos del botón
                    font.family: ApplicationWindow.window ? ApplicationWindow.window.font.family : Qt.application.font.family
                    font.pixelSize: 11
                    font.weight: Font.DemiBold
                    color: nowPlaying.accent
                }

                Menu {
                    id: sleepMenu
                    MenuItem {
                        enabled: false
                        text: sleepButton.secondsLeft > 0 ? "Se pausará en " + Util.fmt(sleepButton.secondsLeft * 1000)
                                                   : "Pausar la música en…"
                    }
                    SleepItem { minutes: 15 }
                    SleepItem { minutes: 30 }
                    SleepItem { minutes: 45 }
                    SleepItem { minutes: 60 }
                    SleepItem { minutes: 90 }
                    MenuSeparator { visible: sleepButton.secondsLeft > 0; height: visible ? implicitHeight : 0 }
                    MenuItem {
                        visible: sleepButton.secondsLeft > 0
                        height: visible ? implicitHeight : 0
                        text: "Cancelar el temporizador"
                        onTriggered: player.sleepTimer.start(0)
                    }
                }
            }
            IconButton {
                glyph: "\uE90B"
                tip: "Cola de reproducción (Ctrl+Q)"
                onClicked: nowPlaying.queueRequested()

                // Cuántas hay en la cola
                Rectangle {
                    visible: player.upNext.count > 0
                    width: Math.max(16, countLabel.implicitWidth + 8)
                    height: 16
                    radius: 8
                    // Un número, no un aviso: en el color del texto, sin acento
                    color: ApplicationWindow.window ? ApplicationWindow.window.palette.windowText : "white"
                    anchors.right: parent.right
                    anchors.top: parent.top
                    anchors.margins: 2
                    Label {
                        id: countLabel
                        anchors.centerIn: parent
                        text: player.upNext.count
                        font.pixelSize: 11
                        font.weight: Font.DemiBold
                        color: ApplicationWindow.window ? ApplicationWindow.window.palette.window : "black"
                    }
                }
            }
            IconButton {
                id: lyricsButton
                visible: appSettings.showLyrics
                glyph: ""
                // En pantalla completa, la letra de al lado de la portada; si no, la pestaña Letra
                tip: nowPlaying.fullScreen ? (nowPlaying.lyricsShown ? "Ocultar la letra (Ctrl+3)" : "Mostrar la letra (Ctrl+3)")
                   : nowPlaying.lyricsShown ? "Volver (Ctrl+3)" : "Ver letra (Ctrl+3)"
                checked: nowPlaying.lyricsShown
                onClicked: nowPlaying.lyricsToggled()

                // Punto que indica que la canción tiene letra (en pantalla completa, sincronizada: la única que se muestra)
                Rectangle {
                    visible: player.lyrics.length > 0 && (player.lyricsSynced || !nowPlaying.fullScreen)
                             && !lyricsButton.checked
                    width: 7
                    height: 7
                    radius: 3.5
                    color: nowPlaying.accent
                    anchors.right: parent.right
                    anchors.top: parent.top
                    anchors.margins: 8
                }
            }
        }

        Item { Layout.fillHeight: true; visible: !nowPlaying.coverLyrics }
    }
}
