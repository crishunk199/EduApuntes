package com.crishunk.eduapuntes

import android.content.Context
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
import java.util.concurrent.TimeUnit

/** Ajustes guardados en el teléfono */
class Prefs(ctx: Context) {
    private val sp = ctx.getSharedPreferences("ajustes", Context.MODE_PRIVATE)

    var apiKey: String
        get() = sp.getString("apiKey", "") ?: ""
        set(v) = sp.edit().putString("apiKey", v.trim()).apply()

    var modeloTexto: String
        get() = sp.getString("modeloTexto", MODELO_TEXTO) ?: MODELO_TEXTO
        set(v) = sp.edit().putString("modeloTexto", v.trim().ifBlank { MODELO_TEXTO }).apply()

    var modeloVoz: String
        get() = sp.getString("modeloVoz", MODELO_VOZ) ?: MODELO_VOZ
        set(v) = sp.edit().putString("modeloVoz", v.trim().ifBlank { MODELO_VOZ }).apply()

    /** "gemini" o "groq" */
    var proveedor: String
        get() = sp.getString("proveedor", "gemini") ?: "gemini"
        set(v) = sp.edit().putString("proveedor", v).apply()

    var geminiKey: String
        get() = sp.getString("geminiKey", "") ?: ""
        set(v) = sp.edit().putString("geminiKey", v.trim()).apply()

    /** Modelo de Gemini para organizar (texto) */
    var geminiModelo: String
        get() = (sp.getString("geminiModelo", MODELO_GEMINI) ?: MODELO_GEMINI)
            .let { if (it == "gemini-flash-latest") MODELO_GEMINI else it } // el alias piensa demasiado y tiene poca cuota
        set(v) = sp.edit().putString("geminiModelo", v.trim().ifBlank { MODELO_GEMINI }).apply()

    /** Modelo de Gemini para transcribir audio */
    var geminiModeloVoz: String
        get() = sp.getString("geminiModeloVoz", MODELO_GEMINI_VOZ) ?: MODELO_GEMINI_VOZ
        set(v) = sp.edit().putString("geminiModeloVoz", v.trim().ifBlank { MODELO_GEMINI_VOZ }).apply()

    /* --- IAs de respaldo --- */
    var mistralKey: String
        get() = sp.getString("mistralKey", "") ?: ""
        set(v) = sp.edit().putString("mistralKey", v.trim()).apply()
    var cfCuenta: String
        get() = sp.getString("cfCuenta", "") ?: ""
        set(v) = sp.edit().putString("cfCuenta", v.trim()).apply()
    var cfToken: String
        get() = sp.getString("cfToken", "") ?: ""
        set(v) = sp.edit().putString("cfToken", v.trim()).apply()
    /** OVHcloud sin registro (lento y con límite por minuto, solo como último recurso) */
    var usarOvh: Boolean
        get() = sp.getBoolean("usarOvh", true)
        set(v) = sp.edit().putBoolean("usarOvh", v).apply()
    /** Usar las otras IAs si la principal falla o llega a su límite */
    var respaldo: Boolean
        get() = sp.getBoolean("respaldo", true)
        set(v) = sp.edit().putBoolean("respaldo", v).apply()

    /** ¿Hay al menos una IA que se pueda usar? (OVH no pide clave) */
    val listo: Boolean get() = geminiKey.isNotBlank() || apiKey.isNotBlank() || mistralKey.isNotBlank() ||
            (cfCuenta.isNotBlank() && cfToken.isNotBlank()) || usarOvh

    /* --- Mis datos para la portada de los trabajos y el diario de campo --- */
    private fun texto(k: String) = sp.getString(k, "") ?: ""
    private fun guardar(k: String, v: String) = sp.edit().putString(k, v.trim()).apply()
    var miNombre: String get() = texto("miNombre"); set(v) = guardar("miNombre", v)
    /** Ej. "Universidad Pedagógica Nacional · Sede Huejutla, Hidalgo" */
    var miEscuela: String get() = texto("miEscuela"); set(v) = guardar("miEscuela", v)
    /** Ej. "Licenciatura en Pedagogía" */
    var miCarrera: String get() = texto("miCarrera"); set(v) = guardar("miCarrera", v)
    /** Ej. "3.er semestre — Grupo A" */
    var miGrupo: String get() = texto("miGrupo"); set(v) = guardar("miGrupo", v)
    /** Ej. "Huejutla de Reyes, Hidalgo" (va con la fecha en la portada) */
    var miLugar: String get() = texto("miLugar"); set(v) = guardar("miLugar", v)
    /** Escuela, grado, grupo y comunidad de las prácticas (para los diarios de campo) */
    var practicas: String get() = texto("practicas"); set(v) = guardar("practicas", v)
    /** Escribir los reportes con mis reglas de redacción */
    var miEstilo: Boolean
        get() = sp.getBoolean("miEstilo", true)
        set(v) = sp.edit().putBoolean("miEstilo", v).apply()

    /** Comprimir el audio de las clases que ya tienen apuntes (≈ 8 veces menos espacio) */
    var ahorrarEspacio: Boolean
        get() = sp.getBoolean("ahorrarEspacio", false)
        set(v) = sp.edit().putBoolean("ahorrarEspacio", v).apply()

    /* --- Transcripción sin internet con whisper.cpp --- */
    /** Transcribir en la tablet en lugar de subir el audio */
    var transcribirLocal: Boolean
        get() = sp.getBoolean("transcribirLocal", false)
        set(v) = sp.edit().putBoolean("transcribirLocal", v).apply()
    /** "tiny", "base" o "small" */
    var modeloWhisper: String
        get() = sp.getString("modeloWhisper", "base") ?: "base"
        set(v) = sp.edit().putString("modeloWhisper", v).apply()

    /** Procesar solas las clases nuevas en cuanto haya Wi-Fi (al llegar a casa) */
    var autoWifi: Boolean
        get() = sp.getBoolean("autoWifi", true)
        set(v) = sp.edit().putBoolean("autoWifi", v).apply()

    /** Tareas marcadas como hechas */
    var tareasHechas: Set<String>
        get() = sp.getStringSet("hechas", emptySet())?.toSet() ?: emptySet()
        set(v) = sp.edit().putStringSet("hechas", v).apply()

    companion object {
        const val MODELO_TEXTO = "openai/gpt-oss-120b"
        const val MODELO_VOZ = "whisper-large-v3-turbo"
        /** Rápido (piensa poco por defecto) y con más cuota gratis que Flash */
        const val MODELO_GEMINI = "gemini-3.5-flash-lite"
        /** Modelo dedicado a transcribir: hasta 30 min por petición con hablantes y tiempos */
        const val MODELO_GEMINI_VOZ = "gemini-3.5-transcribe"
    }
}

class ErrorClave(msg: String) : IOException(msg)

/** Lo que la app necesita de cualquier IA */
interface IA {
    val nombre: String
    /** Minutos de audio por petición (según el límite de tamaño del proveedor) */
    val minutosPorParte: Int
    /** [audio]: .m4a (AAC). Regresa el texto y los segmentos con tiempo (sumando [desfase] segundos). */
    fun transcribir(audio: File, contexto: String = "", desfase: Double = 0.0): Pair<String, List<Segmento>>
    fun chat(prompt: String, maxTokens: Int = 4096): String
    /** Prueba rápida (sin reintentos, máx. ~30 s). Regresa un mensaje para mostrar. */
    fun probar(): String
    /** Cuántas veces reintentar si pide esperar. En la cadena de respaldo se baja para pasar rápido a la siguiente IA. */
    var paciencia: Int
}

/** La IA elegida primero y, si falla o llega a su límite, las de respaldo configuradas */
fun crearIA(prefs: Prefs): Cascada = Cascada(prefs)

/** Cliente de la API gratuita de Groq (compatible con OpenAI). */
class Groq(private val prefs: Prefs) : IA {

    override val nombre = "Groq"
    override var paciencia = 6
    override val minutosPorParte = 50 // 50 min de AAC a 32 kbps ≈ 12 MB (límite gratis: 25 MB)

    private val base = "https://api.groq.com/openai/v1"

    private val http = OkHttpClient.Builder()
        .connectTimeout(20, TimeUnit.SECONDS)
        .readTimeout(180, TimeUnit.SECONDS)
        .writeTimeout(180, TimeUnit.SECONDS)
        .build()

    /** [contexto]: final de lo ya transcrito, para que Whisper no corte palabras entre trozos. */
    /**
     * Transcribe y regresa también los segmentos con tiempo.
     * [desfase]: segundos que se suman (cuando el audio viene partido en trozos).
     */
    override fun transcribir(audio: File, contexto: String, desfase: Double): Pair<String, List<Segmento>> {
        val wav = audio
        val b = MultipartBody.Builder().setType(MultipartBody.FORM)
            .addFormDataPart("file", wav.name, wav.asRequestBody((if (wav.extension == "m4a") "audio/mp4" else "audio/wav").toMediaType()))
            .addFormDataPart("model", prefs.modeloVoz)
            .addFormDataPart("language", "es")
            .addFormDataPart("response_format", "verbose_json")
            .addFormDataPart("temperature", "0")
        if (contexto.isNotBlank()) b.addFormDataPart("prompt", contexto.takeLast(200))
        val req = Request.Builder().url("$base/audio/transcriptions")
            .header("Authorization", "Bearer ${prefs.apiKey}")
            .post(b.build()).build()
        val j = JSONObject(enviar(req))
        val arr = j.optJSONArray("segments") ?: JSONArray()
        val segs = (0 until arr.length()).map { i ->
            val s = arr.getJSONObject(i)
            Segmento(s.optDouble("start") + desfase, s.optDouble("end") + desfase, s.optString("text").trim())
        }
        return j.optString("text").trim() to segs
    }

    override fun chat(prompt: String, maxTokens: Int): String {
        val j = JSONObject()
            .put("model", prefs.modeloTexto)
            .put("messages", JSONArray().put(JSONObject().put("role", "user").put("content", prompt)))
            .put("temperature", 0.3)
            .put("max_completion_tokens", maxTokens)
        if (prefs.modeloTexto.startsWith("openai/gpt-oss")) j.put("reasoning_effort", "low")
        val req = Request.Builder().url("$base/chat/completions")
            .header("Authorization", "Bearer ${prefs.apiKey}")
            .post(j.toString().toRequestBody("application/json".toMediaType()))
            .build()
        return JSONObject(enviar(req))
            .getJSONArray("choices").getJSONObject(0)
            .getJSONObject("message").optString("content").trim()
    }

    /** Envía con reintentos: si Groq dice "espera" (límite gratuito, 429) se espera y se reintenta. */
    override fun probar(): String {
        val j = JSONObject()
            .put("model", prefs.modeloTexto)
            .put("messages", JSONArray().put(JSONObject().put("role", "user").put("content", "Responde solo: listo")))
            .put("max_completion_tokens", 200)
        val req = Request.Builder().url("$base/chat/completions")
            .header("Authorization", "Bearer ${prefs.apiKey}")
            .post(j.toString().toRequestBody("application/json".toMediaType()))
            .build()
        enviar(req, reintentos = 0, cliente = rapido)
        return "✓ Conexión correcta con Groq"
    }

    private val rapido = http.newBuilder()
        .connectTimeout(15, TimeUnit.SECONDS).readTimeout(30, TimeUnit.SECONDS).callTimeout(35, TimeUnit.SECONDS).build()

    private fun enviar(req: Request, reintentos: Int = paciencia, cliente: OkHttpClient = http): String {
        if (prefs.apiKey.isBlank()) throw ErrorClave("Falta tu clave de Groq. Ponla en Ajustes.")
        var intento = 0
        while (true) {
            cliente.newCall(req).execute().use { r ->
                val txt = r.body?.string().orEmpty()
                when {
                    r.isSuccessful -> return txt
                    r.code == 401 -> throw ErrorClave("La clave de Groq no es válida. Revísala en Ajustes.")
                    r.code == 429 && reintentos == 0 -> throw IOException("Groq dice que esperes un momento (límite gratuito). Intenta en un minuto.")
                    (r.code == 429 || r.code >= 500) && intento < reintentos -> {
                        val espera = r.header("retry-after")?.toDoubleOrNull()?.toLong() ?: 20L
                        Thread.sleep((espera.coerceIn(2, 90)) * 1000)
                        intento++
                    }
                    else -> throw IOException("Groq respondió ${r.code}: ${mensaje(txt)}")
                }
            }
        }
    }

    private fun mensaje(txt: String) = try {
        JSONObject(txt).getJSONObject("error").getString("message")
    } catch (e: Exception) {
        txt.take(200)
    }
}
