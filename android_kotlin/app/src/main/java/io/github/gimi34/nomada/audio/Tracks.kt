package io.github.gimi34.nomada.audio

import android.content.Context
import android.media.AudioFormat
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.net.Uri
import android.os.Build
import androidx.media3.common.C
import androidx.media3.common.DataReader
import androidx.media3.common.Format
import androidx.media3.common.Metadata
import androidx.media3.common.util.ParsableByteArray
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.extractor.DefaultExtractorInput
import androidx.media3.extractor.DefaultExtractorsFactory
import androidx.media3.extractor.Extractor
import androidx.media3.extractor.ExtractorOutput
import androidx.media3.extractor.PositionHolder
import androidx.media3.extractor.SeekMap
import androidx.media3.extractor.TrackOutput
import androidx.media3.extractor.metadata.id3.InternalFrame
import androidx.media3.extractor.metadata.id3.TextInformationFrame
import androidx.media3.extractor.metadata.vorbis.VorbisComment
import java.io.EOFException
import java.nio.ByteOrder
import kotlin.math.log10
import kotlin.math.min

// ======================================================================= ReplayGain
private val NUMBER = Regex("""[-+]?\d+(?:[.,]\d+)?""")

private fun number(text: String?): Double? =
    text?.let { NUMBER.find(it)?.value?.replace(',', '.')?.toDoubleOrNull() }?.takeIf { it.isFinite() }

/**
 * Ganancia de pista (dB) de las etiquetas ReplayGain, o R128 en Opus, limitada por el pico para no
 * saturar (como metadata.py de escritorio). Busca en ID3 (TXXX), Vorbis (FLAC, Ogg, Opus) y MP4 (----).
 */
@UnstableApi
fun replayGainDb(metadata: Metadata?): Double? {
    metadata ?: return null
    val tags = HashMap<String, String>()
    for (i in 0 until metadata.length()) {
        when (val e = metadata.get(i)) {
            is TextInformationFrame -> if (e.id == "TXXX" && e.description != null) tags[e.description!!.lowercase()] = e.values.firstOrNull().orEmpty()
            is VorbisComment -> tags[e.key.lowercase()] = e.value
            is InternalFrame -> tags[e.description.lowercase()] = e.text
        }
    }
    var gain = number(tags["replaygain_track_gain"])
    if (gain == null) gain = number(tags["r128_track_gain"])?.let { it / 256 + 5 }  // Q7.8 respecto a -23 LUFS
    gain ?: return null
    val peak = number(tags["replaygain_track_peak"])
    if (peak != null && peak > 0) gain = min(gain, -20 * log10(peak))
    return gain.coerceIn(-24.0, 24.0)
}

/** El formato de la pista de audio de un archivo, con sus etiquetas, usando los extractores de Media3. */
@UnstableApi
fun readAudioFormat(context: Context, uri: Uri): Format? {
    var found: Format? = null
    val output = object : ExtractorOutput {
        override fun track(id: Int, type: Int): TrackOutput = object : TrackOutput {
            private val scratch = ByteArray(4096)
            override fun format(format: Format) {
                if (found == null && (format.sampleMimeType?.startsWith("audio/") == true || type == C.TRACK_TYPE_AUDIO)) found = format
            }
            override fun sampleData(input: DataReader, length: Int, allowEndOfInput: Boolean, sampleDataPart: Int): Int {
                val n = input.read(scratch, 0, min(length, scratch.size))
                if (n == C.RESULT_END_OF_INPUT) { if (allowEndOfInput) return C.RESULT_END_OF_INPUT; throw EOFException() }
                return n
            }
            override fun sampleData(data: ParsableByteArray, length: Int, sampleDataPart: Int) = data.skipBytes(length)
            override fun sampleMetadata(timeUs: Long, flags: Int, size: Int, offset: Int, cryptoData: TrackOutput.CryptoData?) {}
        }
        override fun endTracks() {}
        override fun seekMap(seekMap: SeekMap) {}
    }
    val source = DefaultDataSource(context, false)
    var extractor: Extractor? = null
    try {
        var position = 0L
        source.open(DataSpec(uri))
        var input = DefaultExtractorInput(source, 0, C.LENGTH_UNSET.toLong())
        for (candidate in DefaultExtractorsFactory().createExtractors(uri, emptyMap())) {
            val ok = try { candidate.sniff(input) } catch (_: EOFException) { false } finally { input.resetPeekPosition() }
            if (ok) { extractor = candidate; break } else candidate.release()
        }
        val ex = extractor ?: return null
        ex.init(output)
        val holder = PositionHolder()
        var steps = 0
        while (found == null && steps++ < 2000) {
            when (ex.read(input, holder)) {
                Extractor.RESULT_END_OF_INPUT -> break
                Extractor.RESULT_SEEK -> {
                    position = holder.position
                    source.close()
                    source.open(DataSpec.Builder().setUri(uri).setPosition(position).build())
                    input = DefaultExtractorInput(source, position, C.LENGTH_UNSET.toLong())
                }
            }
        }
    } catch (_: Exception) {
    } finally {
        runCatching { extractor?.release() }
        runCatching { source.close() }
    }
    return found
}

// ================================================================ intro de la siguiente
/**
 * Los primeros `frames` de un archivo, decodificados, en estéreo intercalado. null si no tiene la misma
 * frecuencia de muestreo y canales que lo que suena (el fundido no lo intenta) o si falla. Tarda unos
 * cientos de ms: nunca en el hilo de audio.
 */
fun decodeHead(context: Context, uri: Uri, rate: Int, channels: Int, frames: Int, minDurationUs: Long = 0): FloatArray? {
    val (audio, _) = decodeAudio(context, uri, rate, channels, head = frames, minDurationUs = minDurationUs) ?: return null
    return audio.takeIf { it.size == frames * 2 }  // más corta que la intro: sin fundido
}

/**
 * Decodifica un archivo en estéreo intercalado: con `head`, sus primeras muestras; con `tail`, las últimas
 * (lo decodifica entero para saber exactamente dónde caen). Devuelve el audio y cuántas muestras tiene el
 * archivo (con `head`, las leídas). null si no tiene esa frecuencia y esos canales, si falla, si tarda más
 * de `timeoutMs` o si `cancelled()`.
 */
fun decodeAudio(
    context: Context, uri: Uri, rate: Int, channels: Int, head: Int = 0, tail: Int = 0,
    minDurationUs: Long = 0, timeoutMs: Long = 5_000, cancelled: () -> Boolean = { false },
): Pair<FloatArray, Long>? {
    val extractor = MediaExtractor()
    var codec: MediaCodec? = null
    try {
        extractor.setDataSource(context, uri, null)
        val track = (0 until extractor.trackCount).firstOrNull {
            extractor.getTrackFormat(it).getString(MediaFormat.KEY_MIME)?.startsWith("audio/") == true
        } ?: return null
        val format = extractor.getTrackFormat(track)
        if (format.getInteger(MediaFormat.KEY_SAMPLE_RATE) != rate || format.getInteger(MediaFormat.KEY_CHANNEL_COUNT) != channels) return null
        // Una siguiente más corta que dos fundidos no se mezcla (como en escritorio)
        if (format.containsKey(MediaFormat.KEY_DURATION) && format.getLong(MediaFormat.KEY_DURATION) < minDurationUs) return null
        extractor.selectTrack(track)
        if (Build.VERSION.SDK_INT >= 24) format.setInteger(MediaFormat.KEY_PCM_ENCODING, AudioFormat.ENCODING_PCM_FLOAT)
        codec = MediaCodec.createDecoderByType(format.getString(MediaFormat.KEY_MIME)!!)
        codec.configure(format, null, null, 0)
        codec.start()
        val keep = if (head > 0) head else tail
        val out = FloatArray(keep * 2)
        var got = 0L          // muestras decodificadas
        var inputDone = false
        var float = false
        val info = MediaCodec.BufferInfo()
        val deadline = System.nanoTime() + timeoutMs * 1_000_000
        while ((head == 0 || got < head) && System.nanoTime() < deadline) {
            if (cancelled()) return null
            if (!inputDone) {
                val i = codec.dequeueInputBuffer(10_000)
                if (i >= 0) {
                    val buf = codec.getInputBuffer(i)!!
                    val size = extractor.readSampleData(buf, 0)
                    if (size < 0) {
                        codec.queueInputBuffer(i, 0, 0, 0, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                        inputDone = true
                    } else {
                        codec.queueInputBuffer(i, 0, size, extractor.sampleTime, 0)
                        extractor.advance()
                    }
                }
            }
            val o = codec.dequeueOutputBuffer(info, 10_000)
            if (o == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                val f = codec.outputFormat
                float = Build.VERSION.SDK_INT >= 24 && f.containsKey(MediaFormat.KEY_PCM_ENCODING) &&
                    f.getInteger(MediaFormat.KEY_PCM_ENCODING) == AudioFormat.ENCODING_PCM_FLOAT
            } else if (o >= 0) {
                val buf = codec.getOutputBuffer(o)!!.order(ByteOrder.nativeOrder())
                buf.position(info.offset); buf.limit(info.offset + info.size)
                while ((head == 0 || got < head) && buf.remaining() >= channels * (if (float) 4 else 2)) {
                    val l = if (float) buf.getFloat() else buf.getShort() / 32768f
                    val r = if (channels == 2) (if (float) buf.getFloat() else buf.getShort() / 32768f) else l
                    val k = (got % keep).toInt()  // con `tail`, un anillo con las últimas
                    out[2 * k] = l; out[2 * k + 1] = r
                    got++
                }
                codec.releaseOutputBuffer(o, false)
                if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) {
                    return finish(out, got, keep, head > 0)
                }
            }
        }
        return if (head > 0 && got == head.toLong()) out to got else null  // se acabó el tiempo
    } catch (_: Exception) {
        return null
    } finally {
        runCatching { codec?.stop() }
        runCatching { codec?.release() }
        runCatching { extractor.release() }
    }
}

private fun finish(ring: FloatArray, got: Long, keep: Int, head: Boolean): Pair<FloatArray, Long> {
    if (head || got <= keep) return ring.copyOf((min(got, keep.toLong()) * 2).toInt()) to got
    val start = (got % keep).toInt()  // la muestra más antigua del anillo
    val out = FloatArray(keep * 2)
    System.arraycopy(ring, 2 * start, out, 0, 2 * (keep - start))
    System.arraycopy(ring, 0, out, 2 * (keep - start), 2 * start)
    return out to got
}
