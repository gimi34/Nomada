package io.github.gimi34.nomada.library

import java.text.Collator
import java.util.Locale

/** Una temporada de un podcast: la arma [seasonsOf] a partir de las carpetas o de los nombres. */
data class Season(val key: String, val title: String, val number: Int, val episodes: List<Track>) {
    val id: Long get() = key.hashCode().toLong()
}

const val SEASONS_BY_FOLDER = "folder"
const val SEASONS_BY_NAME = "name"
const val NO_SEASON = "Sin temporada"

// «Temporada 3», «Temp. 3», «Season 03»: con o sin espacio
private val SEASON_WORD = Regex("""(?<![^\W\d_])(?:temporada|temp\.?|season)\s*0*(\d{1,3})(?!\d)""", RegexOption.IGNORE_CASE)
// «T3», «S03», «S03E05»: solo en mayúscula y pegado al número (una «s» suelta no es una temporada)
private val SEASON_LETTER = Regex("""(?<![^\W\d_])[TS]0*(\d{1,2})(?=E\d|(?![^\W_]))""")
// «EP.27», «Ep 3», «Episodio 12», «Capítulo 4», «Cap. 4», «#12» y la «E05» de «S03E05»
private val EPISODE = Regex(
    """(?<![^\W\d_])(?:episodio|episode|cap[ií]tulo|cap\.?|ep\.?)\s*0*(\d{1,4})(?!\d)|(?<=\d)E0*(\d{1,4})(?!\d)|#0*(\d{1,4})(?!\d)""",
    RegexOption.IGNORE_CASE,
)

/** Número de temporada escrito en un nombre (de archivo o de carpeta), o null. */
fun seasonIn(text: String): Int? =
    (SEASON_WORD.find(text) ?: SEASON_LETTER.find(text))?.groupValues?.get(1)?.toIntOrNull()

/** Número de episodio escrito en un nombre, o null. */
fun episodeIn(text: String): Int? =
    EPISODE.find(text)?.groupValues?.drop(1)?.firstOrNull { it.isNotEmpty() }?.toIntOrNull()

private fun fileName(path: String) = path.substringAfterLast('/').substringBeforeLast('.')

/**
 * Las temporadas, como en seasons.py:
 * - por carpeta: cada carpeta con episodios es una temporada, con su nombre;
 * - por el nombre: del nombre del archivo («T3», «S03», «Temporada 3») o, si no, del de su carpeta.
 *   Los que no la dicen van a «Sin temporada», al final.
 * Dentro de cada una, en orden de episodio («EP.27», «E05», «Cap. 4»…) y luego de nombre.
 */
fun seasonsOf(episodes: List<Track>, by: String): List<Season> {
    val collator = Collator.getInstance(Locale.forLanguageTag("es")).apply { strength = Collator.PRIMARY }
    val inOrder = compareBy<Track>({ episodeIn(fileName(it.path)) ?: episodeIn(it.title) ?: Int.MAX_VALUE })
        .then { a, b -> collator.compare(fileName(a.path), fileName(b.path)) }
    if (by != SEASONS_BY_NAME) {
        return episodes.groupBy { it.folder }.map { (folder, list) ->
            Season("dir|$folder", folder.substringAfterLast('/').ifEmpty { folder }, 0, list.sortedWith(inOrder))
        }.sortedWith { a, b -> collator.compare(a.title, b.title) }
    }
    return episodes.groupBy { t ->
        val folderName = t.folder.substringAfterLast('/')
        seasonIn(fileName(t.path)) ?: seasonIn(folderName) ?: folderName.toIntOrNull()?.takeIf { it in 1..999 } ?: 0
    }.map { (n, list) ->
        if (n == 0) Season("season|0", NO_SEASON, Int.MAX_VALUE, list.sortedWith(inOrder))
        else Season("season|$n", "Temporada $n", n, list.sortedWith(inOrder))
    }.sortedBy { it.number }
}
