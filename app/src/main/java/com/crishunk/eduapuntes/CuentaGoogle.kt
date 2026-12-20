package com.crishunk.eduapuntes

import okhttp3.FormBody
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import java.io.IOException
import java.net.InetAddress
import java.net.ServerSocket
import java.net.SocketTimeoutException
import java.net.URLDecoder
import java.net.URLEncoder
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.Base64
import java.util.concurrent.TimeUnit

/* ============================================================================
 * Iniciar sesión con Google para usar Gemini con tu cuenta (OAuth 2.0 con PKCE).
 *
 * Se hace en el navegador, como en una app de escritorio: la app escucha en
 * http://127.0.0.1:<puerto> y Google la llama ahí al terminar. Así no hacen falta
 * los servicios de Google de la tablet ni registrar la firma del APK.
 * El cliente OAuth (tipo «App de escritorio») es de tu propio proyecto de Google Cloud.
 * ========================================================================== */

/** Datos del cliente OAuth sacados del client_secret.json que descarga Google Cloud */
data class ClienteOAuth(val clientId: String, val secreto: String, val proyecto: String)

object CuentaGoogle {

    const val ALCANCE_GEMINI = "https://www.googleapis.com/auth/generative-language.retriever"
    private const val AUTH = "https://accounts.google.com/o/oauth2/v2/auth"
    private const val TOKEN = "https://oauth2.googleapis.com/token"
    private const val REVOCAR = "https://oauth2.googleapis.com/revoke"

    private val http = OkHttpClient.Builder()
        .connectTimeout(20, TimeUnit.SECONDS).readTimeout(30, TimeUnit.SECONDS).build()

    /** Token de acceso en memoria (dura ~1 hora; se renueva solo con el refresh token) */
    @Volatile private var token: String? = null
    @Volatile private var vence: Long = 0L

    /** Lee el client_secret.json de Google Cloud (tipo «installed» o «web») */
    fun leerCliente(json: String): ClienteOAuth {
        val raiz = try { JSONObject(json) } catch (e: Exception) { throw IOException("Ese archivo no es el JSON del cliente de Google.") }
        val j = raiz.optJSONObject("installed") ?: raiz.optJSONObject("web")
            ?: throw IOException("Ese archivo no es el JSON del cliente de Google (falta «installed»).")
        if (raiz.has("web")) throw IOException("Ese cliente es de tipo «Aplicación web». Crea uno de tipo «App de escritorio».")
        val id = j.optString("client_id")
        if (!id.endsWith(".apps.googleusercontent.com")) throw IOException("El archivo no tiene un client_id válido.")
        return ClienteOAuth(id, j.optString("client_secret"), j.optString("project_id"))
    }

    private fun base64Url(b: ByteArray) = Base64.getUrlEncoder().withoutPadding().encodeToString(b)
    private fun aleatorio(n: Int) = ByteArray(n).also { SecureRandom().nextBytes(it) }
    private fun cod(s: String) = URLEncoder.encode(s, "UTF-8")

    /** Código PKCE: verificador y su reto S256 */
    fun pkce(): Pair<String, String> {
        val verificador = base64Url(aleatorio(48))
        val reto = base64Url(MessageDigest.getInstance("SHA-256").digest(verificador.toByteArray(Charsets.US_ASCII)))
        return verificador to reto
    }

    fun urlAutorizacion(c: ClienteOAuth, redireccion: String, reto: String, estado: String): String =
        AUTH + "?client_id=" + cod(c.clientId) +
            "&redirect_uri=" + cod(redireccion) +
            "&response_type=code" +
            "&scope=" + cod("openid email $ALCANCE_GEMINI") +
            "&code_challenge=" + reto + "&code_challenge_method=S256" +
            "&state=" + estado +
            "&access_type=offline&prompt=consent"

    /** Parámetros de "GET /?code=…&state=… HTTP/1.1" */
    fun parametros(lineaPeticion: String): Map<String, String> {
        val ruta = lineaPeticion.split(" ").getOrNull(1) ?: return emptyMap()
        val q = ruta.substringAfter('?', "")
        if (q.isBlank()) return emptyMap()
        return q.split("&").mapNotNull { p ->
            val i = p.indexOf('=')
            if (i <= 0) null else URLDecoder.decode(p.substring(0, i), "UTF-8") to URLDecoder.decode(p.substring(i + 1), "UTF-8")
        }.toMap()
    }

    /** El correo dentro del id_token (JWT) */
    fun correoDe(idToken: String): String = runCatching {
        val carga = idToken.split(".")[1]
        JSONObject(String(Base64.getUrlDecoder().decode(carga))).optString("email")
    }.getOrDefault("")

    /**
     * Abre el navegador con [abrir], espera a que Google regrese el código (máx. 5 min)
     * y lo cambia por los tokens. Regresa el correo de la cuenta. Bloquea: llámala fuera del hilo principal.
     */
    fun iniciarSesion(prefs: Prefs, abrir: (String) -> Unit, avance: (String) -> Unit): String {
        val c = prefs.clienteGoogle ?: throw IOException("Primero carga el archivo del cliente de Google.")
        val (verificador, reto) = pkce()
        val estado = base64Url(aleatorio(16))
        ServerSocket(0, 5, InetAddress.getByName("127.0.0.1")).use { server ->
            server.soTimeout = 5 * 60_000
            val redireccion = "http://127.0.0.1:${server.localPort}"
            abrir(urlAutorizacion(c, redireccion, reto, estado))
            avance("Inicia sesión en el navegador y acepta los permisos…")
            var params: Map<String, String> = emptyMap()
            while (true) {
                val s = try { server.accept() } catch (e: SocketTimeoutException) {
                    throw IOException("Pasaron 5 minutos sin respuesta de Google. Intenta de nuevo.")
                }
                s.use { sock ->
                    sock.soTimeout = 10_000
                    val linea = sock.getInputStream().bufferedReader().readLine().orEmpty()
                    params = parametros(linea)
                    val listo = "code" in params || "error" in params
                    val html = if (!listo) "" else """<!doctype html><html><head><meta charset="utf-8"><meta name="viewport" content="width=device-width">
<style>body{font-family:sans-serif;text-align:center;padding:40px 20px;color:#1e1e1e}a{display:inline-block;margin-top:24px;padding:14px 24px;background:#2E5E4E;color:#fff;border-radius:24px;text-decoration:none;font-size:18px}</style></head>
<body><h2>${if ("code" in params) "✓ Listo, ya conectaste tu cuenta" else "No se pudo conectar"}</h2>
<p>${if ("code" in params) "Ya puedes regresar a EduApuntes." else "Regresa a EduApuntes e intenta de nuevo."}</p>
<a href="intent:#Intent;action=android.intent.action.MAIN;category=android.intent.category.LAUNCHER;package=com.crishunk.eduapuntes;end">Volver a EduApuntes</a></body></html>"""
                    val cuerpo = html.toByteArray()
                    sock.getOutputStream().apply {
                        write(("HTTP/1.1 ${if (listo) "200 OK" else "404 Not Found"}\r\nContent-Type: text/html; charset=utf-8\r\n" +
                            "Content-Length: ${cuerpo.size}\r\nConnection: close\r\n\r\n").toByteArray())
                        write(cuerpo); flush()
                    }
                    if (listo) return@use
                }
                if ("code" in params || "error" in params) break
            }
            params["error"]?.let { e ->
                throw IOException(if (e == "access_denied") "Cancelaste el permiso o tu correo no está en «Usuarios de prueba» del proyecto." else "Google respondió: $e")
            }
            if (params["state"] != estado) throw IOException("La respuesta de Google no coincide. Intenta de nuevo.")
            avance("Conectando tu cuenta…")
            val j = pedirToken(FormBody.Builder()
                .add("code", params["code"]!!)
                .add("client_id", c.clientId)
                .add("client_secret", c.secreto)
                .add("redirect_uri", redireccion)
                .add("code_verifier", verificador)
                .add("grant_type", "authorization_code").build())
            val refresh = j.optString("refresh_token")
            if (refresh.isBlank()) throw IOException("Google no dio permiso permanente. Quita el acceso de EduApuntes en tu cuenta de Google e intenta otra vez.")
            if (!j.optString("scope").contains(ALCANCE_GEMINI)) throw IOException("No marcaste el permiso de Gemini. Intenta de nuevo y acepta todos los permisos.")
            prefs.googleRefresh = refresh
            prefs.googleCorreo = correoDe(j.optString("id_token"))
            token = j.optString("access_token")
            vence = System.currentTimeMillis() + (j.optLong("expires_in", 3600) - 120) * 1000
            return prefs.googleCorreo
        }
    }

    private fun pedirToken(form: FormBody): JSONObject {
        http.newCall(Request.Builder().url(TOKEN).post(form).build()).execute().use { r ->
            val txt = r.body?.string().orEmpty()
            val j = runCatching { JSONObject(txt) }.getOrDefault(JSONObject())
            if (r.isSuccessful) return j
            val err = j.optString("error")
            if (err == "invalid_grant") throw ErrorClave("Tu sesión de Google expiró o se revocó. Ve a Ajustes y toca «Entrar con Google» otra vez.")
            if (err == "invalid_client") throw ErrorClave("El cliente de Google no es válido. Vuelve a cargar el archivo client_secret.json.")
            throw IOException("Google no dio acceso (${r.code}): ${j.optString("error_description").ifBlank { txt.take(160) }}")
        }
    }

    /** Token de acceso vigente; lo renueva si ya venció */
    @Synchronized
    fun tokenAcceso(prefs: Prefs): String {
        token?.let { if (System.currentTimeMillis() < vence) return it }
        val c = prefs.clienteGoogle ?: throw ErrorClave("Falta el cliente de Google. Ve a Ajustes.")
        if (prefs.googleRefresh.isBlank()) throw ErrorClave("No has iniciado sesión con Google. Ve a Ajustes.")
        val j = pedirToken(FormBody.Builder()
            .add("client_id", c.clientId).add("client_secret", c.secreto)
            .add("refresh_token", prefs.googleRefresh).add("grant_type", "refresh_token").build())
        token = j.optString("access_token")
        vence = System.currentTimeMillis() + (j.optLong("expires_in", 3600) - 120) * 1000
        return token!!
    }

    /** Olvida la sesión sin avisar a Google (al cambiar de cliente) */
    fun cerrarSesionLocal(prefs: Prefs) {
        prefs.googleRefresh = ""; prefs.googleCorreo = ""
        token = null; vence = 0
    }

    fun cerrarSesion(prefs: Prefs) {
        val r = prefs.googleRefresh
        if (r.isNotBlank()) runCatching {
            http.newCall(Request.Builder().url(REVOCAR).post(FormBody.Builder().add("token", r).build()).build()).execute().close()
        }
        prefs.googleRefresh = ""
        prefs.googleCorreo = ""
        token = null; vence = 0
    }

    /** Pone la autenticación de Gemini en una petición: tu cuenta de Google si iniciaste sesión, si no la clave */
    fun autenticar(b: Request.Builder, prefs: Prefs): Request.Builder {
        if (prefs.googleConectado) {
            b.header("Authorization", "Bearer ${tokenAcceso(prefs)}")
            prefs.clienteGoogle?.proyecto?.takeIf { it.isNotBlank() }?.let { b.header("x-goog-user-project", it) }
        } else {
            if (prefs.geminiKey.isBlank()) throw ErrorClave("Falta tu clave de Gemini o iniciar sesión con Google. Ve a Ajustes.")
            b.header("x-goog-api-key", prefs.geminiKey)
        }
        return b
    }
}
