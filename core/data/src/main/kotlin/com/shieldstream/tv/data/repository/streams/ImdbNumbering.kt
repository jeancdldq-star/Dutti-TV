package com.shieldstream.tv.data.repository.streams

import android.util.Log
import com.shieldstream.tv.model.CatalogItem
import com.shieldstream.tv.model.Episode
import com.shieldstream.tv.network.api.TorrentioApi
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONObject
import java.util.concurrent.ConcurrentHashMap

/** Un capítulo en la numeración de IMDb/Cinemeta, con su fecha de emisión ("2023-01-08") si se sabe. */
internal data class ImdbEpisode(val season: Int, val episode: Int, val released: String? = null)

/**
 * Torrentio, Peerflix, Comet y el resto de addons de Stremio identifican el capítulo como `tt…:temporada:capítulo`
 * con la numeración de IMDb (la de Cinemeta, el catálogo de Stremio). La app enseña la de TMDB, que no siempre
 * coincide: en muchos anime TMDB mete todo en una temporada (Tokyo Revengers: 1x01…1x50) mientras IMDb tiene tres
 * (24 + 13 + 13). Pedir `tt…:1:30` a Torrentio no da nada; el mismo capítulo en IMDb es `tt…:2:6`.
 *
 * Aquí se traduce, con la lista de capítulos de Cinemeta (una petición por serie, en memoria). Si algo falla se
 * usa la numeración de TMDB tal cual, como antes.
 */
internal class ImdbNumbering(private val torrentio: TorrentioApi, private val titles: ReleaseTitles) {
    private val cache = ConcurrentHashMap<String, List<ImdbEpisode>>()

    /** El capítulo de la app en la numeración de IMDb, o el mismo si no hace falta (o no se puede) traducir. */
    suspend fun forAddons(item: CatalogItem, imdbId: String, episode: Episode): Pair<Int, Int> {
        val original = episode.season to episode.number
        return try {
            val imdb = imdbEpisodes(imdbId) ?: return original
            val tmdbCounts = titles.seasonCounts(item) ?: return original
            mapToImdb(episode.season, episode.number, episode.airDate, tmdbCounts, imdb).also {
                if (it != original) Log.i("Catalog", "Numeración IMDb: ${episode.season}x${episode.number} → ${it.first}x${it.second}")
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w("Catalog", "Numeración IMDb no disponible: ${e.message}")
            original
        }
    }

    private suspend fun imdbEpisodes(imdbId: String): List<ImdbEpisode>? {
        cache[imdbId]?.let { return it }
        val body = withTimeoutOrNull(CINEMETA_TIMEOUT_MS) {
            torrentio.raw("$CINEMETA/meta/series/$imdbId.json").use { it.string() }
        } ?: return null
        return parseCinemetaVideos(body).takeIf { it.isNotEmpty() }?.also { cache[imdbId] = it }
    }

    private companion object {
        const val CINEMETA = "https://v3-cinemeta.strem.io"
        const val CINEMETA_TIMEOUT_MS = 5_000L
    }
}

/** Capítulos de la ficha de Cinemeta (`meta.videos`), sin especiales (temporada 0). */
internal fun parseCinemetaVideos(json: String): List<ImdbEpisode> {
    val videos = JSONObject(json).optJSONObject("meta")?.optJSONArray("videos") ?: return emptyList()
    return (0 until videos.length()).mapNotNull { i ->
        val v = videos.optJSONObject(i) ?: return@mapNotNull null
        val season = v.optInt("season", -1)
        val episode = v.optInt("episode", v.optInt("number", -1))
        if (season <= 0 || episode <= 0) return@mapNotNull null
        ImdbEpisode(season, episode, v.optString("released").takeIf { it.length >= 10 }?.substring(0, 10))
    }
}

/**
 * Traduce (temporada, capítulo) de TMDB a IMDb. Puro, para poder probarlo.
 *
 * - Si IMDb tiene ese mismo capítulo y las temporadas anteriores suman lo mismo en los dos, no se toca (lo normal
 *   en casi todas las series).
 * - Si no, se cuenta el número absoluto del capítulo en TMDB (o el propio número, si TMDB numera seguido entre
 *   temporadas) y se busca el que ocupa ese puesto en IMDb.
 * - Con fecha de emisión se confirma: si el de ese puesto no se emitió ese día (±1, por la zona horaria) y hay uno
 *   solo en IMDb que sí, se usa ese.
 */
internal fun mapToImdb(
    season: Int,
    episode: Int,
    airDate: String?,
    tmdbCounts: Map<Int, Int>,
    imdbEpisodes: List<ImdbEpisode>,
): Pair<Int, Int> {
    val original = season to episode
    if (season <= 0 || episode <= 0) return original
    val imdb = imdbEpisodes.distinctBy { it.season to it.episode }.sortedWith(compareBy({ it.season }, { it.episode }))
    if (imdb.isEmpty()) return original
    val imdbCounts = imdb.groupingBy { it.season }.eachCount()
    if ((1 until season).any { tmdbCounts[it] == null }) return original
    val tmdbBefore = (1 until season).sumOf { tmdbCounts.getValue(it) }
    val imdbBefore = (1 until season).sumOf { imdbCounts[it] ?: 0 }
    val sameEpisodeInImdb = imdb.any { it.season == season && it.episode == episode }
    if (sameEpisodeInImdb && tmdbBefore == imdbBefore) return original

    val inSeason = tmdbCounts[season] ?: return original
    val absolute = if (episode > inSeason) episode else tmdbBefore + episode
    val byPosition = imdb.getOrNull(absolute - 1)
    val date = airDate?.takeIf { it.length >= 10 }?.substring(0, 10)
    if (date != null) {
        if (byPosition != null && sameDay(byPosition.released, date)) return byPosition.season to byPosition.episode
        val sameDate = imdb.filter { sameDay(it.released, date) }
        if (sameDate.size == 1) return sameDate[0].season to sameDate[0].episode
    }
    if (byPosition != null) return byPosition.season to byPosition.episode
    return original
}

/** Mismo día o uno de diferencia (Cinemeta da la hora en UTC; TMDB, el día de emisión en Japón o EE. UU.). */
private fun sameDay(released: String?, date: String): Boolean {
    val a = released?.let(::epochDay) ?: return false
    val b = epochDay(date) ?: return false
    return kotlin.math.abs(a - b) <= 1
}

/** Días desde 1970 de "aaaa-mm-dd", sin java.time (no existe antes de Android 8 y la app llega a Android 5). */
private fun epochDay(date: String): Long? {
    val parts = date.take(10).split('-')
    if (parts.size != 3) return null
    var y = parts[0].toLongOrNull() ?: return null
    val m = parts[1].toLongOrNull()?.takeIf { it in 1..12 } ?: return null
    val d = parts[2].toLongOrNull()?.takeIf { it in 1..31 } ?: return null
    // Algoritmo de días civiles (Howard Hinnant).
    if (m <= 2) y -= 1
    val era = (if (y >= 0) y else y - 399) / 400
    val yoe = y - era * 400
    val mp = (m + 9) % 12
    val doy = (153 * mp + 2) / 5 + d - 1
    val doe = yoe * 365 + yoe / 4 - yoe / 100 + doy
    return era * 146097 + doe - 719468
}
