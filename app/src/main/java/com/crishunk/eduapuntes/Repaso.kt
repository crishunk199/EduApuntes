package com.crishunk.eduapuntes

import org.json.JSONObject
import java.io.File
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Locale

/* ============================================================================
 * Tarjetas de repaso (sistema Leitner), sin internet.
 * Salen solas del glosario de cada materia: concepto → definición.
 * Caja 1 = se repasa hoy; cada acierto la pasa a la siguiente caja y se
 * espera más días. Un error la regresa a la caja 1.
 * ========================================================================== */

data class Tarjeta(
    val clave: String,
    val frente: String,
    val reverso: String,
    val origen: String,
    var caja: Int = 0,          // 0 = nueva
    var proxima: String = "",   // yyyy-MM-dd
)

object Leitner {
    /** Días de espera al llegar a cada caja (1 a 5) */
    val DIAS = intArrayOf(0, 1, 3, 7, 16, 35)
    private val fmt get() = SimpleDateFormat("yyyy-MM-dd", Locale.US)

    fun hoy(): String = fmt.format(Calendar.getInstance().time)

    fun enDias(n: Int, desde: String = hoy()): String {
        val cal = Calendar.getInstance()
        cal.time = fmt.parse(desde)!!
        cal.add(Calendar.DAY_OF_YEAR, n)
        return fmt.format(cal.time)
    }

    fun toca(t: Tarjeta, hoy: String = hoy()) = t.caja == 0 || t.proxima <= hoy

    /** Registra la respuesta y devuelve la tarjeta actualizada */
    fun responder(t: Tarjeta, sabia: Boolean, hoy: String = hoy()): Tarjeta {
        t.caja = if (sabia) (t.caja + 1).coerceIn(1, 5) else 1
        t.proxima = if (sabia) enDias(DIAS[t.caja], hoy) else hoy
        return t
    }
}

class Repaso(private val archivo: File) {

    private fun leer(): JSONObject = runCatching { JSONObject(archivo.readText()) }.getOrDefault(JSONObject())

    /** Tarjetas del glosario de la materia, con el avance guardado */
    fun tarjetas(clases: List<Clase>): List<Tarjeta> {
        val estado = leer()
        return glosario(clases).map { k ->
            val clave = sinAcentos(k.nombre)
            val def = k.definiciones.last() // la definición más reciente
            val e = estado.optJSONObject(clave)
            Tarjeta(
                clave = clave, frente = k.nombre, reverso = def.first,
                origen = def.second.tituloVisible,
                caja = e?.optInt("caja") ?: 0, proxima = e?.optString("proxima").orEmpty(),
            )
        }
    }

    fun guardar(t: Tarjeta) {
        val j = leer()
        j.put(t.clave, JSONObject().put("caja", t.caja).put("proxima", t.proxima))
        archivo.escribirSeguro(j.toString())
    }

    companion object {
        /** Las que tocan hoy: primero las que van mal (caja baja) y al final las nuevas */
        fun deHoy(lista: List<Tarjeta>, max: Int = 20): List<Tarjeta> =
            lista.filter { Leitner.toca(it) }.sortedWith(compareBy({ if (it.caja == 0) 9 else it.caja }, { it.proxima })).take(max)
    }
}
