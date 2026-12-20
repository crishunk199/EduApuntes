package com.crishunk.eduapuntes

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.security.MessageDigest
import java.util.Base64

class CuentaGoogleTest {

    @Test fun leeElJsonDeEscritorio() {
        val c = CuentaGoogle.leerCliente("""{"installed":{"client_id":"123-abc.apps.googleusercontent.com","project_id":"eduapuntes-1","client_secret":"GOCSPX-x"}}""")
        assertEquals("123-abc.apps.googleusercontent.com", c.clientId)
        assertEquals("GOCSPX-x", c.secreto)
        assertEquals("eduapuntes-1", c.proyecto)
    }

    @Test(expected = java.io.IOException::class)
    fun rechazaClienteWeb() {
        CuentaGoogle.leerCliente("""{"web":{"client_id":"1.apps.googleusercontent.com"}}""")
    }

    @Test fun pkceEsS256DelVerificador() {
        val (v, r) = CuentaGoogle.pkce()
        val esperado = Base64.getUrlEncoder().withoutPadding().encodeToString(MessageDigest.getInstance("SHA-256").digest(v.toByteArray()))
        assertEquals(esperado, r)
        assertTrue(v.length in 43..128)
    }

    @Test fun leeLosParametrosDeLaRedireccion() {
        val p = CuentaGoogle.parametros("GET /?state=abc&code=4%2F0Ab&scope=email%20openid HTTP/1.1")
        assertEquals("4/0Ab", p["code"])
        assertEquals("abc", p["state"])
        assertEquals("email openid", p["scope"])
        assertTrue(CuentaGoogle.parametros("GET /favicon.ico HTTP/1.1").isEmpty())
    }

    @Test fun sacaElCorreoDelIdToken() {
        val carga = Base64.getUrlEncoder().withoutPadding().encodeToString("""{"email":"yo@gmail.com"}""".toByteArray())
        assertEquals("yo@gmail.com", CuentaGoogle.correoDe("x.$carga.y"))
    }

    @Test fun laUrlPideElPermisoDeGeminiYOffline() {
        val c = ClienteOAuth("1.apps.googleusercontent.com", "s", "p")
        val u = CuentaGoogle.urlAutorizacion(c, "http://127.0.0.1:5000", "reto", "est")
        assertTrue(u.contains("generative-language.retriever"))
        assertTrue(u.contains("access_type=offline"))
        assertTrue(u.contains("redirect_uri=http%3A%2F%2F127.0.0.1%3A5000"))
    }
}
