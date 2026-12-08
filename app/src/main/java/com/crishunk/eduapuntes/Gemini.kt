package com.crishunk.eduapuntes

import android.util.Base64
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.util.concurrent.TimeUnit

/**
 * Google Gemini (gratis con una cuenta de Google, clave en aistudio.google.com).
 * Transcribe mandando el audio dentro de la petición y organiza con el mismo modelo.
 */
class Gemini(private val prefs: Prefs) : IA {

    override val nombre = "Gemini"
    // Las peticiones con audio incluido aceptan ~20 MB: 5 min de WAV ≈ 9.6 MB (12.8 MB en base64)
    override val minutosPorParte = 5

    private val base = "https://generativelanguage.googleapis.com/v1beta/models"

    private val http = OkHttpClient.Builder()
        .connectTimeout(20, TimeUnit.SECONDS)
        .readTimeout(300, TimeUnit.SECONDS)
        .writeTimeout(300, TimeUnit.SECONDS)
        .build()

    override fun transcribir(wav: File, contexto: String, desfase: Double): Pair<String, List<Segmento>> {
        val audio = Base64.encodeToString(wav.readBytes(), Base64.NO_WRAP)
        val instruccion = """
Transcribe literalmente este audio de una clase universitaria en español de México.
Escribe cada frase en una línea nueva que empiece con la marca de tiempo de cuando inicia, en formato [mm:ss].
No resumas, no corrijas el contenido, no agregues comentarios ni títulos. Si hay silencio o ruido, no escribas nada.
${if (contexto.isNotBlank()) "Para dar continuidad, esto es lo último que se dijo antes de este fragmento: \"${contexto.takeLast(200)}\"" else ""}
""".trimIndent()
        val partes = JSONArray()
            .put(JSONObject().put("inline_data", JSONObject().put("mime_type", "audio/wav").put("data", audio)))
            .put(JSONObject().put("text", instruccion))
        val texto = generar(partes, maxTokens = 16000, temperatura = 0.0, permitirVacio = true)

        // Convertir las líneas "[mm:ss] texto" en segmentos con tiempo
        val re = Regex("^\\[?(\\d{1,2}):(\\d{2})(?::(\\d{2}))?]?\\s*(.*)$")
        val crudos = texto.lines().mapNotNull { l ->
            val m = re.find(l.trim()) ?: return@mapNotNull null
            val (a, b, c, t) = m.destructured
            val seg = if (c.isNotEmpty()) a.toInt() * 3600 + b.toInt() * 60 + c.toInt() else a.toInt() * 60 + b.toInt()
            if (t.isBlank()) null else seg.toDouble() to t.trim()
        }
        if (crudos.isEmpty()) {
            val limpio = texto.trim()
            return limpio to if (limpio.isBlank()) emptyList()
            else listOf(Segmento(desfase, desfase + minutosPorParte * 60, limpio))
        }
        val segs = crudos.mapIndexed { i, (ini, t) ->
            val fin = crudos.getOrNull(i + 1)?.first ?: (ini + 10)
            Segmento(desfase + ini, desfase + fin, t)
        }
        return segs.joinToString(" ") { it.texto } to segs
    }

    private val rapido = http.newBuilder()
        .connectTimeout(15, TimeUnit.SECONDS).readTimeout(90, TimeUnit.SECONDS).callTimeout(100, TimeUnit.SECONDS).build()

    override fun probar(): String {
        val inicio = System.currentTimeMillis()
        try {
            generar(JSONArray().put(JSONObject().put("text", "Responde solo con la palabra: listo")),
                maxTokens = 1024, temperatura = 0.0, permitirVacio = true, reintentos = 0, cliente = rapido)
            val s = (System.currentTimeMillis() - inicio) / 1000
            return "✓ Conexión correcta con Gemini (${prefs.geminiModelo}, ${s} s)"
        } catch (e: ModeloNoExiste) {
            val sugerido = runCatching { modeloFlashDisponible() }.getOrNull()
            return if (sugerido != null) "✗ El modelo «${prefs.geminiModelo}» no está disponible. Escribe «$sugerido» en Ajustes → Modelos y prueba otra vez."
            else "✗ ${e.message}"
        }
    }

    /** Busca un modelo Flash que tu clave sí pueda usar */
    private fun modeloFlashDisponible(): String? {
        val req = Request.Builder().url("$base?pageSize=200").header("x-goog-api-key", prefs.geminiKey).build()
        val txt = rapido.newCall(req).execute().use { it.body?.string().orEmpty() }
        val arr = JSONObject(txt).optJSONArray("models") ?: return null
        val nombres = (0 until arr.length()).map { arr.getJSONObject(it) }
            .filter { m -> (m.optJSONArray("supportedGenerationMethods")?.toString() ?: "").contains("generateContent") }
            .map { it.optString("name").removePrefix("models/") }
            .filter { it.contains("flash") && !it.contains("image") && !it.contains("tts") && !it.contains("live") && !it.contains("lite") }
        return nombres.firstOrNull { it.contains("latest") } ?: nombres.lastOrNull()
    }

    override fun chat(prompt: String, maxTokens: Int): String =
        generar(JSONArray().put(JSONObject().put("text", prompt)), maxTokens = maxOf(maxTokens, 2048) * 2, temperatura = 0.3)

    private fun generar(
        partes: JSONArray, maxTokens: Int, temperatura: Double, permitirVacio: Boolean = false,
        reintentos: Int = 6, cliente: OkHttpClient = http,
    ): String {
        if (prefs.geminiKey.isBlank()) throw ErrorClave("Falta tu clave de Gemini. Ponla en Ajustes.")
        val cuerpo = JSONObject()
            .put("contents", JSONArray().put(JSONObject().put("role", "user").put("parts", partes)))
            .put("generationConfig", JSONObject().put("temperature", temperatura).put("maxOutputTokens", maxTokens))
            .toString()
        val req = Request.Builder()
            .url("$base/${prefs.geminiModelo}:generateContent")
            .header("x-goog-api-key", prefs.geminiKey)
            .post(cuerpo.toRequestBody("application/json".toMediaType()))
            .build()

        var intento = 0
        while (true) {
            cliente.newCall(req).execute().use { r ->
                val txt = r.body?.string().orEmpty()
                when {
                    r.isSuccessful -> return extraerTexto(txt, permitirVacio)
                    r.code == 400 && txt.contains("API_KEY_INVALID") ->
                        throw ErrorClave("La clave de Gemini no es válida. Revísala en Ajustes.")
                    r.code == 401 || r.code == 403 ->
                        throw ErrorClave("Gemini rechazó la clave (${r.code}): ${mensaje(txt)}")
                    r.code == 404 ->
                        throw ModeloNoExiste("El modelo «${prefs.geminiModelo}» no existe. Cámbialo en Ajustes → Modelos.")
                    r.code == 429 && reintentos == 0 ->
                        throw IOException("Gemini dice que esperes (límite gratuito): ${mensaje(txt).take(160)}")
                    (r.code == 429 || r.code >= 500) && intento < reintentos -> {
                        val espera = Regex("\"retryDelay\"\\s*:\\s*\"(\\d+)").find(txt)?.groupValues?.get(1)?.toLongOrNull()
                            ?: r.header("retry-after")?.toLongOrNull() ?: 30L
                        Thread.sleep(espera.coerceIn(5, 120) * 1000)
                        intento++
                    }
                    else -> throw IOException("Gemini respondió ${r.code}: ${mensaje(txt)}")
                }
            }
        }
    }

    /** Une el texto de la respuesta, ignorando las partes de "pensamiento" del modelo */
    private fun extraerTexto(json: String, permitirVacio: Boolean): String {
        val j = JSONObject(json)
        val cands = j.optJSONArray("candidates")
        if (cands == null || cands.length() == 0) {
            val motivo = j.optJSONObject("promptFeedback")?.optString("blockReason").orEmpty()
            throw IOException("Gemini no regresó respuesta" + if (motivo.isNotBlank()) " ($motivo)." else ".")
        }
        val c = cands.getJSONObject(0)
        val partes = c.optJSONObject("content")?.optJSONArray("parts") ?: JSONArray()
        val sb = StringBuilder()
        for (i in 0 until partes.length()) {
            val p = partes.getJSONObject(i)
            if (p.optBoolean("thought")) continue
            sb.append(p.optString("text"))
        }
        val out = sb.toString().trim()
        if (out.isBlank() && !permitirVacio) throw IOException("Gemini regresó una respuesta vacía (${c.optString("finishReason")}).")
        return out
    }

    private fun mensaje(txt: String) = try {
        JSONObject(txt).getJSONObject("error").getString("message")
    } catch (e: Exception) {
        txt.take(200)
    }
}

class ModeloNoExiste(msg: String) : IOException(msg)
