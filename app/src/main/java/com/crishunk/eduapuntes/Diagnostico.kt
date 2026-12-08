package com.crishunk.eduapuntes

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import okhttp3.OkHttpClient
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
                if (nombre == "Gemini" && prefs.geminiKey.isNotBlank()) b.header("x-goog-api-key", prefs.geminiKey)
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

        // 4. Clave
        linea(when {
            prefs.geminiKey.isBlank() -> "• 4. No hay clave de Gemini guardada (pégala y toca Guardar)."
            !prefs.geminiKey.startsWith("AIza") -> "✗ 4. La clave no empieza con «AIza»: revisa que la copiaste completa."
            prefs.geminiKey.length < 35 -> "✗ 4. La clave parece incompleta (${prefs.geminiKey.length} caracteres)."
            else -> "✓ 4. Clave con formato correcto (${prefs.geminiKey.length} caracteres)."
        })
        linea("Modelo: ${prefs.geminiModelo}")
        return out.toString()
    }
}
