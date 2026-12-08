import QtQuick
import QtQuick.Controls
import QtQuick.Layouts

// Fila de ajuste: nombre, explicación e interruptor ligado a `appSettings[settingKey]`.
RowLayout {
    id: row
    property string name
    property string hint
    property string settingKey
    Layout.fillWidth: true
    spacing: 12
    ColumnLayout {
        Layout.fillWidth: true
        spacing: 2
        Label { text: row.name }
        Label {
            Layout.fillWidth: true
            visible: row.hint !== ""
            text: row.hint
            opacity: 0.55
            font.pixelSize: 12
            wrapMode: Text.WordWrap
        }
    }
    Switch {
        checked: appSettings[row.settingKey]
        focusPolicy: Qt.NoFocus
        onToggled: appSettings[row.settingKey] = checked
        Accessible.name: row.name
    }
}
