.pragma library

// Colores del visualizador (`appSettings.visualizerTheme`). Las claves están también en settings.py (OPTIONS).
//   low = segmentos de abajo   hot = los de arriba (el límite)   bg = fondo de la pantalla
//   mid = zona intermedia, justo debajo del límite (opcional: sin ella, dos zonas)
// "accent" no tiene colores fijos: sale del acento de la aplicación (con el tema «Dinámico», de la portada).
var list = [
    { key: "vfd",     name: "Fluorescente", low: "#62f5e6", mid: "#a6f56b", hot: "#ffb648", bg: "#05090a" },
    { key: "phosphor", name: "Fósforo",     low: "#3df28a", mid: "#9cff4f", hot: "#efff8a", bg: "#030a06" },
    { key: "led",     name: "LED",          low: "#ff4433", mid: "#ff8c1f", hot: "#ffd23a", bg: "#0b0404" },
    { key: "traffic", name: "Semáforo",     low: "#2fe06a", mid: "#ffd83a", hot: "#ff3b30", bg: "#050806" },
    { key: "ice",     name: "Hielo",        low: "#55a8ff", mid: "#8fe0ff", hot: "#eef6ff", bg: "#04070d" },
    { key: "sunset",  name: "Atardecer",    low: "#ff5c8a", mid: "#ff8a5c", hot: "#ffc04d", bg: "#0c0509" },
    { key: "vu",      name: "Aguja de VU",  low: "#e4e7ea", mid: "#ffb02e", hot: "#ff4a3d", bg: "#080808" },
    { key: "accent",  name: "Del tema",     low: "", mid: "", hot: "", bg: "" }
]

// Colores listos para usar; `accent` es el acento actual de la ventana grande
function colors(key, accent) {
    if (key === "accent") {
        return {
            low: accent,
            mid: Qt.tint(accent, Qt.rgba(1, 1, 1, 0.32)),
            hot: Qt.tint(accent, Qt.rgba(1, 1, 1, 0.68)),
            bg: Qt.tint("#070707", Qt.rgba(accent.r, accent.g, accent.b, 0.06))
        }
    }
    for (var i = 0; i < list.length; ++i)
        if (list[i].key === key)
            return list[i]
    return list[0]
}

// El siguiente de la lista (tecla C en la ventana del visualizador)
function next(key) {
    for (var i = 0; i < list.length; ++i)
        if (list[i].key === key)
            return list[(i + 1) % list.length].key
    return list[0].key
}
