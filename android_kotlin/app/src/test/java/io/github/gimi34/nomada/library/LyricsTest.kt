package io.github.gimi34.nomada.library

import androidx.media3.common.Metadata
import androidx.media3.extractor.metadata.id3.BinaryFrame
import androidx.media3.extractor.metadata.vorbis.VorbisComment
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class LyricsTest {
    /** Como las que trae la música del usuario: etiquetas [ti:…] y luego líneas con tiempo. */
    @Test
    fun lrcWithTags() {
        val text = "[ti:Angustias]\n[ar:Enjambre]\n[by:x]\n\n[00:06.84]Angustias\n[00:08.31]No hay nada que puedas decir\n[01:13.4]<00:01.00>Que v1: me vaya\n"
        val l = lyricsOf(text)
        assertTrue(l.synced)
        assertEquals(listOf(6840L, 8310L, 73400L), l.lines.map { it.timeMs })
        assertEquals("Angustias", l.lines[0].text)
        assertEquals("Que v1: me vaya", l.lines[2].text)
        assertEquals(-1, l.indexAt(1000))
        assertEquals(0, l.indexAt(6840))
        assertEquals(1, l.indexAt(70000))
        assertEquals(2, l.indexAt(999999))
    }

    @Test
    fun repeatedTimesAndOffset() {
        val l = lyricsOf("[offset:+500]\n[00:10.00][00:30.00]Coro\n[00:20.00]Verso")
        assertEquals(listOf(9500L, 19500L, 29500L), l.lines.map { it.timeMs })
        assertEquals(listOf("Coro", "Verso", "Coro"), l.lines.map { it.text })
    }

    /** Sin marcas de tiempo: línea a línea, sin las etiquetas de cabecera. */
    @Test
    fun plainText() {
        val l = lyricsOf("[ti:Canción Tortuga]\n[ar:Alan Sutton]\n\nTengo ganas\nde pasar\n")
        assertFalse(l.synced)
        assertEquals(listOf("Tengo ganas", "de pasar"), l.lines.map { it.text })
        assertEquals(-1, l.indexAt(5000))
    }

    @Test
    fun vorbisAndId3() {
        val vorbis = Metadata(VorbisComment("TITLE", "x"), VorbisComment("UNSYNCEDLYRICS", "hola\nadiós"), VorbisComment("LYRICS", "[00:01.00]hola"))
        assertTrue(lyricsOf(vorbis).synced)  // gana la sincronizada
        // USLT: codificación 3 (UTF-8), idioma, descripción vacía y el texto
        val uslt = byteArrayOf(3, 's'.code.toByte(), 'p'.code.toByte(), 'a'.code.toByte(), 0) + "línea uno\nlínea dos".toByteArray()
        val l = lyricsOf(Metadata(BinaryFrame("USLT", uslt)))
        assertEquals(listOf("línea uno", "línea dos"), l.lines.map { it.text })
        // SYLT en milisegundos: [texto\0][tiempo de 4 bytes]
        val sylt = byteArrayOf(0, 'e'.code.toByte(), 'n'.code.toByte(), 'g'.code.toByte(), 2, 1, 0) +
            "Uno".toByteArray() + byteArrayOf(0, 0, 0, 0x03, 0xE8.toByte()) + "Dos".toByteArray() + byteArrayOf(0, 0, 0, 0x07, 0xD0.toByte())
        val s = lyricsOf(Metadata(BinaryFrame("SYLT", sylt)))
        assertTrue(s.synced)
        assertEquals(listOf(1000L, 2000L), s.lines.map { it.timeMs })
        assertEquals(listOf("Uno", "Dos"), s.lines.map { it.text })
    }
}
