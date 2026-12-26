package io.github.gimi34.nomada.library

import android.content.ContentUris
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.os.Build
import android.provider.MediaStore
import android.util.LruCache
import android.util.Size
import java.util.Collections
import java.util.concurrent.Executors

/**
 * Carátulas en memoria (miniaturas de 512 px), compartidas por la pantalla y la notificación: la
 * que ya cargó la lista sirve para la tarjeta de vivo, y la de la siguiente canción se prepara antes
 * de que suene. Así el título y la carátula llegan juntos al cambiar de canción.
 */
object CoverCache {
    const val PX = 512

    private val cache = object : LruCache<Long, Bitmap>(24 * 1024 * 1024) {
        override fun sizeOf(key: Long, value: Bitmap) = value.allocationByteCount
    }
    private val missing = Collections.synchronizedSet(HashSet<Long>())  // canciones sin carátula
    private val prefetcher = Executors.newSingleThreadExecutor()

    /**
     * Dirección que se publica en la sesión: la carátula del álbum en Android (la que puede abrir
     * cualquier app, como la tarjeta de vivo) con el id de la canción, que Nómada usa para dar la
     * carátula de ese archivo y no la del álbum.
     */
    fun artworkUri(trackId: Long, albumId: Long): Uri =
        albumArt(albumId).buildUpon().appendQueryParameter(TRACK_PARAM, trackId.toString()).build()

    /** El id de canción de una dirección hecha con [artworkUri], o null si es otra cosa. */
    fun trackOf(uri: Uri?): Pair<Long, Long>? {
        val track = uri?.getQueryParameter(TRACK_PARAM)?.toLongOrNull() ?: return null
        return track to (uri.lastPathSegment?.toLongOrNull() ?: -1)
    }

    fun cached(trackId: Long): Bitmap? = cache.get(trackId)

    /** La carátula de esa canción (de memoria o leyéndola); null si no tiene. Bloquea: fuera del hilo principal. */
    fun load(context: Context, trackId: Long, albumId: Long): Bitmap? {
        cache.get(trackId)?.let { return it }
        if (trackId in missing) return null
        val bitmap = read(context, trackId, albumId)?.software()
        if (bitmap != null) cache.put(trackId, bitmap) else missing.add(trackId)
        return bitmap
    }

    fun prefetch(context: Context, trackId: Long, albumId: Long) {
        if (cache.get(trackId) != null || trackId in missing) return
        val app = context.applicationContext
        prefetcher.execute { load(app, trackId, albumId) }
    }

    private fun read(context: Context, trackId: Long, albumId: Long): Bitmap? {
        if (Navidrome.isRemote(trackId)) return Navidrome.cover(context, trackId, PX)?.let { scaleDown(it) }
        val resolver = context.contentResolver
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            // La incrustada en el archivo, ya reducida (Android guarda la miniatura)
            val track = ContentUris.withAppendedId(MediaStore.Audio.Media.EXTERNAL_CONTENT_URI, trackId)
            runCatching { resolver.loadThumbnail(track, Size(PX, PX), null) }.getOrNull()?.let { return it }
        }
        if (albumId < 0) return null
        return runCatching {
            resolver.openInputStream(albumArt(albumId))?.use { stream ->
                BitmapFactory.decodeStream(stream)?.let { scaleDown(it) }
            }
        }.getOrNull()
    }

    private fun scaleDown(b: Bitmap): Bitmap {
        val side = maxOf(b.width, b.height)
        if (side <= PX) return b
        val k = PX.toFloat() / side
        return Bitmap.createScaledBitmap(b, (b.width * k).toInt().coerceAtLeast(1), (b.height * k).toInt().coerceAtLeast(1), true)
    }

    // Las de hardware no sirven para la notificación ni para sacar el color
    private fun Bitmap.software(): Bitmap =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && config == Bitmap.Config.HARDWARE)
            copy(Bitmap.Config.ARGB_8888, false) else this

    private const val TRACK_PARAM = "track"
}
