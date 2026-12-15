package com.crishunk.eduapuntes

import android.content.Context
import android.os.Build
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.concurrent.TimeUnit

/* ============================================================================
 * Transcripción sin internet con whisper.cpp (C++, en app/src/main/cpp).
 * El audio nunca sale de la tablet. Tarda más que en la nube, por eso
 * conviene dejarla trabajando con la tablet cargando.
 * ========================================================================== */

/** Funciones en C++ (whisper_jni.cpp) */
object WhisperNativo {
    fun interface Avance {
        /** [pct] de 0 a 100. Regresar false cancela. */
        fun avance(pct: Int): Boolean
    }

    @JvmStatic external fun cargar(ruta: String): Long
    @JvmStatic external fun liberar(ctx: Long)
    @JvmStatic external fun cancelar()
    @JvmStatic external fun infoSistema(): String
    @JvmStatic external fun transcribir(ctx: Long, audio: FloatArray, hilos: Int, prompt: String, vad: String, avance: Avance): Array<String>?
}

/** Modelos de whisper.cpp en español (multilingües, comprimidos q5) */
enum class ModeloWhisper(val clave: String, val titulo: String, val archivo: String, val mb: Int, val nota: String) {
    TINY("tiny", "Rápido", "ggml-tiny-q5_1.bin", 31, "Se equivoca más, pero sirve en celulares sencillos."),
    BASE("base", "Equilibrado", "ggml-base-q5_1.bin", 57, "Recomendado para empezar."),
    SMALL("small", "Mejor calidad", "ggml-small-q5_1.bin", 181, "Mucho mejor ortografía, pero unas 3 veces más lento que «Equilibrado»."),
    ;

    val url get() = "https://huggingface.co/ggerganov/whisper.cpp/resolve/main/$archivo"

    companion object {
        fun de(clave: String) = entries.firstOrNull { it.clave == clave } ?: BASE
    }
}

object WhisperLocal {

    /** ¿Se pudo cargar la parte en C++? Solo existe para ARM de 64 bits (arm64-v8a). */
    val compatible: Boolean by lazy {
        Build.SUPPORTED_64_BIT_ABIS.contains("arm64-v8a") &&
            runCatching { System.loadLibrary("eduwhisper") }.isSuccess
    }

    fun dir(ctx: Context) = File(ctx.filesDir, "whisper").apply { mkdirs() }
    fun archivo(ctx: Context, m: ModeloWhisper) = File(dir(ctx), m.archivo)
    fun listo(ctx: Context, m: ModeloWhisper) = archivo(ctx, m).let { it.exists() && it.length() > 1_000_000 }

    /** ¿Está activada y lista la transcripción en la tablet? */
    fun activa(ctx: Context): Boolean {
        val p = Prefs(ctx)
        return p.transcribirLocal && compatible && listo(ctx, ModeloWhisper.de(p.modeloWhisper))
    }

    fun borrar(ctx: Context, m: ModeloWhisper) = archivo(ctx, m).delete()

    /**
     * Modelo Silero VAD (viene dentro de la app, 0.9 MB): detecta cuándo hay voz.
     * Whisper se salta los silencios y el ruido del salón: va más rápido y no inventa frases.
     */
    private fun vad(ctx: Context): String = runCatching {
        val f = File(dir(ctx), "silero-v6.2.0.bin")
        if (!f.exists() || f.length() < 100_000) {
            ctx.assets.open("silero-v6.2.0.bin").use { i -> FileOutputStream(f).use { o -> i.copyTo(o) } }
        }
        f.absolutePath
    }.getOrDefault("")

    suspend fun descargar(ctx: Context, m: ModeloWhisper, progreso: (Int) -> Unit) = withContext(Dispatchers.IO) {
        val destino = archivo(ctx, m)
        val tmp = File(destino.path + ".part")
        val http = OkHttpClient.Builder().connectTimeout(30, TimeUnit.SECONDS).readTimeout(90, TimeUnit.SECONDS).build()
        http.newCall(Request.Builder().url(m.url).build()).execute().use { r ->
            if (!r.isSuccessful) throw IOException("No se pudo descargar el modelo (${r.code})")
            val body = r.body ?: throw IOException("Respuesta vacía")
            val total = body.contentLength().takeIf { it > 0 } ?: (m.mb * 1_048_576L)
            body.byteStream().use { inp ->
                FileOutputStream(tmp).use { out ->
                    val buf = ByteArray(64 * 1024)
                    var leidos = 0L
                    var ultimo = -1
                    while (true) {
                        val n = inp.read(buf)
                        if (n < 0) break
                        out.write(buf, 0, n)
                        leidos += n
                        val pct = (leidos * 100 / total).toInt().coerceIn(0, 99)
                        if (pct != ultimo) { ultimo = pct; progreso(pct) }
                    }
                }
            }
        }
        if (tmp.length() < 1_000_000) { tmp.delete(); throw IOException("El modelo se descargó incompleto.") }
        destino.delete()
        if (!tmp.renameTo(destino)) throw IOException("No se pudo guardar el modelo.")
        progreso(100)
    }

    /** Hilos: los núcleos rápidos suelen ser 4; más hilos en los núcleos lentos no ayudan */
    private fun hilos() = Runtime.getRuntime().availableProcessors().coerceIn(2, 4)

    /** Minutos por pedazo: 10 min ≈ 40 MB de memoria */
    private const val MINUTOS_POR_PARTE = 10

    /**
     * Transcribe [wav] (16 kHz mono 16 bits) desde [desdeSeg] hasta [hastaSeg].
     * Corta en pedazos de 10 min, cada corte en un silencio cercano para no partir palabras.
     * [detenido]: regresa true si hay que parar (por ejemplo, Android detuvo el trabajo).
     */
    fun transcribir(
        ctx: Context, m: ModeloWhisper, wav: File, tema: String,
        desdeSeg: Long = 0, hastaSeg: Long = Long.MAX_VALUE,
        avisar: (String) -> Unit, detenido: () -> Boolean = { false },
    ): Pair<String, List<Segmento>> {
        if (!compatible) throw IOException("Este dispositivo no puede transcribir sin internet (se necesita un procesador ARM de 64 bits).")
        val modelo = archivo(ctx, m)
        if (!listo(ctx, m)) throw IOException("Falta descargar el modelo «${m.titulo}» en Ajustes.")

        avisar("Cargando el modelo de voz en la tablet…")
        val wctx = WhisperNativo.cargar(modelo.absolutePath)
        if (wctx == 0L) throw IOException("No se pudo abrir el modelo. Bórralo y descárgalo otra vez en Ajustes.")

        var rutaVad = vad(ctx)
        val sb = StringBuilder()
        val segs = mutableListOf<Segmento>()
        val inicioReloj = System.currentTimeMillis()
        try {
            RandomAccessFile(wav, "r").use { raf ->
                val totalSeg = (raf.length() - 44).coerceAtLeast(0) / BYTES_POR_SEG
                val fin = minOf(hastaSeg, totalSeg)
                // Se cuenta en muestras (1/16000 s) para poder cortar justo en un silencio
                val base = desdeSeg.coerceAtMost(fin) * SAMPLE_RATE
                var iniMuestra = base
                val finMuestra = fin * SAMPLE_RATE
                while (iniMuestra < finMuestra - SAMPLE_RATE) { // se ignora menos de 1 s final
                    if (detenido()) throw IOException("Se detuvo la transcripción.")
                    val objetivo = minOf(finMuestra, iniMuestra + MINUTOS_POR_PARTE * 60L * SAMPLE_RATE)
                    val corte = if (objetivo >= finMuestra) finMuestra else buscarSilencio(raf, objetivo).coerceIn(iniMuestra + SAMPLE_RATE, finMuestra)
                    val audio = leerFloat(raf, iniMuestra, corte)
                    val desfase = iniMuestra.toDouble() / SAMPLE_RATE

                    // Contexto: tema de la clase + lo último que se dijo, para que escriba bien nombres y términos
                    val prompt = buildString {
                        if (tema.isNotBlank()) append(tema.trim()).append(". ")
                        append(sb.takeLast(180))
                    }.trim()

                    val totalMuestras = (finMuestra - base).toDouble().coerceAtLeast(1.0)
                    val avance = WhisperNativo.Avance { pct ->
                        val hecho = (iniMuestra - base) + (corte - iniMuestra) * pct.coerceIn(0, 100) / 100.0
                        val global = (hecho * 100 / totalMuestras).toInt().coerceIn(0, 99)
                        val trans = (System.currentTimeMillis() - inicioReloj) / 1000
                        val resta = if (global >= 3) trans * (100 - global) / global else -1
                        avisar(
                            "Transcribiendo en la tablet: $global %" +
                                (if (resta >= 0) " · faltan ~${duracion(resta)}" else "") +
                                " · conviene dejarla cargando"
                        )
                        !detenido()
                    }
                    var r = WhisperNativo.transcribir(wctx, audio, hilos(), prompt, rutaVad, avance)
                    if (r == null && rutaVad.isNotEmpty() && !detenido()) {
                        rutaVad = "" // si el VAD falla, se sigue sin él
                        r = WhisperNativo.transcribir(wctx, audio, hilos(), prompt, "", avance)
                    }
                    if (r == null) throw IOException(if (detenido()) "Se detuvo la transcripción." else "La transcripción en la tablet falló.")

                    for (linea in r) {
                        val partes = linea.split('\t', limit = 3)
                        if (partes.size < 3) continue
                        val texto = limpiar(partes[2])
                        if (texto.isBlank()) continue
                        val t0 = (partes[0].toLongOrNull() ?: 0) / 100.0 + desfase
                        val t1 = (partes[1].toLongOrNull() ?: 0) / 100.0 + desfase
                        segs += Segmento(t0, t1, texto)
                        if (sb.isNotEmpty()) sb.append(if (texto.first().isUpperCase()) "\n" else " ")
                        sb.append(texto)
                    }
                    iniMuestra = corte
                }
            }
        } finally {
            WhisperNativo.liberar(wctx)
        }
        return sb.toString() to segs
    }

    /** Prueba de velocidad: transcribe los primeros [segundos] del audio */
    fun probar(ctx: Context, m: ModeloWhisper, wav: File, segundos: Long = 60, avisar: (String) -> Unit): String {
        val total = Audio.duracionWav(wav)
        val dur = minOf(segundos, total)
        if (dur < 5) throw IOException("La grabación es muy corta para probar.")
        val t = System.currentTimeMillis()
        val (texto, _) = transcribir(ctx, m, wav, "", 0, dur, avisar)
        val seg = ((System.currentTimeMillis() - t) / 1000.0).coerceAtLeast(0.1)
        val veces = dur / seg
        val hora = 3600 / veces
        return buildString {
            appendLine("✓ ${duracion(dur)} de audio en ${"%.0f".format(seg)} s con el modelo «${m.titulo}».")
            appendLine(
                if (veces >= 1) "Va ${"%.1f".format(veces)} veces más rápido que el tiempo real: una clase de 1 hora tardaría unos ${duracion(hora.toLong())}."
                else "Va más lento que el tiempo real: una clase de 1 hora tardaría unos ${duracion(hora.toLong())}. Prueba el modelo «Rápido»."
            )
            appendLine()
            append("Lo que entendió: «${texto.take(300)}${if (texto.length > 300) "…" else ""}»")
        }
    }

    /** Busca, ±3 s alrededor de [muestra], el momento más silencioso (bloques de 0.1 s) */
    private fun buscarSilencio(raf: RandomAccessFile, muestra: Long): Long {
        val ventana = 3L * SAMPLE_RATE
        val desde = (muestra - ventana).coerceAtLeast(0)
        val datos = leerShorts(raf, desde, muestra + ventana)
        val bloque = SAMPLE_RATE / 10
        var mejor = muestra
        var menor = Long.MAX_VALUE
        var i = 0
        while (i + bloque <= datos.size) {
            var energia = 0L
            for (k in i until i + bloque) energia += kotlin.math.abs(datos[k].toInt())
            if (energia < menor) { menor = energia; mejor = desde + i + bloque / 2 }
            i += bloque
        }
        return mejor
    }

    private fun leerShorts(raf: RandomAccessFile, desde: Long, hasta: Long): ShortArray {
        val total = (raf.length() - 44).coerceAtLeast(0) / 2
        val a = desde.coerceIn(0, total)
        val b = hasta.coerceIn(a, total)
        val bytes = ByteArray(((b - a) * 2).toInt())
        raf.seek(44 + a * 2)
        raf.readFully(bytes)
        val sb = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN).asShortBuffer()
        return ShortArray(sb.remaining()).also { sb.get(it) }
    }

    private fun leerFloat(raf: RandomAccessFile, desde: Long, hasta: Long): FloatArray {
        val s = leerShorts(raf, desde, hasta)
        return FloatArray(s.size) { s[it] / 32768f }
    }

    /** Quita espacios de más y las alucinaciones típicas de Whisper en silencios */
    private fun limpiar(t: String): String {
        val x = t.trim()
        val basura = listOf("subtítulos realizados por", "subtitulado por", "amara.org", "gracias por ver", "suscríbete")
        if (basura.any { x.contains(it, ignoreCase = true) }) return ""
        if (x.startsWith("[") && x.endsWith("]")) return ""
        if (x.startsWith("(") && x.endsWith(")")) return ""
        return x
    }
}
