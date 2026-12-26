package io.github.gimi34.nomada.library

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SeasonsTest {
    private fun ep(path: String, id: Long = path.hashCode().toLong()) = Track(
        id, path.substringAfterLast('/').substringBeforeLast('.'), "", "", 0, "", 60_000, 0, 0, "audio/mpeg", 0,
        path.substringBeforeLast('/'), 0, path, "",
    )

    @Test
    fun seasonAndEpisodeInNames() {
        assertEquals(3, seasonIn("Mi podcast T3 - Ep 4"))
        assertEquals(3, seasonIn("S03E05 El regreso"))
        assertEquals(2, seasonIn("Temporada 2"))
        assertEquals(12, seasonIn("season12"))
        assertEquals(1, seasonIn("Temp. 01"))
        assertNull(seasonIn("Los 3 cerditos"))
        assertNull(seasonIn("s3 en minúscula"))       // una «s» suelta no es una temporada
        assertNull(seasonIn("Clásicos 1990"))
        assertEquals(5, episodeIn("S03E05 El regreso"))
        assertEquals(27, episodeIn("Charla EP.27"))
        assertEquals(12, episodeIn("Episodio 12 - final"))
        assertEquals(4, episodeIn("Capítulo 4"))
        assertEquals(9, episodeIn("Programa #09"))
        assertNull(episodeIn("Entrevista con Ana"))
    }

    @Test
    fun byFolderAndByName() {
        val list = listOf(
            ep("/p/Show/Temporada 2/Ep 10.mp3"), ep("/p/Show/Temporada 2/Ep 2.mp3"),
            ep("/p/Show/Temporada 1/Ep 1.mp3"), ep("/p/Show/Sueltos/S03E01 Vuelta.mp3"),
            ep("/p/Show/Sueltos/Especial.mp3"),
        )
        val byFolder = seasonsOf(list, SEASONS_BY_FOLDER)
        assertEquals(listOf("Sueltos", "Temporada 1", "Temporada 2"), byFolder.map { it.title })
        assertEquals(listOf("Ep 2", "Ep 10"), byFolder.last().episodes.map { it.title })  // por número, no por texto

        val byName = seasonsOf(list, SEASONS_BY_NAME)
        assertEquals(listOf("Temporada 1", "Temporada 2", "Temporada 3", NO_SEASON), byName.map { it.title })
        assertEquals(listOf("Especial"), byName.last().episodes.map { it.title })
    }

    @Test
    fun episodeProgress() {
        val half = Episode(30_000, 60_000, false)
        assertEquals(0.5f, half.progress, 1e-6f)
        assertTrue(half.started)
        val done = Episode(0, 60_000, true)
        assertEquals(0f, done.progress, 0f)
        assertFalse(done.started)
        assertEquals(listOf("0,75×", "1×", "1,25×", "1,5×", "2×"), SPEEDS.map { speedLabel(it) })
    }
}
