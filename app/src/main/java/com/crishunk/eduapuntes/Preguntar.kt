package com.crishunk.eduapuntes

import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import kotlin.math.ln

/* ============================================================================
 * «Pregúntale a tus apuntes»: busca los fragmentos más relacionados con la pregunta
 * (apuntes, transcripción con minuto, notas y lecturas) y la IA contesta solo con eso.
 * ========================================================================== */

/** Un pedazo de material que se le puede dar a la IA como fuente */
data class Fragmento(
    val claseId: String?,
    val titulo: String,
    val texto: String,
    val seg: Long? = null,
    /** Los apuntes ya están corregidos y resumidos: pesan un poco más que la transcripción */
    val peso: Double = 1.0,
)

data class Fuente(val claseId: String?, val titulo: String, val seg: Long?)

data class Mensaje(val deMi: Boolean, val texto: String, val fuentes: List<Fuente> = emptyList(), val fecha: Long = System.currentTimeMillis())

private val VACIAS = setOf(
    "que", "qué", "como", "cual", "cuales", "quien", "quienes", "donde", "cuando", "porque", "para", "por", "con", "sin",
    "los", "las", "les", "del", "una", "uno", "unos", "unas", "ese", "esa", "eso", "este", "esta", "esto", "estos", "estas",
    "son", "fue", "era", "ser", "hay", "han", "has", "dijo", "dice", "sobre", "entre", "mas", "pero", "sus", "nos",
    "profesor", "profesora", "maestra", "maestro", "clase", "clases", "tema", "explica", "explicame", "puedes", "me", "mi",
)

/** Palabras de búsqueda: sin acentos, sin palabras vacías y recortadas a 6 letras (para que "aprendizaje" y "aprender" se parezcan) */
fun terminos(texto: String): List<String> =
    sinAcentos(texto).split(Regex("[^a-z0-9ñ]+"))
        .filter { it.length >= 3 && it !in VACIAS }
        .map { it.take(6) }

/** BM25 sencillo. Regresa los fragmentos ordenados del más al menos relacionado (solo los que tienen algo en común). */
fun puntuar(consulta: String, fragmentos: List<Fragmento>): List<Pair<Fragmento, Double>> {
    val q = terminos(consulta).distinct()
    if (q.isEmpty() || fragmentos.isEmpty()) return emptyList()
    val docs = fragmentos.map { terminos(it.titulo + " " + it.texto) }
    val prom = docs.map { it.size }.average().coerceAtLeast(1.0)
    val n = docs.size.toDouble()
    val df = q.associateWith { t -> docs.count { t in it }.toDouble() }
    val k1 = 1.4; val b = 0.75
    return fragmentos.indices.map { i ->
        val d = docs[i]
        val tf = d.groupingBy { it }.eachCount()
        val s = q.sumOf { t ->
            val f = (tf[t] ?: 0).toDouble()
            if (f == 0.0) 0.0 else {
                val idf = ln(1 + (n - df[t]!! + 0.5) / (df[t]!! + 0.5))
                idf * f * (k1 + 1) / (f + k1 * (1 - b + b * d.size / prom))
            }
        }
        fragmentos[i] to s * fragmentos[i].peso
    }.filter { it.second > 0 }.sortedByDescending { it.second }
}

/** Elige los mejores fragmentos sin pasarse de [maxPalabras] */
fun elegirFuentes(consulta: String, fragmentos: List<Fragmento>, max: Int = 8, maxPalabras: Int = 2800): List<Fragmento> {
    val out = mutableListOf<Fragmento>()
    var palabras = 0
    for ((f, _) in puntuar(consulta, fragmentos)) {
        val p = f.texto.split(Regex("\\s+")).size
        if (palabras + p > maxPalabras && out.isNotEmpty()) continue
        out += f; palabras += p
        if (out.size >= max) break
    }
    return out
}

/** Arma los fragmentos de una lista de clases y lecturas */
fun fragmentosDe(clases: List<Clase>, lecturas: List<Lectura> = emptyList()): List<Fragmento> {
    val out = mutableListOf<Fragmento>()
    for (c in clases) {
        val nombre = "${c.materia} · ${c.tituloVisible}"
        if (c.tieneApuntes) {
            // Una fuente por sección de los apuntes
            var titulo = "Apuntes"
            val sb = StringBuilder()
            fun cerrar() {
                if (sb.isNotBlank() && !titulo.startsWith(SEC_REFERENCIAS)) out += Fragmento(c.id, "$nombre · $titulo", sb.toString().trim(), peso = 1.3)
                sb.clear()
            }
            c.apuntes.readText().lines().forEach { l ->
                if (l.startsWith("## ")) { cerrar(); titulo = l.drop(3).trim() } else if (!l.startsWith("# ")) sb.appendLine(l)
            }
            cerrar()
        }
        // La transcripción en ventanas de ~90 s, para poder saltar al minuto
        val segs = Segmentos.leer(c)
        if (segs.isNotEmpty()) {
            var ini = segs.first().inicio
            val sb = StringBuilder()
            for (s in segs) {
                if (s.inicio - ini > 90 && sb.isNotBlank()) {
                    out += Fragmento(c.id, "$nombre · min ${duracion(ini.toLong())}", sb.toString().trim(), ini.toLong())
                    sb.clear(); ini = s.inicio
                }
                sb.append(s.texto).append(' ')
            }
            if (sb.isNotBlank()) out += Fragmento(c.id, "$nombre · min ${duracion(ini.toLong())}", sb.toString().trim(), ini.toLong())
        } else {
            val txt = when {
                c.transcripcion.exists() -> c.transcripcion.readText()
                c.envivo.exists() -> c.envivo.readText()
                else -> ""
            }
            txt.split(Regex("\\s+")).filter { it.isNotBlank() }.chunked(220).forEach {
                out += Fragmento(c.id, "$nombre · transcripción", it.joinToString(" "))
            }
        }
        Notas.leer(c).takeIf { it.isNotBlank() }?.let { out += Fragmento(c.id, "$nombre · mis notas", it, peso = 1.2) }
    }
    for (l in lecturas) {
        l.resumen()?.let { out += Fragmento(null, "Lectura: ${l.nombre} · resumen", it, peso = 1.2) }
        l.texto().split(Regex("\\s+")).filter { it.isNotBlank() }.chunked(250).forEachIndexed { i, p ->
            out += Fragmento(null, "Lectura: ${l.nombre} · parte ${i + 1}", p.joinToString(" "))
        }
    }
    return out
}

fun promptPregunta(pregunta: String, materia: String?, fuentes: List<Fragmento>, historial: List<Mensaje>): String = buildString {
    appendLine("Eres el tutor de un estudiante de la Licenciatura en Pedagogía (UPN). Contesta su pregunta ${if (materia != null) "sobre la materia \"$materia\" " else ""}usando SOLO las fuentes numeradas de abajo, que vienen de sus propias clases y lecturas.")
    appendLine("- Responde en español, claro y breve (máximo 250 palabras), con viñetas si ayuda.")
    appendLine("- Después de cada dato, cita la fuente así: [1] o [2][3].")
    appendLine("- La transcripción es automática y puede tener errores de reconocimiento de voz: corrígelos por el contexto.")
    appendLine("- Si las fuentes no tienen la respuesta, dilo con honestidad y sugiere qué preguntarle al profesor. No inventes.")
    if (historial.isNotEmpty()) {
        appendLine()
        appendLine("CONVERSACIÓN ANTERIOR (para entender a qué se refiere):")
        historial.takeLast(4).forEach { appendLine((if (it.deMi) "Estudiante: " else "Tutor: ") + it.texto.take(600)) }
    }
    appendLine()
    appendLine("FUENTES:")
    fuentes.forEachIndexed { i, f -> appendLine("[${i + 1}] (${f.titulo})\n${f.texto.take(2500)}\n") }
    appendLine("PREGUNTA: $pregunta")
}

/** Números de fuente citados en la respuesta, en orden */
fun citas(respuesta: String, total: Int): List<Int> =
    Regex("\\[(\\d{1,2})]").findAll(respuesta).mapNotNull { it.groupValues[1].toIntOrNull() }
        .filter { it in 1..total }.distinct().toList()

/* ------------------------------ Historial ------------------------------ */

object Conversacion {
    fun leer(f: File): List<Mensaje> = try {
        val arr = JSONArray(f.readText())
        (0 until arr.length()).map { i ->
            val j = arr.getJSONObject(i)
            val fs = j.optJSONArray("fuentes") ?: JSONArray()
            Mensaje(
                deMi = j.optBoolean("yo"),
                texto = j.optString("texto"),
                fuentes = (0 until fs.length()).map { k ->
                    val x = fs.getJSONObject(k)
                    Fuente(x.optString("clase").ifBlank { null }, x.optString("titulo"), if (x.has("seg")) x.optLong("seg") else null)
                },
                fecha = j.optLong("fecha"),
            )
        }
    } catch (e: Exception) {
        emptyList()
    }

    fun guardar(f: File, lista: List<Mensaje>) {
        val arr = JSONArray()
        lista.takeLast(80).forEach { m ->
            val fs = JSONArray()
            m.fuentes.forEach { x ->
                fs.put(JSONObject().put("clase", x.claseId ?: "").put("titulo", x.titulo).apply { x.seg?.let { put("seg", it) } })
            }
            arr.put(JSONObject().put("yo", m.deMi).put("texto", m.texto).put("fuentes", fs).put("fecha", m.fecha))
        }
        f.parentFile?.mkdirs()
        f.writeText(arr.toString())
    }
}

/** Hace la pregunta y regresa el mensaje de respuesta (con sus fuentes) */
fun responderPregunta(ia: IA, pregunta: String, materia: String?, fragmentos: List<Fragmento>, historial: List<Mensaje>): Mensaje {
    // Se busca con la pregunta y un poco de la anterior, por si es de seguimiento ("¿y qué más dijo?")
    val consulta = pregunta + " " + (historial.lastOrNull { it.deMi }?.texto ?: "").take(200)
    val fuentes = elegirFuentes(consulta, fragmentos)
    if (fuentes.isEmpty()) return Mensaje(false,
        "No encontré nada sobre eso en tus clases${if (materia != null) " de $materia" else ""}. Prueba con otras palabras (por ejemplo, el nombre del autor o del concepto).")
    val r = ia.chat(promptPregunta(pregunta, materia, fuentes, historial), 1500)
    val usadas = citas(r, fuentes.size).ifEmpty { (1..minOf(3, fuentes.size)).toList() }
    return Mensaje(false, r, usadas.map { n -> fuentes[n - 1].let { Fuente(it.claseId, it.titulo, it.seg) } })
}
