import QtQuick
import QtQuick.Controls
import QtQuick.Effects
import QtQuick.Shapes

// Caja de CD: bandeja oscura, lo que se ponga dentro (el librillo o la contraportada) bajo la tapa de
// plástico, con su brillo en diagonal. Con `hinge`, la bisagra estriada: a la izquierda en la cara de
// delante; a la derecha (`hingeOnRight`) en la tapa abierta, que queda a la izquierda de la bandeja.
Item {
    id: jewel
    property bool hinge: true
    property bool hingeOnRight: false
    property bool shadow: true
    default property alias content: paper.data
    readonly property real hingeWidth: hinge ? Math.min(width, height) * 0.075 : 0

    layer.enabled: shadow
    layer.effect: MultiEffect {
        shadowEnabled: true
        shadowBlur: 0.6
        shadowOpacity: 0.55
        shadowHorizontalOffset: 4
        shadowVerticalOffset: 2
    }

    // Bandeja, que se ve por los bordes del plástico
    Rectangle {
        anchors.fill: parent
        radius: 4
        color: "#16171b"
    }
    // Lo de dentro
    Item {
        id: paper
        x: jewel.hingeOnRight ? 3 : jewel.hingeWidth + 2
        y: 3
        width: parent.width - jewel.hingeWidth - 5
        height: parent.height - 6
        clip: true
    }
    // Bisagra: plástico con estrías
    Rectangle {
        visible: jewel.hinge
        x: jewel.hingeOnRight ? parent.width - width : 0
        width: jewel.hingeWidth
        height: parent.height
        radius: 3
        color: Qt.rgba(0.85, 0.87, 0.9, 0.22)
        Repeater {
            model: 3
            Rectangle {
                required property int index
                x: jewel.hingeWidth * (0.25 + index * 0.22)
                width: 1
                height: parent.height
                color: Qt.rgba(1, 1, 1, 0.25)
            }
        }
    }
    // Brillo de la tapa, en diagonal
    Shape {
        anchors.fill: parent
        preferredRendererType: Shape.CurveRenderer
        ShapePath {
            strokeColor: "transparent"
            fillGradient: LinearGradient {
                x1: 0; y1: 0
                x2: jewel.width; y2: jewel.height
                GradientStop { position: 0.0; color: Qt.rgba(1, 1, 1, 0.22) }
                GradientStop { position: 0.38; color: Qt.rgba(1, 1, 1, 0.03) }
                GradientStop { position: 0.55; color: Qt.rgba(1, 1, 1, 0.10) }
                GradientStop { position: 0.62; color: Qt.rgba(1, 1, 1, 0.0) }
                GradientStop { position: 1.0; color: Qt.rgba(1, 1, 1, 0.05) }
            }
            PathRectangle { width: jewel.width; height: jewel.height; radius: 4 }
        }
    }
    // Canto del plástico
    Rectangle {
        anchors.fill: parent
        radius: 4
        color: "transparent"
        border.width: 1
        border.color: Qt.rgba(1, 1, 1, 0.35)
    }
}
