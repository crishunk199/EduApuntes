package com.crishunk.eduapuntes

import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.UUID

/* ============================================================================
 * Material compacto de una materia para mandarlo a la IA (exámenes, tarjetas, trabajos)
 * ========================================================================== */

private val SECCIONES_ESTUDIO = listOf("Resumen", "Ideas clave", SEC_CONCEPTOS, SEC_AUTORES, "Ejemplos")

/** Las secciones útiles para estudiar de cada clase, recortadas para no pasar de [maxPalabras] */
fun materialEstudio(clases: List<Clase>, lecturas: List<Lectura> = emptyList(), maxPalabras: Int = 5000): String {
    val bloques = clases.filter { it.tieneApuntes && !it.esDiario }.sortedBy { it.fecha }.map { c ->
        val md = c.apuntes.readText()
        val cuerpo = buildString {
            var dentro = false
            md.lines().forEach { l ->
                if (l.startsWith("## ")) dentro = SECCIONES_ESTUDIO.any { l.drop(3).trim().startsWith(it, ignoreCase = true) }
                if (dentro) appendLine(l)
            }
        }
        "### Clase: ${c.tituloVisible} (${c.fechaTexto})\n$cuerpo"
    } + lecturas.mapNotNull { l -> l.resumen()?.let { "### Lectura: ${l.nombre}\n$it" } }
    if (bloques.isEmpty()) throw IOException("Esta materia todavía no tiene clases con apuntes.")
    val total = bloques.sumOf { contarPalabras(it) }
    if (total <= maxPalabras) return bloques.joinToString("\n\n")
    // Se recorta cada bloque en proporción, para que todas las clases cuenten
    val porBloque = (maxPalabras / bloques.size).coerceAtLeast(120)
    return bloques.joinToString("\n\n") { b -> b.split(Regex("(?<=\\s)")).take(porBloque).joinToString("") }
}

fun contarPalabras(t: String) = t.split(Regex("\\s+")).count { it.isNotBlank() }

/** La IA a veces envuelve el JSON en ```json … ``` o agrega texto: se saca solo el objeto o la lista */
fun extraerJson(s: String): String {
    val limpio = s.replace("```json", "```").let { t ->
        val a = t.indexOf("```"); val b = t.lastIndexOf("```")
        if (a >= 0 && b > a) t.substring(a + 3, b) else t
    }
    val i = listOf(limpio.indexOf('{'), limpio.indexOf('[')).filter { it >= 0 }.minOrNull()
        ?: throw IOException("La IA no regresó datos en el formato esperado. Intenta de nuevo.")
    val cierre = if (limpio[i] == '{') '}' else ']'
    val j = limpio.lastIndexOf(cierre)
    if (j <= i) throw IOException("La IA regresó una respuesta incompleta. Intenta de nuevo.")
    return limpio.substring(i, j + 1)
}

/* ================================= Examen ================================= */

data class Pregunta(
    val abierta: Boolean,
    val enunciado: String,
    val opciones: List<String> = emptyList(),
    val correcta: Int = 0,
    /** Respuesta modelo (abiertas) */
    val respuesta: String = "",
    val explicacion: String = "",
)

data class Respondida(val pregunta: Pregunta, val tuRespuesta: String, val puntos: Double, val comentario: String) {
    val bien get() = puntos >= 0.6
}

data class ResultadoExamen(val fecha: Long, val detalles: List<Respondida>) {
    val calificacion: Double get() = if (detalles.isEmpty()) 0.0 else detalles.sumOf { it.puntos } * 10 / detalles.size
    val fechaTexto: String get() = SimpleDateFormat("d MMM yyyy, HH:mm", ES_MX).format(Date(fecha))
}

object Examenes {

    fun prompt(materia: String, material: String, n: Int, abiertas: Int, enfoque: String?) = """
Eres profesor universitario de pedagogía y vas a hacer un examen de la materia "$materia" basado SOLO en el material de abajo.
Haz exactamente $n preguntas: ${n - abiertas} de opción múltiple (4 opciones, una sola correcta, distractores creíbles) y $abiertas de respuesta abierta breve.
Varía la dificultad: recordar conceptos, comprender, comparar autores y aplicar a un caso del aula.
${if (!enfoque.isNullOrBlank()) "Enfócate sobre todo en estos temas que el estudiante falló antes:\n$enfoque\n" else ""}
Responde SOLO con JSON válido, sin texto antes ni después, con esta forma:
{"preguntas":[{"tipo":"opcion","pregunta":"…","opciones":["…","…","…","…"],"correcta":0,"explicacion":"por qué es la correcta"},{"tipo":"abierta","pregunta":"…","respuesta":"respuesta modelo breve","explicacion":"qué debe incluir"}]}
"correcta" es el índice (desde 0) de la opción correcta.

MATERIAL:
$material
""".trimIndent()

    fun parsear(json: String): List<Pregunta> {
        val raiz = extraerJson(json)
        val arr = if (raiz.trimStart().startsWith("[")) JSONArray(raiz) else JSONObject(raiz).getJSONArray("preguntas")
        return (0 until arr.length()).mapNotNull { i ->
            val j = arr.getJSONObject(i)
            val texto = j.optString("pregunta").trim()
            if (texto.isBlank()) return@mapNotNull null
            val ops = j.optJSONArray("opciones")
            if (j.optString("tipo") == "abierta" || ops == null || ops.length() < 2) {
                Pregunta(true, texto, respuesta = j.optString("respuesta"), explicacion = j.optString("explicacion"))
            } else {
                val lista = (0 until ops.length()).map { ops.getString(it).trim() }
                Pregunta(false, texto, lista, j.optInt("correcta", 0).coerceIn(0, lista.lastIndex), explicacion = j.optString("explicacion"))
            }
        }
    }

    fun promptCalificar(abiertas: List<Pair<Pregunta, String>>) = buildString {
        appendLine("Califica estas respuestas abiertas de un estudiante universitario de pedagogía. Para cada una da de 0 a 10 puntos comparándola con la respuesta modelo (acepta otras palabras si la idea es correcta) y un comentario breve y amable de qué le faltó.")
        appendLine("Responde SOLO con JSON válido: {\"calificaciones\":[{\"n\":1,\"puntos\":8,\"comentario\":\"…\"}]}")
        appendLine()
        abiertas.forEachIndexed { i, (p, r) ->
            appendLine("${i + 1}. PREGUNTA: ${p.enunciado}")
            appendLine("   RESPUESTA MODELO: ${p.respuesta}")
            appendLine("   RESPUESTA DEL ESTUDIANTE: ${r.ifBlank { "(en blanco)" }}")
        }
    }

    /** Puntos de 0 a 1 y comentario, en el mismo orden que las preguntas */
    fun parsearCalificaciones(json: String, n: Int): List<Pair<Double, String>> {
        val raiz = extraerJson(json)
        val arr = if (raiz.trimStart().startsWith("[")) JSONArray(raiz) else JSONObject(raiz).getJSONArray("calificaciones")
        val mapa = (0 until arr.length()).associate { i ->
            val j = arr.getJSONObject(i)
            j.optInt("n", i + 1) to ((j.optDouble("puntos", 0.0) / 10).coerceIn(0.0, 1.0) to j.optString("comentario"))
        }
        return (1..n).map { mapa[it] ?: (0.0 to "No se pudo calificar.") }
    }

    fun leer(f: File): List<ResultadoExamen> = try {
        val arr = JSONArray(f.readText())
        (0 until arr.length()).map { i ->
            val j = arr.getJSONObject(i)
            val ds = j.getJSONArray("detalles")
            ResultadoExamen(j.getLong("fecha"), (0 until ds.length()).map { k ->
                val d = ds.getJSONObject(k)
                val ops = d.optJSONArray("opciones") ?: JSONArray()
                Respondida(
                    Pregunta(d.optBoolean("abierta"), d.optString("pregunta"), (0 until ops.length()).map { ops.getString(it) },
                        d.optInt("correcta"), d.optString("respuesta"), d.optString("explicacion")),
                    d.optString("tu"), d.optDouble("puntos"), d.optString("comentario"),
                )
            })
        }
    } catch (e: Exception) {
        emptyList()
    }

    fun guardar(f: File, r: ResultadoExamen) {
        val todos = (leer(f) + r).takeLast(30)
        val arr = JSONArray()
        todos.forEach { x ->
            val ds = JSONArray()
            x.detalles.forEach { d ->
                ds.put(JSONObject().put("abierta", d.pregunta.abierta).put("pregunta", d.pregunta.enunciado)
                    .put("opciones", JSONArray(d.pregunta.opciones)).put("correcta", d.pregunta.correcta)
                    .put("respuesta", d.pregunta.respuesta).put("explicacion", d.pregunta.explicacion)
                    .put("tu", d.tuRespuesta).put("puntos", d.puntos).put("comentario", d.comentario))
            }
            arr.put(JSONObject().put("fecha", x.fecha).put("detalles", ds))
        }
        f.parentFile?.mkdirs()
        f.writeText(arr.toString())
    }

    /** Las preguntas falladas en los últimos exámenes, para enfocar el siguiente */
    fun errores(lista: List<ResultadoExamen>, max: Int = 10): List<Respondida> =
        lista.takeLast(5).flatMap { it.detalles }.filter { !it.bien }.takeLast(max)
}

/* ================================ Tarjetas ================================ */

data class Tarjeta(
    val id: String,
    val frente: String,
    val reverso: String,
    val origen: String,
    val dificultad: Double = 0.0,
    val estabilidad: Double = 0.0,
    /** Cuándo toca repasarla (ms) */
    val toca: Long = 0L,
    val repasos: Int = 0,
    val olvidos: Int = 0,
    val ultima: Long = 0L,
) {
    val nueva get() = repasos == 0
    val clave get() = sinAcentos(frente).replace(Regex("[^a-z0-9]"), "").take(60)
}

/**
 * FSRS-5 (Free Spaced Repetition Scheduler) con sus parámetros por defecto.
 * Calificación: 1 = Otra vez, 2 = Difícil, 3 = Bien, 4 = Fácil. Retención buscada: 90 %.
 */
object Fsrs {
    val W = doubleArrayOf(
        0.40255, 1.18385, 3.173, 15.69105, 7.1949, 0.5345, 1.4604, 0.0046, 1.54575, 0.1192,
        1.01925, 1.9395, 0.11, 0.29605, 2.2698, 0.2315, 2.9898, 0.51655, 0.6621,
    )
    private const val DECAY = -0.5
    private const val FACTOR = 19.0 / 81.0
    const val RETENCION = 0.9
    const val DIA = 24 * 60 * 60 * 1000L
    private const val MINUTO = 60 * 1000L

    fun recuerdo(dias: Double, s: Double) = Math.pow(1 + FACTOR * dias / s, DECAY)
    fun intervaloDias(s: Double): Int = Math.round(s / FACTOR * (Math.pow(RETENCION, 1 / DECAY) - 1)).toInt().coerceIn(1, 36500)
    private fun s0(g: Int) = W[g - 1].coerceAtLeast(0.1)
    private fun d0(g: Int) = (W[4] - Math.exp(W[5] * (g - 1)) + 1).coerceIn(1.0, 10.0)
    private fun siguienteD(d: Double, g: Int): Double {
        val dp = d + (-W[6] * (g - 3)) * (10 - d) / 9
        return (W[7] * d0(4) + (1 - W[7]) * dp).coerceIn(1.0, 10.0)
    }
    private fun sRecordada(d: Double, s: Double, r: Double, g: Int): Double {
        val dificil = if (g == 2) W[15] else 1.0
        val facil = if (g == 4) W[16] else 1.0
        return s * (Math.exp(W[8]) * (11 - d) * Math.pow(s, -W[9]) * (Math.exp(W[10] * (1 - r)) - 1) * dificil * facil + 1)
    }
    private fun sOlvidada(d: Double, s: Double, r: Double) =
        minOf(W[11] * Math.pow(d, -W[12]) * (Math.pow(s + 1, W[13]) - 1) * Math.exp(W[14] * (1 - r)), s)
    private fun sMismoDia(s: Double, g: Int) = s * Math.exp(W[17] * (g - 3 + W[18]))

    fun repasar(t: Tarjeta, g: Int, ahora: Long = System.currentTimeMillis()): Tarjeta {
        val (d, s) = if (t.nueva) d0(g) to s0(g) else {
            val dias = (ahora - t.ultima).toDouble() / DIA
            val s = when {
                dias < 1 -> sMismoDia(t.estabilidad, g)
                g == 1 -> sOlvidada(t.dificultad, t.estabilidad, recuerdo(dias, t.estabilidad))
                else -> sRecordada(t.dificultad, t.estabilidad, recuerdo(dias, t.estabilidad), g)
            }
            siguienteD(t.dificultad, g) to s.coerceAtLeast(0.1)
        }
        val toca = if (g == 1) ahora + 10 * MINUTO else ahora + intervaloDias(s) * DIA
        return t.copy(dificultad = d, estabilidad = s, toca = toca, repasos = t.repasos + 1,
            olvidos = t.olvidos + if (g == 1 && !t.nueva) 1 else 0, ultima = ahora)
    }

    /** "10 min", "3 d", "2 meses"… para mostrar en cada botón */
    fun cuando(t: Tarjeta, g: Int, ahora: Long = System.currentTimeMillis()): String {
        val ms = repasar(t, g, ahora).toca - ahora
        val dias = ms / DIA
        return when {
            ms < DIA -> "${ms / MINUTO} min"
            dias < 31 -> "$dias d"
            dias < 365 -> "${dias / 30} mes"
            else -> "%.1f años".format(dias / 365.0)
        }
    }
}

object Mazo {
    fun leer(f: File): List<Tarjeta> = try {
        val arr = JSONArray(f.readText())
        (0 until arr.length()).map { i ->
            val j = arr.getJSONObject(i)
            Tarjeta(j.getString("id"), j.getString("frente"), j.getString("reverso"), j.optString("origen"),
                j.optDouble("d"), j.optDouble("s"), j.optLong("toca"), j.optInt("repasos"), j.optInt("olvidos"), j.optLong("ultima"))
        }
    } catch (e: Exception) {
        emptyList()
    }

    fun guardar(f: File, lista: List<Tarjeta>) {
        val arr = JSONArray()
        lista.forEach { t ->
            arr.put(JSONObject().put("id", t.id).put("frente", t.frente).put("reverso", t.reverso).put("origen", t.origen)
                .put("d", t.dificultad).put("s", t.estabilidad).put("toca", t.toca).put("repasos", t.repasos)
                .put("olvidos", t.olvidos).put("ultima", t.ultima))
        }
        f.parentFile?.mkdirs()
        f.writeText(arr.toString())
    }

    /** Agrega las tarjetas que no existan todavía (por su frente). Regresa la lista nueva y cuántas se agregaron. */
    fun agregar(actuales: List<Tarjeta>, nuevas: List<Pair<String, String>>, origen: String): Pair<List<Tarjeta>, Int> {
        val claves = actuales.map { it.clave }.toMutableSet()
        val extra = nuevas.filter { it.first.isNotBlank() && it.second.isNotBlank() }.mapNotNull { (f, r) ->
            val t = Tarjeta(UUID.randomUUID().toString().take(10), f.trim(), r.trim(), origen)
            if (claves.add(t.clave)) t else null
        }
        return (actuales + extra) to extra.size
    }

    /** Lo que toca hoy: primero las de repaso vencidas, luego hasta [nuevasMax] nuevas */
    fun pendientes(lista: List<Tarjeta>, ahora: Long = System.currentTimeMillis(), nuevasMax: Int = 20): List<Tarjeta> =
        lista.filter { !it.nueva && it.toca <= ahora }.sortedBy { it.toca } + lista.filter { it.nueva }.take(nuevasMax)

    fun promptIA(materia: String, material: String, n: Int) = """
Crea $n tarjetas de repaso (flashcards) para estudiar la materia universitaria "$materia" con base SOLO en este material.
Cada tarjeta: en el frente una pregunta corta y concreta; en el reverso la respuesta en 1 a 3 oraciones. Cubre conceptos, autores y sus aportes, diferencias entre teorías y ejemplos de aplicación en el aula. No repitas tarjetas.
Responde SOLO con JSON válido: {"tarjetas":[{"frente":"…","reverso":"…"}]}

MATERIAL:
$material
""".trimIndent()

    fun parsearIA(json: String): List<Pair<String, String>> {
        val raiz = extraerJson(json)
        val arr = if (raiz.trimStart().startsWith("[")) JSONArray(raiz) else JSONObject(raiz).getJSONArray("tarjetas")
        return (0 until arr.length()).map { arr.getJSONObject(it).let { j -> j.optString("frente") to j.optString("reverso") } }
    }

    /** Texto separado por tabuladores que AnkiDroid y Anki importan directo */
    fun aAnki(lista: List<Tarjeta>): String = buildString {
        appendLine("#separator:tab")
        appendLine("#html:false")
        lista.forEach { appendLine(it.frente.replace('\t', ' ').replace('\n', ' ') + "\t" + it.reverso.replace('\t', ' ').replace('\n', ' ')) }
    }
}

/* ============================ Trabajos de la UPN ============================ */

enum class TipoTrabajo(val nombre: String, val descripcion: String, val estructura: String) {
    PLANEACION("Planeación didáctica", "Secuencia para una clase o proyecto en primaria o preescolar",
        """## Datos generales
(nivel, grado, campo formativo o asignatura, duración; si no se indicó, propón algo razonable y márcalo con [ajustar])
## Propósito / aprendizaje esperado
## Contenidos
## Secuencia didáctica
### Inicio
### Desarrollo
### Cierre
## Recursos y materiales
## Evaluación
(criterios, instrumentos como rúbrica o lista de cotejo y evidencias)
## Adecuaciones para la diversidad del grupo
## Fundamentación teórica
(relaciona la planeación con los autores vistos en clase)"""),
    ENSAYO("Ensayo académico", "Texto argumentativo con introducción, desarrollo y conclusión",
        """## Introducción
(contexto, tesis y de qué tratará el ensayo)
## Desarrollo
(3 o 4 apartados con subtítulos "### …", cada uno con un argumento apoyado en los autores vistos en clase, citados en APA 7 dentro del texto)
## Conclusión
## Referencias
(APA 7, solo de los autores que aparecen en el material)"""),
    REPORTE("Reporte de lectura", "Resumen, análisis y postura sobre una lectura o tema",
        """## Ficha bibliográfica
## Idea central del texto
## Resumen
## Conceptos principales
## Análisis y relación con lo visto en clase
## Postura personal
(en primera persona, con espacio marcado [completa con tu opinión] donde el estudiante deba poner la suya)
## Preguntas que me deja la lectura"""),
    CUADRO("Cuadro comparativo", "Tabla que compara autores, teorías o enfoques",
        """## Cuadro comparativo
(tabla en Markdown con columnas: Criterio | y una columna por autor o teoría; criterios como: concepción de aprendizaje, papel del docente, papel del alumno, evaluación, aportes al aula)
## Semejanzas
## Diferencias
## Conclusión"""),
}

data class Trabajo(val archivo: File) {
    val titulo: String get() = archivo.useLines { ls -> ls.firstOrNull()?.removePrefix("# ")?.trim() } ?: archivo.nameWithoutExtension
    val fecha: Long get() = archivo.lastModified()
}

object Trabajos {
    fun prompt(tipo: TipoTrabajo, materia: String, tema: String, indicaciones: String, material: String, referencias: List<String>) = """
Eres asesor académico de la Licenciatura en Pedagogía de la UPN. Ayuda a un estudiante con un BORRADOR de ${tipo.nombre.lowercase(Locale.ROOT)} para la materia "$materia"${if (tema.isNotBlank()) " sobre \"$tema\"" else ""}.
Escríbelo en Markdown y en español, con exactamente esta estructura:
${tipo.estructura}

Reglas:
- Basa el contenido en el material de sus clases que va abajo; usa los autores y conceptos que se vieron.
- No inventes citas textuales, páginas ni referencias: usa solo las referencias de la lista (si hay) y marca con [verificar] cualquier dato dudoso.
- Es un borrador para que el estudiante lo revise y lo escriba con su propia voz; lenguaje claro y académico.
${if (indicaciones.isNotBlank()) "- Indicaciones del profesor o del estudiante: $indicaciones" else ""}
${if (referencias.isNotEmpty()) "\nREFERENCIAS DISPONIBLES (APA 7):\n" + referencias.joinToString("\n") { "- $it" } else ""}

MATERIAL DE CLASE:
$material
""".trimIndent()

    fun lista(dir: File): List<Trabajo> =
        (dir.listFiles() ?: emptyArray()).filter { it.extension == "md" }.map { Trabajo(it) }.sortedByDescending { it.fecha }

    fun guardar(dir: File, tipo: TipoTrabajo, tema: String, md: String): File {
        dir.mkdirs()
        val nombre = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date())
        val titulo = "# ${tipo.nombre}" + if (tema.isNotBlank()) ": $tema" else ""
        val cuerpo = md.trim().lines().dropWhile { it.startsWith("# ") || it.isBlank() }.joinToString("\n")
        return File(dir, "$nombre.md").apply { writeText("$titulo\n\n_Borrador generado con IA a partir de tus clases. Revísalo, verifica las referencias y escríbelo con tu propia voz._\n\n$cuerpo\n") }
    }
}
