import QtQuick
import QtQuick.Controls
import QtQuick.Layouts
import QtQuick.Dialogs
import "util.js" as Util
import "themes.js" as Themes

ApplicationWindow {
    id: win
    width: 1180
    height: 720
    minimumWidth: 860
    minimumHeight: 600
    visible: true
    title: player.currentIndex >= 0 ? Util.join([player.title, player.artist], " — ") : "Nómada"

    // Vista actual: 0 = Canciones, 1 = Álbumes, 2 = Letra (pestañas);
    // 3 = Playlists, 4 = Estadísticas, 5 = Configuración (páginas del menú lateral, con flecha para volver)
    readonly property int viewLyrics: 2
    readonly property int viewPlaylists: 3
    readonly property int viewStats: 4
    readonly property int viewSettings: 5
    property int view: 0
    property int previousView: 0
    // Perfil de tipo Podcast: «Episodios» en lugar de «Canciones», saltos y velocidad
    readonly property bool podcast: profiles.activeType === "podcast"
    readonly property var viewNames: [podcast ? "Episodios" : "Canciones", podcast ? "Temporadas" : "Álbumes",
                                      "Letra", "Playlists",
                                      "Estadísticas", "Configuración"]
    // Secciones que muestra el perfil (Configuración › Perfiles)
    // Álbumes (o Temporadas) tampoco si la biblioteca tiene canciones pero ninguna forma un álbum
    // (o una temporada): «Sin clasificar» / «Sin temporada» solos no cuentan
    function viewShown(v) {
        return v === 1 ? appSettings.showAlbums && (player.playlist.count === 0 || player.albums.realCount > 0)
             : v === 2 ? appSettings.showLyrics
             : v === 4 ? appSettings.showStats : true
    }
    // Si se ocultó la sección que estaba a la vista (o se cambió de perfil), a la primera pestaña
    function fixView() {
        if (!viewShown(previousView))
            previousView = 0
        if (!viewShown(view))
            view = 0
    }
    Connections {
        target: appSettings
        function onChanged() { win.fixView() }
    }
    Connections {
        target: player.albums
        function onRevisionChanged() { win.fixView() }
    }
    readonly property var tabShortcuts: ["Ctrl+1", "Ctrl+2", "Ctrl+3"]
    onViewChanged: if (view < viewLyrics) previousView = view

    // Al abrir: volver a donde se quedó la reproducción.
    // Si sonaba un álbum, se abre ese álbum; si no, la lista de canciones.
    Component.onCompleted: {
        if (player.albumKey === "favorites" || player.albumKey.startsWith("playlist:")) {
            showPlaylist(player.albumKey)
        } else if (player.albumKey !== "" && viewShown(1)) {
            view = 1
            albumsView.openKey = player.albumKey
        }
        if (spectrumWindow.reopen)
            Qt.callLater(spectrumWindow.open)  // estaba abierta al cerrar
    }
    // Al salir, la del visualizador se oculta sin `close()`: así recuerda que estaba abierta
    onClosing: spectrumWindow.hide()

    readonly property bool searchVisible: view === 0 || (view === 1 && albumsView.openKey === "")

    // Mini reproductor: oculta la ventana grande y muestra la flotante
    function enterMini() {
        miniPlayer.show()
        miniPlayer.requestActivate()
        win.hide()
    }
    function exitMini() {
        win.show()
        win.raise()
        win.requestActivate()
        miniPlayer.hide()
    }

    // Alterna entre la letra y la vista anterior
    // Abre una playlist (o Favoritas, clave "favorites")
    function showPlaylist(key) {
        playlistsView.openKey = key
        playlistsView.fromGrid = false
        view = viewPlaylists
    }
    // Flecha atrás / Esc: una playlist abierta desde la cuadrícula vuelve a la cuadrícula
    function goBack() {
        if (view === viewPlaylists && playlistsView.openKey !== "" && playlistsView.fromGrid)
            playlistsView.openKey = ""
        else
            view = previousView
    }
    // Crear (key vacío) o editar una playlist; `path`: canción que se añade al crearla
    // «Mover a temporada…» (perfil Podcast): `paths` uno o varios episodios
    function openSeasonDialog(paths, label) {
        seasonDialog.ask(paths, label)
    }
    function openPlaylistDialog(key, path) {
        playlistDialog.key = key
        playlistDialog.pendingPath = path || ""
        playlistDialog.open()
    }
    readonly property alias trackMenu: trackMenu
    readonly property alias spectrumWindow: spectrumWindow

    // Cambio de perfil: la primera vez se pregunta dónde están sus archivos
    function switchProfile(id) {
        if (id === profiles.active)
            return
        if (profiles.needsLocation(id))
            profileLocationDialog.ask(id)
        else
            profiles.switchTo(id)
    }
    // Otro perfil, otra biblioteca: un álbum o una playlist abiertos ya no tienen sentido.
    // Solo al cambiar de perfil: `profiles.changed` también avisa al renombrar o crear uno.
    readonly property string activeProfile: profiles.active
    onActiveProfileChanged: {
        albumsView.openKey = ""
        playlistsView.openKey = ""
    }

    function toggleLyrics() {
        view = view === viewLyrics ? previousView : viewLyrics
    }

    // Colores compartidos (los demás archivos los leen vía ApplicationWindow.window)
    readonly property color accent: palette.accent
    readonly property color hoverColor: Qt.rgba(palette.windowText.r, palette.windowText.g, palette.windowText.b, 0.06)

    // Tema actual (null = "Sistema": colores de Windows sin cambios)
    readonly property bool dynamicTheme: appSettings.theme === "dynamic"
    readonly property var theme: dynamicTheme ? dynamicColors(dynamicAccent) : Themes.byKey(appSettings.theme)
    readonly property bool customTheme: theme !== null

    // Tema «Dinámico»: el acento sale de la portada y los fondos toman un toque de su tono
    Binding { target: player.coverAccent; property: "active"; value: win.dynamicTheme }
    property color dynamicAccent: player.coverAccent.color !== "" ? player.coverAccent.color : "#ff7a1a"
    Behavior on dynamicAccent { ColorAnimation { duration: 700 } }
    function dynamicColors(a) {
        const h = Math.max(0, a.hslHue)  // -1 en grises
        const s = a.hslSaturation
        return { window: Qt.hsla(h, s * 0.35, 0.06, 1), surface: Qt.hsla(h, s * 0.3, 0.11, 1),
                 secondary: Qt.hsla(h, s * 0.3, 0.2, 1), accent: a, text: Qt.hsla(h, 0.15, 0.94, 1) }
    }

    // ------------------------------------------------------------- temas propios
    // Con `when` en falso, cada Binding devuelve el color original del sistema.
    Binding { target: win.palette; property: "window";          value: win.theme ? win.theme.window : "";    when: win.customTheme }
    Binding { target: win.palette; property: "base";            value: win.theme ? win.theme.surface : "";   when: win.customTheme }
    Binding { target: win.palette; property: "alternateBase";   value: win.theme ? win.theme.surface : "";   when: win.customTheme }
    Binding { target: win.palette; property: "button";          value: win.theme ? win.theme.secondary : ""; when: win.customTheme }
    Binding { target: win.palette; property: "mid";             value: win.theme ? win.theme.secondary : ""; when: win.customTheme }
    Binding { target: win.palette; property: "accent";          value: win.theme ? win.theme.accent : "";    when: win.customTheme }
    Binding { target: win.palette; property: "highlight";       value: win.theme ? win.theme.accent : "";    when: win.customTheme }
    Binding { target: win.palette; property: "highlightedText"; value: win.theme ? win.theme.window : "";    when: win.customTheme }
    Binding { target: win.palette; property: "windowText";      value: win.theme ? win.theme.text : "";      when: win.customTheme }
    Binding { target: win.palette; property: "text";            value: win.theme ? win.theme.text : "";      when: win.customTheme }
    Binding { target: win.palette; property: "buttonText";      value: win.theme ? win.theme.text : "";      when: win.customTheme }

    // ------------------------------------------------------------------ atajos
    Shortcut { sequence: "Space"; onActivated: player.togglePlay() }
    Shortcut { sequences: ["Media Play", "Media Pause", "Toggle Media Play/Pause"]; onActivated: player.togglePlay() }
    Shortcut { sequences: ["Ctrl+Right", "Media Next"]; onActivated: player.next() }
    Shortcut { sequences: ["Ctrl+Left", "Media Previous"]; onActivated: player.previous() }
    Shortcut { sequence: "Right"; onActivated: player.seek(player.position + 5000) }
    Shortcut { sequence: "Left"; onActivated: player.seek(Math.max(0, player.position - 5000)) }
    Shortcut { sequence: "Ctrl+Up"; onActivated: player.volume = Math.min(1, player.volume + 0.05) }
    Shortcut { sequence: "Ctrl+Down"; onActivated: player.volume = Math.max(0, player.volume - 0.05) }
    Shortcut { sequence: "M"; onActivated: player.muted = !player.muted }
    Shortcut { sequence: "Ctrl+1"; onActivated: win.view = 0 }
    Shortcut { sequence: "Ctrl+2"; enabled: win.viewShown(1); onActivated: win.view = 1 }
    Shortcut { sequence: "Ctrl+3"; enabled: appSettings.showLyrics; onActivated: win.toggleLyrics() }
    Shortcut {
        sequence: "Ctrl+4"
        enabled: appSettings.showStats
        onActivated: win.view = win.view === win.viewStats ? win.previousView : win.viewStats
    }
    Shortcut { sequence: "Ctrl+5"; onActivated: spectrumWindow.toggle() }
    Shortcut { sequence: "Ctrl+P"; onActivated: win.showPlaylist("") }
    Shortcut { sequence: "Ctrl+Shift+P"; onActivated: sideMenu.openProfiles() }
    Shortcut { sequence: "Ctrl+Q"; onActivated: queuePanel.visible ? queuePanel.close() : queuePanel.open() }
    Shortcut { sequence: "Ctrl+I"; onActivated: if (player.currentIndex >= 0) infoDialog.open() }
    Shortcut { sequence: "Ctrl+,"; onActivated: win.view = win.view === win.viewSettings ? win.previousView : win.viewSettings }
    Shortcut { sequence: "Escape"; enabled: win.view > win.viewLyrics; onActivated: win.goBack() }
    // Alterna. También actúa con el foco en el mini (es ventana hija de esta), así que no le pongas
    // otro Ctrl+M allí: dos atajos iguales se vuelven ambiguos y ninguno se dispara.
    Shortcut { sequence: "Ctrl+M"; onActivated: miniPlayer.visible ? win.exitMini() : win.enterMini() }
    Shortcut { sequences: [StandardKey.Open]; onActivated: fileDialog.open() }
    Shortcut {
        sequences: [StandardKey.Find]
        onActivated: {
            if (!win.searchVisible) view = 0
            searchField.forceActiveFocus()
            searchField.selectAll()
        }
    }

    // ------------------------------------------------------- diálogos y menú
    FileDialog {
        id: fileDialog
        title: "Agregar canciones"
        fileMode: FileDialog.OpenFiles
        nameFilters: ["Audio (*.mp3 *.flac *.ogg *.oga *.opus *.m4a *.mp4 *.aac *.wav *.wma *.aiff *.aif)",
                      "Todos los archivos (*)"]
        onAccepted: player.addUrls(selectedFiles)
    }
    FolderDialog {
        id: folderDialog
        title: "Agregar carpeta"
        onAccepted: player.addUrls([selectedFolder])
    }
    InfoDialog { id: infoDialog }
    ProfileLocationDialog { id: profileLocationDialog }
    SeasonDialog { id: seasonDialog }
    QueuePanel { id: queuePanel; height: win.height }
    TrackMenu { id: trackMenu; objectName: "trackMenu"; appWindow: win }
    PlaylistDialog {
        id: playlistDialog
        // Creada desde la pestaña Playlists: abrirla; desde una canción: quedarse donde se está
        onCreated: (key) => { if (win.view === win.viewPlaylists) win.showPlaylist(key) }
    }
    MiniPlayer { id: miniPlayer; mainWindow: win }
    SpectrumWindow { id: spectrumWindow; mainWindow: win }

    SideMenu {
        id: sideMenu
        height: win.height
        currentView: win.view
        onViewSelected: (v) => { if (v === win.viewPlaylists) win.showPlaylist(""); else win.view = v }
        onAddFilesRequested: fileDialog.open()
        onAddFolderRequested: folderDialog.open()
        onSettingsRequested: win.view = win.viewSettings
        onStatsRequested: win.view = win.viewStats
        onFavoritesRequested: win.showPlaylist("favorites")
        onQueueRequested: queuePanel.open()
        onMiniRequested: win.enterMini()
        onVisualizerRequested: spectrumWindow.open()
        onProfileChosen: (id) => win.switchProfile(id)
    }

    // ------------------------------------------------------------------ layout
    RowLayout {
        anchors.fill: parent
        spacing: 0

        NowPlaying {
            Layout.fillHeight: true
            Layout.preferredWidth: Math.max(320, win.width * 0.38)
            onInfoRequested: infoDialog.open()
            onQueueRequested: queuePanel.open()
            lyricsShown: win.view === win.viewLyrics
            onLyricsToggled: win.toggleLyrics()

            IconButton {
                anchors.left: parent.left
                anchors.top: parent.top
                anchors.margins: 10
                glyph: ""
                size: 18
                tip: "Menú"
                onClicked: sideMenu.open()
            }
        }

        Rectangle {
            Layout.fillHeight: true
            Layout.preferredWidth: 1
            color: win.hoverColor
        }

        Item {
            Layout.fillWidth: true
            Layout.fillHeight: true

            // Portada difuminada de fondo en Canciones y en Letra
            LyricsBackdrop {
                anchors.fill: parent
                opacity: win.view === 0 || win.view === win.viewLyrics ? 1 : 0
                visible: opacity > 0
                Behavior on opacity { NumberAnimation { duration: 400 } }
            }

            ColumnLayout {
                anchors.fill: parent
                spacing: 0

                RowLayout {
                    Layout.fillWidth: true
                    Layout.leftMargin: 28
                    Layout.rightMargin: 24
                    Layout.topMargin: 18
                    Layout.bottomMargin: 10

                    IconButton {
                        visible: win.view > win.viewLyrics
                        glyph: ""  // flecha atrás
                        readonly property bool toGrid: win.view === win.viewPlaylists && playlistsView.openKey !== "" && playlistsView.fromGrid
                        tip: "Volver a " + (toGrid ? "Playlists" : win.viewNames[win.previousView]) + " (Esc)"
                        onClicked: win.goBack()
                    }
                    Label {
                        visible: win.view > win.viewLyrics
                        text: win.view === win.viewPlaylists && playlistsView.favorites ? "Favoritas" : win.viewNames[win.view]
                        font.pixelSize: 24
                        font.bold: true
                    }
                    // Navegación principal: el título de cada vista es también su pestaña
                    Row {
                        visible: win.view <= win.viewLyrics
                        spacing: 18
                        Repeater {
                            model: 3
                            Label {
                                id: tab
                                required property int index
                                readonly property bool current: win.view === index
                                visible: win.viewShown(index)
                                text: win.viewNames[index]
                                font.pixelSize: 22
                                font.bold: true
                                opacity: current ? 1 : tabHover.hovered ? 0.8 : 0.45
                                Behavior on opacity { NumberAnimation { duration: 120 } }
                                Accessible.role: Accessible.PageTab
                                Accessible.name: text

                                HoverHandler { id: tabHover; cursorShape: Qt.PointingHandCursor }
                                TapHandler {
                                    onTapped: {
                                        // Pulsar «Álbumes» dentro de un álbum vuelve a la cuadrícula
                                        if (tab.index === 1 && win.view === 1) albumsView.openKey = ""
                                        win.view = tab.index
                                    }
                                }
                                ToolTip.text: win.tabShortcuts[index]
                                ToolTip.visible: tabHover.hovered && !current
                                ToolTip.delay: 600

                                Rectangle {
                                    visible: tab.current
                                    anchors.top: parent.bottom
                                    anchors.topMargin: 2
                                    anchors.horizontalCenter: parent.horizontalCenter
                                    width: 18
                                    height: 3
                                    radius: 1.5
                                    color: win.accent
                                }
                            }
                        }
                    }
                    Item { Layout.fillWidth: true }

                    // Buscador: en Canciones y en la cuadrícula de Álbumes (no dentro de un álbum ni en Letra)
                    SearchField {
                        id: searchField
                        // Se encoge (hasta 160) cuando la ventana es estrecha
                        Layout.fillWidth: true
                        Layout.preferredWidth: 320
                        Layout.maximumWidth: 320
                        Layout.minimumWidth: 160
                        visible: win.searchVisible
                        placeholderText: win.view === 1 ? (win.podcast ? "Buscar temporadas o episodios"
                                                                    : "Buscar álbumes, artistas o canciones")
                                       : win.podcast ? "Buscar episodios"
                                       : "Buscar canciones, artistas o álbumes"
                        onTextChanged: {
                            songSearch.filterText = text
                            albumSearch.filterText = text
                        }
                    }
                }

                StackLayout {
                    Layout.fillWidth: true
                    Layout.fillHeight: true
                    currentIndex: win.view

                    SongsView {
                        onAddFolderRequested: folderDialog.open()
                        onSongChosen: searchField.text = ""  // clear() no se ve desde fuera de SearchField
                    }
                    AlbumsView {
                        id: albumsView
                        onAddFolderRequested: folderDialog.open()
                    }
                    LyricsView {}
                    PlaylistsView { id: playlistsView }
                    StatsView {}
                    SettingsView {}
                }

                // Visualizador acoplado al pie de las tres pestañas (no en las páginas del menú)
                SpectrumDock {
                    Layout.fillWidth: true
                    Layout.preferredHeight: implicitHeight
                    Layout.leftMargin: 12   // alineado con el borde de las filas de la lista
                    Layout.rightMargin: 12
                    Layout.bottomMargin: 12
                    maxHeight: Math.max(minHeight, win.height * 0.35)
                    visible: appSettings.visualizer && win.view <= win.viewLyrics
                    onDetachRequested: spectrumWindow.open()
                }
            }
        }
    }

    // ---------------------------------------------------------- arrastrar/soltar
    DropArea {
        id: dropArea
        anchors.fill: parent
        onDropped: (event) => {
            if (event.hasUrls) {
                player.addUrls(event.urls)
                event.accept()
            }
        }
    }
    Rectangle {
        anchors.fill: parent
        visible: dropArea.containsDrag
        color: Qt.rgba(0, 0, 0, 0.6)
        border.width: 3
        border.color: win.accent
        Label {
            anchors.centerIn: parent
            text: "Suelta para agregar a la lista"
            font.pixelSize: 24
            color: "white"
        }
    }
}
