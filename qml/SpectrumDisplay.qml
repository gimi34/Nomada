import QtQuick
import "util.js" as Util
import "spectrum_themes.js" as SpectrumThemes

// Analizador de espectro al estilo de la pantalla fluorescente (VFD) de un minicomponente de los 90:
// segmentos que se encienden por bandas, los apagados se ven tenues, y una marca de pico que cae despacio.
// Los colores salen de `appSettings.visualizerTheme` (spectrum_themes.js); por defecto, cian y ámbar como un VFD.
// Solo la pantalla: la usan `SpectrumDock` (panel bajo las vistas) y `SpectrumWindow` (su ventana, con `showInfo`).
Rectangle {
    id: display
    property bool showInfo: false    // línea de texto con la canción y el tiempo, como la del equipo
    property color accent: "#ff7a1a"  // acento de la app, para el tema «Del tema» (lo pasan el panel y la ventana)
    readonly property var spec: player.spectrum
    readonly property var levels: spec.levels
    readonly property var peaks: spec.peaks
    readonly property int bands: spec.bands
    // Más alto, más segmentos (no más gruesos): en la ventana grande sigue pareciendo un VFD
    readonly property int segments: Math.max(10, Math.min(36, Math.floor((bars.height + 2) / 9)))
    readonly property int hotFrom: segments - Math.max(2, Math.round(segments * 0.18))  // los de arriba: el límite
    readonly property var theme: SpectrumThemes.colors(appSettings.visualizerTheme, accent)
    // Zona intermedia, justo debajo del límite: solo en los temas que tienen `mid` (si no, mide cero)
    readonly property bool hasMid: !!theme.mid
    readonly property int midFrom: hasMid ? Math.min(hotFrom - 1, Math.round(segments * 0.6)) : hotFrom
    readonly property color low: theme.low                 // segmentos de abajo
    readonly property color mid: hasMid ? theme.mid : low  // los de la zona intermedia
    readonly property color hot: theme.hot                 // los del límite
    readonly property real gap: segments > 16 ? 3 : 2
    readonly property real fontSize: Math.max(10, Math.min(14, height / 30))
    readonly property real bandGap: Math.max(2, bars.width / bands * 0.22)
    readonly property real bandWidth: (bars.width - (bands - 1) * bandGap) / bands
    readonly property real segHeight: (bars.height - (segments - 1) * gap) / segments
    readonly property real pitch: segHeight + gap

    // Analiza solo mientras se ve (ni con la ventana minimizada ni oculta, p. ej. en el mini reproductor)
    readonly property bool wanted: visible && Window.visibility !== Window.Minimized
                                   && Window.visibility !== Window.Hidden
    property bool counted: false
    function syncViewer() {
        if (wanted === counted)
            return
        counted = wanted
        if (counted) spec.addViewer(); else spec.removeViewer()
    }
    onWantedChanged: syncViewer()
    Component.onCompleted: syncViewer()
    Component.onDestruction: if (counted) spec.removeViewer()

    function segmentColor(k) { return k >= hotFrom ? hot : k >= midFrom ? mid : low }

    radius: 10
    color: theme.bg
    border.color: Qt.rgba(1, 1, 1, 0.08)
    Accessible.role: Accessible.Animation
    Accessible.name: "Analizador de espectro"

    // Barras macizas sin recortes: los huecos entre segmentos los pone la rejilla de abajo, del color del
    // fondo. Así son 7–10 rectángulos simples por banda (en vez de ~40 redondeados y un recorte, que partían
    // los lotes de dibujo: 25 % de CPU con el panel a la vista, ver el registro de optimizaciones).
    Item {
        id: bars
        anchors.fill: parent
        anchors.leftMargin: 14
        anchors.rightMargin: 14
        anchors.topMargin: display.showInfo ? info.y + info.height + 10 : 10
        anchors.bottomMargin: display.fontSize + 13
        readonly property real hotY: (display.segments - display.hotFrom) * display.pitch  // borde de abajo del límite
        readonly property real midY: (display.segments - display.midFrom) * display.pitch  // y de la zona intermedia
        readonly property color lowOff: Qt.rgba(display.low.r, display.low.g, display.low.b, 0.07)
        readonly property color midOff: Qt.rgba(display.mid.r, display.mid.g, display.mid.b, 0.07)
        readonly property color hotOff: Qt.rgba(display.hot.r, display.hot.g, display.hot.b, 0.07)
        readonly property color lowHalo: Qt.rgba(display.low.r, display.low.g, display.low.b, 0.35)
        readonly property color midHalo: Qt.rgba(display.mid.r, display.mid.g, display.mid.b, 0.35)
        readonly property color hotHalo: Qt.rgba(display.hot.r, display.hot.g, display.hot.b, 0.35)

        Repeater {
            model: display.bands

            Item {
                id: band
                required property int index
                readonly property int lit: Math.round((display.levels[index] ?? 0) * display.segments)
                readonly property int peak: Math.round((display.peaks[index] ?? 0) * display.segments)
                readonly property real lowTop: height - Math.min(lit, display.midFrom) * display.pitch
                readonly property real midTop: height - Math.min(lit, display.hotFrom) * display.pitch
                readonly property real litTop: height - lit * display.pitch
                x: index * (display.bandWidth + display.bandGap)
                width: display.bandWidth
                height: bars.height

                // Apagados: el fósforo se ve aunque no tenga corriente
                Rectangle { width: band.width; height: bars.hotY; color: bars.hotOff }
                Rectangle {
                    visible: display.hasMid
                    y: bars.hotY; width: band.width; height: bars.midY - bars.hotY; color: bars.midOff
                }
                Rectangle { y: bars.midY; width: band.width; height: band.height - bars.midY; color: bars.lowOff }

                // Halo del fósforo y encendidos: abajo, zona intermedia y límite
                Rectangle {
                    visible: band.lit > 0
                    x: -1; y: band.lowTop; width: band.width + 2; height: band.height - band.lowTop
                    color: bars.lowHalo
                }
                Rectangle {
                    visible: band.lit > display.midFrom && display.hasMid
                    x: -1; y: band.midTop; width: band.width + 2; height: band.lowTop - band.midTop
                    color: bars.midHalo
                }
                Rectangle {
                    visible: band.lit > display.hotFrom
                    x: -1; y: band.litTop; width: band.width + 2; height: band.midTop - band.litTop
                    color: bars.hotHalo
                }
                Rectangle {
                    visible: band.lit > 0
                    y: band.lowTop; width: band.width; height: band.height - band.lowTop
                    color: display.low
                }
                Rectangle {
                    visible: band.lit > display.midFrom && display.hasMid
                    y: band.midTop; width: band.width; height: band.lowTop - band.midTop
                    color: display.mid
                }
                Rectangle {
                    visible: band.lit > display.hotFrom
                    y: band.litTop; width: band.width; height: band.midTop - band.litTop
                    color: display.hot
                }

                // Marca de pico
                Rectangle {
                    visible: band.peak > band.lit
                    y: band.height - band.peak * display.pitch + display.gap
                    width: band.width
                    height: display.segHeight
                    color: display.segmentColor(band.peak - 1)
                }
            }
        }

        // Rejilla fija: los huecos entre segmentos, sobre todas las bandas a la vez (también tapa el halo)
        Repeater {
            model: display.segments - 1
            Rectangle {
                required property int index
                x: -2
                y: index * display.pitch + display.segHeight
                width: bars.width + 4
                height: display.gap
                color: display.color
            }
        }
    }

    // Frecuencias
    Repeater {
        model: display.bands
        Text {
            required property int index
            x: bars.x + index * (display.bandWidth + display.bandGap) + display.bandWidth / 2 - width / 2
            anchors.bottom: parent.bottom
            anchors.bottomMargin: 6
            text: display.spec.labels[index]
            visible: text !== ""
            color: display.low
            opacity: 0.5
            font.family: "Consolas"
            font.pixelSize: display.fontSize
            font.letterSpacing: 0.5
        }
    }

    // Línea de texto: lo que suena y el tiempo
    Item {
        id: info
        visible: display.showInfo
        anchors.left: parent.left
        anchors.right: parent.right
        anchors.top: parent.top
        anchors.leftMargin: 14
        anchors.rightMargin: 14
        anchors.topMargin: 12
        height: visible ? infoSize * 1.4 : 0
        readonly property real infoSize: Math.max(13, Math.min(24, display.height / 16))

        Text {
            anchors.left: parent.left
            anchors.right: time.left
            anchors.rightMargin: 16
            anchors.verticalCenter: parent.verticalCenter
            text: player.currentIndex < 0 ? "NÓMADA"
                : (player.playing ? "▶  " : "❚❚  ") + (player.title + (player.artist ? "  ·  " + player.artist : "")).toUpperCase()
            elide: Text.ElideRight
            color: display.low
            font.family: "Consolas"
            font.pixelSize: info.infoSize
            font.letterSpacing: 1
        }
        Text {
            id: time
            anchors.right: parent.right
            anchors.verticalCenter: parent.verticalCenter
            text: player.currentIndex < 0 ? "--:--" : Util.fmt(player.position)
            color: display.hot
            font.family: "Consolas"
            font.pixelSize: info.infoSize
            font.letterSpacing: 1
        }
    }

    // Brillo del cristal, por encima de todo
    Rectangle {
        anchors.fill: parent
        anchors.margins: 1
        radius: Math.max(0, parent.radius - 1)
        gradient: Gradient {
            GradientStop { position: 0.0; color: Qt.rgba(1, 1, 1, 0.06) }
            GradientStop { position: 0.45; color: "transparent" }
        }
    }
}
