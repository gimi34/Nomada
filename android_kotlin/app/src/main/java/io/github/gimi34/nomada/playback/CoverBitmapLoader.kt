package io.github.gimi34.nomada.playback

import android.content.Context
import android.graphics.Bitmap
import android.net.Uri
import androidx.media3.common.MediaMetadata
import androidx.media3.common.util.BitmapLoader
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DataSourceBitmapLoader
import com.google.common.util.concurrent.Futures
import com.google.common.util.concurrent.ListenableFuture
import com.google.common.util.concurrent.MoreExecutors
import io.github.gimi34.nomada.library.CoverCache
import java.io.FileNotFoundException
import java.util.concurrent.Executors

/**
 * Carátulas para la notificación, la pantalla de bloqueo y la tarjeta de vivo.
 *
 * - La de cada canción (la incrustada en su archivo), no la del álbum: Android la comparte entre
 *   todas las canciones del álbum.
 * - Siempre la miniatura de [CoverCache], nunca la imagen incrustada a tamaño completo que Media3
 *   saca del archivo al empezar a sonar (en FLAC puede ser enorme: tardaba o no llegaba).
 * - Si ya está en memoria se entrega al momento: Media3 publica entonces título y carátula juntos.
 */
@UnstableApi
class CoverBitmapLoader(context: Context) : BitmapLoader {
    private val context = context.applicationContext
    private val standard = DataSourceBitmapLoader(context)
    private val executor = MoreExecutors.listeningDecorator(Executors.newSingleThreadExecutor())

    override fun supportsMimeType(mimeType: String): Boolean = standard.supportsMimeType(mimeType)

    override fun decodeBitmap(data: ByteArray): ListenableFuture<Bitmap> = standard.decodeBitmap(data)

    override fun loadBitmap(uri: Uri): ListenableFuture<Bitmap> {
        val (track, album) = CoverCache.trackOf(uri) ?: return standard.loadBitmap(uri)
        CoverCache.cached(track)?.let { return Futures.immediateFuture(it) }
        return executor.submit<Bitmap> {
            CoverCache.load(context, track, album) ?: throw FileNotFoundException(uri.toString())
        }
    }

    override fun loadBitmapFromMetadata(metadata: MediaMetadata): ListenableFuture<Bitmap>? {
        val uri = metadata.artworkUri
        if (CoverCache.trackOf(uri) != null) return loadBitmap(uri!!)  // la nuestra, aunque haya incrustada
        return super.loadBitmapFromMetadata(metadata)
    }
}
