package io.github.gimi34.nomada.library

import android.content.Context
import androidx.media3.common.Metadata
import androidx.media3.common.util.UnstableApi
import androidx.media3.extractor.metadata.id3.BinaryFrame
import androidx.media3.extractor.metadata.id3.TextInformationFrame
import androidx.media3.extractor.metadata.vorbis.VorbisComment
import io.github.gimi34.nomada.audio.readAudioFormat
import java.io.File
import java.nio.charset.Charset

/** Una línea de la letra: `timeMs` es -1 si la letra no está sincronizada. */
data class LyricLine(val timeMs: Long, val text: String)

data class Lyrics(val lines: List<LyricLine>, val synced: Boolean) {
    val isEmpty: Boolean get() = lines.isEmpty()

    /** La línea que suena en `positionMs` (la última que ya empezó), o -1 antes de la primera. */
    fun indexAt(positionMs: Long): Int {
        if (!synced) return -1
        var lo = 0
        var hi = lines.size - 1
        var found = -1
        while (lo <= hi) {
            val mid = (lo + hi) ushr 1
            if (lines[mid].timeMs <= positionMs) { found = mid; lo = mid + 1 } else hi = mid - 1
        }
        return found
    }

    companion object { val EMPTY = Lyrics(emptyList(), false) }
}

// -------------------------------------------------------------------- LRC
private val LRC_TIME = Regex("""\[(\d+):(\d{1,2}(?:[.:]\d{1,3})?)]""")
private val LRC_OFFSET = Regex("""\[offset:\s*([+-]?\d+)\s*]""", RegexOption.IGNORE_CASE)
private val LRC_WORD_TIME = Regex("""<\d+:\d+(?:[.:]\d+)?>""")
private val LRC_VOICE = Regex("""^v\d+:\s*""")  // marca de voz/cantante («v1:», «v2:») de algunos LRC
private val LRC_TAG = Regex("""^\[[A-Za-z#]+:.*]$""")  // [ti:…], [ar:…], [by:…]

/** Las líneas con marca de tiempo de un texto LRC, en orden (vacío si no tiene ninguna), como metadata.py. */
fun parseLrc(text: String): List<LyricLine> {
    var offset = 0L
    val lines = ArrayList<LyricLine>()
    for (line in text.lines()) {
        val raw = line.trim()
        val off = LRC_OFFSET.matchAt(raw, 0)
        if (off != null) { offset = off.groupValues[1].toLong(); continue }
        val times = ArrayList<Long>()
        var pos = 0
        while (true) {
            val m = LRC_TIME.matchAt(raw, pos) ?: break
            val minutes = m.groupValues[1].toLong()
            val seconds = m.groupValues[2].replace(':', '.').toDouble()
            times += minutes * 60_000 + (seconds * 1000).toLong()
            pos = m.range.last + 1
        }
        if (times.isEmpty()) continue
        val lyric = LRC_VOICE.replace(LRC_WORD_TIME.replace(raw.substring(pos), "").trim(), "")
        times.forEach { lines += LyricLine(maxOf(0, it - offset), lyric) }
    }
    return lines.sortedBy { it.timeMs }
}

/** Letra de un texto: sincronizada si es LRC; si no, línea a línea (sin las etiquetas [ti:…] y similares). */
fun lyricsOf(text: String?): Lyrics {
    if (text.isNullOrBlank()) return Lyrics.EMPTY
    val synced = parseLrc(text)
    if (synced.isNotEmpty()) return Lyrics(synced, true)
    val lines = text.trim().lines().map { it.trimEnd() }.filterNot { LRC_TAG.matches(it.trim()) }
        .dropWhile { it.isBlank() }.dropLastWhile { it.isBlank() }
    return if (lines.isEmpty()) Lyrics.EMPTY else Lyrics(lines.map { LyricLine(-1, it) }, false)
}

// ---------------------------------------------------------- etiquetas
/**
 * La letra incrustada: SYLT/USLT en MP3 (ID3), LYRICS/UNSYNCEDLYRICS en FLAC, Ogg y Opus, ©lyr en M4A.
 * Si hay varias, gana la sincronizada.
 */
@UnstableApi
fun lyricsOf(metadata: Metadata?): Lyrics {
    metadata ?: return Lyrics.EMPTY
    val texts = ArrayList<String>()
    for (i in 0 until metadata.length()) {
        when (val e = metadata.get(i)) {
            is VorbisComment -> if (e.key.uppercase() in VORBIS_KEYS) texts += e.value
            is TextInformationFrame -> if (e.id == "USLT") texts += e.values.joinToString("\n")  // M4A (©lyr)
            is BinaryFrame -> when (e.id) {
                "SYLT" -> parseSylt(e.data)?.let { return it }
                "USLT" -> parseUslt(e.data)?.let { texts += it }
            }
        }
    }
    val all = texts.map(::lyricsOf).filterNot { it.isEmpty }
    return all.firstOrNull { it.synced } ?: all.firstOrNull() ?: Lyrics.EMPTY
}

private val VORBIS_KEYS = setOf("LYRICS", "UNSYNCEDLYRICS", "SYNCEDLYRICS", "UNSYNCED LYRICS")

private fun charsetOf(encoding: Int): Charset = when (encoding) {
    1 -> Charsets.UTF_16
    2 -> Charsets.UTF_16BE
    3 -> Charsets.UTF_8
    else -> Charsets.ISO_8859_1
}

/** Dónde acaba un texto terminado en cero a partir de `from` (dos ceros alineados en UTF-16). */
private fun endOfText(data: ByteArray, from: Int, encoding: Int): Int {
    val wide = encoding == 1 || encoding == 2
    var i = from
    while (i < data.size) {
        if (!wide && data[i].toInt() == 0) return i
        if (wide && i + 1 < data.size && data[i].toInt() == 0 && data[i + 1].toInt() == 0 && (i - from) % 2 == 0) return i
        i += if (wide) 2 else 1
    }
    return data.size
}

private fun terminatorSize(encoding: Int) = if (encoding == 1 || encoding == 2) 2 else 1

/** USLT: codificación, idioma (3), descripción terminada en cero y el texto. */
internal fun parseUslt(data: ByteArray): String? {
    if (data.size < 5) return null
    val enc = data[0].toInt()
    val descEnd = endOfText(data, 4, enc)
    val start = (descEnd + terminatorSize(enc)).coerceAtMost(data.size)
    return String(data, start, data.size - start, charsetOf(enc)).trimEnd('\u0000')
}

/** SYLT con marcas en milisegundos: codificación, idioma (3), formato, tipo, descripción y [texto, tiempo]… */
internal fun parseSylt(data: ByteArray): Lyrics? {
    if (data.size < 7) return null
    val enc = data[0].toInt()
    if (data[4].toInt() != 2) return null  // en fotogramas MPEG: no se puede sin más
    var pos = endOfText(data, 6, enc) + terminatorSize(enc)
    val lines = ArrayList<LyricLine>()
    while (pos < data.size) {
        val end = endOfText(data, pos, enc)
        val text = String(data, pos, end - pos, charsetOf(enc))
        pos = end + terminatorSize(enc)
        if (pos + 4 > data.size) break
        val time = ((data[pos].toLong() and 0xFF) shl 24) or ((data[pos + 1].toLong() and 0xFF) shl 16) or
            ((data[pos + 2].toLong() and 0xFF) shl 8) or (data[pos + 3].toLong() and 0xFF)
        pos += 4
        lines += LyricLine(time, text.trim().removePrefix("\n"))
    }
    return if (lines.isEmpty()) null else Lyrics(lines.sortedBy { it.timeMs }, true)
}

// -------------------------------------------------------------- archivo
/**
 * La letra de una canción: un .lrc con el mismo nombre en su carpeta (si Android deja leerlo) y, si no,
 * la incrustada. Lee el archivo: nunca en el hilo principal.
 */
@UnstableApi
fun readLyrics(context: Context, track: Track): Lyrics {
    if (track.remote) return Navidrome.lyrics(track) ?: Lyrics.EMPTY  // la del servidor
    if (track.path.isNotEmpty()) {
        val lrc = File(track.path.substringBeforeLast('.') + ".lrc")
        val text = runCatching { if (lrc.canRead()) readText(lrc) else null }.getOrNull()
        lyricsOf(text).takeIf { !it.isEmpty }?.let { return it }
    }
    return lyricsOf(readAudioFormat(context, track.uri)?.metadata)
}

private fun readText(file: File): String? {
    val bytes = file.readBytes()
    if (bytes.size >= 3 && bytes[0] == 0xEF.toByte() && bytes[1] == 0xBB.toByte() && bytes[2] == 0xBF.toByte()) {
        return String(bytes, 3, bytes.size - 3, Charsets.UTF_8)
    }
    val utf8 = Charsets.UTF_8.newDecoder()
    return runCatching { utf8.decode(java.nio.ByteBuffer.wrap(bytes)).toString() }
        .getOrElse { String(bytes, Charset.forName("windows-1252")) }
}
