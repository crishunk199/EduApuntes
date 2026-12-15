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
 *
 * Cada 5 s vacía el búfer al disco y actualiza el encabezado: si la app se cierra,
 * se acaba la batería o Android mata el servicio, la grabación queda usable.
 * Con [pausado] el micrófono sigue abierto pero no se guarda nada (para el receso).
 */
class WavRecorder(
    private val file: File,
    private val onPcm: ((ByteArray, Int) -> Unit)? = null,
) {
    @Volatile private var running = false
    @Volatile var pausado = false
    /** Bytes de audio guardados (sin el encabezado): da el tiempo real grabado */
    @Volatile var bytes = 0L; private set
    val segundos get() = bytes / BYTES_POR_SEG
    /** Si el micrófono falló (otra app lo ocupó, se quitó el permiso…) */
    @Volatile var error: String? = null; private set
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
            try {
                FileOutputStream(file).use { fos ->
                    val canal = fos.channel
                    val out = BufferedOutputStream(fos, 64 * 1024)
                    out.write(Wav.encabezado(0)) // se corrige cada 5 s y al final
                    val buf = ByteArray(bufSize)
                    rec.startRecording()
                    var ultimoGuardado = System.currentTimeMillis()
                    while (running) {
                        val n = rec.read(buf, 0, buf.size)
                        if (n <= 0) continue
                        if (pausado) continue
                        out.write(buf, 0, n)
                        bytes += n
                        onPcm?.invoke(buf, n)
                        val ahora = System.currentTimeMillis()
                        if (ahora - ultimoGuardado > 5_000) {
                            out.flush()
                            canal.write(ByteBuffer.wrap(Wav.encabezado(bytes.toInt())), 0) // sin mover la posición
                            ultimoGuardado = ahora
                        }
                    }
                    out.flush()
                    canal.write(ByteBuffer.wrap(Wav.encabezado(bytes.toInt())), 0)
                    fos.fd.sync()
                }
            } catch (e: Exception) {
                // Sin esto, un error del micrófono cerraría toda la app
                error = "El micrófono dejó de grabar: ${e.message ?: e.javaClass.simpleName}"
            } finally {
                runCatching { rec.stop() }
                rec.release()
            }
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
    val dataLen = (file.length() - 44).coerceAtLeast(0).toInt()
    RandomAccessFile(file, "rw").use { raf ->
        raf.seek(0)
        raf.write(Wav.encabezado(dataLen))
    }
}

/** ¿El encabezado dice menos audio del que hay? (la grabación se cortó de golpe) */
fun encabezadoIncompleto(file: File): Boolean {
    if (!file.exists() || file.length() < 44 + BYTES_POR_SEG) return false
    return runCatching {
        RandomAccessFile(file, "r").use { raf ->
            val h = ByteArray(44); raf.readFully(h)
            val dicho = ByteBuffer.wrap(h, 40, 4).order(ByteOrder.LITTLE_ENDIAN).int.toLong() and 0xFFFFFFFFL
            String(h, 0, 4) != "RIFF" || dicho < file.length() - 44 - BYTES_POR_SEG
        }
    }.getOrDefault(false)
}
