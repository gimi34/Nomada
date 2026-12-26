package io.github.gimi34.nomada.audio

import android.content.Context
import java.text.Normalizer

/**
 * Perfiles de corrección para audífonos del proyecto AutoEQ (de Jaakko Pasanen, licencia MIT), incluidos
 * en la app (`assets/autoeq.txt`, el mismo archivo que la versión de escritorio). Se leen al buscar por
 * primera vez. Una línea por perfil, con tabuladores: modelo, quién lo midió, equipo y tipo, 1 si es la
 * medición que AutoEQ recomienda para ese modelo, preamplificador y filtros («PK 105 -2.3 0.7», con «;»).
 */
object AutoEq {
    const val MAX_RESULTS = 100
    private val FORMS = mapOf("over-ear" to "De diadema", "in-ear" to "In-ear", "earbud" to "De botón")

    class Result(val id: Int, val name: String, val source: String, val rig: String, val form: String, val recommended: Boolean)
    class Profile(val name: String, val source: String, val preamp: Double, val bands: List<PeqBand>)

    private class Row(val plain: String, val cols: List<String>)

    @Volatile private var rows: List<Row>? = null

    private fun load(context: Context): List<Row> = rows ?: synchronized(this) {
        rows ?: runCatching {
            context.assets.open("autoeq.txt").bufferedReader().useLines { lines ->
                lines.filter { it.isNotEmpty() && !it.startsWith("#") }
                    .map { it.split('\t') }
                    .filter { it.size >= 6 }
                    .map { Row(plain(it[0]), it) }
                    .toList()
            }
        }.getOrDefault(emptyList()).also { rows = it }
    }

    /** Sin acentos, espacios ni signos: «hd600» encuentra «HD 600». */
    private fun plain(text: String): String =
        Normalizer.normalize(text.lowercase(), Normalizer.Form.NFKD).filter { it.isLetterOrDigit() }

    private val WORD = Regex("""\w+""")

    private fun startsWord(name: String, text: String) = WORD.findAll(name).any { plain(name.substring(it.range.first)).startsWith(text) }

    fun count(context: Context) = load(context).size

    /**
     * (los mejores resultados, cuántos hay): modelos con todas las palabras. Primero los que tienen la
     * primera al empezar una palabra («hd600»: HD 600 antes que AH-D600) y los nombres más cortos; de un
     * mismo modelo, la medición recomendada. Tarda: fuera del hilo principal.
     */
    fun search(context: Context, text: String): Pair<List<Result>, Int> {
        val words = text.trim().split(Regex("""\s+""")).map(::plain).filter { it.isNotEmpty() }
        if (words.isEmpty()) return emptyList<Result>() to 0
        val all = load(context)
        val found = all.indices.filter { i -> words.all { it in all[i].plain } }
        val sorted = found.sortedWith(
            compareBy<Int>({ !startsWord(all[it].cols[0], words[0]) }, { all[it].plain.length }, { all[it].plain },
                { all[it].cols[3] != "1" }, { all[it].cols[1] }, { it }),
        )
        return sorted.take(MAX_RESULTS).map { i ->
            val c = all[i].cols
            val kind = c[2]
            val cut = kind.lastIndexOf(' ')
            val rig = if (cut >= 0) kind.substring(0, cut) else ""
            val form = if (cut >= 0) kind.substring(cut + 1) else kind
            Result(i, c[0], c[1], rig, FORMS[form] ?: form, c[3] == "1")
        } to found.size
    }

    fun profile(context: Context, id: Int): Profile? {
        val c = load(context).getOrNull(id)?.cols ?: return null
        val bands = c[5].split(';').filter { it.isNotBlank() }.mapNotNull { f ->
            val p = f.trim().split(' ')
            val type = FilterType.of(p.getOrNull(0) ?: "") ?: return@mapNotNull null
            PeqBand(type, true, p.getOrNull(1)?.toDoubleOrNull() ?: 1000.0, p.getOrNull(2)?.toDoubleOrNull() ?: 0.0,
                p.getOrNull(3)?.toDoubleOrNull() ?: 0.71).clean()
        }.take(PEQ_MAX_BANDS)
        return Profile(c[0], c[1], cleanPreamp(c[4].toDoubleOrNull() ?: 0.0), bands)
    }
}
