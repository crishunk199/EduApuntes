package com.crishunk.eduapuntes

import android.annotation.SuppressLint
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import java.io.BufferedOutputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.nio.ByteOrder

const val SAMPLE_RATE = 16000
const val BYTES_POR_SEG = SAMPLE_RATE * 2 // mono, 16 bits

/**
 * Graba la clase completa en WAV 16 kHz mono (lo que esperan Whisper y Vosk).
 * Cada pedazo de audio también se pasa a [onPcm] para los subtítulos en vivo.
 */
class WavRecorder(
    private val file: File,
    private val onPcm: ((ByteArray, Int) -> Unit)? = null,
) {
    @Volatile private var running = false
    private var thread: Thread? = null

    @SuppressLint("MissingPermission") // el permiso se pide en MainActivity antes de grabar
    fun start() {
        val minBuf = AudioRecord.getMinBufferSize(
            SAMPLE_RATE, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT
        )
        val bufSize = maxOf(minBuf, BYTES_POR_SEG / 5) // ~0.2 s
        val rec = AudioRecord(
            MediaRecorder.AudioSource.MIC, SAMPLE_RATE,
            AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT, bufSize * 4
        )
        running = true
        thread = Thread {
            BufferedOutputStream(FileOutputStream(file)).use { out ->
                out.write(ByteArray(44)) // espacio para el encabezado
                val buf = ByteArray(bufSize)
                rec.startRecording()
                while (running) {
                    val n = rec.read(buf, 0, buf.size)
                    if (n <= 0) continue
                    out.write(buf, 0, n)
                    onPcm?.invoke(buf, n)
                }
                rec.stop()
                rec.release()
            }
            escribirEncabezado(file)
        }.also { it.start() }
    }

    fun stop() {
        running = false
        thread?.join(5000)
        thread = null
    }
}

object Wav {
    fun encabezado(dataLen: Int): ByteArray {
        val h = ByteBuffer.allocate(44).order(ByteOrder.LITTLE_ENDIAN)
        h.put("RIFF".toByteArray()); h.putInt(36 + dataLen); h.put("WAVE".toByteArray())
        h.put("fmt ".toByteArray()); h.putInt(16); h.putShort(1); h.putShort(1)
        h.putInt(SAMPLE_RATE); h.putInt(BYTES_POR_SEG); h.putShort(2); h.putShort(16)
        h.put("data".toByteArray()); h.putInt(dataLen)
        return h.array()
    }

    /** Parte un WAV largo en archivos de [minutos] minutos (Groq gratis acepta hasta 25 MB por archivo). */
    fun partir(wav: File, destino: File, minutos: Int = 10): List<File> {
        destino.mkdirs()
        destino.listFiles()?.forEach { it.delete() }
        val tam = minutos * 60 * BYTES_POR_SEG
        val partes = mutableListOf<File>()
        FileInputStream(wav).use { inp ->
            inp.skip(44)
            val buf = ByteArray(tam)
            var i = 0
            while (true) {
                var leidos = 0
                while (leidos < tam) {
                    val n = inp.read(buf, leidos, tam - leidos)
                    if (n < 0) break
                    leidos += n
                }
                if (leidos < BYTES_POR_SEG) break // menos de 1 s: se ignora
                val f = File(destino, "parte_%03d.wav".format(i++))
                FileOutputStream(f).use { it.write(encabezado(leidos)); it.write(buf, 0, leidos) }
                partes += f
                if (leidos < tam) break
            }
        }
        return partes
    }
}

fun escribirEncabezado(file: File) {
    val dataLen = (file.length() - 44).toInt()
    RandomAccessFile(file, "rw").use { raf ->
        raf.seek(0)
        raf.write(Wav.encabezado(dataLen))
    }
}
