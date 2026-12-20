package com.crishunk.eduapuntes

import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.asRequestBody
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.util.concurrent.TimeUnit

class ModeloNoExiste(msg: String) : IOException(msg)

/**
 * Google Gemini (gratis con una cuenta de Google, clave en aistudio.google.com).
 *  - Audio: se sube con la Files API y se transcribe con el modelo dedicado (gemini-3.5-transcribe),
 *    que separa hablantes y da tiempos. Si falla, se usa el modelo de texto con el archivo subido.
 *  - Texto: modelo Flash-Lite fijo (rápido y con más cuota gratis).
 */
class Gemini(private val prefs: Prefs) : IA {

    override val nombre = "Gemini"
    override var paciencia = 6
    /** Con hablantes y tiempos, el modelo de transcripción acepta hasta 30 min por petición */
    override val minutosPorParte = 28

    private val raiz = "https://generativelanguage.googleapis.com"

    private val http = OkHttpClient.Builder()
        .connectTimeout(30, TimeUnit.SECONDS)
        .readTimeout(10, TimeUnit.MINUTES)
        .writeTimeout(10, TimeUnit.MINUTES)
        .build()

    private val rapido = http.newBuilder()
        .connectTimeout(15, TimeUnit.SECONDS).readTimeout(90, TimeUnit.SECONDS).callTimeout(100, TimeUnit.SECONDS).build()

    /* ============================== Transcribir ============================== */

    override fun transcribir(audio: File, contexto: String, desfase: Double): Pair<String, List<Segmento>> {
        val archivo = subir(audio)
        try {
            return try {
                transcribirDedicado(archivo, desfase)
            } catch (e: ErrorClave) {
                throw e
            } catch (e: Exception) {
                if (e.message?.contains("límite gratuito") == true) throw e
                // Respaldo: el modelo de texto también entiende audio
                transcribirConTexto(archivo, contexto, desfase)
            }
        } finally {
            runCatching { borrar(archivo.nombre) }
        }
    }

    private data class Subido(val nombre: String, val uri: String, val mime: String)

    /** Files API: subida resumible y espera a que el archivo quede ACTIVE */
    private fun subir(f: File): Subido {
        val mime = if (f.extension == "m4a") "audio/m4a" else "audio/wav"
        val inicio = Request.Builder()
            .url("$raiz/upload/v1beta/files")
            .auth()
            .header("X-Goog-Upload-Protocol", "resumable")
            .header("X-Goog-Upload-Command", "start")
            .header("X-Goog-Upload-Header-Content-Length", f.length().toString())
            .header("X-Goog-Upload-Header-Content-Type", mime)
            .post(JSONObject().put("file", JSONObject().put("display_name", f.name)).toString()
                .toRequestBody("application/json".toMediaType()))
            .build()
        val urlSubida = http.newCall(inicio).execute().use { r ->
            if (!r.isSuccessful) revisarError(r.code, r.body?.string().orEmpty(), "subir el audio")
            r.header("x-goog-upload-url") ?: throw IOException("Gemini no dio dirección para subir el audio.")
        }
        val subida = Request.Builder()
            .url(urlSubida)
            .header("X-Goog-Upload-Offset", "0")
            .header("X-Goog-Upload-Command", "upload, finalize")
            .post(f.asRequestBody(mime.toMediaType()))
            .build()
        var j = http.newCall(subida).execute().use { r ->
            val txt = r.body?.string().orEmpty()
            if (!r.isSuccessful) revisarError(r.code, txt, "subir el audio")
            JSONObject(txt).getJSONObject("file")
        }
        // Esperar a que Google termine de procesar el archivo
        var vueltas = 0
        while (j.optString("state") == "PROCESSING" && vueltas < 60) {
            Thread.sleep(2000)
            val req = Request.Builder().url("$raiz/v1beta/${j.getString("name")}").auth().build()
            j = http.newCall(req).execute().use { r -> JSONObject(r.body?.string().orEmpty()) }
            vueltas++
        }
        if (j.optString("state") == "FAILED") throw IOException("Gemini no pudo leer el audio subido.")
        return Subido(j.getString("name"), j.getString("uri"), j.optString("mimeType", mime))
    }

    private fun borrar(nombre: String) {
        val req = Request.Builder().url("$raiz/v1beta/$nombre").auth().delete().build()
        rapido.newCall(req).execute().close()
    }

    /** Modelo dedicado (Interactions API): texto + palabras con tiempo y hablante */
    private fun transcribirDedicado(a: Subido, desfase: Double): Pair<String, List<Segmento>> {
        fun cuerpo(conIdioma: Boolean) = JSONObject()
            .put("model", prefs.geminiModeloVoz)
            .put("input", JSONArray().put(JSONObject().put("type", "audio").put("uri", a.uri).put("mime_type", a.mime)))
            .put("generation_config", JSONObject().put("transcription_config", JSONObject().apply {
                if (conIdioma) put("language_codes", JSONArray().put("es-MX"))
                put("mode", JSONObject()
                    .put("type", "verbatim")
                    .put("diarization_mode", "speaker")
                    .put("timestamp_granularities", JSONArray().put("word")))
            }))
            .toString()

        val respuesta = try {
            enviar("$raiz/v1beta/interactions", cuerpo(true))
        } catch (e: IOException) {
            // Si no reconoce "es-MX", dejar que detecte el idioma solo
            if (e !is ErrorClave && e.message?.contains("language", ignoreCase = true) == true)
                enviar("$raiz/v1beta/interactions", cuerpo(false))
            else throw e
        }
        val (texto, segs) = leerTranscripcion(JSONObject(respuesta), desfase)
        if (texto.isBlank()) throw IOException("La transcripción dedicada salió vacía.")
        return texto to segs
    }

    /** Arma el texto (con cambios de hablante) y segmentos de ~15 s a partir de las palabras */
    private fun leerTranscripcion(j: JSONObject, desfase: Double): Pair<String, List<Segmento>> {
        val palabras = mutableListOf<JSONObject>()
        val textos = mutableListOf<String>()
        fun recorrer(x: Any?, padreEsContenido: Boolean) {
            when (x) {
                is JSONObject -> {
                    if (x.optString("type") == "word_info") { palabras += x; return }
                    if (padreEsContenido && x.opt("text") is String) textos += x.getString("text")
                    for (k in x.keys()) recorrer(x.get(k), k == "content")
                }
                is JSONArray -> for (i in 0 until x.length()) recorrer(x.get(i), padreEsContenido)
            }
        }
        recorrer(j, false)
        val textoPlano = j.optString("output_text").ifBlank { textos.joinToString(" ") }.trim()

        if (palabras.isEmpty()) {
            if (textoPlano.isBlank()) return "" to emptyList()
            return textoPlano to listOf(Segmento(desfase, desfase + minutosPorParte * 60, textoPlano))
        }

        fun seg(s: String?) = s?.removeSuffix("s")?.toDoubleOrNull() ?: 0.0
        val segs = mutableListOf<Segmento>()
        val texto = StringBuilder()
        var actual = StringBuilder()
        var ini = 0.0
        var fin = 0.0
        var hablante: String? = null
        fun cerrar() {
            if (actual.isNotBlank()) segs += Segmento(desfase + ini, desfase + fin, actual.toString().trim())
            actual = StringBuilder()
        }
        for (p in palabras) {
            val w = p.optString("text").trim()
            if (w.isBlank()) continue
            val h = p.optString("speaker").ifBlank { null }
            val s = seg(p.optString("start_offset"))
            val e = seg(p.optString("end_offset")).coerceAtLeast(s)
            if (h != hablante) {
                cerrar(); ini = s
                texto.append(if (texto.isEmpty()) "" else "\n\n").append("[Hablante ${h ?: "?"}] ")
                hablante = h
            } else if (actual.isEmpty()) ini = s
            actual.append(w).append(' ')
            texto.append(w).append(' ')
            fin = e
            if (fin - ini > 15 && w.lastOrNull() in listOf('.', '?', '!')) cerrar()
        }
        cerrar()
        return texto.toString().trim() to segs
    }

    /** Respaldo: el modelo de texto con el audio subido y marcas [mm:ss] */
    private fun transcribirConTexto(a: Subido, contexto: String, desfase: Double): Pair<String, List<Segmento>> {
        val instruccion = """
Transcribe literalmente este audio de una clase universitaria en español de México.
Escribe cada frase en una línea nueva que empiece con la marca de tiempo de cuando inicia, en formato [mm:ss].
No resumas, no agregues comentarios ni títulos. Si hay silencio o ruido, no escribas nada.
${if (contexto.isNotBlank()) "Lo último que se dijo antes de este fragmento fue: \"${contexto.takeLast(200)}\"" else ""}
""".trimIndent()
        val partes = JSONArray()
            .put(JSONObject().put("file_data", JSONObject().put("mime_type", a.mime).put("file_uri", a.uri)))
            .put(JSONObject().put("text", instruccion))
        val texto = generar(partes, maxTokens = 32000, temperatura = 0.0, permitirVacio = true)

        val re = Regex("^\\[?(\\d{1,2}):(\\d{2})(?::(\\d{2}))?]?\\s*(.*)$")
        val crudos = texto.lines().mapNotNull { l ->
            val m = re.find(l.trim()) ?: return@mapNotNull null
            val (h, mi, s, t) = m.destructured
            val seg = if (s.isNotEmpty()) h.toInt() * 3600 + mi.toInt() * 60 + s.toInt() else h.toInt() * 60 + mi.toInt()
            if (t.isBlank()) null else seg.toDouble() to t.trim()
        }
        if (crudos.isEmpty()) {
            val limpio = texto.trim()
            return limpio to if (limpio.isBlank()) emptyList() else listOf(Segmento(desfase, desfase + minutosPorParte * 60, limpio))
        }
        val segs = crudos.mapIndexed { i, (ini, t) ->
            Segmento(desfase + ini, desfase + (crudos.getOrNull(i + 1)?.first ?: (ini + 10)), t)
        }
        return segs.joinToString(" ") { it.texto } to segs
    }

    /* ================================= Texto ================================= */

    override fun chat(prompt: String, maxTokens: Int): String =
        generar(JSONArray().put(JSONObject().put("text", prompt)), maxTokens = maxOf(maxTokens, 2048) * 2, temperatura = 0.3)

    override fun probar(): String {
        val inicio = System.currentTimeMillis()
        try {
            generar(JSONArray().put(JSONObject().put("text", "Responde solo con la palabra: listo")),
                maxTokens = 1024, temperatura = 0.0, permitirVacio = true, reintentos = 0, cliente = rapido)
            val s = (System.currentTimeMillis() - inicio) / 1000
            return "✓ Conexión correcta con Gemini (${prefs.geminiModelo}, $s s)"
        } catch (e: ModeloNoExiste) {
            val sugerido = runCatching { modeloLigeroDisponible() }.getOrNull()
            return if (sugerido != null) "✗ El modelo «${prefs.geminiModelo}» no está disponible. Escribe «$sugerido» en Ajustes → Modelos y prueba otra vez."
            else "✗ ${e.message}"
        }
    }

    /** Busca un modelo Flash-Lite (o Flash) que tu clave sí pueda usar */
    private fun modeloLigeroDisponible(): String? {
        val req = Request.Builder().url("$raiz/v1beta/models?pageSize=200").auth().build()
        val txt = rapido.newCall(req).execute().use { it.body?.string().orEmpty() }
        val arr = JSONObject(txt).optJSONArray("models") ?: return null
        val nombres = (0 until arr.length()).map { arr.getJSONObject(it) }
            .filter { m -> (m.optJSONArray("supportedGenerationMethods")?.toString() ?: "").contains("generateContent") }
            .map { it.optString("name").removePrefix("models/") }
            .filter { it.contains("flash") && listOf("image", "tts", "live", "embed").none { x -> it.contains(x) } }
        return nombres.lastOrNull { it.contains("lite") && !it.contains("preview") }
            ?: nombres.lastOrNull { it.contains("lite") } ?: nombres.lastOrNull()
    }

    private fun generar(
        partes: JSONArray, maxTokens: Int, temperatura: Double, permitirVacio: Boolean = false,
        reintentos: Int = paciencia, cliente: OkHttpClient = http,
    ): String {
        val cuerpo = JSONObject()
            .put("contents", JSONArray().put(JSONObject().put("role", "user").put("parts", partes)))
            .put("generationConfig", JSONObject().put("temperature", temperatura).put("maxOutputTokens", maxTokens))
            .toString()
        val txt = enviar("$raiz/v1beta/models/${prefs.geminiModelo}:generateContent", cuerpo, reintentos, cliente)
        return extraerTexto(txt, permitirVacio)
    }

    /* =============================== Peticiones =============================== */

    /** Tu cuenta de Google si iniciaste sesión; si no, la clave de AI Studio */
    private fun Request.Builder.auth(): Request.Builder = CuentaGoogle.autenticar(this, prefs)

    /** POST con reintentos: si Gemini pide esperar (429) o está saturado (5xx), espera y reintenta */
    private fun enviar(url: String, cuerpo: String, reintentos: Int = paciencia, cliente: OkHttpClient = http): String {
        val req = Request.Builder().url(url)
            .auth()
            .post(cuerpo.toRequestBody("application/json".toMediaType()))
            .build()
        var intento = 0
        while (true) {
            cliente.newCall(req).execute().use { r ->
                val txt = r.body?.string().orEmpty()
                if (r.isSuccessful) return txt
                if ((r.code == 429 || r.code >= 500) && intento < reintentos) {
                    val espera = Regex("\"retryDelay\"\\s*:\\s*\"(\\d+)").find(txt)?.groupValues?.get(1)?.toLongOrNull()
                        ?: r.header("retry-after")?.toLongOrNull() ?: 30L
                    Thread.sleep(espera.coerceIn(5, 120) * 1000)
                    intento++
                } else revisarError(r.code, txt, "responder")
            }
        }
    }

    private fun revisarError(codigo: Int, txt: String, accion: String): Nothing {
        throw when {
            codigo == 400 && txt.contains("API_KEY_INVALID") -> ErrorClave("La clave de Gemini no es válida. Revísala en Ajustes.")
            codigo == 401 || codigo == 403 -> ErrorClave(
                (if (prefs.googleConectado) "Gemini rechazó tu cuenta de Google ($codigo). Revisa que la «Generative Language API» esté habilitada en tu proyecto: "
                else "Gemini rechazó la clave ($codigo): ") + mensaje(txt))
            codigo == 404 -> ModeloNoExiste("El modelo no existe o no está disponible: ${mensaje(txt)}")
            codigo == 429 -> IOException("Gemini dice que esperes (límite gratuito alcanzado): ${mensaje(txt).take(160)}")
            else -> IOException("Gemini no pudo $accion ($codigo): ${mensaje(txt)}")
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
