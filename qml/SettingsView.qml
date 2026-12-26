import QtQuick
import QtQuick.Controls
import QtQuick.Layouts
import QtQuick.Dialogs
import "themes.js" as Themes
import "spectrum_themes.js" as SpectrumThemes

// Página completa de configuración, en pestañas: General, Apariencia, Reproducción, Sonido, Biblioteca
// y Perfiles. Cada ajuste aparece en un solo sitio.
Item {
    id: page

    readonly property var win: ApplicationWindow.window
    readonly property color accent: ApplicationWindow.window ? ApplicationWindow.window.accent : "orange"
    readonly property color fg: ApplicationWindow.window ? ApplicationWindow.window.palette.windowText : "white"

    readonly property int soundTab: 3

    // El medidor de canales solo trabaja con la pestaña Sonido a la vista
    Binding {
        target: player.meter
        property: "active"
        value: page.visible && tabs.currentIndex === page.soundTab
    }

    // ------------------------------------------------------------ componentes
    // Miniatura de tema: vista previa con fondo, superficie, acento y texto
    component ThemeTile: Item {
        id: tile
        property string themeKey
        property string name
        property color bg
        property color surface
        property color secondary
        property color accentColor
        property color textColor
        readonly property bool selected: appSettings.theme === themeKey

        Layout.fillWidth: true
        Layout.preferredWidth: 1
        implicitHeight: preview.height + nameLabel.implicitHeight + 8

        HoverHandler { id: hover; cursorShape: Qt.PointingHandCursor }
        TapHandler { onTapped: appSettings.theme = tile.themeKey }

        Rectangle {
            id: preview
            width: parent.width
            height: 64
            radius: 8
            color: tile.bg
            border.width: tile.selected ? 2 : 1
            border.color: tile.selected ? page.accent
                        : hover.hovered ? Qt.rgba(page.fg.r, page.fg.g, page.fg.b, 0.45)
                        : Qt.rgba(page.fg.r, page.fg.g, page.fg.b, 0.15)
            clip: true

            // "tarjeta" de superficie con dos líneas de texto y un botón de acento
            Rectangle {
                x: 8; y: 8
                width: parent.width - 16
                height: parent.height - 16
                radius: 4
                color: tile.surface
                Column {
                    x: 8
                    anchors.verticalCenter: parent.verticalCenter
                    spacing: 4
                    Rectangle { width: 34; height: 5; radius: 2.5; color: tile.textColor }
                    Rectangle { width: 22; height: 4; radius: 2; color: tile.secondary }
                }
                Rectangle {
                    width: 18; height: 18; radius: 9
                    color: tile.accentColor
                    anchors.right: parent.right
                    anchors.rightMargin: 8
                    anchors.verticalCenter: parent.verticalCenter
                }
            }
        }
        Row {
            anchors.top: preview.bottom
            anchors.topMargin: 8
            spacing: 4
            Label {
                id: nameLabel
                text: tile.name
                font.pixelSize: 12
            }
            Label {
                visible: tile.selected
                text: ""  // marca de verificación
                font.family: iconFont
                font.pixelSize: 11
                color: page.accent
                anchors.verticalCenter: nameLabel.verticalCenter
            }
        }
    }

    // Miniatura de colores del visualizador: un espectro quieto pintado con el tema
    component SpectrumThemeTile: Item {
        id: stile
        property string themeKey
        property string name
        readonly property var colors: SpectrumThemes.colors(themeKey, page.accent)
        readonly property bool selected: appSettings.visualizerTheme === themeKey
        readonly property var levels: [0.5, 0.83, 1.0, 0.83, 0.67, 0.83, 0.5, 0.33, 0.5, 0.33, 0.17]
        readonly property int segments: 6
        readonly property int midFrom: colors.mid ? 4 : 5   // como en el visualizador: el último es el límite
        readonly property real pitch: (bars.height + 2) / segments

        Layout.fillWidth: true
        Layout.preferredWidth: 1
        implicitHeight: spreview.height + snameLabel.implicitHeight + 8
        Accessible.role: Accessible.RadioButton
        Accessible.name: "Colores del visualizador: " + name
        Accessible.checked: selected

        HoverHandler { id: shover; cursorShape: Qt.PointingHandCursor }
        TapHandler { onTapped: appSettings.visualizerTheme = stile.themeKey }

        Rectangle {
            id: spreview
            width: parent.width
            height: 56
            radius: 8
            color: stile.colors.bg
            border.width: stile.selected ? 2 : 1
            border.color: stile.selected ? page.accent
                        : shover.hovered ? Qt.rgba(page.fg.r, page.fg.g, page.fg.b, 0.45)
                        : Qt.rgba(page.fg.r, page.fg.g, page.fg.b, 0.15)

            Item {
                id: bars
                anchors.fill: parent
                anchors.margins: 8
                readonly property real bandWidth: width / stile.levels.length * 0.72
                readonly property real step: (width - bandWidth) / (stile.levels.length - 1)

                Repeater {
                    model: stile.levels
                    Item {
                        required property real modelData
                        required property int index
                        readonly property int lit: Math.round(modelData * stile.segments)
                        x: index * bars.step
                        width: bars.bandWidth
                        height: bars.height
                        // Abajo, zona intermedia (si el tema la tiene) y el último segmento, el límite
                        Rectangle {
                            y: parent.height - Math.min(parent.lit, stile.midFrom) * stile.pitch
                            width: parent.width
                            height: parent.height - y
                            color: stile.colors.low
                        }
                        Rectangle {
                            visible: parent.lit > stile.midFrom
                            y: parent.height - Math.min(parent.lit, stile.segments - 1) * stile.pitch
                            width: parent.width
                            height: (stile.segments - 1 - stile.midFrom) * stile.pitch
                            color: stile.colors.mid || stile.colors.low
                        }
                        Rectangle {
                            visible: parent.lit === stile.segments
                            width: parent.width
                            height: stile.pitch
                            color: stile.colors.hot
                        }
                    }
                }
                // Huecos entre segmentos
                Repeater {
                    model: stile.segments - 1
                    Rectangle {
                        required property int index
                        y: (index + 1) * stile.pitch - 2
                        width: bars.width
                        height: 2
                        color: spreview.color
                    }
                }
            }
        }
        Row {
            anchors.top: spreview.bottom
            anchors.topMargin: 8
            spacing: 4
            Label {
                id: snameLabel
                text: stile.name
                font.pixelSize: 12
            }
            Label {
                visible: stile.selected
                text: "\uE73E"  // marca de verificación
                font.family: iconFont
                font.pixelSize: 11
                color: page.accent
                anchors.verticalCenter: snameLabel.verticalCenter
            }
        }
    }

    // Estilo de portada: la portada que suena dibujada así (quieta), con su nombre
    component CoverStyleTile: Item {
        id: ctile
        property string styleKey
        property string name
        readonly property bool selected: appSettings.coverStyle === styleKey

        Layout.fillWidth: true
        Layout.preferredWidth: 1
        implicitHeight: cpreview.height + cnameLabel.implicitHeight + 8
        Accessible.role: Accessible.RadioButton
        Accessible.name: "Estilo de portada: " + name
        Accessible.checked: selected

        HoverHandler { id: chover; cursorShape: Qt.PointingHandCursor }
        TapHandler { onTapped: appSettings.coverStyle = ctile.styleKey }

        Rectangle {
            id: cpreview
            width: parent.width
            height: 132
            radius: 8
            color: Qt.rgba(page.fg.r, page.fg.g, page.fg.b, 0.04)
            border.width: ctile.selected ? 2 : 1
            border.color: ctile.selected ? page.accent
                        : chover.hovered ? Qt.rgba(page.fg.r, page.fg.g, page.fg.b, 0.45)
                        : Qt.rgba(page.fg.r, page.fg.g, page.fg.b, 0.15)
            DiscCover {
                anchors.centerIn: parent
                width: 108
                height: 108
                style: ctile.styleKey
                source: player.coverSource
                playing: false
                decodeSize: 216
            }
        }
        Row {
            anchors.top: cpreview.bottom
            anchors.topMargin: 8
            spacing: 4
            Label {
                id: cnameLabel
                text: ctile.name
                font.pixelSize: 12
            }
            Label {
                visible: ctile.selected
                text: "\uE73E"  // marca de verificación
                font.family: iconFont
                font.pixelSize: 11
                color: page.accent
                anchors.verticalCenter: cnameLabel.verticalCenter
            }
        }
    }

    // Fila "Nombre  [opción][opción][opción]"
    component ChoiceRow: RowLayout {
        id: choice
        property string name
        property string settingKey
        property var options: []  // [{ value, text }]

        Layout.fillWidth: true
        spacing: 4
        Label {
            Layout.fillWidth: true
            text: choice.name
        }
        Repeater {
            model: choice.options
            Button {
                required property var modelData
                text: modelData.text
                highlighted: appSettings[choice.settingKey] === modelData.value
                focusPolicy: Qt.NoFocus
                onClicked: appSettings[choice.settingKey] = modelData.value
            }
        }
    }

    // Pestaña con scroll y ancho de lectura limitado
    component SettingsPage: ScrollView {
        id: sp
        default property alias content: column.data
        contentWidth: availableWidth
        contentHeight: column.implicitHeight + 28  // margen inferior
        clip: true

        ColumnLayout {
            id: column
            x: 28
            width: Math.min(sp.availableWidth - 52, 760)
            spacing: 16
        }
    }

    // ------------------------------------------------------------------ layout
    ColumnLayout {
        anchors.fill: parent
        spacing: 0

        TabBar {
            id: tabs
            objectName: "settingsTabs"
            // En la ventana estrecha se desplaza: con su ancho fijo ensanchaba la página y se cortaba
            Layout.fillWidth: true
            Layout.maximumWidth: implicitWidth
            clip: true
            Layout.leftMargin: 28
            Layout.rightMargin: 28
            Layout.bottomMargin: 16
            Repeater {
                model: [
                    { glyph: "\uE713", text: "General" },
                    { glyph: "\uE771", text: "Apariencia" },
                    { glyph: "\uE768", text: "Reproducción" },
                    { glyph: "\uE767", text: "Sonido" },
                    { glyph: "\uE8F1", text: "Biblioteca" },
                    { glyph: "\uE77B", text: "Perfiles" },
                ]
                TabButton {
                    id: tabButton
                    required property var modelData
                    width: implicitWidth
                    focusPolicy: Qt.NoFocus
                    contentItem: Row {
                        spacing: 8
                        Label {
                            text: modelData.glyph
                            font.family: iconFont
                            font.pixelSize: 16
                            anchors.verticalCenter: parent.verticalCenter
                            color: tabButton.checked ? page.accent : page.fg
                        }
                        Label {
                            text: modelData.text
                            anchors.verticalCenter: parent.verticalCenter
                        }
                    }
                }
            }
        }

        StackLayout {
            Layout.fillWidth: true
            Layout.fillHeight: true
            currentIndex: tabs.currentIndex

            // ---------------------------------------------------------------- general
            SettingsPage {
                SettingsCard {
                    title: "Al abrir Nómada"

                    SettingRow {
                        name: "Empezar con el perfil"
                        hint: "Siempre puedes cambiarlo después desde el menú lateral."
                        ComboBox {
                            id: defaultBox
                            Layout.preferredWidth: 220
                            model: [{ id: "", name: "El último usado" }, ...profiles.items]
                            textRole: "name"
                            valueRole: "id"
                            currentIndex: { count; return indexOfValue(profiles.defaultProfile) }  // también al cambiar la lista
                            Accessible.name: "Perfil al abrir Nómada"
                            onActivated: (index) => {
                                profiles.defaultProfile = valueAt(index)
                                currentIndex = Qt.binding(() => { count; return indexOfValue(profiles.defaultProfile) })
                            }
                        }
                    }
                    SwitchRow {
                        visible: profiles.activeType !== "podcast"  // en Podcast cada episodio sigue siempre donde se quedó
                        name: "Continuar donde se quedó"
                        hint: "La canción sigue desde el segundo en que la dejaste."
                        settingKey: "resumePosition"
                    }
                    SwitchRow {
                        name: "Reproducir automáticamente"
                        hint: "La música empieza a sonar sola."
                        settingKey: "autoplay"
                    }
                }

                SettingsCard {
                    title: "Ventana"
                    subtitle: "Atajos: Ctrl+M mini reproductor · F11 pantalla completa · Ctrl+5 visualizador en "
                            + "su ventana. También están en el menú lateral."

                    SwitchRow {
                        visible: tray.available
                        name: "Al cerrar, seguir en la bandeja del sistema"
                        hint: "La música sigue sonando. Para salir del todo: clic derecho en el icono junto al reloj → Salir."
                        settingKey: "closeToTray"
                    }

                    GroupLabel { text: "Pantalla completa" }
                    SwitchRow {
                        name: "Letra junto a la portada"
                        hint: appSettings.showLyrics ? "Si la canción tiene letra sincronizada."
                                                     : "Este perfil oculta la letra (Perfiles → Secciones)."
                        enabled: appSettings.showLyrics
                        settingKey: "fullLyrics"
                    }
                    SwitchRow {
                        name: "Ocultar los controles"
                        hint: "Mientras suena, tras 3 segundos sin mover el ratón."
                        settingKey: "fullAutoHide"
                    }
                }
            }

            // ------------------------------------------------------------- apariencia
            SettingsPage {
                SettingsCard {
                    title: "Tema"
                    subtitle: "«Dinámico» toma los colores de la portada que suena; «Sistema» sigue el modo y el "
                            + "color de acento de Windows."

                    GridLayout {
                        id: themeGrid
                        Layout.fillWidth: true
                        columns: Math.max(2, Math.min(4, Math.floor(width / 140)))
                        columnSpacing: 12
                        rowSpacing: 12

                        // Solo los destacados; si el elegido es otro, ocupa el último hueco
                        readonly property var shown: {
                            const keys = Themes.featured.slice()
                            const current = appSettings.theme
                            if (Themes.byKey(current) && keys.indexOf(current) < 0)
                                keys[keys.length - 1] = current
                            return keys.map(Themes.byKey)
                        }

                        Repeater {
                            model: themeGrid.shown
                            ThemeTile {
                                required property var modelData
                                themeKey: modelData.key
                                name: modelData.name
                                bg: modelData.window
                                surface: modelData.surface
                                secondary: modelData.secondary
                                accentColor: modelData.accent
                                textColor: modelData.text
                            }
                        }
                        ThemeTile {
                            readonly property var colors: page.win.dynamicColors(page.win.dynamicAccent, page.win.dynamicBase)
                            themeKey: "dynamic"
                            name: "Dinámico"
                            bg: colors.window
                            surface: colors.surface
                            secondary: colors.secondary
                            accentColor: colors.accent
                            textColor: colors.text
                        }
                        ThemeTile {
                            themeKey: "system"
                            name: "Sistema"
                            bg: "#202020"
                            surface: "#2b2b2b"
                            secondary: "#3a3a3a"
                            accentColor: sysPalette.accent
                            textColor: "#f3f3f3"
                        }
                    }
                    Button {
                        text: "Todos los temas (" + Themes.list.length + ")…"
                        onClicked: allThemesDialog.open()
                    }
                }

                SettingsCard {
                    title: "Portada"
                    subtitle: "En vinilo o CD se transforma toda la música: el panel de reproducción (con el brazo "
                            + "del tocadiscos), la pantalla completa, el mini reproductor y la lista de canciones; "
                            + "álbumes y playlists se ven como fundas o cajas y, al abrirlos, se dan la vuelta y "
                            + "muestran la contraportada con sus canciones. Los discos giran mientras suena."

                    RowLayout {
                        Layout.fillWidth: true
                        spacing: 12
                        CoverStyleTile { styleKey: "square"; name: "Cuadrada" }
                        CoverStyleTile { styleKey: "vinyl"; name: "Vinilo" }
                        CoverStyleTile { styleKey: "cd"; name: "CD" }
                    }
                    SwitchRow {
                        name: "Colores a juego"
                        hint: "Cada estilo recuerda su tema. El vinilo empieza con Tocadiscos (cartón y papel "
                            + "envejecido) y el CD con Disco compacto (plateado y violeta tornasol); si eliges otro "
                            + "tema, se queda para ese estilo. Al volver a la portada cuadrada, vuelve el tuyo."
                        settingKey: "discColors"
                    }
                    SwitchRow {
                        name: "Girar el disco"
                        hint: "El vinilo o el CD giran mientras suena y frenan al pausar. Apagado, se quedan quietos "
                            + "(el brazo del tocadiscos se sigue apoyando al reproducir)."
                        settingKey: "discSpin"
                    }
                    SwitchRow {
                        name: "Animar al abrir"
                        hint: "La caja o la funda se abren poco a poco y el disco sale despacio. Apagado, el álbum "
                            + "aparece abierto al instante (y se cierra igual)."
                        settingKey: "discAnimation"
                    }
                }

                SettingsCard {
                    title: "Visualizador"
                    subtitle: "El espectro al pie de las vistas. Arrastra su borde para cambiar la altura."

                    SwitchRow {
                        name: "Mostrar bajo las vistas"
                        hint: "Su ventana propia (Ctrl+5 o doble clic) sigue disponible."
                        settingKey: "visualizer"
                    }
                    GroupLabel { text: "Colores" }
                    GridLayout {
                        Layout.fillWidth: true
                        columns: Math.max(2, Math.min(4, Math.floor(width / 140)))
                        columnSpacing: 12
                        rowSpacing: 12
                        Repeater {
                            model: SpectrumThemes.list
                            SpectrumThemeTile {
                                required property var modelData
                                themeKey: modelData.key
                                name: modelData.name
                            }
                        }
                    }
                    Label {
                        Layout.fillWidth: true
                        text: "«Del tema» usa el color de acento. También se cambian con clic derecho sobre el "
                            + "visualizador, o con la tecla C en su ventana."
                        opacity: 0.5
                        font.pixelSize: 11
                        wrapMode: Text.WordWrap
                    }
                }

                SettingsCard {
                    title: "Letra"
                    subtitle: appSettings.showLyrics ? "Cómo se ve en la vista Letra."
                                                     : "Este perfil oculta la letra (Perfiles → Secciones)."

                    ChoiceRow {
                        name: "Tamaño"
                        settingKey: "lyricsSize"
                        options: [{ value: "small", text: "Pequeño" }, { value: "medium", text: "Mediano" },
                                  { value: "large", text: "Grande" }, { value: "xlarge", text: "Muy grande" }]
                    }
                    ChoiceRow {
                        name: "Alineación"
                        settingKey: "lyricsAlign"
                        options: [{ value: "left", text: "Izquierda" }, { value: "center", text: "Centro" },
                                  { value: "right", text: "Derecha" }]
                    }
                    ChoiceRow {
                        name: "Línea que suena"
                        settingKey: "lyricsAnchor"
                        options: [{ value: "top", text: "Arriba" }, { value: "center", text: "Centro" },
                                  { value: "bottom", text: "Abajo" }]
                    }

                    // Vista previa en miniatura (la letra real escala igual)
                    Rectangle {
                        id: preview
                        Layout.fillWidth: true
                        Layout.topMargin: 4
                        implicitHeight: 150
                        radius: 8
                        clip: true
                        color: Qt.rgba(page.accent.r * 0.25, page.accent.g * 0.25, page.accent.b * 0.25, 1)

                        readonly property real scaleFactor: 0.55
                        readonly property int size: (({ small: 22, medium: 28, large: 36, xlarge: 46 })[appSettings.lyricsSize] ?? 36) * scaleFactor
                        readonly property int align: ({ left: Text.AlignLeft, center: Text.AlignHCenter, right: Text.AlignRight })[appSettings.lyricsAlign] ?? Text.AlignHCenter
                        readonly property real ratio: ({ top: 0.16, center: 0.38, bottom: 0.6 })[appSettings.lyricsAnchor] ?? 0.38
                        readonly property int origin: align === Text.AlignLeft ? Item.Left
                                                    : align === Text.AlignRight ? Item.Right : Item.Center

                        Column {
                            id: sample
                            x: 20
                            width: parent.width - 40
                            // La línea activa (segunda) queda a la altura elegida
                            y: preview.height * preview.ratio - activeLine.y - activeLine.height / 2 + 10
                            spacing: preview.size * 0.45
                            Behavior on y { NumberAnimation { duration: 300; easing.type: Easing.OutCubic } }

                            Label {
                                width: parent.width
                                text: "Una línea que ya pasó"
                                horizontalAlignment: preview.align
                                font.pixelSize: preview.size
                                font.bold: true
                                opacity: 0.35
                                scale: 0.88
                                transformOrigin: preview.origin
                            }
                            Label {
                                id: activeLine
                                width: parent.width
                                text: "La línea que está sonando"
                                horizontalAlignment: preview.align
                                font.pixelSize: preview.size
                                font.bold: true
                                color: page.accent
                            }
                            Label {
                                width: parent.width
                                text: "La siguiente línea"
                                horizontalAlignment: preview.align
                                font.pixelSize: preview.size
                                font.bold: true
                                opacity: 0.45
                                scale: 0.88
                                transformOrigin: preview.origin
                            }
                        }
                    }
                }
            }

            // ----------------------------------------------------------- reproducción
            SettingsPage {
                PlaybackSettings { Layout.fillWidth: true }
            }

            // ---------------------------------------------------------------- sonido
            SettingsPage {
                SoundSettings { Layout.fillWidth: true }
            }

            // ------------------------------------------------------------ biblioteca
            SettingsPage {
                SettingsCard {
                    title: "Carpetas de «" + profiles.activeName + "»"
                    subtitle: "Se vigilan con sus subcarpetas: lo que copies aparece solo y lo que borres desaparece. "
                            + "Cada perfil tiene las suyas."

                    Repeater {
                        model: player.library.folders
                        RowLayout {
                            id: folderRow
                            required property string modelData
                            Layout.fillWidth: true
                            spacing: 8
                            Label {
                                text: "\uE8B7"
                                font.family: iconFont
                                font.pixelSize: 16
                                color: page.accent
                            }
                            Label {
                                Layout.fillWidth: true
                                text: folderRow.modelData
                                elide: Text.ElideMiddle
                            }
                            Button {
                                text: "Quitar"
                                flat: true
                                focusPolicy: Qt.NoFocus
                                onClicked: {
                                    removeFolderDialog.folder = folderRow.modelData
                                    removeFolderDialog.open()
                                }
                            }
                        }
                    }
                    Label {
                        visible: player.library.folders.length === 0
                        text: "No hay carpetas. Las canciones que agregues sueltas no se vigilan."
                        opacity: 0.5
                        font.pixelSize: 12
                    }
                    RowLayout {
                        spacing: 8
                        Button {
                            text: "Agregar carpeta…"
                            highlighted: true
                            onClicked: libraryFolderDialog.open()
                        }
                        Button {
                            text: "Buscar canciones nuevas"
                            enabled: !player.library.scanning && player.library.folders.length > 0
                            onClicked: player.library.rescan()
                        }
                        BusyIndicator {
                            visible: player.library.scanning
                            running: visible
                            implicitWidth: 28
                            implicitHeight: 28
                        }
                        Label {
                            visible: player.library.scanning
                            text: "Buscando…"
                            opacity: 0.7
                        }
                    }
                }

                SettingsCard {
                    id: serverCard
                    readonly property var nd: player.navidrome
                    title: "Servidor Navidrome"
                    subtitle: "Sus canciones entran en la lista de «" + profiles.activeName + "» por streaming, sin "
                            + "descargarlas. La contraseña no se guarda en este equipo."

                    // Sin servidor (o cambiando de cuenta): dirección, usuario y contraseña
                    GridLayout {
                        Layout.fillWidth: true
                        visible: !serverCard.nd.configured
                        columns: 2
                        columnSpacing: 12
                        rowSpacing: 8
                        Label { text: "Servidor" }
                        TextField {
                            id: serverUrl
                            Layout.fillWidth: true
                            placeholderText: "http://192.168.1.10:4533"
                            selectByMouse: true
                            onAccepted: serverUser.forceActiveFocus()
                        }
                        Label { text: "Usuario" }
                        TextField {
                            id: serverUser
                            Layout.fillWidth: true
                            selectByMouse: true
                            onAccepted: serverPassword.forceActiveFocus()
                        }
                        Label { text: "Contraseña" }
                        TextField {
                            id: serverPassword
                            Layout.fillWidth: true
                            echoMode: TextInput.Password
                            selectByMouse: true
                            onAccepted: if (connectButton.enabled) connectButton.clicked()
                        }
                    }

                    // Con servidor
                    RowLayout {
                        Layout.fillWidth: true
                        visible: serverCard.nd.configured
                        spacing: 8
                        Label {
                            text: "\uE753"  // nube
                            font.family: iconFont
                            font.pixelSize: 16
                            color: page.accent
                        }
                        Label {
                            Layout.fillWidth: true
                            text: serverCard.nd.user + " en " + serverCard.nd.url + "  ·  "
                                  + (serverCard.nd.count === 1 ? "1 canción" : serverCard.nd.count + " canciones")
                            elide: Text.ElideMiddle
                        }
                    }

                    Label {
                        Layout.fillWidth: true
                        visible: serverCard.nd.error !== ""
                        text: serverCard.nd.error
                        color: "#ff6b6b"
                        wrapMode: Text.WordWrap
                    }

                    RowLayout {
                        spacing: 8
                        Button {
                            id: connectButton
                            visible: !serverCard.nd.configured
                            text: "Conectar"
                            highlighted: true
                            enabled: !serverCard.nd.busy && serverUrl.text.trim() !== ""
                                     && serverUser.text.trim() !== "" && serverPassword.text !== ""
                            onClicked: {
                                serverCard.nd.connectTo(serverUrl.text, serverUser.text, serverPassword.text)
                                serverPassword.text = ""
                            }
                        }
                        Button {
                            visible: serverCard.nd.configured
                            text: "Sincronizar ahora"
                            enabled: !serverCard.nd.busy
                            onClicked: serverCard.nd.sync()
                        }
                        Button {
                            visible: serverCard.nd.configured
                            text: "Desconectar…"
                            flat: true
                            onClicked: forgetServerDialog.open()
                        }
                        BusyIndicator {
                            visible: serverCard.nd.busy
                            running: visible
                            implicitWidth: 28
                            implicitHeight: 28
                        }
                        Label {
                            visible: serverCard.nd.busy
                            text: serverCard.nd.configured ? "Sincronizando…" : "Conectando…"
                            opacity: 0.7
                        }
                    }
                }

                SettingsCard {
                    title: "Estadísticas de escucha"
                    subtitle: "Lo más escuchado y cuánto tiempo, por perfil. Todo se queda en este equipo."

                    SwitchRow {
                        name: "Guardar estadísticas"
                        hint: "Desactivadas, no se guarda nada nuevo; lo ya guardado se conserva hasta que lo borres."
                        settingKey: "listeningStats"
                    }
                    SwitchRow {
                        name: "Mostrar en el menú lateral"
                        hint: "Solo en «" + profiles.activeName + "»."
                        settingKey: "showStats"
                    }
                    RowLayout {
                        spacing: 8
                        Button {
                            text: "Ver estadísticas"
                            onClicked: page.win.view = page.win.viewStats
                        }
                        Button {
                            text: "Borrar estadísticas…"
                            flat: true
                            enabled: player.stats.count > 0
                            onClicked: clearStatsDialog.open()
                        }
                        Label {
                            text: (player.stats.count === 1 ? "1 escucha guardada" : player.stats.count + " escuchas guardadas")
                            opacity: 0.5
                            font.pixelSize: 12
                        }
                    }
                }

                SettingsCard {
                    title: "Vaciar biblioteca"
                    subtitle: "Quita todas las canciones, deja de vigilar las carpetas y se desconecta de Navidrome. "
                            + "Los archivos no se borran."
                    Button {
                        text: "Vaciar biblioteca…"
                        enabled: player.playlist.count > 0 || player.library.folders.length > 0
                                 || player.navidrome.configured
                        onClicked: clearLibraryDialog.open()
                    }
                }
            }

            // -------------------------------------------------------------- perfiles
            SettingsPage {
                SettingsCard {
                    title: "Perfiles"
                    subtitle: "Cada perfil tiene su biblioteca, playlists, estadísticas y ajustes. El volumen, la salida "
                            + "de audio y las favoritas son comunes. Cámbialo desde el menú lateral (Ctrl+Shift+P)."

                    Repeater {
                        model: profiles.items
                        RowLayout {
                            id: profileRow
                            required property var modelData
                            readonly property bool current: modelData.id === profiles.active
                            Layout.fillWidth: true
                            spacing: 12

                            Label {
                                text: profileRow.modelData.type === "podcast" ? "\uE7F6" : "\uEC4F"
                                font.family: iconFont
                                font.pixelSize: 18
                                color: profileRow.current ? page.accent : page.fg
                            }
                            ColumnLayout {
                                spacing: 0
                                Label {
                                    text: profileRow.modelData.name
                                }
                                Label {
                                    text: [profileRow.modelData.type === "podcast" ? "Podcast" : "Música",
                                           profileRow.modelData.builtin ? "De fábrica" : "",
                                           profileRow.modelData.id === profiles.defaultProfile ? "Al abrir" : ""]
                                          .filter(s => s).join(" · ")
                                    opacity: 0.5
                                    font.pixelSize: 12
                                }
                            }
                            Item { Layout.fillWidth: true }
                            Label {
                                visible: profileRow.current
                                text: "En uso"
                                color: page.accent
                                font.weight: Font.DemiBold
                            }
                            Button {
                                visible: !profileRow.current
                                text: "Usar"
                                onClicked: page.win.switchProfile(profileRow.modelData.id)
                            }
                            IconButton {
                                glyph: String.fromCharCode(0xE712)  // «Más»
                                size: 14
                                tip: "Más opciones de «" + profileRow.modelData.name + "»"
                                onClicked: profileMenu.popup()
                                Menu {
                                    id: profileMenu
                                    MenuItem {
                                        text: "Renombrar…"
                                        onTriggered: profileManager.rename(profileRow.modelData)
                                    }
                                    MenuItem {
                                        text: "Duplicar…"
                                        onTriggered: profileManager.duplicate(profileRow.modelData)
                                    }
                                    MenuItem {
                                        text: "Exportar…"
                                        onTriggered: profileManager.exportProfile(profileRow.modelData)
                                    }
                                    MenuItem {
                                        text: "Restaurar valores…"
                                        onTriggered: profileManager.restore(profileRow.modelData)
                                    }
                                    // Los de fábrica no se borran: sin la opción (ni su separador)
                                    MenuSeparator {
                                        visible: !profileRow.modelData.builtin
                                        height: visible ? implicitHeight : 0
                                    }
                                    MenuItem {
                                        visible: !profileRow.modelData.builtin
                                        height: visible ? implicitHeight : 0
                                        text: "Eliminar…"
                                        onTriggered: profileManager.remove(profileRow.modelData)
                                    }
                                }
                            }
                        }
                    }

                    RowLayout {
                        Layout.topMargin: 8
                        spacing: 8
                        Button {
                            text: "Nuevo perfil…"
                            highlighted: true
                            onClicked: profileManager.newProfile()
                        }
                        Button {
                            text: "Importar…"
                            onClicked: profileManager.importProfile()
                        }
                    }
                }

                SettingsCard {
                    title: "Secciones de «" + profiles.activeName + "»"
                    subtitle: profiles.activeType === "podcast"
                        ? "Perfil de tipo Podcast: episodios con su progreso, velocidad y saltos de 15 y 30 s."
                        : "Qué se ve en el menú y en las pestañas."

                    SwitchRow {
                        name: profiles.activeType === "podcast" ? "Temporadas" : "Álbumes"
                        hint: profiles.activeType === "podcast"
                            ? "Los episodios agrupados por temporada. También se asigna a mano con «Mover a temporada…»."
                            : "Las canciones agrupadas por álbum, con su portada."
                        settingKey: "showAlbums"
                    }
                    SwitchRow {
                        visible: profiles.activeType !== "podcast"
                        enabled: appSettings.showAlbums
                        Layout.leftMargin: 20
                        name: "Sin clasificar"
                        hint: "Las canciones sin etiqueta de álbum, en una lista aparte. Apagado, solo se ven en Canciones."
                        settingKey: "showUnsorted"
                    }
                    ChoiceRow {
                        visible: profiles.activeType === "podcast"
                        enabled: appSettings.showAlbums
                        Layout.leftMargin: 20
                        name: "Agrupar por"
                        settingKey: "seasonsBy"
                        options: [{ value: "folder", text: "Carpeta" }, { value: "name", text: "Nombre del archivo" }]
                    }
                    Label {
                        visible: profiles.activeType === "podcast" && appSettings.showAlbums
                        Layout.fillWidth: true
                        Layout.leftMargin: 20
                        text: appSettings.seasonsBy === "folder"
                            ? "Cada carpeta con episodios es una temporada, con su nombre."
                            : "La temporada sale del nombre: «T3», «S03E05», «Temporada 3» (o de la subcarpeta). "
                              + "Los que no la dicen quedan en «Sin temporada»."
                        opacity: 0.5
                        font.pixelSize: 12
                        wrapMode: Text.WordWrap
                    }
                    SwitchRow {
                        name: "Letra"
                        hint: "La letra de lo que suena, en su pestaña y en lugar de la portada."
                        settingKey: "showLyrics"
                    }
                }
            }
        }
    }

    SystemPalette { id: sysPalette }
    ProfileManager { id: profileManager }

    // --------------------------------------------------------------- diálogos
    FolderDialog {
        id: libraryFolderDialog
        title: "Agregar carpeta a la biblioteca"
        onAccepted: player.addUrls([selectedFolder])
    }
    Dialog {
        id: removeFolderDialog
        property string folder
        parent: Overlay.overlay
        anchors.centerIn: parent
        modal: true
        title: "¿Quitar esta carpeta?"
        standardButtons: Dialog.Ok | Dialog.Cancel
        Label {
            width: 380
            text: "Sus canciones saldrán de la lista y dejará de vigilarse:\n" + removeFolderDialog.folder
                + "\n\nLos archivos no se borran."
            wrapMode: Text.WrapAnywhere
        }
        onAccepted: player.library.removeFolder(folder)
    }
    Dialog {
        id: forgetServerDialog
        parent: Overlay.overlay
        anchors.centerIn: parent
        modal: true
        title: "¿Desconectar de Navidrome?"
        standardButtons: Dialog.Ok | Dialog.Cancel
        Label {
            width: 380
            text: "Las canciones del servidor saldrán de la lista de «" + profiles.activeName + "». "
                + "En el servidor no se borra nada; si vuelves a conectarte, regresan."
            wrapMode: Text.WordWrap
        }
        onAccepted: player.navidrome.forget()
    }
    Dialog {
        id: clearStatsDialog
        parent: Overlay.overlay
        anchors.centerIn: parent
        modal: true
        title: "¿Borrar las estadísticas de «" + profiles.activeName + "»?"
        standardButtons: Dialog.Ok | Dialog.Cancel
        Label { text: "Se borra lo que has escuchado en este perfil; los demás conservan las suyas. No se puede deshacer." }
        onAccepted: player.stats.clear()
    }
    Dialog {
        id: clearLibraryDialog
        parent: Overlay.overlay
        anchors.centerIn: parent
        modal: true
        title: "¿Vaciar la biblioteca?"
        standardButtons: Dialog.Ok | Dialog.Cancel
        Label { text: "Se quitan todas las canciones y carpetas de Nómada (y el servidor Navidrome). Los archivos no se borran." }
        onAccepted: player.clear()
    }
    // Todos los temas, por grupos; elegir uno lo aplica al momento y el diálogo sigue abierto
    Dialog {
        id: allThemesDialog
        parent: Overlay.overlay
        anchors.centerIn: parent
        width: Math.min(780, parent.width - 80)
        height: Math.min(680, parent.height - 80)
        modal: true
        title: "Todos los temas"
        standardButtons: Dialog.Close

        ScrollView {
            id: allThemesScroll
            anchors.fill: parent
            contentWidth: availableWidth
            clip: true

            ColumnLayout {
                width: allThemesScroll.availableWidth
                spacing: 12

                Repeater {
                    model: [
                        { title: "Oscuros", themes: Themes.dark() },
                        { title: "Claros", themes: Themes.light() },
                    ]
                    ColumnLayout {
                        id: themeGroup
                        required property var modelData
                        Layout.fillWidth: true
                        Layout.bottomMargin: 8
                        spacing: 8

                        Label {
                            text: themeGroup.modelData.title + " · " + themeGroup.modelData.themes.length
                            font.weight: Font.DemiBold
                        }
                        GridLayout {
                            id: groupGrid
                            Layout.fillWidth: true
                            Layout.rightMargin: 12  // sitio para la barra de desplazamiento
                            columns: Math.max(2, Math.min(5, Math.floor(width / 130)))
                            columnSpacing: 12
                            rowSpacing: 12
                            Repeater {
                                model: themeGroup.modelData.themes
                                ThemeTile {
                                    required property var modelData
                                    themeKey: modelData.key
                                    name: modelData.name
                                    bg: modelData.window
                                    surface: modelData.surface
                                    secondary: modelData.secondary
                                    accentColor: modelData.accent
                                    textColor: modelData.text
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}
