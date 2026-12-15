package com.crishunk.eduapuntes

import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaFormat
import android.media.MediaMuxer
import java.io.File
import java.io.IOException
import java.io.RandomAccessFile

/**
 * Comprime audio a AAC en .m4a (≈14 MB por hora a 32 kbps, contra ≈115 MB del WAV).
 * Gemini y Groq aceptan .m4a, así se sube 8 veces menos.
 */
object Audio {

    /**
     * Comprime el WAV de una clase ya procesada a .m4a (48 kbps, se sigue escuchando bien)
     * y borra el WAV. Regresa los bytes liberados (0 si no se pudo).
     */
    fun comprimirClase(c: Clase): Long {
        if (!c.audio.exists() || !c.transcripcion.exists()) return 0
        val antes = c.audio.length()
        val tmp = File(c.dir, "audio.m4a.tmp")
        return try {
            wavAM4a(c.audio, tmp, bitrate = 48_000)
            // Que dure lo mismo (±2 s) antes de borrar el original
            val r = android.media.MediaMetadataRetriever()
            val dur = try {
                r.setDataSource(tmp.absolutePath)
                (r.extractMetadata(android.media.MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 0) / 1000
            } catch (e: Exception) { 0L } finally { runCatching { r.release() } }
            if (kotlin.math.abs(dur - duracionWav(c.audio)) > 2) { tmp.delete(); return 0 }
            if (!tmp.renameTo(c.audioComprimido)) { tmp.delete(); return 0 }
            c.audio.delete()
            antes - c.audioComprimido.length()
        } catch (e: Exception) {
            tmp.delete(); 0
        }
    }

    fun duracionWav(wav: File): Long = ((wav.length() - 44).coerceAtLeast(0) / BYTES_POR_SEG)

    /**
     * Convierte el tramo [desdeSeg, hastaSeg) de un WAV 16 kHz mono 16 bits a .m4a.
     */
    fun wavAM4a(wav: File, salida: File, desdeSeg: Long = 0, hastaSeg: Long = Long.MAX_VALUE, bitrate: Int = 32_000) {
        val formato = MediaFormat.createAudioFormat(MediaFormat.MIMETYPE_AUDIO_AAC, SAMPLE_RATE, 1).apply {
            setInteger(MediaFormat.KEY_AAC_PROFILE, MediaCodecInfo.CodecProfileLevel.AACObjectLC)
            setInteger(MediaFormat.KEY_BIT_RATE, bitrate)
            setInteger(MediaFormat.KEY_MAX_INPUT_SIZE, 16 * 1024)
        }
        val codec = MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_AUDIO_AAC)
        codec.configure(formato, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
        codec.start()
        salida.delete()
        val muxer = MediaMuxer(salida.absolutePath, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)

        RandomAccessFile(wav, "r").use { raf ->
            val totalDatos = (raf.length() - 44).coerceAtLeast(0)
            val inicio = (desdeSeg * BYTES_POR_SEG).coerceAtMost(totalDatos)
            val fin = if (hastaSeg == Long.MAX_VALUE) totalDatos else (hastaSeg * BYTES_POR_SEG).coerceAtMost(totalDatos)
            raf.seek(44 + inicio)
            var restantes = fin - inicio
            var leidosTotales = 0L
            var finEntrada = false
            var pista = -1
            var muxerListo = false
            val info = MediaCodec.BufferInfo()
            val tmp = ByteArray(8 * 1024)

            try {
                while (true) {
                    // Alimentar el codificador
                    if (!finEntrada) {
                        val idx = codec.dequeueInputBuffer(10_000)
                        if (idx >= 0) {
                            val buf = codec.getInputBuffer(idx) ?: throw IOException("Sin búfer de entrada")
                            buf.clear()
                            val porLeer = minOf(tmp.size.toLong(), buf.capacity().toLong(), restantes).toInt() and 1.inv()
                            val n = if (porLeer > 0) raf.read(tmp, 0, porLeer) else -1
                            val pts = leidosTotales / 2 * 1_000_000L / SAMPLE_RATE
                            if (n <= 0) {
                                codec.queueInputBuffer(idx, 0, 0, pts, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                                finEntrada = true
                            } else {
                                buf.put(tmp, 0, n)
                                codec.queueInputBuffer(idx, 0, n, pts, 0)
                                leidosTotales += n
                                restantes -= n
                            }
                        }
                    }
                    // Sacar lo codificado
                    val out = codec.dequeueOutputBuffer(info, 10_000)
                    when {
                        out == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
                            pista = muxer.addTrack(codec.outputFormat)
                            muxer.start()
                            muxerListo = true
                        }
                        out >= 0 -> {
                            val buf = codec.getOutputBuffer(out)
                            val esConfig = info.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG != 0
                            if (buf != null && info.size > 0 && muxerListo && !esConfig) {
                                buf.position(info.offset)
                                buf.limit(info.offset + info.size)
                                muxer.writeSampleData(pista, buf, info)
                            }
                            codec.releaseOutputBuffer(out, false)
                            if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) break
                        }
                    }
                }
            } finally {
                runCatching { codec.stop() }
                codec.release()
                if (muxerListo) runCatching { muxer.stop() }
                runCatching { muxer.release() }
            }
        }
        if (!salida.exists() || salida.length() < 100) throw IOException("No se pudo comprimir el audio.")
    }
}
