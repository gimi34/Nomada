.pragma library

// Temas de la aplicación. "dynamic" (colores de la portada, en Main.qml) y "system"
// (seguir a Windows) no están aquí. settings.py lee las claves de este archivo y decide
// si un tema es claro u oscuro por la luminosidad de `window`.
//   window    = fondo
//   surface   = superficies (listas, campos, diálogos)
//   secondary = elementos secundarios (botones, bordes)
//   accent    = acento
//   text      = texto
var list = [
    // Temas oscuros
    { key: "orange",     name: "Naranja y negro",   window: "#0b0b0c", surface: "#18181b", secondary: "#2a2a2e", accent: "#ff7a1a", text: "#f5f1ec" },
    { key: "midnight",   name: "Medianoche",        window: "#101418", surface: "#1c252b", secondary: "#34434a", accent: "#a5b5b2", text: "#e7e9e4" },
    { key: "forest",     name: "Bosque",            window: "#101c18", surface: "#1b3028", secondary: "#29483a", accent: "#8baf91", text: "#e4ebdd" },
    { key: "sunset",     name: "Atardecer",         window: "#211b1a", surface: "#352724", secondary: "#674337", accent: "#d58b61", text: "#f2dcc3" },
    { key: "arctic",     name: "Ártico",            window: "#101820", surface: "#1d2a35", secondary: "#304656", accent: "#70c5d6", text: "#e5f1f5" },
    { key: "burgundy",   name: "Borgoña",           window: "#191315", surface: "#302126", secondary: "#59323d", accent: "#c17a83", text: "#f0e4e3" },
    { key: "monochrome", name: "Monocromo",         window: "#090909", surface: "#191919", secondary: "#303030", accent: "#a0a0a0", text: "#f5f5f5" },
    { key: "purple",     name: "Bruma morada",      window: "#15101e", surface: "#241b32", secondary: "#3b2b50", accent: "#b69aff", text: "#eee7fa" },
    { key: "ocean",      name: "Océano profundo",   window: "#091820", surface: "#102b38", secondary: "#1d4352", accent: "#42c6c9", text: "#e0f3f2" },
    { key: "coffee",     name: "Café",              window: "#191410", surface: "#2b211a", secondary: "#493528", accent: "#c69b6d", text: "#f0e4d5" },
    { key: "crimson",    name: "Carmesí",           window: "#1b1013", surface: "#30191e", secondary: "#542831", accent: "#ed6478", text: "#f7e8ea" },
    { key: "lavender",   name: "Noche lavanda",     window: "#171522", surface: "#252238", secondary: "#3d3858", accent: "#b5a4e8", text: "#eeeafa" },
    { key: "amber",      name: "Ámbar",             window: "#19150d", surface: "#302719", secondary: "#504027", accent: "#e5ad50", text: "#f5ecd9" },
    { key: "slate",      name: "Pizarra",           window: "#13171c", surface: "#222a32", secondary: "#37434f", accent: "#8ca9c4", text: "#e7edf2" },
    { key: "neon",       name: "Neón",              window: "#101014", surface: "#1d1d25", secondary: "#30303c", accent: "#c2f970", text: "#f0f0f5" },
    { key: "plum",       name: "Ciruela",           window: "#1c121c", surface: "#302030", secondary: "#4b304c", accent: "#d18acb", text: "#f3e6f1" },
    { key: "emerald",    name: "Esmeralda",         window: "#0c1713", surface: "#192923", secondary: "#2c443a", accent: "#3cdd9a", text: "#e8f3ee" },
    { key: "teal",       name: "Verde azulado",     window: "#0c1716", surface: "#192927", secondary: "#2c4441", accent: "#33ccb8", text: "#e8f3f1" },
    { key: "cobalt",     name: "Cobalto",           window: "#0c1017", surface: "#191e29", secondary: "#2c3444", accent: "#5f90f2", text: "#e8ebf3" },
    { key: "denim",      name: "Mezclilla",         window: "#0c1117", surface: "#192129", secondary: "#2c3744", accent: "#729bca", text: "#e8edf3" },
    { key: "indigo",     name: "Índigo",            window: "#0c0d17", surface: "#191a29", secondary: "#2c2e44", accent: "#828bed", text: "#e8e9f3" },
    { key: "violet",     name: "Violeta",           window: "#110c17", surface: "#211929", secondary: "#372c44", accent: "#ae75f0", text: "#ede8f3" },
    { key: "mauve",      name: "Malva",             window: "#150c17", surface: "#271929", secondary: "#402c44", accent: "#bb99c2", text: "#f1e8f3" },
    { key: "fuchsia",    name: "Fucsia",            window: "#170c14", surface: "#291924", secondary: "#442c3d", accent: "#ee63c4", text: "#f3e8ef" },
    { key: "sakura",     name: "Cerezo",            window: "#170c11", surface: "#291920", secondary: "#442c36", accent: "#f2a6c6", text: "#f3e8ec" },
    { key: "ruby",       name: "Rubí",              window: "#170c0d", surface: "#29191a", secondary: "#442c2e", accent: "#f04c59", text: "#f3e8e9" },
    { key: "coral",      name: "Coral",             window: "#170e0c", surface: "#291c19", secondary: "#44302c", accent: "#f7856e", text: "#f3eae8" },
    { key: "rust",       name: "Óxido",             window: "#17100c", surface: "#291e19", secondary: "#44332c", accent: "#d2744b", text: "#f3ebe8" },
    { key: "gold",       name: "Oro",               window: "#17150c", surface: "#292619", secondary: "#443f2c", accent: "#f0ca42", text: "#f3f0e8" },
    { key: "lemon",      name: "Limón",             window: "#17160c", surface: "#292819", secondary: "#44432c", accent: "#f2e85f", text: "#f3f2e8" },
    { key: "olive",      name: "Oliva",             window: "#16170c", surface: "#282919", secondary: "#42442c", accent: "#b4bc62", text: "#f2f3e8" },
    { key: "moss",       name: "Musgo",             window: "#11170c", surface: "#202919", secondary: "#36442c", accent: "#8eb96e", text: "#ecf3e8" },
    // A juego con la portada en vinilo: cartón oscuro, papel envejecido y la etiqueta naranja de un sello
    { key: "turntable",  name: "Tocadiscos",        window: "#17120d", surface: "#241c14", secondary: "#3e3023", accent: "#e0923a", text: "#f1e6d2" },

    // Temas claros
    { key: "white",      name: "Blanco puro",       window: "#ffffff", surface: "#f5f5f5", secondary: "#e8e8e8", accent: "#ff7a1a", text: "#202020" },
    { key: "cream",      name: "Crema",             window: "#f4efe6", surface: "#e9dfd1", secondary: "#d8cbbb", accent: "#b87945", text: "#352b24" },
    { key: "mint",       name: "Menta",             window: "#edf5f0", surface: "#dcebe2", secondary: "#c5dbce", accent: "#438b68", text: "#20392d" },
    { key: "sky",        name: "Cielo",             window: "#edf4fa", surface: "#dce9f3", secondary: "#c5d9e8", accent: "#448dbb", text: "#203342" },
    { key: "rose",       name: "Rosa",              window: "#f8eeee", surface: "#f0dede", secondary: "#e4c5c8", accent: "#c46c7e", text: "#41272e" },
    { key: "sand",       name: "Desierto",          window: "#f3eee3", surface: "#e8ddc9", secondary: "#d5c6aa", accent: "#a77b42", text: "#352d20" },
    { key: "lavender_light", name: "Lavanda suave", window: "#f3f0fa", surface: "#e7e1f2", secondary: "#d5cbe6", accent: "#8870c4", text: "#302844" },
    { key: "silver",     name: "Plata",             window: "#eeeeef", surface: "#dddddf", secondary: "#c9c9cd", accent: "#606b7a", text: "#25262a" },
    { key: "peach",      name: "Durazno",           window: "#f9f3f0", surface: "#f0e5e0", secondary: "#e0cfc8", accent: "#d25e2d", text: "#38261e" },
    { key: "aqua",       name: "Aguamarina",        window: "#f0f9f9", surface: "#e0f0f0", secondary: "#c8dfe0", accent: "#209397", text: "#1e3738" },
    { key: "butter",     name: "Mantequilla",       window: "#f9f7f0", surface: "#f0ece0", secondary: "#e0dac8", accent: "#b38c19", text: "#38321e" },
    { key: "sage",       name: "Salvia",            window: "#f2f9f0", surface: "#e3f0e0", secondary: "#cce0c8", accent: "#598650", text: "#23381e" },
    { key: "blush",      name: "Rubor",             window: "#f9f0f3", surface: "#f0e0e5", secondary: "#e0c8d0", accent: "#c24770", text: "#381e27" },
    // A juego con la portada en CD: plateado, y el violeta del reflejo tornasol como acento
    { key: "compactdisc", name: "Disco compacto",   window: "#e7eaef", surface: "#f5f6f8", secondary: "#cdd2db", accent: "#6a58e8", text: "#1b1f27" }
]

// Los que se ven en Configuración sin abrir «Todos los temas» (más Dinámico y Sistema)
var featured = ["orange", "midnight", "forest", "purple", "ocean", "crimson"]

function byKey(key) {
    for (var i = 0; i < list.length; ++i)
        if (list[i].key === key)
            return list[i]
    return null
}

// Fondo claro: luminancia de `window` por encima de la mitad
function isLight(theme) {
    var c = theme.window
    var r = parseInt(c.substr(1, 2), 16), g = parseInt(c.substr(3, 2), 16), b = parseInt(c.substr(5, 2), 16)
    return (0.299 * r + 0.587 * g + 0.114 * b) / 255 > 0.5
}

function dark()  { return list.filter(function (t) { return !isLight(t) }) }
function light() { return list.filter(function (t) { return isLight(t) }) }
