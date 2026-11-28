package com.shieldstream.tv.data.repository.streams

import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class ImdbNumberingTest {
    /** IMDb con tres temporadas de 24, 13 y 13 (como Tokyo Revengers). */
    private val threeSeasons = (1..24).map { ImdbEpisode(1, it) } +
        (1..13).map { ImdbEpisode(2, it) } +
        (1..13).map { ImdbEpisode(3, it) }

    @Test
    fun `same structure keeps tmdb numbering`() {
        val tmdb = mapOf(1 to 24, 2 to 13, 3 to 13)
        assertEquals(2 to 6, mapToImdb(2, 6, null, tmdb, threeSeasons))
        assertEquals(1 to 1, mapToImdb(1, 1, null, tmdb, threeSeasons))
    }

    @Test
    fun `tmdb single long season maps to imdb seasons`() {
        val tmdb = mapOf(1 to 50)
        assertEquals(1 to 24, mapToImdb(1, 24, null, tmdb, threeSeasons))
        assertEquals(2 to 1, mapToImdb(1, 25, null, tmdb, threeSeasons))
        assertEquals(2 to 6, mapToImdb(1, 30, null, tmdb, threeSeasons))
        assertEquals(3 to 13, mapToImdb(1, 50, null, tmdb, threeSeasons))
    }

    @Test
    fun `tmdb split seasons map to a single imdb season`() {
        val imdb = (1..50).map { ImdbEpisode(1, it) }
        val tmdb = mapOf(1 to 24, 2 to 13, 3 to 13)
        assertEquals(1 to 25, mapToImdb(2, 1, null, tmdb, imdb))
        assertEquals(1 to 50, mapToImdb(3, 13, null, tmdb, imdb))
    }

    @Test
    fun `continuing episode numbers inside a tmdb season are treated as absolute`() {
        val tmdb = mapOf(1 to 24, 2 to 13)
        val imdb = (1..37).map { ImdbEpisode(1, it) }
        assertEquals(1 to 30, mapToImdb(2, 30, null, tmdb, imdb))
    }

    @Test
    fun `air date wins when the position does not match`() {
        // TMDB cuenta un capítulo más (el 1x2 del día 2) que IMDb no tiene.
        val tmdb = mapOf(1 to 4)
        val imdb = listOf(
            ImdbEpisode(1, 1, "2024-01-01"),
            ImdbEpisode(1, 2, "2024-01-08"),
            ImdbEpisode(2, 1, "2024-01-15"),
        )
        // Por puesto el 1x3 sería el 2x1, pero el que se emitió el día 8 es el 1x2.
        assertEquals(1 to 2, mapToImdb(1, 3, "2024-01-08", tmdb, imdb))
        // El 1x4 no tiene puesto en IMDb; por fecha es el 2x1.
        assertEquals(2 to 1, mapToImdb(1, 4, "2024-01-15", tmdb, imdb))
    }

    @Test
    fun `out of range or missing data keeps the original`() {
        assertEquals(1 to 99, mapToImdb(1, 99, null, mapOf(1 to 99), threeSeasons))
        assertEquals(4 to 1, mapToImdb(4, 1, null, mapOf(1 to 24), threeSeasons))
        assertEquals(1 to 30, mapToImdb(1, 30, null, mapOf(1 to 50), emptyList()))
    }

    @Test
    fun `parses cinemeta videos and skips specials`() {
        val json = """
            {"meta":{"id":"tt1","videos":[
              {"id":"tt1:0:1","season":0,"episode":1,"released":"2020-12-01T00:00:00.000Z"},
              {"id":"tt1:1:1","season":1,"episode":1,"released":"2021-04-10T15:00:00.000Z"},
              {"id":"tt1:2:6","season":2,"number":6,"released":"2023-02-12T15:00:00.000Z"}
            ]}}
        """.trimIndent()
        assertEquals(
            listOf(ImdbEpisode(1, 1, "2021-04-10"), ImdbEpisode(2, 6, "2023-02-12")),
            parseCinemetaVideos(json),
        )
    }
}
