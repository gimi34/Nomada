import QtQuick
import QtQuick.Controls
import QtQuick.Effects

// Portada de un álbum o una playlist según el estilo (appSettings.coverStyle): cuadrada, o la funda de un
// vinilo o la caja de un CD con el disco asomando por la derecha. `out` dice cuánto asoma (0: guardado;
// 1: medio disco fuera) y se mueve con suavidad; `open()` lo saca entero desde dentro. El disco gira si
// `spinning`.
// La cara de delante es `cover` (por defecto, la imagen `source`); el disco lleva `source` impreso.
Item {
    id: sleeve
    property string source
    property Component cover: null
    property bool spinning: false
    property real size: 160            // lado de la funda o de la caja
    property real radius: 8            // esquinas de la portada cuadrada
    property int decodeSize: 320
    property bool asynchronous: true
    property real out: 1
    readonly property string style: appSettings.coverStyle
    readonly property bool disc: style === "vinyl" || style === "cd"
    // El disco, algo más pequeño que su funda o su caja (vinilo: 30 de 31,5 cm; CD: 12 de 14 cm)
    readonly property real discSize: style === "cd" ? size * 0.86 : size * 0.95

    implicitWidth: disc ? size + discSize / 2 : size   // con el disco fuera del todo (no cambia al moverse)
    implicitHeight: size

    Behavior on out {
        enabled: !slide.running
        NumberAnimation { duration: 350; easing.type: Easing.OutCubic }
    }

    function open() {
        if (!disc)
            return
        if (appSettings.discAnimation)
            slide.restart()
        else {
            slide.stop()
            out = 1
        }
    }

    SequentialAnimation {
        id: slide
        PropertyAction { target: sleeve; property: "out"; value: 0 }
        PauseAnimation { duration: 150 }   // que la vista ya esté a la vista
        NumberAnimation { target: sleeve; property: "out"; to: 1; duration: 900; easing.type: Easing.OutCubic }
    }

    Component {
        id: imageCover
        CoverArt {
            source: sleeve.source
            radius: sleeve.style === "square" ? sleeve.radius : sleeve.style === "vinyl" ? 3 : 1
            glyphSize: width * 0.3
            decodeSize: sleeve.decodeSize
            asynchronous: sleeve.asynchronous
        }
    }

    // --------------------------------------------------------- el disco (detrás)
    Loader {
        active: sleeve.disc
        width: sleeve.discSize
        height: width
        // Sale hacia la derecha: de estar centrado en la funda a tener el centro en su borde
        x: (sleeve.size - width) / 2 + sleeve.out * sleeve.size / 2
        y: (sleeve.size - height) / 2
        sourceComponent: DiscCover {
            style: sleeve.style
            arm: false
            source: sleeve.source
            playing: sleeve.spinning
            decodeSize: sleeve.decodeSize
            asynchronous: sleeve.asynchronous
        }
    }

    // --------------------------------------------------------------- cuadrada
    Loader {
        active: sleeve.style === "square"
        width: sleeve.size
        height: sleeve.size
        sourceComponent: sleeve.cover ?? imageCover
    }

    // -------------------------------------------------------- funda del vinilo
    Item {
        visible: sleeve.style === "vinyl"
        width: sleeve.size
        height: sleeve.size
        layer.enabled: visible
        layer.effect: MultiEffect {
            shadowEnabled: true
            shadowBlur: 0.6
            shadowOpacity: 0.6
            shadowHorizontalOffset: 4
            shadowVerticalOffset: 2
        }

        Loader {
            anchors.fill: parent
            active: sleeve.style === "vinyl"
            sourceComponent: sleeve.cover ?? imageCover
        }
        // La boca de la funda, por donde sale el disco: una sombra fina en el borde derecho
        Rectangle {
            anchors.right: parent.right
            width: Math.max(3, sleeve.size * 0.03)
            height: parent.height
            gradient: Gradient {
                orientation: Gradient.Horizontal
                GradientStop { position: 0.0; color: "transparent" }
                GradientStop { position: 1.0; color: Qt.rgba(0, 0, 0, 0.35) }
            }
        }
    }

    // ------------------------------------------------------------ caja del CD
    JewelCase {
        visible: sleeve.style === "cd"
        width: sleeve.size
        height: sleeve.size
        shadow: visible
        Loader {
            anchors.fill: parent
            active: sleeve.style === "cd"
            sourceComponent: sleeve.cover ?? imageCover
        }
    }
}
