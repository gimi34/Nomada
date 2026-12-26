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
    // 3 = Playlists, 4 = Estadísticas, 5 = Configuración, 6 = Historial (páginas del menú lateral,
    // con flecha para volver)
    readonly property int viewLyrics: 2
    readonly property int viewPlaylists: 3
    readonly property int viewStats: 4
    readonly property int viewSettings: 5
    readonly property int viewHistory: 6
    property int view: 0
    property int previousView: 0
    // Perfil de tipo Podcast: «Episodios» en lugar de «Canciones», saltos y velocidad
    readonly property bool podcast: profiles.activeType === "podcast"
    readonly property var viewNames: [podcast ? "Episodios" : "Canciones", podcast ? "Temporadas" : "Álbumes",
                                      "Letra", "Playlists",
                                      "Estadísticas", "Configuración", "Historial"]
    // Secciones que muestra el perfil (Configuración › Perfiles)
    // Álbumes (o Temporadas) tampoco si la biblioteca tiene canciones pero ninguna forma un álbum
    // (o una temporada): «Sin clasificar» / «Sin temporada» solos no cuentan
    function viewShown(v) {
        return v === 1 ? appSettings.showAlbums && (player.playlist.count === 0 || player.albums.realCount > 0)
             : v === 2 ? appSettings.showLyrics
             : v === 4 || v === 6 ? appSettings.showStats : true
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
        applyTheme()
        if (player.albumKey === "favorites" || player.albumKey.startsWith("playlist:")
                || player.albumKey.startsWith("smart:")) {
            showPlaylist(player.albumKey)
        } else if (player.albumKey !== "" && viewShown(1)) {
            view = 1
            albumsView.openKey = player.albumKey
        }
        if (spectrumWindow.reopen)
            Qt.callLater(spectrumWindow.open)  // estaba abierta al cerrar
    }
    // Al salir, la del visualizador se oculta sin `close()`: así recuerda que estaba abierta.
    // Con el icono de la bandeja (Configuración → Personalización), cerrar solo esconde la ventana y la
    // música sigue; Nómada termina con «Salir» en el menú del icono.
    onClosing: (close) => {
        spectrumWindow.hide()
        if (tray.available && appSettings.closeToTray) {
            close.accepted = false
            win.hide()
            tray.hiddenToTray()
        } else {
            Qt.quit()  // sin icono en la bandeja no hay otra forma de volver
        }
    }
    // Desde el icono de la bandeja
    Connections {
        target: tray
        function onShowRequested() {
            win.exitMini()
            if (spectrumWindow.reopen && !spectrumWindow.visible)
                spectrumWindow.open()
        }
        function onMiniRequested() {
            if (!miniPlayer.visible)
                win.enterMini()
        }
    }

    readonly property bool searchVisible: view === 0 || (view === 1 && albumsView.openKey === "")

    // Mini reproductor: oculta la ventana grande y muestra la flotante
    function enterMini() {
        if (playerFull)
            toggleFullPlayer()  // al volver, la ventana como estaba antes de la pantalla completa
        miniPlayer.open()
        win.hide()
    }

    // Pantalla completa de reproducción (F11): solo el panel de reproducción, en toda la pantalla
    readonly property bool playerFull: visibility === Window.FullScreen
    // Mientras suena, tras unos segundos sin mover el ratón se ocultan los controles y el cursor
    // (Configuración → Personalización → Pantalla completa). Al moverlo, vuelven.
    property bool controlsHidden: false
    function wake() {
        controlsHidden = false
        if (idleTimer.running)
            idleTimer.restart()
    }
    // Solo cuenta si el ratón se movió de verdad: Qt repite la última posición cuando cambia lo que hay
    // debajo (p. ej. al aparecer la capa que esconde el cursor), y eso no debe mostrar los controles
    property point lastMouse: Qt.point(-100, -100)
    function mouseMoved(p) {
        if (Math.abs(p.x - lastMouse.x) + Math.abs(p.y - lastMouse.y) < 3)
            return
        lastMouse = p
        wake()
    }
    onPlayerFullChanged: wake()
    Timer {
        id: idleTimer
        interval: 3000
        running: win.playerFull && appSettings.fullAutoHide && player.playing && !win.controlsHidden
        onTriggered: win.controlsHidden = true
    }
    Connections {
        target: player
        function onPlayingChanged() { if (!player.playing) win.wake() }  // en pausa, los controles a la vista
    }
    // Cualquier movimiento del ratón sobre la ventana reinicia la cuenta
    HoverHandler {
        enabled: win.playerFull
        onPointChanged: win.mouseMoved(point.scenePosition)
    }
    property bool wasMaximized: false
    function toggleFullPlayer() {
        if (playerFull) {
            if (wasMaximized) showMaximized(); else showNormal()
        } else {
            wasMaximized = visibility === Window.Maximized
            sideMenu.close()
            showFullScreen()
        }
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
    // `paths`: varias canciones que se añaden al crearla (p. ej. guardar la cola como playlist)
    function openPlaylistDialog(key, path, paths) {
        playlistDialog.key = key
        playlistDialog.pendingPath = path || ""
        playlistDialog.pendingPaths = paths || []
        playlistDialog.open()
    }
    // Información técnica de una canción (desde su menú); sin `path`, la que suena
    function openTrackInfo(path) {
        infoDialog.openFor(path || "")
    }
    readonly property alias trackMenu: trackMenu
    readonly property alias spectrumWindow: spectrumWindow

    // Cambio de perfil: la primera vez se pregunta dónde están sus archivos
    function switchProfile(id) {
        if (id === profiles.active)
            return
        if (profiles.needsLocation(id))
            profileLocationDialog.ask(id)
        else if (profiles.slowSwitch(id))
            profileLoading.start(id)  // tardará: primero se dibuja el aviso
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

    // En pantalla completa, muestra u oculta la letra de al lado de la portada; si no, la pestaña Letra
    function toggleLyrics() {
        if (playerFull)
            appSettings.fullLyrics = !appSettings.fullLyrics
        else
            view = view === viewLyrics ? previousView : viewLyrics
    }

    // Escala de diseño (usar estos valores en todas las vistas; los colores salen siempre del tema):
    //   texto        opacidad 1 (principal), 0.7 (secundario), 0.5 (apagado)
    //   tamaños      11 (diminuto), 12 (secundario), 14 (cuerpo), 16 (título de tarjeta),
    //                22 (título de vista y canción), 28 (título de álbum o playlist, cifras)
    //   peso         normal o Font.DemiBold; la selección se marca con el fondo, no con negrita
    //   espaciado    múltiplos de 4
    //   radios       4 (miniaturas), 8 (filas y controles), 12 (tarjetas), 16 (portada grande)
    //   transparencia sobre el texto: 0.04 superficie, 0.06 hover y líneas, 0.08 bordes,
    //                0.15 pistas de barras; sobre el acento: 0.16 selección
    //   acento       solo selección, progreso y la acción principal
    // Exentos a propósito: el visualizador, el medidor de canales, la vista de letra y la etiqueta HI-RES.

    // Colores compartidos (los demás archivos los leen vía ApplicationWindow.window)
    readonly property color accent: palette.accent
    readonly property color hoverColor: Qt.rgba(palette.windowText.r, palette.windowText.g, palette.windowText.b, 0.06)

    // Tema actual (null = "Sistema": colores de Windows sin cambios)
    readonly property bool dynamicTheme: appSettings.theme === "dynamic"
    readonly property var theme: dynamicTheme ? dynamicColors(dynamicAccent, dynamicBase)
                                              : Themes.byKey(appSettings.theme)
    readonly property bool customTheme: theme !== null

    // Tema «Dinámico»: de la portada salen el acento y el tono de los fondos (el que más
    // superficie ocupa; gris si la portada es en blanco y negro). Sin portada: naranja.
    Binding { target: player.coverAccent; property: "active"; value: win.dynamicTheme }
    property color dynamicAccent: player.coverAccent.color !== "" ? player.coverAccent.color : "#ff7a1a"
    property color dynamicBase: player.coverAccent.base !== "" ? player.coverAccent.base : "#ff7a1a"
    function dynamicColors(a, b) {
        const h = Math.max(0, b.hslHue)  // -1 en grises
        const s = b.hslSaturation
        return { window: Qt.hsla(h, s * 0.5, 0.065, 1), surface: Qt.hsla(h, s * 0.45, 0.12, 1),
                 secondary: Qt.hsla(h, s * 0.4, 0.21, 1), accent: a, text: Qt.hsla(h, s * 0.2, 0.94, 1) }
    }

    // ------------------------------------------------------------- temas propios
    // Cada color que cambia en la paleta de la ventana recorre toda la interfaz (~40 ms): los 11 por
    // separado congelaban medio segundo. Se arman aparte y se asignan de una vez. Son dos que se
    // turnan porque la ventana queda enlazada a la que se le asignó: si se cambiara esa, cada color
    // volvería a recorrer la interfaz. Están fuera del árbol (sin hijos): cambiarlas no cuesta nada.
    property bool paletteSlot: false
    readonly property Item paletteA: Item {}
    readonly property Item paletteB: Item {}
    function applyTheme() {
        const t = win.theme
        if (!t) {
            win.palette = undefined  // "Sistema": los colores de Windows
            return
        }
        const p = (paletteSlot ? paletteA : paletteB).palette
        paletteSlot = !paletteSlot
        p.window = t.window
        p.base = t.surface
        p.alternateBase = t.surface
        p.button = t.secondary
        p.mid = t.secondary
        p.accent = t.accent
        p.highlight = t.accent
        p.highlightedText = t.window
        p.windowText = t.text
        p.text = t.text
        p.buttonText = t.text
        win.palette = p
    }
    onThemeChanged: Qt.callLater(win.applyTheme)  // los cambios seguidos se aplican una sola vez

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
    Shortcut {
        sequence: "Ctrl+H"
        enabled: appSettings.showStats
        onActivated: win.view = win.view === win.viewHistory ? win.previousView : win.viewHistory
    }
    Shortcut { sequence: "Ctrl+5"; onActivated: spectrumWindow.toggle() }
    Shortcut { sequence: "Ctrl+P"; onActivated: win.showPlaylist("") }
    Shortcut { sequence: "Ctrl+Shift+P"; onActivated: sideMenu.openProfiles() }
    Shortcut { sequence: "Ctrl+Q"; onActivated: queuePanel.visible ? queuePanel.close() : queuePanel.open() }
    Shortcut { sequence: "Ctrl+I"; onActivated: if (player.currentIndex >= 0) infoDialog.openFor("") }
    Shortcut { sequence: "Ctrl+,"; onActivated: win.view = win.view === win.viewSettings ? win.previousView : win.viewSettings }
    Shortcut { sequence: "Escape"; enabled: win.view > win.viewLyrics && !win.playerFull; onActivated: win.goBack() }
    // `win.active`: con el foco en el mini (ventana hija) no deben actuar
    Shortcut { sequence: "F11"; enabled: win.active; onActivated: win.toggleFullPlayer() }
    Shortcut { sequence: "Escape"; enabled: win.playerFull && win.active; onActivated: win.toggleFullPlayer() }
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
        onHistoryRequested: win.view = win.viewHistory
        onFavoritesRequested: win.showPlaylist("favorites")
        onQueueRequested: queuePanel.open()
        onMiniRequested: win.enterMini()
        onFullScreenRequested: win.toggleFullPlayer()
        onVisualizerRequested: spectrumWindow.open()
        onProfileChosen: (id) => win.switchProfile(id)
    }

    // ------------------------------------------------------------------ layout
    RowLayout {
        anchors.fill: parent
        spacing: 0

        NowPlaying {
            Layout.fillHeight: true
            Layout.fillWidth: win.playerFull
            Layout.preferredWidth: Math.max(320, win.width * 0.38)
            fullScreen: win.playerFull
            sideReserve: sideLyrics.shown ? sideLyrics.width : 0
            controlsHidden: win.controlsHidden
            menuOpen: sideMenu.visible
            onInfoRequested: infoDialog.openFor("")
            onQueueRequested: queuePanel.open()
            lyricsShown: win.playerFull ? sideLyrics.shown : win.view === win.viewLyrics
            onLyricsToggled: win.toggleLyrics()

            IconButton {
                anchors.left: parent.left
                anchors.top: parent.top
                anchors.margins: 12
                glyph: ""
                size: 18
                tip: "Menú"
                visible: !win.playerFull
                onClicked: sideMenu.open()
            }
            IconButton {
                anchors.right: fullScreenButton.left
                anchors.top: parent.top
                anchors.topMargin: 12
                visible: win.playerFull
                opacity: win.controlsHidden ? 0 : 1
                Behavior on opacity { NumberAnimation { duration: 300 } }
                glyph: ""
                size: 18
                checked: appSettings.visualizer
                tip: appSettings.visualizer ? "Ocultar el visualizador" : "Mostrar el visualizador"
                onClicked: appSettings.visualizer = !appSettings.visualizer
                Accessible.name: tip
            }
            IconButton {
                id: fullScreenButton
                anchors.right: parent.right
                anchors.top: parent.top
                anchors.margins: 12
                opacity: win.controlsHidden ? 0 : 1
                Behavior on opacity { NumberAnimation { duration: 300 } }
                glyph: win.playerFull ? "" : ""
                size: 18
                tip: win.playerFull ? "Salir de pantalla completa (Esc)" : "Pantalla completa (F11)"
                onClicked: win.toggleFullPlayer()
                Accessible.name: win.playerFull ? "Salir de pantalla completa" : "Pantalla completa"
            }
        }

        Rectangle {
            Layout.fillHeight: true
            Layout.preferredWidth: 1
            visible: !win.playerFull
            color: win.hoverColor
        }

        Item {
            Layout.fillWidth: true
            Layout.fillHeight: true
            visible: !win.playerFull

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
                    Layout.topMargin: 16
                    Layout.bottomMargin: 12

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
                        font.pixelSize: 22
                        font.weight: Font.DemiBold
                    }
                    // Navegación principal: el título de cada vista es también su pestaña
                    Row {
                        visible: win.view <= win.viewLyrics
                        spacing: 16
                        Repeater {
                            model: 3
                            Label {
                                id: tab
                                required property int index
                                readonly property bool current: win.view === index
                                visible: win.viewShown(index)
                                text: win.viewNames[index]
                                font.pixelSize: 22
                                font.weight: Font.DemiBold
                                opacity: current ? 1 : tabHover.hovered ? 0.7 : 0.5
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
                    HistoryView {}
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

    // Visualizador de fondo en la parte de abajo de la pantalla completa de reproducción: detrás del panel
    // (z: -1, no le quita sitio) y tenue para que se lea lo de encima. Se ve con el mismo ajuste que el panel de las pestañas (appSettings.visualizer)
    // y solo analiza mientras se ve. Clic derecho en una zona libre: colores.
    SpectrumDisplay {
        id: fullSpectrum
        visible: win.playerFull && appSettings.visualizer
        z: -1
        anchors.left: parent.left
        anchors.right: parent.right
        anchors.bottom: parent.bottom
        height: Math.round(win.height * 0.4)
        radius: 0
        border.width: 0
        opacity: 0.22
        accent: win.accent

        TapHandler {
            acceptedButtons: Qt.RightButton
            onTapped: (point) => fullSpectrumMenu.popup(point.position.x, point.position.y)
        }
        Menu {
            id: fullSpectrumMenu
            SpectrumThemeMenu {}
            MenuSeparator {}
            MenuItem { text: "Ocultar el visualizador"; onTriggered: appSettings.visualizer = false }
        }
    }

    // Letra a la derecha de la portada en la pantalla completa, si la canción la tiene sincronizada
    // (una letra sin tiempos no sigue la canción; esa se ve en la pestaña Letra)
    // (Configuración → Personalización → Pantalla completa; el perfil puede ocultar la letra)
    Loader {
        id: sideLyrics
        readonly property bool shown: win.playerFull && appSettings.fullLyrics && appSettings.showLyrics
                                      && player.lyrics.length > 0 && player.lyricsSynced
        // Aparece y se va con un fundido (sigue creada mientras se desvanece)
        active: shown || opacity > 0
        visible: opacity > 0
        opacity: shown ? 1 : 0
        Behavior on opacity { NumberAnimation { duration: 450; easing.type: Easing.InOutCubic } }
        anchors.right: parent.right
        anchors.top: parent.top
        anchors.bottom: parent.bottom
        anchors.topMargin: 64     // deja libres los botones de la esquina
        anchors.bottomMargin: 40
        anchors.rightMargin: 24
        width: Math.round(win.width * 0.5)
        sourceComponent: LyricsView {}
    }

    // Controles ocultos: una capa encima de todo esconde el cursor; al mover el ratón vuelven los controles.
    // Los clics pasan a lo de abajo.
    MouseArea {
        anchors.fill: parent
        z: 10
        visible: win.controlsHidden
        hoverEnabled: true
        cursorShape: Qt.BlankCursor
        onPositionChanged: (mouse) => win.mouseMoved(Qt.point(mouse.x, mouse.y))
        onPressed: (mouse) => { win.wake(); mouse.accepted = false }
    }

    // Pantalla de carga del cambio de perfil. Solo cuando tardará (sus canciones no están en la caché
    // de etiquetas, p. ej. la primera vez): mientras se abren los archivos la ventana no puede dibujar,
    // así que el aviso se pinta antes y el cambio empieza en el fotograma siguiente.
    Rectangle {
        id: profileLoading
        property string profileId: ""
        property string profileName: ""
        function start(id) {
            const info = profiles.items.find(p => p.id === id)
            profileName = info ? info.name : ""
            profileId = id
            opacity = 1
            switchTimer.start()
        }
        anchors.fill: parent
        z: 100
        visible: opacity > 0
        opacity: 0
        // Aparece de golpe (la ventana se congelará a mitad del fundido); se desvanece al terminar
        Behavior on opacity { enabled: profileLoading.profileId === ""; NumberAnimation { duration: 250 } }
        color: Qt.rgba(win.palette.window.r, win.palette.window.g, win.palette.window.b, 0.94)

        Timer {
            id: switchTimer
            interval: 80  // da tiempo a que el aviso llegue a la pantalla
            onTriggered: {
                profiles.switchTo(profileLoading.profileId)
                profileLoading.profileId = ""
                profileLoading.opacity = 0
            }
        }
        MouseArea {  // nada de clics ni teclas a lo de abajo mientras tanto
            anchors.fill: parent
            hoverEnabled: true
            acceptedButtons: Qt.AllButtons
            onWheel: (wheel) => wheel.accepted = true
        }
        ColumnLayout {
            anchors.centerIn: parent
            width: Math.min(parent.width - 48, 420)
            spacing: 12
            BusyIndicator {
                Layout.alignment: Qt.AlignHCenter
                running: profileLoading.visible
            }
            Label {
                Layout.fillWidth: true
                text: profileLoading.profileName !== "" ? "Cargando el perfil «" + profileLoading.profileName + "»…"
                                                        : "Cargando el perfil…"
                font.pixelSize: 20
                font.weight: Font.DemiBold
                horizontalAlignment: Text.AlignHCenter
                wrapMode: Text.Wrap
            }
            Label {
                Layout.fillWidth: true
                text: "La primera vez se leen las etiquetas de todas sus canciones. Puede tardar unos segundos."
                opacity: 0.7
                horizontalAlignment: Text.AlignHCenter
                wrapMode: Text.Wrap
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
            font.pixelSize: 22
            color: "white"
        }
    }
}
