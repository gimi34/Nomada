package io.github.gimi34.nomada

import android.app.Application
import coil3.ImageLoader
import coil3.PlatformContext
import coil3.SingletonImageLoader
import io.github.gimi34.nomada.library.TrackCoverFetcher

class NomadaApplication : Application(), SingletonImageLoader.Factory {
    override fun newImageLoader(context: PlatformContext): ImageLoader =
        ImageLoader.Builder(context)
            .components {
                add(TrackCoverFetcher.Factory())
                add(TrackCoverFetcher.Key())
            }
            .build()
}
