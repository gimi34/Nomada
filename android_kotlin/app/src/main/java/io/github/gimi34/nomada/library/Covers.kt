package io.github.gimi34.nomada.library

import coil3.ImageLoader
import coil3.asImage
import coil3.decode.DataSource
import coil3.fetch.FetchResult
import coil3.fetch.Fetcher
import coil3.fetch.ImageFetchResult
import coil3.key.Keyer
import coil3.request.Options
import java.io.FileNotFoundException

/** Carátula de una canción para la pantalla: la misma que usa la notificación (ver [CoverCache]). */
data class TrackCover(val trackId: Long, val albumId: Long)

class TrackCoverFetcher(private val cover: TrackCover, private val options: Options) : Fetcher {
    override suspend fun fetch(): FetchResult {
        val bitmap = CoverCache.load(options.context, cover.trackId, cover.albumId)
            ?: throw FileNotFoundException("sin carátula")
        return ImageFetchResult(bitmap.asImage(), isSampled = true, dataSource = DataSource.MEMORY_CACHE)
    }

    class Factory : Fetcher.Factory<TrackCover> {
        override fun create(data: TrackCover, options: Options, imageLoader: ImageLoader): Fetcher =
            TrackCoverFetcher(data, options)
    }

    class Key : Keyer<TrackCover> {
        override fun key(data: TrackCover, options: Options): String = "cover:${data.trackId}"
    }
}
