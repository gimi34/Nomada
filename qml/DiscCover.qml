import QtQuick
import QtQuick.Controls
import QtQuick.Effects
import QtQuick.Shapes

// Portada con el estilo elegido (appSettings.coverStyle): cuadrada, vinilo o CD.
// El vinilo y el CD giran mientras suena y frenan poco a poco al pausar. El vinilo, con `arm`, lleva el
// brazo del tocadiscos: se apoya al reproducir en el surco de entrada, recorre los surcos hasta la etiqueta a
// la par que la canción y se levanta al pausar.
Item {
    id: disc
    property string source
    property string style: appSettings.coverStyle
    property real radius: 8          // esquinas de la portada cuadrada
    property int glyphSize: 24
    property int decodeSize: 128
    property bool asynchronous: true
    property bool arm: true
    property bool playing: player.playing
    property real progress: player.duration > 0 ? Math.min(1, player.position / player.duration) : 0

    readonly property real side: Math.min(width, height)
    readonly property bool round: style === "vinyl" || style === "cd"
    readonly property color accent: ApplicationWindow.window ? ApplicationWindow.window.accent : "#ff7a1a"

    // Giro en grados por segundo (el vinilo, a 33⅓ rpm). La velocidad sube y baja como un plato al
    // arrancar y al frenar.
    property real angle: 0
    property real speed: !round || !playing || !appSettings.discSpin ? 0 : style === "vinyl" ? 200 : 300
    Behavior on speed { NumberAnimation { duration: 1200; easing.type: Easing.InOutQuad } }
    FrameAnimation {
        running: disc.speed > 0.5 && disc.visible
        onTriggered: disc.angle = (disc.angle + disc.speed * frameTime) % 360
    }

    // ------------------------------------------------------------ componentes
    // Círculo (con agujero en medio si `hole` > 0, en fracción del diámetro)
    component Ring: Shape {
        id: ring
        property real hole: 0
        property color color: "white"
        preferredRendererType: Shape.CurveRenderer
        ShapePath {
            fillColor: ring.color
            strokeColor: "transparent"
            fillRule: ShapePath.OddEvenFill
            PathAngleArc {
                centerX: ring.width / 2; centerY: ring.height / 2
                radiusX: ring.width / 2; radiusY: ring.height / 2
                startAngle: 0; sweepAngle: 360
            }
            PathAngleArc {
                centerX: ring.width / 2; centerY: ring.height / 2
                radiusX: ring.width / 2 * ring.hole; radiusY: ring.height / 2 * ring.hole
                startAngle: 0; sweepAngle: 360
            }
        }
    }

    // La portada recortada en círculo (o corona); sin portada, un círculo del color `fallback`
    component RoundImage: Item {
        id: ri
        property real hole: 0
        property color fallback
        readonly property bool ready: img.status === Image.Ready
        Ring {
            anchors.fill: parent
            visible: !ri.ready
            hole: ri.hole
            color: ri.fallback
        }
        Image {
            id: img
            anchors.fill: parent
            source: disc.source
            sourceSize: Qt.size(disc.decodeSize, disc.decodeSize)
            fillMode: Image.PreserveAspectCrop
            asynchronous: disc.asynchronous
            visible: false
        }
        Ring {
            id: ringMask
            anchors.fill: parent
            hole: ri.hole
            visible: false
            layer.enabled: true
        }
        MultiEffect {
            anchors.fill: parent
            source: img
            visible: ri.ready
            maskEnabled: true
            maskSource: ringMask
            maskThresholdMin: 0.5
            maskSpreadAtMin: 1.0
        }
    }

    // Brillo quieto sobre el disco (la luz no gira con él)
    component Sheen: Shape {
        id: sheen
        property real hole: 0
        property real gradientAngle: 0
        default property alias stops: cone.stops  // GradientStop { … } dentro
        preferredRendererType: Shape.CurveRenderer
        ShapePath {
            strokeColor: "transparent"
            fillRule: ShapePath.OddEvenFill
            fillGradient: ConicalGradient {
                id: cone
                centerX: sheen.width / 2
                centerY: sheen.height / 2
                angle: sheen.gradientAngle
            }
            PathAngleArc {
                centerX: sheen.width / 2; centerY: sheen.height / 2
                radiusX: sheen.width / 2; radiusY: sheen.height / 2
                startAngle: 0; sweepAngle: 360
            }
            PathAngleArc {
                centerX: sheen.width / 2; centerY: sheen.height / 2
                radiusX: sheen.width / 2 * sheen.hole; radiusY: sheen.height / 2 * sheen.hole
                startAngle: 0; sweepAngle: 360
            }
        }
    }

    // -------------------------------------------------------------- cuadrada
    Loader {
        anchors.fill: parent
        active: !disc.round
        sourceComponent: CoverArt {
            source: disc.source
            radius: disc.radius
            glyphSize: disc.glyphSize
            decodeSize: disc.decodeSize
            asynchronous: disc.asynchronous
        }
    }

    // ---------------------------------------------------------------- vinilo
    Loader {
        anchors.centerIn: parent
        width: disc.side
        height: disc.side
        active: disc.style === "vinyl"
        sourceComponent: Item {
            id: deck
            readonly property real s: width
            readonly property real d: disc.arm ? s * 0.9 : s   // con brazo, el disco deja sitio a su base

            Item {
                id: record
                width: deck.d
                height: deck.d
                anchors.centerIn: parent

                Rectangle {
                    anchors.fill: parent
                    radius: width / 2
                    color: "#0f0f11"
                    border.width: Math.max(1, width * 0.006)
                    border.color: "#46464d"
                }
                // Surcos: anillos finos de brillo desigual, con los huecos lisos entre canciones. En un disco
                // pequeño (las filas de una lista) no se distinguen: unos pocos anillos, sin dibujar a mano.
                Loader {
                    anchors.fill: parent
                    active: deck.d >= 90
                    sourceComponent: Canvas {
                        id: grooves
                        anchors.fill: parent
                        onWidthChanged: requestPaint()
                        onPaint: {
                            const ctx = getContext("2d")
                            const r0 = width / 2
                            ctx.reset()
                            ctx.lineWidth = Math.max(0.6, width / 900)
                            const gaps = [0.30, 0.355, 0.41]   // huecos entre pistas (fracción del diámetro)
                            let i = 0
                            for (let f = 0.2; f < 0.475; f += Math.max(0.0035, 2.2 / width)) {
                                if (gaps.some(g => Math.abs(f - g) < 0.006)) continue
                                const alpha = 0.035 + 0.045 * Math.abs(Math.sin(i++ * 12.9898) % 1)
                                ctx.strokeStyle = Qt.rgba(1, 1, 1, alpha)
                                ctx.beginPath()
                                ctx.arc(r0, r0, f * width, 0, 2 * Math.PI)
                                ctx.stroke()
                            }
                        }
                    }
                }
                Repeater {
                    model: deck.d < 90 ? [0.62, 0.78, 0.92] : []
                    Rectangle {
                        required property real modelData
                        width: deck.d * modelData
                        height: width
                        radius: width / 2
                        anchors.centerIn: parent
                        color: "transparent"
                        border.width: 1
                        border.color: Qt.rgba(1, 1, 1, 0.08)
                    }
                }
                Sheen {
                    anchors.fill: parent
                    hole: 0.36
                    gradientAngle: 35
                    GradientStop { position: 0.0; color: "transparent" }
                    GradientStop { position: 0.08; color: Qt.rgba(1, 1, 1, 0.13) }
                    GradientStop { position: 0.16; color: "transparent" }
                    GradientStop { position: 0.5; color: "transparent" }
                    GradientStop { position: 0.58; color: Qt.rgba(1, 1, 1, 0.13) }
                    GradientStop { position: 0.66; color: "transparent" }
                }
                // Etiqueta: la portada, que gira con el disco
                Item {
                    width: deck.d * 0.36
                    height: width
                    anchors.centerIn: parent
                    rotation: disc.angle

                    RoundImage {
                        id: label
                        anchors.fill: parent
                        fallback: Qt.darker(disc.accent, 1.6)
                    }
                    Text {
                        anchors.centerIn: parent
                        anchors.verticalCenterOffset: -parent.height * 0.22
                        visible: !label.ready
                        text: "\uEC4F"  // nota musical
                        font.family: iconFont
                        font.pixelSize: parent.height * 0.22
                        color: "white"
                        opacity: 0.7
                    }
                    Rectangle {
                        anchors.fill: parent
                        radius: width / 2
                        color: "transparent"
                        border.width: Math.max(1, width * 0.015)
                        border.color: Qt.rgba(0, 0, 0, 0.45)
                    }
                }
                // Eje
                Rectangle {
                    width: Math.max(4, deck.d * 0.025)
                    height: width
                    radius: width / 2
                    anchors.centerIn: parent
                    color: "#d6d6da"
                    border.width: 1
                    border.color: "#7a7a80"
                }
            }

            // Brazo: gira sobre su base, en la esquina; a 0° apunta hacia abajo. Tiene tamaño (no es un
            // punto) para que la capa de la sombra lo abarque; (px, py) es el pivote dentro de él.
            Item {
                id: tonearm
                visible: disc.arm
                readonly property real length: deck.s * 0.664
                readonly property real px: width / 2
                readonly property real py: deck.s * 0.09
                // Dónde apoya la aguja: el surco que toca. En un disco el surco es una espiral de paso fijo
                // y el radio baja a ritmo constante: del surco de entrada (borde) al de salida (junto a la
                // etiqueta), en proporción a lo que va de canción. El ángulo sale de la geometría: base en
                // (0.88, 0.12) del plato, centro del disco en (0.5, 0.5), aguja a `tip` de la base (todo en
                // fracciones del lado). Parado, en reposo fuera del disco.
                readonly property real tip: 0.672                           // el extremo de la cápsula
                readonly property real outerGroove: 0.475 * 0.9 - 0.012   // radios de los surcos dibujados
                readonly property real innerGroove: 0.2 * 0.9 + 0.012
                function angleFor(r) {
                    // |base + tip·(−sen θ, cos θ) − centro| = r  →  sen θ + cos θ = (2·0.38² + tip² − r²) / (2·0.38·tip)
                    const k = (2 * 0.38 * 0.38 + tip * tip - r * r) / (2 * 0.38 * tip)
                    return Math.asin(Math.max(-1, Math.min(1, k / Math.SQRT2))) * 180 / Math.PI - 45
                }
                readonly property real target: disc.playing
                    ? angleFor(outerGroove - (outerGroove - innerGroove) * Math.max(0, Math.min(1, disc.progress)))
                    : -6

                // El brazo va hacia `target` como uno motorizado: acelera, no pasa de una velocidad y frena al
                // llegar. Así sigue la canción sin saltos (la posición llega a trompicones) y, al buscar,
                // cambiar de canción o pausar, se desplaza de una vez, sin reiniciar una animación a cada paso.
                property real shown: -6        // el ángulo que se ve (sin enlazar: lo mueve el bucle)
                property real velocity: 0
                Component.onCompleted: shown = target   // al aparecer, ya en su sitio
                FrameAnimation {
                    running: disc.arm && tonearm.visible && disc.visible
                             && (Math.abs(tonearm.target - tonearm.shown) > 0.05 || tonearm.velocity !== 0)
                    onTriggered: {
                        const dt = Math.min(frameTime, 0.05)
                        const d = tonearm.target - tonearm.shown
                        const maxSpeed = 45, accel = 240                       // °/s y °/s²
                        const wanted = Math.max(-maxSpeed, Math.min(maxSpeed, d / 0.12))
                        const dv = Math.max(-accel * dt, Math.min(accel * dt, wanted - tonearm.velocity))
                        tonearm.velocity += dv
                        tonearm.shown += tonearm.velocity * dt
                        if (Math.abs(tonearm.target - tonearm.shown) < 0.02 && Math.abs(tonearm.velocity) < 1) {
                            tonearm.shown = tonearm.target
                            tonearm.velocity = 0
                        }
                    }
                }

                width: deck.s * 0.12
                height: py + length + deck.s * 0.02
                x: deck.s * 0.88 - px
                y: deck.s * 0.12 - py
                transform: Rotation {
                    origin.x: tonearm.px
                    origin.y: tonearm.py
                    angle: tonearm.shown
                }

                layer.enabled: true
                layer.effect: MultiEffect {
                    shadowEnabled: true
                    shadowBlur: 0.5
                    shadowOpacity: 0.55
                    shadowVerticalOffset: 3
                    shadowHorizontalOffset: 2
                }

                Rectangle {   // contrapeso
                    x: tonearm.px - width / 2
                    y: tonearm.py - deck.s * 0.085
                    width: deck.s * 0.055
                    height: deck.s * 0.05
                    radius: width * 0.18
                    gradient: Gradient {
                        orientation: Gradient.Horizontal
                        GradientStop { position: 0.0; color: "#4a4a50" }
                        GradientStop { position: 0.5; color: "#8a8a92" }
                        GradientStop { position: 1.0; color: "#3a3a40" }
                    }
                }
                Rectangle {   // tubo
                    x: tonearm.px - width / 2
                    y: tonearm.py - deck.s * 0.04
                    width: Math.max(2, deck.s * 0.013)
                    height: tonearm.length - deck.s * 0.03
                    radius: width / 2
                    gradient: Gradient {
                        orientation: Gradient.Horizontal
                        GradientStop { position: 0.0; color: "#9c9ca4" }
                        GradientStop { position: 0.45; color: "#f0f0f4" }
                        GradientStop { position: 1.0; color: "#8a8a92" }
                    }
                }
                Rectangle {   // cápsula con la aguja, algo girada como en los brazos reales
                    x: tonearm.px - width / 2
                    y: tonearm.py + tonearm.length - height
                    width: deck.s * 0.04
                    height: deck.s * 0.075
                    radius: width * 0.15
                    rotation: 14
                    color: "#26262a"
                    border.width: 1
                    border.color: "#55555c"
                }
            }
            // Base del brazo (encima: tapa el arranque del tubo)
            Rectangle {
                visible: disc.arm
                width: deck.s * 0.11
                height: width
                radius: width / 2
                x: deck.s * 0.88 - width / 2
                y: deck.s * 0.12 - height / 2
                color: "#232327"
                border.width: Math.max(1, width * 0.05)
                border.color: "#5a5a60"
                Rectangle {
                    width: parent.width * 0.45
                    height: width
                    radius: width / 2
                    anchors.centerIn: parent
                    gradient: Gradient {
                        GradientStop { position: 0.0; color: "#f2f2f5" }
                        GradientStop { position: 1.0; color: "#8e8e96" }
                    }
                }
            }
        }
    }

    // -------------------------------------------------------------------- CD
    Loader {
        anchors.centerIn: parent
        width: disc.side
        height: disc.side
        active: disc.style === "cd"
        sourceComponent: Item {
            id: cd
            readonly property real hole: 0.125   // agujero: 15 mm de 120

            // Policarbonato plateado (lo que se ve sin portada)
            Ring {
                anchors.fill: parent
                hole: cd.hole
                color: "#c9ccd1"
            }
            // La portada impresa en el disco, que gira
            Item {
                anchors.fill: parent
                rotation: disc.angle
                RoundImage {
                    id: printed
                    anchors.fill: parent
                    hole: cd.hole
                    fallback: "transparent"
                }
            }
            // Tornasol: la luz descompuesta en colores, quieta mientras el disco gira
            Sheen {
                anchors.fill: parent
                hole: 0.36
                opacity: printed.ready ? 0.3 : 0.75
                gradientAngle: 20
// Dos bandas de colores, enfrentadas
                GradientStop { position: 0.00; color: Qt.rgba(1, 0.4, 0.4, 0) }
                GradientStop { position: 0.06; color: Qt.rgba(1, 0.55, 0.35, 0.55) }
                GradientStop { position: 0.11; color: Qt.rgba(1, 0.95, 0.4, 0.6) }
                GradientStop { position: 0.16; color: Qt.rgba(0.4, 1, 0.6, 0.55) }
                GradientStop { position: 0.21; color: Qt.rgba(0.35, 0.75, 1, 0.55) }
                GradientStop { position: 0.26; color: Qt.rgba(0.75, 0.45, 1, 0.5) }
                GradientStop { position: 0.33; color: Qt.rgba(1, 1, 1, 0) }
                GradientStop { position: 0.50; color: Qt.rgba(1, 0.4, 0.4, 0) }
                GradientStop { position: 0.56; color: Qt.rgba(1, 0.55, 0.35, 0.55) }
                GradientStop { position: 0.61; color: Qt.rgba(1, 0.95, 0.4, 0.6) }
                GradientStop { position: 0.66; color: Qt.rgba(0.4, 1, 0.6, 0.55) }
                GradientStop { position: 0.71; color: Qt.rgba(0.35, 0.75, 1, 0.55) }
                GradientStop { position: 0.76; color: Qt.rgba(0.75, 0.45, 1, 0.5) }
                GradientStop { position: 0.83; color: Qt.rgba(1, 1, 1, 0) }
            }
            // Centro de plástico transparente, con el anillo de apilado
            Ring {
                width: parent.width * 0.36
                height: width
                anchors.centerIn: parent
                hole: cd.hole / 0.36
                color: Qt.rgba(0.93, 0.94, 0.96, 0.6)
            }
            Rectangle {
                width: parent.width * 0.28
                height: width
                radius: width / 2
                anchors.centerIn: parent
                color: "transparent"
                border.width: Math.max(1, width * 0.012)
                border.color: Qt.rgba(1, 1, 1, 0.55)
            }
            Rectangle {   // borde del agujero
                width: parent.width * cd.hole
                height: width
                radius: width / 2
                anchors.centerIn: parent
                color: "transparent"
                border.width: Math.max(1, width * 0.04)
                border.color: Qt.rgba(0.6, 0.62, 0.66, 0.9)
            }
            Rectangle {   // canto
                anchors.fill: parent
                radius: width / 2
                color: "transparent"
                border.width: Math.max(1, width * 0.006)
                border.color: Qt.rgba(1, 1, 1, 0.5)
            }
        }
    }
}
