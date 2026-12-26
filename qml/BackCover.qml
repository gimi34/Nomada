import QtQuick
import QtQuick.Controls
import QtQuick.Layouts
import QtQuick.Effects
import "util.js" as Util

// Álbum o playlist abiertos con la portada en vinilo o CD. Al abrirse (`open()`) el estuche se abre como un
// libro: la tapa gira sobre su bisagra y queda a la izquierda con la portada en grande; a la derecha, el
// interior con la lista de canciones impresa sobre los colores de la portada. Después el disco sale por la
// derecha (un clic en él reproduce o pausa). Tocar la portada cierra el estuche, y otra vez lo abre.
//   Vinilo: funda doble (gatefold), con la marca redonda que deja el disco y las canciones en Lado A y
//   Lado B, repartidas por duración como en un LP.
//   CD: la caja abierta: el librillo en la tapa y la bandeja, con los lomos (del color del tema) a los
//   lados y la lista numerada.
// Cada canción impresa se reproduce con doble clic y tiene el menú de siempre (clic derecho), como TrackRow.
Item {
    id: bc
    readonly property string style: appSettings.coverStyle
    readonly property bool cd: style === "cd"
    property string source            // portada (y lo impreso en el disco)
    property Component cover: null    // cara de delante si no es la imagen (el mosaico de una playlist)
    property string kicker            // «Álbum», «Playlist»…
    property string title
    property string artist            // el de todo el álbum: no se repite en cada canción
    property string details           // año · canciones · duración
    property string note              // una línea más (la descripción de una playlist automática)
    property var tracks: []           // [{title, artist, duration, path, index, discNo}]
    property bool spinning: false
    property bool removable: false
    property bool movable: false
    property string removeText: "Quitar de la lista"
    signal trackActivated(var track)
    signal trackRemoveRequested(var track)
    signal trackMoveRequested(var track, int delta)
    signal discClicked()

    readonly property var win: ApplicationWindow.window
    readonly property var menu: win ? win.trackMenu : null

    // El interior lleva de fondo la portada difuminada y oscurecida: tinta clara, y el acento, aclarado si
    // hace falta para que se lea. Sin portada, los colores del tema.
    readonly property color accent: win ? win.accent : "#ff7a1a"
    readonly property bool hasArt: art.status === Image.Ready
    readonly property color ink: hasArt ? "#f4f1ea" : (win ? win.palette.windowText : "white")
    readonly property color inkAccent: {
        const light = 0.299 * accent.r + 0.587 * accent.g + 0.114 * accent.b
        return hasArt && light < 0.55 ? Qt.lighter(accent, 1.5) : accent
    }
    // Lomos del CD: del color del tema (casi negros con un tema oscuro)
    readonly property color spineColor: win ? Qt.darker(win.palette.window, 1.15) : "#101010"
    readonly property color spineInk: win ? win.palette.windowText : "white"
    // Letra de época: serifa de imprenta en el vinilo; la geométrica de los noventa en el CD
    readonly property string printFont: {
        const wanted = cd ? "Bahnschrift" : "Georgia"
        return Qt.fontFamilies().indexOf(wanted) >= 0 ? wanted : Qt.application.font.family
    }

    // Medidas: dos caras cuadradas (la tapa abierta y el interior) y la parte del disco que asoma
    readonly property real peek: 0.38
    readonly property real cardH: Math.max(220, Math.min(height, (width - 16) / (2 + 0.95 * peek), 720))
    readonly property real cardW: cardH
    readonly property real discD: cd ? cardH * 0.9 : cardH * 0.95
    function fs(f, lo, hi) { return Math.round(Math.max(lo, Math.min(hi, cardH * f))) }

    // Apertura de la tapa (0: cerrada, encima del interior; 1: abierta a la izquierda) y cuánto asoma el disco
    property real flip: 1
    property real out: 1
    readonly property bool animated: appSettings.discAnimation
    function open() {
        closeAnim.stop()
        if (animated)
            flipAnim.restart()
        else {
            flipAnim.stop()
            flip = 1
            out = 1
        }
    }
    // El disco vuelve a entrar y la tapa se cierra: queda el estuche cerrado, centrado, hasta que se vuelva
    // a tocar la portada
    function close() {
        if (closeAnim.running)
            return
        flipAnim.stop()
        if (animated)
            closeAnim.start()
        else {
            out = 0
            flip = 0
        }
    }
    // Tocar la portada: abierto, se cierra; cerrado, se abre (a mitad de animación, nada)
    function toggle() {
        if (flipAnim.running || closeAnim.running)
            return
        if (flip === 0)
            open()
        else
            close()
    }
    onStyleChanged: if (style !== "square") open()

    SequentialAnimation {
        id: flipAnim
        PropertyAction { target: bc; property: "flip"; value: 0 }
        PropertyAction { target: bc; property: "out"; value: 0 }
        PauseAnimation { duration: 250 }
        NumberAnimation { target: bc; property: "flip"; to: 1; duration: 1000; easing.type: Easing.InOutCubic }
        NumberAnimation { target: bc; property: "out"; to: 1; duration: 700; easing.type: Easing.OutCubic }
    }
    SequentialAnimation {
        id: closeAnim
        NumberAnimation { target: bc; property: "out"; to: 0; duration: 450; easing.type: Easing.InCubic }
        NumberAnimation { target: bc; property: "flip"; to: 0; duration: 800; easing.type: Easing.InOutCubic }
    }

    // Discos del álbum, según el número de disco de las etiquetas (sin número, el disco 1): [[canciones], …]
    readonly property var discs: {
        const byNo = new Map()
        for (const x of tracks) {
            const no = Math.max(1, x.discNo || 0)
            if (!byNo.has(no))
                byNo.set(no, [])
            byNo.get(no).push(x)
        }
        return [...byNo.keys()].sort((a, b) => a - b).map(no => byNo.get(no))
    }
    readonly property int discCount: discs.length

    // Las dos caras de un vinilo, partidas donde se llega a la mitad de la duración
    function splitSides(t, first) {
        const letter = i => String.fromCharCode(65 + first + i)   // A, B, C…
        if (t.length < 2)
            return [{ label: "Lado " + letter(0), prefix: letter(0), start: 0, tracks: t }]
        const total = t.reduce((sum, x) => sum + (x.duration || 0), 0)
        let acc = 0, cut = 1
        for (let i = 0; i < t.length; ++i) {
            const next = acc + (t[i].duration || 0)
            if (next >= total / 2) {
                cut = next - total / 2 < total / 2 - acc ? i + 1 : i   // el corte más cercano a la mitad
                break
            }
            acc = next
        }
        cut = Math.max(1, Math.min(t.length - 1, cut))
        return [{ label: "Lado " + letter(0), prefix: letter(0), start: 0, tracks: t.slice(0, cut) },
                { label: "Lado " + letter(1), prefix: letter(1), start: 0, tracks: t.slice(cut) }]
    }

    // Vinilo: dos caras por disco (un doble: Lados A y B, C y D). CD: una lista por disco («Disco 1»,
    // «Disco 2», cada uno numerado desde 01); con un solo disco, en dos columnas si es larga y cabe.
    readonly property var groups: {
        const t = tracks
        if (!cd) {
            let list = []
            discs.forEach((d, i) => { list = list.concat(splitSides(d, 2 * i)) })
            return list.length ? list : splitSides([], 0)
        }
        if (discCount > 1)
            return discs.map((d, i) => ({ label: "Disco " + (i + 1), prefix: "", start: 0, tracks: d }))
        if (t.length > 9 && cardW > 520) {
            const half = Math.ceil(t.length / 2)
            return [{ label: "", prefix: "", start: 0, tracks: t.slice(0, half) },
                    { label: "", prefix: "", start: half, tracks: t.slice(half) }]
        }
        return [{ label: "", prefix: "", start: 0, tracks: t }]
    }
    readonly property int columns: groups.length > 1 && cardW > 500 ? 2 : 1

    // ------------------------------------------------------------ componentes
    // Una canción impresa. Tiene lo que lee el menú de canción (TrackMenu), como una TrackRow.
    component PrintedTrack: Item {
        id: pt
        property var track: ({})
        property string code
        readonly property string title: track.title ?? ""
        readonly property string path: track.path ?? ""
        readonly property int playlistRow: track.index ?? -1
        readonly property bool removable: bc.removable
        readonly property string removeText: bc.removeText
        readonly property bool movable: bc.movable
        readonly property bool current: playlistRow >= 0 && playlistRow === player.currentIndex
        readonly property bool active: hover.hovered || (bc.menu !== null && bc.menu.visible && bc.menu.target === pt)
        readonly property bool showArtist: (track.artist ?? "") !== "" && bc.artist.indexOf(track.artist) < 0
        signal activated()
        signal removeRequested()
        signal moveRequested(int delta)
        onActivated: bc.trackActivated(track)
        onRemoveRequested: bc.trackRemoveRequested(track)
        onMoveRequested: (delta) => bc.trackMoveRequested(track, delta)

        Layout.fillWidth: true
        implicitHeight: line.implicitHeight + bc.fs(0.014, 5, 9)

        HoverHandler { id: hover; cursorShape: Qt.PointingHandCursor }
        Rectangle {
            anchors.fill: parent
            anchors.leftMargin: -6
            anchors.rightMargin: -6
            radius: 3
            color: Qt.rgba(bc.ink.r, bc.ink.g, bc.ink.b, pt.current ? 0.1 : pt.active ? 0.06 : 0)
        }
        MouseArea {
            anchors.fill: parent
            acceptedButtons: Qt.LeftButton | Qt.RightButton
            onDoubleClicked: (mouse) => { if (mouse.button === Qt.LeftButton) pt.activated() }
            onClicked: (mouse) => { if (mouse.button === Qt.RightButton && bc.menu) bc.menu.openFor(pt) }
        }
        RowLayout {
            id: line
            anchors.left: parent.left
            anchors.right: parent.right
            anchors.verticalCenter: parent.verticalCenter
            spacing: bc.fs(0.018, 6, 12)

            Label {
                Layout.preferredWidth: bc.fs(0.05, 22, 34)
                text: pt.current ? (player.playing ? "\uE995" : "\uE769") : pt.code   // sonando / en pausa
                font.family: pt.current ? iconFont : bc.printFont
                font.pixelSize: bc.fs(0.026, 11, 15)
                color: pt.current ? bc.inkAccent : bc.ink
                opacity: pt.current ? 1 : 0.55
            }
            ColumnLayout {
                Layout.fillWidth: true
                spacing: 0
                Label {
                    Layout.fillWidth: true
                    text: pt.title
                    elide: Text.ElideRight
                    font.family: bc.printFont
                    font.pixelSize: bc.fs(0.03, 12, 17)
                    font.weight: pt.current ? Font.Bold : Font.Normal
                    color: pt.current ? bc.inkAccent : bc.ink
                }
                Label {
                    Layout.fillWidth: true
                    visible: pt.showArtist
                    text: pt.track.artist ?? ""
                    elide: Text.ElideRight
                    font.family: bc.printFont
                    font.pixelSize: bc.fs(0.023, 10, 13)
                    font.italic: !bc.cd
                    color: bc.ink
                    opacity: 0.6
                }
            }
            Label {
                text: Util.fmt(pt.track.duration ?? 0)
                font.family: bc.printFont
                font.pixelSize: bc.fs(0.026, 11, 15)
                font.features: { "tnum": 1 }
                color: bc.ink
                opacity: 0.7
            }
        }
    }

    // Lo impreso: título, lista de canciones y pie con los datos y un código de barras
    component Print: ColumnLayout {
        spacing: bc.fs(0.012, 4, 10)

        Label {
            Layout.fillWidth: true
            text: bc.kicker.toUpperCase()
            font.family: bc.printFont
            font.pixelSize: bc.fs(0.021, 10, 12)
            font.letterSpacing: 2
            color: bc.ink
            opacity: 0.55
        }
        Label {
            Layout.fillWidth: true
            text: bc.title
            font.family: bc.printFont
            font.pixelSize: bc.fs(0.058, 18, 34)
            font.weight: Font.Bold
            wrapMode: Text.WordWrap
            maximumLineCount: 2
            elide: Text.ElideRight
            color: bc.ink
        }
        Label {
            Layout.fillWidth: true
            visible: bc.artist !== ""
            text: bc.artist
            font.family: bc.printFont
            font.pixelSize: bc.fs(0.032, 13, 19)
            font.italic: !bc.cd
            elide: Text.ElideRight
            color: bc.ink
            opacity: 0.8
        }
        Label {
            Layout.fillWidth: true
            visible: bc.note !== ""
            text: bc.note
            font.family: bc.printFont
            font.pixelSize: bc.fs(0.023, 10, 13)
            wrapMode: Text.WordWrap
            maximumLineCount: 2
            elide: Text.ElideRight
            color: bc.ink
            opacity: 0.6
        }
        Rectangle {
            Layout.fillWidth: true
            Layout.topMargin: bc.fs(0.01, 2, 8)
            implicitHeight: 1
            color: bc.ink
            opacity: 0.3
        }

        // Canciones (se desplazan si no caben)
        Flickable {
            id: list
            Layout.fillWidth: true
            Layout.fillHeight: true
            clip: true
            contentWidth: width
            contentHeight: sides.implicitHeight
            boundsBehavior: Flickable.StopAtBounds
            ScrollBar.vertical: ScrollBar { policy: list.contentHeight > list.height ? ScrollBar.AlwaysOn : ScrollBar.AlwaysOff }

            GridLayout {
                id: sides
                width: list.width - (list.contentHeight > list.height ? 14 : 0)
                columns: bc.columns
                columnSpacing: bc.fs(0.05, 14, 36)
                rowSpacing: bc.fs(0.02, 6, 14)

                Repeater {
                    model: bc.groups
                    ColumnLayout {
                        id: side
                        required property var modelData
                        Layout.fillWidth: true
                        Layout.preferredWidth: 1
                        Layout.alignment: Qt.AlignTop
                        spacing: 0
                        Label {
                            visible: side.modelData.label !== ""
                            Layout.bottomMargin: bc.fs(0.008, 2, 6)
                            text: side.modelData.label.toUpperCase()
                            font.family: bc.printFont
                            font.pixelSize: bc.fs(0.022, 10, 13)
                            font.weight: Font.Bold
                            font.letterSpacing: 2
                            color: bc.inkAccent
                        }
                        Repeater {
                            model: side.modelData.tracks
                            PrintedTrack {
                                required property var modelData
                                required property int index
                                track: modelData
                                code: side.modelData.prefix !== "" ? side.modelData.prefix + (index + 1)
                                    : String(side.modelData.start + index + 1).padStart(2, "0")
                            }
                        }
                    }
                }
            }
        }
        Label {
            visible: bc.tracks.length === 0
            Layout.fillWidth: true
            text: "Sin canciones"
            font.family: bc.printFont
            font.italic: true
            color: bc.ink
            opacity: 0.6
        }

        // Pie
        Rectangle {
            Layout.fillWidth: true
            implicitHeight: 1
            color: bc.ink
            opacity: 0.3
        }
        RowLayout {
            Layout.fillWidth: true
            spacing: 12
            ColumnLayout {
                Layout.fillWidth: true
                spacing: 0
                Label {
                    Layout.fillWidth: true
                    text: bc.details
                    elide: Text.ElideRight
                    font.family: bc.printFont
                    font.pixelSize: bc.fs(0.022, 10, 13)
                    color: bc.ink
                    opacity: 0.7
                }
                Label {
                    Layout.fillWidth: true
                    text: bc.cd ? (bc.discCount === 2 ? "DOBLE CD" : bc.discCount > 2 ? bc.discCount + " CD" : "DISCO COMPACTO")
                                  + "  ·  AUDIO DIGITAL"
                                : (bc.discCount === 2 ? "ÁLBUM DOBLE  ·  " : bc.discCount > 2 ? bc.discCount + " DISCOS  ·  " : "")
                                  + "ESTÉREO  ·  33⅓ RPM"
                    elide: Text.ElideRight
                    font.family: bc.printFont
                    font.pixelSize: bc.fs(0.017, 8, 10)
                    font.letterSpacing: 1.5
                    color: bc.ink
                    opacity: 0.45
                }
            }
            // Código de barras de adorno, distinto para cada título
            Row {
                spacing: 1
                Repeater {
                    model: 30
                    Rectangle {
                        required property int index
                        readonly property int code: (bc.title.charCodeAt(index % Math.max(1, bc.title.length)) || 7) * (index + 3)
                        width: 1 + code % 3
                        height: bc.fs(0.05, 16, 30)
                        color: bc.ink
                        opacity: index % 4 === 3 ? 0 : 0.85
                    }
                }
            }
        }
    }

    // Portada (la tapa del estuche)
    Component {
        id: imageCover
        CoverArt {
            source: bc.source
            radius: bc.cd ? 1 : 3
            glyphSize: width * 0.3
            decodeSize: 600
            asynchronous: false
        }
    }
    // La portada pequeña, solo para el fondo difuminado del interior
    Image {
        id: art
        source: bc.source
        sourceSize: Qt.size(64, 64)
        fillMode: Image.PreserveAspectCrop
        asynchronous: true
        visible: false
    }
    // Fondo del interior: la portada difuminada y oscurecida (sin portada, el color del tema)
    component ArtBackdrop: Item {
        clip: true
        Rectangle {
            anchors.fill: parent
            color: bc.win ? bc.win.palette.base : "#202020"
        }
        MultiEffect {
            anchors.fill: parent
            visible: bc.hasArt
            source: art
            autoPaddingEnabled: false
            blurEnabled: true
            blur: 1.0
            blurMax: 48
            saturation: 0.1
        }
        Rectangle {
            anchors.fill: parent
            visible: bc.hasArt
            color: Qt.rgba(0, 0, 0, 0.45)
        }
    }
    // Sombra del pliegue, en el borde de una cara que da a la bisagra
    component Fold: Rectangle {
        property bool onRight: false
        anchors.top: parent.top
        anchors.bottom: parent.bottom
        anchors.left: onRight ? undefined : parent.left
        anchors.right: onRight ? parent.right : undefined
        width: bc.cardW * 0.05
        gradient: Gradient {
            orientation: Gradient.Horizontal
            GradientStop { position: 0.0; color: Qt.rgba(0, 0, 0, onRight ? 0 : 0.45) }
            GradientStop { position: 1.0; color: Qt.rgba(0, 0, 0, onRight ? 0.45 : 0) }
        }
    }
    component Shadowed: Item {
        layer.enabled: true
        layer.effect: MultiEffect {
            shadowEnabled: true
            shadowBlur: 0.6
            shadowOpacity: 0.55
            shadowHorizontalOffset: 4
            shadowVerticalOffset: 2
        }
    }

    // ------------------------------------------------------------------ escena
    Item {
        id: scene
        width: bc.cardW * 2 + bc.discD * bc.peek
        height: bc.cardH
        // Cerrado, el estuche (la mitad derecha de la escena) queda en el centro; al abrirse se aparta
        x: Math.max(0, (bc.width - width) / 2) - (1 - bc.flip) * (bc.cardW - bc.discD * bc.peek) / 2
        y: Math.max(0, (bc.height - height) / 2)

        // El disco, debajo del interior: sale por la derecha cuando la tapa ya se abrió
        DiscCover {
            id: peekDisc
            readonly property real center: bc.cardW * 1.5
                                           + bc.out * (bc.cardW / 2 - bc.discD / 2 + bc.discD * bc.peek)
            width: bc.discD
            height: width
            x: center - width / 2
            y: (bc.cardH - height) / 2
            style: bc.style
            arm: false
            source: bc.source
            playing: false   // el disco que asoma del álbum abierto no gira
            decodeSize: 600
            asynchronous: false

            // Solo la parte que asoma: lo de debajo del estuche (tapado, o todo el disco con el estuche
            // cerrado) no responde, para que tocar la portada o el interior no ponga música
            function outside(px) { return bc.out === 1 && peekDisc.x + px > bc.cardW * 2 }
            HoverHandler {
                id: discHover
                cursorShape: peekDisc.outside(point.position.x) ? Qt.PointingHandCursor : Qt.ArrowCursor
            }
            TapHandler { onTapped: (ep) => { if (peekDisc.outside(ep.position.x)) bc.discClicked() } }
            ToolTip.text: bc.spinning ? "Pausar" : "Reproducir"
            ToolTip.visible: discHover.hovered && outside(discHover.point.position.x)
            ToolTip.delay: 600
        }

        // Interior del vinilo: la cara derecha de la funda doble
        Shadowed {
            visible: !bc.cd
            x: bc.cardW
            width: bc.cardW
            height: bc.cardH
            ArtBackdrop { anchors.fill: parent }
            // La marca redonda que deja el disco con los años
            Rectangle {
                width: bc.discD * 0.97
                height: width
                radius: width / 2
                anchors.centerIn: parent
                color: "transparent"
                border.width: bc.cardH * 0.03
                border.color: Qt.rgba(1, 1, 1, 0.05)
            }
            Fold {}
            Print {
                anchors.fill: parent
                anchors.margins: bc.cardH * 0.065
                anchors.leftMargin: bc.cardH * 0.085
            }
        }

        // Bandeja del CD: la lista sobre la portada difuminada, entre los dos lomos
        JewelCase {
            visible: bc.cd
            x: bc.cardW
            width: bc.cardW
            height: bc.cardH
            hinge: false
            shadow: visible
            Item {
                id: tray
                anchors.fill: parent
                readonly property real spine: bc.cardH * 0.06
                ArtBackdrop { anchors.fill: parent }
                // Dónde va el CD en la bandeja
                Rectangle {
                    width: bc.discD
                    height: width
                    radius: width / 2
                    anchors.centerIn: parent
                    color: "transparent"
                    border.width: Math.max(1, bc.cardH * 0.004)
                    border.color: Qt.rgba(1, 1, 1, 0.08)
                }
                // Lomos, con el artista y el título a lo largo
                Repeater {
                    model: [-90, 90]
                    Rectangle {
                        required property int modelData
                        required property int index
                        x: index === 0 ? 0 : tray.width - width
                        width: tray.spine
                        height: tray.height
                        color: bc.spineColor
                        Rectangle {   // pliegue
                            x: parent.index === 0 ? parent.width - 1 : 0
                            width: 1
                            height: parent.height
                            color: bc.spineInk
                            opacity: 0.2
                        }
                        Label {
                            anchors.centerIn: parent
                            width: tray.height - 24
                            rotation: parent.modelData
                            horizontalAlignment: Text.AlignHCenter
                            elide: Text.ElideRight
                            text: [bc.artist, bc.title].filter(s => s).join("  ·  ").toUpperCase()
                            font.family: bc.printFont
                            font.pixelSize: Math.max(8, tray.spine * 0.38)
                            font.letterSpacing: 1.5
                            color: bc.spineInk
                            opacity: 0.8
                        }
                    }
                }
                Print {
                    x: tray.spine + bc.cardH * 0.05
                    y: bc.cardH * 0.05
                    width: tray.width - 2 * x
                    height: tray.height - 2 * y
                }
            }
        }

        // La tapa: cerrada, encima del interior; al abrirse gira sobre su borde izquierdo (la bisagra) y
        // queda a la izquierda enseñando la portada en grande
        Flipable {
            id: lid
            x: bc.cardW
            width: bc.cardW
            height: bc.cardH
            // Tocar la portada cierra el estuche
            HoverHandler { id: lidHover; cursorShape: Qt.PointingHandCursor }
            TapHandler { onTapped: bc.toggle() }
            ToolTip.text: (bc.flip === 0 ? "Abrir " : "Cerrar ") + (bc.cd ? "la caja" : "la funda")
            ToolTip.visible: lidHover.hovered && (bc.flip === 0 || bc.flip === 1)
            ToolTip.delay: 800
            front: Item {
                anchors.fill: parent
                Shadowed {
                    anchors.fill: parent
                    visible: !bc.cd
                    Loader {
                        anchors.fill: parent
                        active: !bc.cd
                        sourceComponent: bc.cover ?? imageCover
                    }
                }
                JewelCase {
                    id: closedCase
                    anchors.fill: parent
                    visible: bc.cd
                    shadow: visible
                    Loader {
                        anchors.fill: parent
                        active: bc.cd
                        sourceComponent: bc.cover ?? imageCover
                    }
                }
                // Lomo de la caja cerrada: el álbum (y el artista) a lo largo, del color del tema
                Rectangle {
                    visible: bc.cd
                    x: 2
                    y: 2
                    width: closedCase.hingeWidth
                    height: parent.height - 4
                    radius: 2
                    color: bc.spineColor
                    // canto de plástico, con algo de brillo
                    Rectangle {
                        anchors.right: parent.right
                        width: 1
                        height: parent.height
                        color: Qt.rgba(1, 1, 1, 0.25)
                    }
                    Label {
                        anchors.centerIn: parent
                        width: parent.height - 24
                        rotation: 90
                        horizontalAlignment: Text.AlignHCenter
                        elide: Text.ElideRight
                        text: [bc.title, bc.artist].filter(x => x).join("  ·  ").toUpperCase()
                        font.family: bc.printFont
                        font.pixelSize: Math.max(8, closedCase.hingeWidth * 0.36)
                        font.letterSpacing: 1.5
                        color: bc.spineInk
                    }
                }
            }
            back: Item {
                anchors.fill: parent
                Shadowed {
                    anchors.fill: parent
                    visible: !bc.cd
                    Loader {
                        anchors.fill: parent
                        active: !bc.cd
                        sourceComponent: bc.cover ?? imageCover
                    }
                    Fold { onRight: true }
                }
                JewelCase {
                    anchors.fill: parent
                    visible: bc.cd
                    hingeOnRight: true
                    shadow: visible
                    Loader {
                        anchors.fill: parent
                        active: bc.cd
                        sourceComponent: bc.cover ?? imageCover
                    }
                }
            }
            transform: Rotation {
                origin.x: 0
                origin.y: lid.height / 2
                axis { x: 0; y: 1; z: 0 }
                angle: -bc.flip * 180
            }
        }
    }
}
