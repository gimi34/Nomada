import QtQuick
import QtQuick.Controls

// Fila de ajuste con interruptor ligado a `appSettings[settingKey]`.
SettingRow {
    id: row
    property string settingKey
    Switch {
        checked: appSettings[row.settingKey]
        focusPolicy: Qt.NoFocus
        onToggled: appSettings[row.settingKey] = checked
        Accessible.name: row.name
    }
}
