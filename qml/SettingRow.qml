import QtQuick
import QtQuick.Controls
import QtQuick.Layouts

// Fila de ajuste: nombre y explicación a la izquierda; a la derecha, el control que se ponga dentro.
RowLayout {
    id: row
    property string name
    property string hint
    default property alias control: slot.data
    Layout.fillWidth: true
    spacing: 12
    ColumnLayout {
        Layout.fillWidth: true
        spacing: 2
        Label {
            Layout.fillWidth: true
            text: row.name
            wrapMode: Text.WordWrap
        }
        Label {
            Layout.fillWidth: true
            visible: row.hint !== ""
            text: row.hint
            opacity: 0.5
            font.pixelSize: 12
            wrapMode: Text.WordWrap
        }
    }
    RowLayout {
        id: slot
        spacing: 8
    }
}
