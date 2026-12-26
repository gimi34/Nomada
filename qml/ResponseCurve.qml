import QtQuick
import QtQuick.Controls
import QtQuick.Shapes

// Curva de respuesta en dB: `values` a intervalos logarítmicos iguales de 20 Hz a 20 kHz
// (player.parametric.curve). La usan el escritorio y Android (build.sh la copia).
Item {
    id: plot
    implicitHeight: 170
    Accessible.ignored: true  // los filtros ya dicen lo mismo con números

    property var values: []
    property color fg
    property color accent
    // La escala crece si la curva no cabe
    readonly property real range: {
        const top = Math.max(...values.map(v => v > -60 ? Math.abs(v) : 0))
        return top <= 6 ? 6 : top <= 12 ? 12 : top <= 24 ? 24 : 48
    }
    function yOf(db) { return height / 2 - Math.max(-1, Math.min(1, db / range)) * (height / 2 - 8) }
    function xOf(hz) { return width * Math.log(hz / 20) / Math.log(1000) }
    readonly property var points: values.map((v, i) => Qt.point(i * width / (values.length - 1), yOf(v)))

    Rectangle {
        anchors.fill: parent
        radius: 8
        color: Qt.rgba(plot.fg.r, plot.fg.g, plot.fg.b, 0.04)
    }
    Repeater {
        model: [50, 100, 200, 500, 1000, 2000, 5000, 10000]
        Item {
            required property int modelData
            x: plot.xOf(modelData)
            height: plot.height
            Rectangle {
                width: 1
                height: parent.height
                color: plot.fg
                opacity: 0.07
            }
            Label {
                anchors.bottom: parent.bottom
                x: 3
                text: parent.modelData >= 1000 ? parent.modelData / 1000 + "k" : parent.modelData
                font.pixelSize: 10
                opacity: 0.45
            }
        }
    }
    Repeater {
        model: [1, 0.5, 0, -0.5, -1]
        Item {
            required property real modelData
            y: plot.yOf(modelData * plot.range)
            width: plot.width
            Rectangle {
                width: parent.width
                height: 1
                color: plot.fg
                opacity: parent.modelData === 0 ? 0.25 : 0.07
            }
            Label {
                x: 4
                y: parent.modelData > 0.9 ? 1 : -height
                text: (parent.modelData > 0 ? "+" : "") + String(parent.modelData * plot.range).replace("-", "−")
                font.pixelSize: 10
                opacity: 0.45
            }
        }
    }
    Shape {
        anchors.fill: parent
        preferredRendererType: Shape.CurveRenderer
        ShapePath {
            strokeColor: "transparent"
            fillColor: Qt.rgba(plot.accent.r, plot.accent.g, plot.accent.b, 0.15)
            PathPolyline {
                path: [Qt.point(0, plot.yOf(0)), ...plot.points, Qt.point(plot.width, plot.yOf(0))]
            }
        }
        ShapePath {
            strokeColor: plot.accent
            strokeWidth: 2
            fillColor: "transparent"
            joinStyle: ShapePath.RoundJoin
            PathPolyline { path: plot.points }
        }
    }
}
