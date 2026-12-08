.pragma library

// Temas oscuros de la aplicación. "system" (seguir a Windows) no está aquí:
// usa los colores del sistema tal cual.
//   window    = fondo
//   surface   = superficies (listas, campos, diálogos)
//   secondary = elementos secundarios (botones, bordes)
//   accent    = acento
//   text      = texto
var list = [
    { key: "orange",     name: "Naranja y negro", window: "#0b0b0c", surface: "#18181b", secondary: "#2a2a2e", accent: "#ff7a1a", text: "#f5f1ec" },
    { key: "midnight",   name: "Midnight",        window: "#101418", surface: "#1c252b", secondary: "#34434a", accent: "#a5b5b2", text: "#e7e9e4" },
    { key: "forest",     name: "Forest",          window: "#101c18", surface: "#1b3028", secondary: "#29483a", accent: "#8baf91", text: "#e4ebdd" },
    { key: "sunset",     name: "Sunset",          window: "#211b1a", surface: "#352724", secondary: "#674337", accent: "#d58b61", text: "#f2dcc3" },
    { key: "arctic",     name: "Arctic",          window: "#101820", surface: "#1d2a35", secondary: "#304656", accent: "#70c5d6", text: "#e5f1f5" },
    { key: "burgundy",   name: "Burgundy",        window: "#191315", surface: "#302126", secondary: "#59323d", accent: "#c17a83", text: "#f0e4e3" },
    { key: "monochrome", name: "Monochrome",      window: "#090909", surface: "#191919", secondary: "#303030", accent: "#a0a0a0", text: "#f5f5f5" },
    // Temas oscuros
    { key: "purple",     name: "Purple Haze",     window: "#15101e", surface: "#241b32", secondary: "#3b2b50", accent: "#b69aff", text: "#eee7fa" },
    { key: "ocean",      name: "Deep Ocean",      window: "#091820", surface: "#102b38", secondary: "#1d4352", accent: "#42c6c9", text: "#e0f3f2" },
    { key: "coffee",     name: "Coffee",          window: "#191410", surface: "#2b211a", secondary: "#493528", accent: "#c69b6d", text: "#f0e4d5" },
    { key: "crimson",    name: "Crimson",         window: "#1b1013", surface: "#30191e", secondary: "#542831", accent: "#ed6478", text: "#f7e8ea" },
    { key: "lavender",   name: "Lavender Night",  window: "#171522", surface: "#252238", secondary: "#3d3858", accent: "#b5a4e8", text: "#eeeafa" },
    { key: "amber",      name: "Amber",           window: "#19150d", surface: "#302719", secondary: "#504027", accent: "#e5ad50", text: "#f5ecd9" },
    { key: "slate",      name: "Slate",            window: "#13171c", surface: "#222a32", secondary: "#37434f", accent: "#8ca9c4", text: "#e7edf2" },
    { key: "neon",       name: "Neon",             window: "#101014", surface: "#1d1d25", secondary: "#30303c", accent: "#c2f970", text: "#f0f0f5" },
    { key: "plum",       name: "Plum",             window: "#1c121c", surface: "#302030", secondary: "#4b304c", accent: "#d18acb", text: "#f3e6f1" },

    // Temas claros
    { key: "white",      name: "Pure White",       window: "#ffffff", surface: "#f5f5f5", secondary: "#e8e8e8", accent: "#ff7a1a", text: "#202020" },
    { key: "cream",      name: "Cream",            window: "#f4efe6", surface: "#e9dfd1", secondary: "#d8cbbb", accent: "#b87945", text: "#352b24" },
    { key: "mint",       name: "Mint",             window: "#edf5f0", surface: "#dcebe2", secondary: "#c5dbce", accent: "#438b68", text: "#20392d" },
    { key: "sky",        name: "Sky",              window: "#edf4fa", surface: "#dce9f3", secondary: "#c5d9e8", accent: "#448dbb", text: "#203342" },
    { key: "rose",       name: "Rose",             window: "#f8eeee", surface: "#f0dede", secondary: "#e4c5c8", accent: "#c46c7e", text: "#41272e" },
    { key: "sand",       name: "Desert",           window: "#f3eee3", surface: "#e8ddc9", secondary: "#d5c6aa", accent: "#a77b42", text: "#352d20" },
    { key: "lavender_light", name: "Soft Lavender", window: "#f3f0fa", surface: "#e7e1f2", secondary: "#d5cbe6", accent: "#8870c4", text: "#302844" },
    { key: "silver",     name: "Silver",           window: "#eeeeef", surface: "#dddddf", secondary: "#c9c9cd", accent: "#606b7a", text: "#25262a" }
]

function byKey(key) {
    for (var i = 0; i < list.length; ++i)
        if (list[i].key === key)
            return list[i]
    return null
}
