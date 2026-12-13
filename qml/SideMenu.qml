import QtQuick
import QtQuick.Controls
import QtQuick.Layouts

// Menú de hamburguesa: navegación, acciones y configuración.
Drawer {
    id: menu
    property int currentView: 0
    signal viewSelected(int view)
    signal addFilesRequested()
    signal addFolderRequested()
    signal settingsRequested()
    signal statsRequested()
    signal historyRequested()
    signal favoritesRequested()
    signal queueRequested()
    signal miniRequested()
    signal fullScreenRequested()
    signal visualizerRequested()
    signal profileChosen(string id)

    width: 280
    edge: Qt.LeftEdge

    function pick(action) {
        close()
        action()
    }

    // Ctrl+Shift+P: abre el menú con la lista de perfiles desplegada
    function openProfiles() {
        open()
        profileBox.forceActiveFocus()
        profileBox.popup.open()
    }

    component Separator: Rectangle {
        Layout.fillWidth: true
        Layout.leftMargin: 20
        Layout.rightMargin: 20
        Layout.topMargin: 8
        Layout.bottomMargin: 8
        implicitHeight: 1
        color: ApplicationWindow.window ? ApplicationWindow.window.hoverColor : "gray"
    }

    // Más cerca de sus filas que del grupo de arriba, para que cada grupo se lea junto
    component Section: Label {
        Layout.leftMargin: 24
        Layout.topMargin: 12
        Layout.bottomMargin: 4
        opacity: 0.5
        font.pixelSize: 12
        font.weight: Font.DemiBold
    }

    ColumnLayout {
        anchors.fill: parent
        anchors.topMargin: 8
        spacing: 2

        RowLayout {
            Layout.leftMargin: 12
            Layout.bottomMargin: 12
            spacing: 8
            IconButton {
                glyph: ""
                tip: "Cerrar menú"
                onClicked: menu.close()
            }
            AppLogo {
                Layout.preferredWidth: 30
                Layout.preferredHeight: 30
            }
            Label {
                text: "Nómada"
                font.pixelSize: 16
                font.weight: Font.DemiBold
            }
        }

        Section { text: "Perfil" }
        ComboBox {
            id: profileBox
            Layout.fillWidth: true
            Layout.leftMargin: 16
            Layout.rightMargin: 16
            Layout.bottomMargin: 8
            model: profiles.items
            textRole: "name"
            valueRole: "id"
            // Con `count` se recalcula al llegar la lista: al abrir, indexOfValue() aún daba -1 (en blanco)
            currentIndex: { count; return indexOfValue(profiles.active) }
            Accessible.name: "Perfil (Ctrl+Shift+P)"
            ToolTip.text: "Cambiar de perfil (Ctrl+Shift+P)"
            ToolTip.visible: hovered && !popup.visible
            ToolTip.delay: 600
            onActivated: (index) => {
                const id = valueAt(index)
                // El cambio puede cancelarse (diálogo de ubicación): siempre muestra el activo
                currentIndex = Qt.binding(() => { count; return indexOfValue(profiles.active) })
                menu.pick(() => menu.profileChosen(id))
            }
        }

        Section { text: "Biblioteca" }
        Repeater {
            // `view`: número de vista en Main.qml (0 Canciones, 1 Álbumes, 2 Letra, 3 Playlists)
            model: [
                { glyph: "\uEC4F", text: profiles.activeType === "podcast" ? "Episodios" : "Canciones",
                  key: "Ctrl+1", view: 0 },
                { glyph: "\uE93C", text: profiles.activeType === "podcast" ? "Temporadas" : "Álbumes",
                  key: "Ctrl+2", view: 1 },
                { glyph: "\uE720", text: "Letra",     key: "Ctrl+3", view: 2 },
                { glyph: "\uE90B", text: "Playlists", key: "Ctrl+P", view: 3 },
            ]
            MenuRow {
                required property var modelData
                Layout.fillWidth: true
                // Sin las secciones que el perfil oculta
                visible: ApplicationWindow.window ? ApplicationWindow.window.viewShown(modelData.view) : true
                glyph: modelData.glyph
                text: modelData.text
                shortcut: modelData.key
                selected: menu.currentView === modelData.view
                onClicked: menu.pick(() => menu.viewSelected(modelData.view))
            }
        }
        MenuRow {
            Layout.fillWidth: true
            glyph: "\uE00B"
            text: "Favoritas"
            onClicked: menu.pick(menu.favoritesRequested)
        }
        MenuRow {
            Layout.fillWidth: true
            glyph: "\uE9D2"
            visible: appSettings.showStats
            text: "Estadísticas"
            shortcut: "Ctrl+4"
            selected: menu.currentView === 4
            onClicked: menu.pick(menu.statsRequested)
        }
        MenuRow {
            Layout.fillWidth: true
            glyph: ""
            visible: appSettings.showStats
            text: "Historial"
            shortcut: "Ctrl+H"
            selected: menu.currentView === 6
            onClicked: menu.pick(menu.historyRequested)
        }
        MenuRow {
            Layout.fillWidth: true
            glyph: ""
            text: "Cola de reproducción"
            shortcut: "Ctrl+Q"
            onClicked: menu.pick(menu.queueRequested)
        }

        Separator {}
        Section { text: "Lista" }
        MenuRow {
            Layout.fillWidth: true
            glyph: ""
            text: "Agregar archivos…"
            shortcut: "Ctrl+O"
            onClicked: menu.pick(menu.addFilesRequested)
        }
        MenuRow {
            Layout.fillWidth: true
            glyph: ""
            text: "Agregar carpeta…"
            onClicked: menu.pick(menu.addFolderRequested)
        }

        Item { Layout.fillHeight: true }

        Separator {}
        MenuRow {
            Layout.fillWidth: true
            glyph: ""
            text: "Mini reproductor"
            shortcut: "Ctrl+M"
            onClicked: menu.pick(menu.miniRequested)
        }
        MenuRow {
            Layout.fillWidth: true
            glyph: ""
            text: "Pantalla completa"
            shortcut: "F11"
            onClicked: menu.pick(menu.fullScreenRequested)
        }
        MenuRow {
            Layout.fillWidth: true
            glyph: "\uE9D9"
            text: "Visualizador"
            shortcut: "Ctrl+5"
            onClicked: menu.pick(menu.visualizerRequested)
        }
        MenuRow {
            Layout.fillWidth: true
            Layout.bottomMargin: 12
            glyph: ""
            text: "Configuración"
            shortcut: "Ctrl+,"
            selected: menu.currentView === 5
            onClicked: menu.pick(menu.settingsRequested)
        }
    }
}
