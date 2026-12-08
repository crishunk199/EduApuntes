package com.crishunk.eduapuntes

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import org.vosk.Model
import org.vosk.Recognizer
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit
import java.util.zip.ZipInputStream

/** Modelo de voz en español de Vosk (39 MB). Se descarga una sola vez; después funciona sin internet. */
object ModeloVoz {
    private const val URL = "https://alphacephei.com/vosk/models/vosk-model-small-es-0.42.zip"

    fun dir(ctx: Context) = File(ctx.filesDir, "vosk-es")
    fun listo(ctx: Context) = File(dir(ctx), ".ok").exists()

    suspend fun descargar(ctx: Context, progreso: (Int) -> Unit) = withContext(Dispatchers.IO) {
        val destino = dir(ctx)
        destino.deleteRecursively()
        destino.mkdirs()
        val zip = File(ctx.cacheDir, "vosk-es.zip")
        val http = OkHttpClient.Builder().readTimeout(60, TimeUnit.SECONDS).build()

        http.newCall(Request.Builder().url(URL).build()).execute().use { r ->
            if (!r.isSuccessful) throw IOException("No se pudo descargar el modelo (${r.code})")
            val body = r.body ?: throw IOException("Respuesta vacía")
            val total = body.contentLength().takeIf { it > 0 } ?: 39_817_833L
            body.byteStream().use { inp ->
                FileOutputStream(zip).use { out ->
                    val buf = ByteArray(64 * 1024)
                    var leidos = 0L
                    var ultimo = -1
                    while (true) {
                        val n = inp.read(buf)
                        if (n < 0) break
                        out.write(buf, 0, n)
                        leidos += n
                        val pct = (leidos * 90 / total).toInt()
                        if (pct != ultimo) { ultimo = pct; progreso(pct) }
                    }
                }
            }
        }

        // Descomprimir quitando la carpeta raíz del zip (vosk-model-small-es-0.42/...)
        val raiz = destino.canonicalPath
        ZipInputStream(zip.inputStream()).use { zin ->
            while (true) {
                val e = zin.nextEntry ?: break
                val ruta = e.name.substringAfter('/', "")
                if (ruta.isBlank()) continue
                val f = File(destino, ruta)
                if (!f.canonicalPath.startsWith(raiz)) continue // protección contra rutas raras
                if (e.isDirectory) f.mkdirs()
                else {
                    f.parentFile?.mkdirs()
                    FileOutputStream(f).use { zin.copyTo(it) }
                }
            }
        }
        zip.delete()
        File(destino, ".ok").writeText("ok")
        progreso(100)
    }
}

/**
 * Reconoce voz en vivo con Vosk, en su propio hilo para no frenar la grabación.
 * [onFinal]: frase terminada · [onParcial]: lo que va entendiendo de la frase actual.
 */
class Subtitulador(
    private val modelDir: File,
    private val onFinal: (String) -> Unit,
    private val onParcial: (String) -> Unit,
    private val onError: (String) -> Unit,
) {
    private val cola = LinkedBlockingQueue<ByteArray>()
    @Volatile private var activo = true

    private val hilo = Thread {
        var model: Model? = null
        var rec: Recognizer? = null
        try {
            val m = Model(modelDir.absolutePath)
            model = m
            val r = Recognizer(m, SAMPLE_RATE.toFloat())
            rec = r
            while (activo || cola.isNotEmpty()) {
                val b = cola.poll(300, TimeUnit.MILLISECONDS) ?: continue
                if (r.acceptWaveForm(b, b.size)) {
                    texto(r.result, "text")?.let(onFinal)
                    onParcial("")
                } else {
                    onParcial(texto(r.partialResult, "partial") ?: "")
                }
            }
            texto(r.finalResult, "text")?.let(onFinal)
        } catch (t: Throwable) {
            onError("Subtítulos no disponibles: ${t.message}")
        } finally {
            onParcial("")
            rec?.close()
            model?.close()
        }
    }.apply { start() }

    fun alimentar(buf: ByteArray, n: Int) {
        if (!activo) return
        // Si el reconocimiento se atrasa mucho, se descartan subtítulos viejos (el audio sí se guarda completo)
        while (cola.size > 300) cola.poll()
        cola.offer(buf.copyOf(n))
    }

    fun cerrar() {
        activo = false
        hilo.join(15_000)
    }

    private fun texto(json: String, campo: String): String? =
        try { JSONObject(json).optString(campo).trim().takeIf { it.isNotBlank() } } catch (e: Exception) { null }
}
