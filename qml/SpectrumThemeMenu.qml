import QtQuick
import QtQuick.Controls
import "spectrum_themes.js" as SpectrumThemes

// Submenú «Colores» del visualizador: en el menú del clic derecho del panel y en el de su ventana.
Menu {
    id: themeMenu
    title: "Colores"

    Instantiator {
        model: SpectrumThemes.list
        delegate: MenuItem {
            required property var modelData
            text: modelData.name
            checkable: true
            checked: appSettings.visualizerTheme === modelData.key
            onTriggered: {
                appSettings.visualizerTheme = modelData.key
                // Pulsar el ya marcado lo desmarcaría y rompería el binding: se restablece
                checked = Qt.binding(() => appSettings.visualizerTheme === modelData.key)
            }
        }
        onObjectAdded: (index, object) => themeMenu.insertItem(index, object)
        onObjectRemoved: (index, object) => themeMenu.removeItem(object)
    }
}
