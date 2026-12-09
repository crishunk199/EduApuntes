package com.crishunk.eduapuntes

import android.util.Base64
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.MultipartBody
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.asRequestBody
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit

/* ============================================================================
 * Cadena de respaldo: si una IA falla o llega a su límite gratis, se usa la siguiente.
 * Orden: la principal elegida → Gemini → Mistral → Cloudflare → Groq → OVHcloud (sin registro)
 * ========================================================================== */

/** Las IAs que llegaron a su límite descansan un rato antes de volver a intentarlas */
object Enfriamiento {
    private val hasta = ConcurrentHashMap<String, Long>()
    fun marcar(nombre: String, minutos: Int = 20) { hasta[nombre] = System.currentTimeMillis() + minutos * 60_000L }
    fun disponible(nombre: String) = (hasta[nombre] ?: 0L) < System.currentTimeMillis()
}

class Cascada(private val prefs: Prefs) {

    /** Proveedores configurados, en orden */
    val proveedores: List<IA> = buildList<IA> {
        val todos = buildList<IA> {
            if (prefs.geminiKey.isNotBlank()) add(Gemini(prefs))
            if (prefs.mistralKey.isNotBlank()) add(Mistral(prefs.mistralKey))
            if (prefs.cfCuenta.isNotBlank() && prefs.cfToken.isNotBlank()) add(Cloudflare(prefs.cfCuenta, prefs.cfToken))
            if (prefs.apiKey.isNotBlank()) add(Groq(prefs))
            if (prefs.usarOvh) add(Ovh())
        }
        val principal = todos.firstOrNull { it.nombre.equals(prefs.proveedor, ignoreCase = true) }
        if (principal != null) add(principal)
        if (prefs.respaldo || principal == null) addAll(todos.filter { it !== principal })
    }

    /** Nombre de la IA que hizo el último trabajo (para mostrarlo) */
    var ultima: String = ""; private set

    private fun <T> conRespaldo(que: String, avisar: (String) -> Unit, bloque: (IA) -> T): T {
        if (proveedores.isEmpty()) throw ErrorClave("No hay ninguna IA configurada. Ve a Ajustes.")
        val errores = mutableListOf<String>()
        val candidatos = proveedores.filter { Enfriamiento.disponible(it.nombre) }.ifEmpty { proveedores }
        for ((i, ia) in candidatos.withIndex()) {
            ia.paciencia = if (i == candidatos.lastIndex) 4 else 1 // la última sí espera; las demás pasan rápido
            try {
                if (i > 0) avisar("Usando ${ia.nombre} de respaldo para $que…")
                val r = bloque(ia)
                ultima = ia.nombre
                return r
            } catch (e: Exception) {
                val msg = e.message ?: e.javaClass.simpleName
                errores += "${ia.nombre}: ${msg.take(120)}"
                if (msg.contains("límite", true) || msg.contains("429") || msg.contains("esperes", true)) Enfriamiento.marcar(ia.nombre)
                if (e is ErrorClave || e is ModeloNoExiste) Enfriamiento.marcar(ia.nombre, 120)
            }
        }
        throw IOException("Ninguna IA pudo $que.\n" + errores.joinToString("\n"))
    }

    /**
     * Transcribe un tramo del WAV. Cada IA lo parte en el tamaño que acepta, lo comprime a .m4a y lo sube.
     */
    fun transcribirTramo(
        wav: File, desde: Long, hasta: Long, contexto: String, carpeta: File, avisar: (String) -> Unit,
    ): Pair<String, List<Segmento>> = conRespaldo("transcribir", avisar) { ia ->
        val largo = ia.minutosPorParte * 60L
        val sb = StringBuilder()
        val segs = mutableListOf<Segmento>()
        var ini = desde
        while (ini < hasta) {
            val fin = minOf(hasta, ini + largo)
            val parte = File(carpeta, "${ia.nombre}_${ini}.m4a")
            Audio.wavAM4a(wav, parte, ini, fin)
            avisar("Transcribiendo ${duracion(ini)}–${duracion(fin)} con ${ia.nombre}…")
            try {
                val (t, s) = ia.transcribir(parte, (contexto + " " + sb).takeLast(300), ini.toDouble())
                if (t.isNotBlank()) sb.append(if (sb.isEmpty()) "" else "\n\n").append(t)
                segs += s
            } finally {
                parte.delete()
            }
            ini = fin
        }
        sb.toString() to segs
    }

    fun chat(prompt: String, maxTokens: Int = 4096, avisar: (String) -> Unit = {}): String =
        conRespaldo("organizar", avisar) { it.chat(prompt, maxTokens) }

    /** Prueba todas las IAs configuradas */
    fun probarTodas(): String =
        if (proveedores.isEmpty()) "✗ No hay ninguna IA configurada."
        else proveedores.joinToString("\n") { ia ->
            ia.paciencia = 0
            try { ia.probar() } catch (e: Exception) { "✗ ${ia.nombre}: ${e.message?.take(140) ?: e.javaClass.simpleName}" }
        }
}

/** Adaptador para que el organizador y la guía usen la cadena como si fuera una sola IA */
class IAConRespaldo(private val c: Cascada, private val avisar: (String) -> Unit = {}) : IA {
    override val nombre = "IA"
    override val minutosPorParte = 28
    override var paciencia = 1
    override fun transcribir(audio: File, contexto: String, desfase: Double): Pair<String, List<Segmento>> =
        throw UnsupportedOperationException("Usa Cascada.transcribirTramo")
    override fun chat(prompt: String, maxTokens: Int): String = c.chat(prompt, maxTokens, avisar)
    override fun probar(): String = c.probarTodas()
}

/* ============================================================================
 * Proveedores compatibles con OpenAI: Mistral (Voxtral) y OVHcloud (sin registro)
 * ========================================================================== */

open class CompatibleOpenAI(
    override val nombre: String,
    private val base: String,
    private val clave: String?,
    private val modeloVoz: String,
    private val modeloTextoFijo: String?,
    override val minutosPorParte: Int,
    private val usarVerboseJson: Boolean,
) : IA {
    override var paciencia = 6

    protected val http: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(20, TimeUnit.SECONDS).readTimeout(5, TimeUnit.MINUTES).writeTimeout(5, TimeUnit.MINUTES).build()
    private val rapido = http.newBuilder().readTimeout(60, TimeUnit.SECONDS).callTimeout(70, TimeUnit.SECONDS).build()

    private fun req(ruta: String) = Request.Builder().url(base + ruta).apply {
        if (!clave.isNullOrBlank()) header("Authorization", "Bearer $clave")
    }

    /** Algunos proveedores nombran sus modelos distinto; se puede elegir de su lista */
    protected open fun modeloTexto(): String = modeloTextoFijo ?: "gpt-oss-120b"

    override fun transcribir(audio: File, contexto: String, desfase: Double): Pair<String, List<Segmento>> {
        val b = MultipartBody.Builder().setType(MultipartBody.FORM)
            .addFormDataPart("file", audio.name, audio.asRequestBody("audio/mp4".toMediaType()))
            .addFormDataPart("model", modeloVoz)
            .addFormDataPart("language", "es")
            .addFormDataPart("temperature", "0")
        if (usarVerboseJson) b.addFormDataPart("response_format", "verbose_json")
        b.addFormDataPart("timestamp_granularities[]", "segment")
        if (contexto.isNotBlank()) b.addFormDataPart("prompt", contexto.takeLast(200))
        val j = JSONObject(enviar(req("/audio/transcriptions").post(b.build()).build()))
        val arr = j.optJSONArray("segments") ?: JSONArray()
        val segs = (0 until arr.length()).map { i ->
            val s = arr.getJSONObject(i)
            Segmento(s.optDouble("start") + desfase, s.optDouble("end") + desfase, s.optString("text").trim())
        }.filter { it.texto.isNotBlank() }
        val texto = j.optString("text").trim()
        return texto to segs.ifEmpty {
            if (texto.isBlank()) emptyList() else listOf(Segmento(desfase, desfase + minutosPorParte * 60, texto))
        }
    }

    override fun chat(prompt: String, maxTokens: Int): String {
        val j = JSONObject()
            .put("model", modeloTexto())
            .put("messages", JSONArray().put(JSONObject().put("role", "user").put("content", prompt)))
            .put("temperature", 0.3)
            .put("max_tokens", maxOf(maxTokens, 2048))
        val r = enviar(req("/chat/completions").post(j.toString().toRequestBody("application/json".toMediaType())).build())
        val msg = JSONObject(r).getJSONArray("choices").getJSONObject(0).getJSONObject("message")
        return msg.optString("content").trim().ifBlank { throw IOException("$nombre regresó una respuesta vacía.") }
    }

    override fun probar(): String {
        val j = JSONObject().put("model", modeloTexto())
            .put("messages", JSONArray().put(JSONObject().put("role", "user").put("content", "Responde solo: listo")))
            .put("max_tokens", 200)
        val inicio = System.currentTimeMillis()
        enviar(req("/chat/completions").post(j.toString().toRequestBody("application/json".toMediaType())).build(), 0, rapido)
        return "✓ $nombre (${(System.currentTimeMillis() - inicio) / 1000} s)"
    }

    protected fun enviar(r: Request, reintentos: Int = paciencia, cliente: OkHttpClient = http): String {
        var intento = 0
        while (true) {
            cliente.newCall(r).execute().use { resp ->
                val txt = resp.body?.string().orEmpty()
                when {
                    resp.isSuccessful -> return txt
                    resp.code == 401 || resp.code == 403 -> throw ErrorClave("$nombre rechazó la clave (${resp.code}).")
                    resp.code == 404 -> throw ModeloNoExiste("$nombre: modelo no encontrado. ${txt.take(120)}")
                    (resp.code == 429 || resp.code >= 500) && intento < reintentos -> {
                        val espera = resp.header("retry-after")?.toDoubleOrNull()?.toLong() ?: 30L
                        Thread.sleep(espera.coerceIn(2, 90) * 1000)
                        intento++
                    }
                    resp.code == 429 -> throw IOException("$nombre llegó a su límite gratuito (429).")
                    else -> throw IOException("$nombre respondió ${resp.code}: ${txt.take(160)}")
                }
            }
        }
    }
}

/** Mistral: Voxtral para transcribir y Mistral Small para organizar (clave gratis en console.mistral.ai) */
class Mistral(clave: String) : CompatibleOpenAI(
    nombre = "Mistral", base = "https://api.mistral.ai/v1", clave = clave,
    modeloVoz = "voxtral-mini-latest", modeloTextoFijo = "mistral-small-latest",
    minutosPorParte = 25, usarVerboseJson = false,
)

/** OVHcloud AI Endpoints sin registro: lento y con pocas peticiones por minuto, solo de último recurso */
class Ovh : CompatibleOpenAI(
    nombre = "OVHcloud", base = "https://oai.endpoints.kepler.ai.cloud.ovh.net/v1", clave = null,
    modeloVoz = "whisper-large-v3", modeloTextoFijo = null,
    minutosPorParte = 25, usarVerboseJson = true,
) {
    companion object { @Volatile private var elegido: String? = null }

    /** Escoge de su catálogo un modelo de texto bueno para español */
    override fun modeloTexto(): String {
        elegido?.let { return it }
        val nombres = runCatching {
            val txt = http.newCall(Request.Builder().url("https://oai.endpoints.kepler.ai.cloud.ovh.net/v1/models").build())
                .execute().use { it.body?.string().orEmpty() }
            val arr = JSONObject(txt).optJSONArray("data") ?: JSONArray()
            (0 until arr.length()).map { arr.getJSONObject(it).optString("id") }
        }.getOrDefault(emptyList())
        val preferidos = listOf("gpt-oss-120b", "Llama-3_3-70B", "Mistral-Small", "Qwen3", "gpt-oss-20b")
        val m = preferidos.firstNotNullOfOrNull { p -> nombres.firstOrNull { it.contains(p, ignoreCase = true) } }
            ?: nombres.firstOrNull { !it.contains("whisper", true) && !it.contains("embed", true) }
            ?: "gpt-oss-120b"
        elegido = m
        return m
    }
}

/* ============================================================================
 * Cloudflare Workers AI (gratis: ~200 min de Whisper al día; pide ID de cuenta y token)
 * ========================================================================== */

class Cloudflare(private val cuenta: String, private val token: String) : IA {
    override val nombre = "Cloudflare"
    override val minutosPorParte = 10 // el audio va en base64 dentro de la petición: trozos chicos
    override var paciencia = 6

    private val base get() = "https://api.cloudflare.com/client/v4/accounts/$cuenta/ai"
    private val http = OkHttpClient.Builder()
        .connectTimeout(20, TimeUnit.SECONDS).readTimeout(5, TimeUnit.MINUTES).writeTimeout(5, TimeUnit.MINUTES).build()
    private val rapido = http.newBuilder().readTimeout(60, TimeUnit.SECONDS).callTimeout(70, TimeUnit.SECONDS).build()

    override fun transcribir(audio: File, contexto: String, desfase: Double): Pair<String, List<Segmento>> {
        val cuerpo = JSONObject()
            .put("audio", Base64.encodeToString(audio.readBytes(), Base64.NO_WRAP))
            .put("language", "es")
            .put("vad_filter", true)
            .apply { if (contexto.isNotBlank()) put("initial_prompt", contexto.takeLast(200)) }
        val j = JSONObject(enviar("$base/run/@cf/openai/whisper-large-v3-turbo", cuerpo.toString()))
        val res = j.optJSONObject("result") ?: j
        val arr = res.optJSONArray("segments") ?: JSONArray()
        val segs = (0 until arr.length()).map { i ->
            val s = arr.getJSONObject(i)
            Segmento(s.optDouble("start") + desfase, s.optDouble("end") + desfase, s.optString("text").trim())
        }.filter { it.texto.isNotBlank() }
        val texto = res.optString("text").trim()
        return texto to segs.ifEmpty {
            if (texto.isBlank()) emptyList() else listOf(Segmento(desfase, desfase + minutosPorParte * 60, texto))
        }
    }

    override fun chat(prompt: String, maxTokens: Int): String {
        val j = JSONObject()
            .put("model", "@cf/meta/llama-3.3-70b-instruct-fp8-fast")
            .put("messages", JSONArray().put(JSONObject().put("role", "user").put("content", prompt)))
            .put("max_tokens", maxOf(maxTokens, 2048))
        val r = JSONObject(enviar("$base/v1/chat/completions", j.toString()))
        return r.getJSONArray("choices").getJSONObject(0).getJSONObject("message").optString("content").trim()
            .ifBlank { throw IOException("Cloudflare regresó una respuesta vacía.") }
    }

    override fun probar(): String {
        val j = JSONObject().put("model", "@cf/meta/llama-3.3-70b-instruct-fp8-fast")
            .put("messages", JSONArray().put(JSONObject().put("role", "user").put("content", "Responde solo: listo")))
            .put("max_tokens", 50)
        val inicio = System.currentTimeMillis()
        enviar("$base/v1/chat/completions", j.toString(), 0, rapido)
        return "✓ Cloudflare (${(System.currentTimeMillis() - inicio) / 1000} s)"
    }

    private fun enviar(url: String, cuerpo: String, reintentos: Int = paciencia, cliente: OkHttpClient = http): String {
        val r = Request.Builder().url(url).header("Authorization", "Bearer $token")
            .post(cuerpo.toRequestBody("application/json".toMediaType())).build()
        var intento = 0
        while (true) {
            cliente.newCall(r).execute().use { resp ->
                val txt = resp.body?.string().orEmpty()
                when {
                    resp.isSuccessful -> return txt
                    resp.code == 401 || resp.code == 403 -> throw ErrorClave("Cloudflare rechazó el token o el ID de cuenta (${resp.code}).")
                    resp.code == 429 && intento >= reintentos -> throw IOException("Cloudflare llegó a su límite gratuito del día (429).")
                    (resp.code == 429 || resp.code >= 500) && intento < reintentos -> {
                        Thread.sleep((resp.header("retry-after")?.toLongOrNull() ?: 20L).coerceIn(2, 90) * 1000)
                        intento++
                    }
                    else -> throw IOException("Cloudflare respondió ${resp.code}: ${txt.take(160)}")
                }
            }
        }
    }
}
