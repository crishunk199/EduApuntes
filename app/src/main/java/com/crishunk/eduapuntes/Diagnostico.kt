package com.crishunk.eduapuntes

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Request
import java.net.InetAddress
import java.util.concurrent.TimeUnit

/** Revisa paso a paso por dónde falla la conexión de la app. */
object Diagnostico {

    fun ejecutar(ctx: Context, prefs: Prefs, avance: (String) -> Unit): String {
        val out = StringBuilder()
        fun linea(s: String) { out.appendLine(s); avance(out.toString()) }

        // 1. ¿Android dice que hay red?
        val cm = ctx.getSystemService(ConnectivityManager::class.java)
        val caps = cm.getNetworkCapabilities(cm.activeNetwork)
        when {
            caps == null -> linea("✗ 1. Android dice que esta app no tiene red activa.")
            else -> linea(
                "✓ 1. Red: " + listOfNotNull(
                    "Wi-Fi".takeIf { caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) },
                    "datos".takeIf { caps.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) },
                    "VPN".takeIf { caps.hasTransport(NetworkCapabilities.TRANSPORT_VPN) },
                ).joinToString(", ") +
                        (if (caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)) " (con internet)" else " (SIN validar internet)")
            )
        }

        // 2. DNS
        for (host in listOf("www.google.com", "generativelanguage.googleapis.com")) {
            linea(try {
                val ip = InetAddress.getByName(host).hostAddress
                "✓ 2. DNS $host → $ip"
            } catch (e: Exception) {
                "✗ 2. DNS $host: ${e.javaClass.simpleName}: ${e.message}"
            })
        }

        // 3. Conexiones HTTPS
        val http = OkHttpClient.Builder()
            .connectTimeout(15, TimeUnit.SECONDS).readTimeout(20, TimeUnit.SECONDS).callTimeout(25, TimeUnit.SECONDS).build()
        val pruebas = listOf(
            "Google" to "https://www.google.com/generate_204",
            "GitHub" to "https://api.github.com/zen",
            "Gemini" to "https://generativelanguage.googleapis.com/v1beta/models?pageSize=1",
        )
        for ((nombre, url) in pruebas) {
            val inicio = System.currentTimeMillis()
            linea(try {
                val b = Request.Builder().url(url)
                if (nombre == "Gemini" && prefs.geminiListo) runCatching { CuentaGoogle.autenticar(b, prefs) }
                http.newCall(b.build()).execute().use { r ->
                    val ms = System.currentTimeMillis() - inicio
                    val extra = if (nombre == "Gemini") when (r.code) {
                        200 -> " (clave aceptada)"
                        400, 401, 403 -> " (la clave fue rechazada: revisa que esté completa)"
                        429 -> " (límite gratuito alcanzado, espera un rato)"
                        else -> ""
                    } else ""
                    (if (r.code < 500) "✓" else "✗") + " 3. $nombre: HTTP ${r.code} en $ms ms$extra"
                }
            } catch (e: Exception) {
                "✗ 3. $nombre: ${e.javaClass.simpleName}: ${e.message}"
            })
        }

        if (prefs.googleConectado) linea("• Gemini usa tu cuenta de Google: ${prefs.googleCorreo}")
        if (!prefs.geminiListo) {
            linea("• 4. No hay clave de Gemini guardada ni sesión de Google (ve a Ajustes).")
            return out.toString()
        }

        // 4. Modelos Flash que tu clave puede usar
        val lento = http.newBuilder().readTimeout(120, TimeUnit.SECONDS).callTimeout(130, TimeUnit.SECONDS).build()
        val modelos = try {
            val req = CuentaGoogle.autenticar(Request.Builder().url("https://generativelanguage.googleapis.com/v1beta/models?pageSize=200"), prefs).build()
            val txt = http.newCall(req).execute().use { it.body?.string().orEmpty() }
            val arr = org.json.JSONObject(txt).optJSONArray("models") ?: org.json.JSONArray()
            (0 until arr.length()).map { arr.getJSONObject(it) }
                .filter { (it.optJSONArray("supportedGenerationMethods")?.toString() ?: "").contains("generateContent") }
                .map { it.optString("name").removePrefix("models/") }
                .filter { it.contains("flash") && listOf("image", "tts", "live", "embed").none { x -> it.contains(x) } }
        } catch (e: Exception) { emptyList() }
        linea("• 4. Modelos Flash disponibles: " + modelos.joinToString(", ").ifBlank { "(no se pudo leer la lista)" })

        // 5. Pedirle algo de verdad al modelo y medir el tiempo
        fun probarModelo(modelo: String): Boolean {
            val inicio = System.currentTimeMillis()
            return try {
                val cuerpo = """{"contents":[{"role":"user","parts":[{"text":"Responde solo con la palabra: listo"}]}],"generationConfig":{"maxOutputTokens":1024}}"""
                val req = CuentaGoogle.autenticar(Request.Builder()
                    .url("https://generativelanguage.googleapis.com/v1beta/models/$modelo:generateContent"), prefs)
                    .post(cuerpo.toRequestBody("application/json".toMediaType()))
                    .build()
                lento.newCall(req).execute().use { r ->
                    val s = (System.currentTimeMillis() - inicio) / 1000.0
                    val txt = r.body?.string().orEmpty()
                    if (r.isSuccessful) { linea("✓ 5. $modelo respondió en %.1f s".format(s)); true }
                    else { linea("✗ 5. $modelo: HTTP ${r.code} en %.1f s · ${txt.take(160)}".format(s)); false }
                }
            } catch (e: Exception) {
                val s = (System.currentTimeMillis() - inicio) / 1000.0
                linea("✗ 5. $modelo: ${e.javaClass.simpleName} tras %.1f s".format(s)); false
            }
        }
        val okActual = probarModelo(prefs.geminiModelo)
        if (!okActual) {
            // Probar uno ligero de la lista para recomendarlo
            val alterno = modelos.firstOrNull { it.contains("lite") && it.contains("latest") }
                ?: modelos.firstOrNull { it.contains("lite") } ?: modelos.firstOrNull { it != prefs.geminiModelo }
            if (alterno != null && probarModelo(alterno))
                linea("👉 Escribe «$alterno» en Ajustes → Modelos (avanzado), toca Guardar y luego Probar.")
        }
        return out.toString()
    }
}
