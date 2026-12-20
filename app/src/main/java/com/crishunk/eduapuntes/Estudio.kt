package com.crishunk.eduapuntes

import android.content.Context
import android.content.Intent
import android.provider.CalendarContract
import java.text.Normalizer
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Locale

/* =====================  Leer secciones de los apuntes  ===================== */

/** Viñetas que hay debajo de "## <nombre>" hasta el siguiente "## " */
fun seccion(md: String, nombre: String): List<String> {
    val out = mutableListOf<String>()
    var dentro = false
    for (raw in md.lines()) {
        val l = raw.trim()
        if (l.startsWith("## ")) { dentro = l.drop(3).trim().startsWith(nombre, ignoreCase = true); continue }
        if (dentro && (l.startsWith("- ") || l.startsWith("* "))) {
            val t = l.drop(2).trim()
            if (t.isNotBlank() && !t.startsWith("No se mencion", ignoreCase = true)) out += t
        }
    }
    return out
}

fun sinAcentos(s: String): String =
    Normalizer.normalize(s, Normalizer.Form.NFD).replace(Regex("\\p{Mn}+"), "").lowercase(Locale.ROOT)

private fun sinMarcas(s: String) = s.replace("**", "").replace("*", "").trim()

/* ================================ Glosario ================================ */

data class Concepto(val nombre: String, val definiciones: List<Pair<String, Clase>>)

fun glosario(clases: List<Clase>): List<Concepto> {
    val mapa = linkedMapOf<String, MutableList<Pair<String, String>>>() // clave → (nombre, definición)
    val duenos = mutableMapOf<String, MutableList<Clase>>()
    clases.filter { it.tieneApuntes }.sortedBy { it.fecha }.forEach { c ->
        seccion(c.apuntes.readText(), SEC_CONCEPTOS).forEach { linea ->
            val i = linea.indexOf(':')
            if (i <= 0) return@forEach
            val nombre = sinMarcas(linea.substring(0, i))
            val def = sinMarcas(linea.substring(i + 1))
            if (nombre.isBlank() || def.isBlank() || nombre.length > 80) return@forEach
            val k = sinAcentos(nombre)
            mapa.getOrPut(k) { mutableListOf() } += nombre to def
            duenos.getOrPut(k) { mutableListOf() } += c
        }
    }
    return mapa.map { (k, lista) ->
        Concepto(lista.first().first, lista.mapIndexed { i, p -> p.second to duenos[k]!![i] })
    }.sortedBy { sinAcentos(it.nombre) }
}

/* ============================ Referencias APA ============================ */

data class Referencia(val texto: String, val clases: List<Clase>)

fun referencias(clases: List<Clase>): List<Referencia> {
    val mapa = linkedMapOf<String, Pair<String, MutableList<Clase>>>()
    clases.filter { it.tieneApuntes && !it.esDiario }.forEach { c ->
        seccion(c.apuntes.readText(), SEC_REFERENCIAS).forEach { r ->
            val k = sinAcentos(r).replace(Regex("[^a-z0-9]"), "").take(60)
            mapa.getOrPut(k) { r to mutableListOf() }.second += c
        }
    }
    return mapa.values.map { Referencia(it.first, it.second.distinctBy { c -> c.id }) }
        .sortedBy { sinAcentos(it.texto) }
}

/* ================================= Tareas ================================= */

data class Tarea(val texto: String, val fecha: String?, val clase: Clase) {
    val clave get() = clase.id + "|" + sinAcentos(texto).take(60)
    val fechaLegible: String?
        get() = fecha?.let {
            runCatching {
                SimpleDateFormat("EEE d MMM", ES_MX).format(SimpleDateFormat("yyyy-MM-dd", Locale.US).parse(it)!!)
            }.getOrNull()
        }
}

private val RE_FECHA = Regex("^\\[(\\d{4}-\\d{2}-\\d{2})]\\s*")

fun tareasDe(c: Clase): List<Tarea> =
    if (!c.tieneApuntes) emptyList()
    else seccion(c.apuntes.readText(), SEC_TAREAS).map { linea ->
        val m = RE_FECHA.find(linea)
        Tarea(sinMarcas(if (m != null) linea.substring(m.range.last + 1) else linea), m?.groupValues?.get(1), c)
    }

/** Tareas con fecha de hoy en adelante, no marcadas como hechas */
fun proximasEntregas(clases: List<Clase>, hechas: Set<String>): List<Tarea> {
    val hoy = SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Calendar.getInstance().time)
    return clases.flatMap { tareasDe(it) }
        .filter { it.fecha != null && it.fecha >= hoy && it.clave !in hechas }
        .sortedBy { it.fecha }
}

fun agregarAlCalendario(ctx: Context, t: Tarea) {
    val i = Intent(Intent.ACTION_INSERT)
        .setData(CalendarContract.Events.CONTENT_URI)
        .putExtra(CalendarContract.Events.TITLE, "${t.clase.materia}: ${t.texto.take(80)}")
        .putExtra(CalendarContract.Events.DESCRIPTION, "${t.texto}\n\nDe la clase: ${t.clase.tituloVisible} (EduApuntes)")
    t.fecha?.let { f ->
        runCatching { SimpleDateFormat("yyyy-MM-dd", Locale.US).parse(f)!! }.getOrNull()?.let { d ->
            val cal = Calendar.getInstance().apply { time = d; set(Calendar.HOUR_OF_DAY, 8) }
            i.putExtra(CalendarContract.EXTRA_EVENT_ALL_DAY, true)
            i.putExtra(CalendarContract.EXTRA_EVENT_BEGIN_TIME, cal.timeInMillis)
            i.putExtra(CalendarContract.EXTRA_EVENT_END_TIME, cal.timeInMillis + 60 * 60 * 1000)
        }
    }
    try {
        ctx.startActivity(i)
    } catch (e: Exception) {
        compartir(ctx, "Tarea", "${t.clase.materia}: ${t.texto}" + (t.fecha?.let { " — para el $it" } ?: ""))
    }
}

/* ================================ Búsqueda ================================ */

data class Resultado(val clase: Clase, val fuente: String, val fragmento: String, val seg: Long?)

fun buscar(clases: List<Clase>, consulta: String, limite: Int = 60): List<Resultado> {
    val q = sinAcentos(consulta.trim())
    if (q.length < 3) return emptyList()
    val out = mutableListOf<Resultado>()

    fun fragmento(texto: String, idx: Int): String {
        val a = (idx - 80).coerceAtLeast(0)
        val b = (idx + q.length + 120).coerceAtMost(texto.length)
        return (if (a > 0) "…" else "") + texto.substring(a, b).replace('\n', ' ').trim() + (if (b < texto.length) "…" else "")
    }

    for (c in clases) {
        if (c.tieneApuntes) {
            val t = c.apuntes.readText()
            val i = sinAcentos(t).indexOf(q)
            if (i >= 0) out += Resultado(c, "Apuntes", fragmento(t, i), null)
        }
        val segs = Segmentos.leer(c)
        val hit = segs.firstOrNull { sinAcentos(it.texto).contains(q) }
        if (hit != null) out += Resultado(c, "Audio", hit.texto, hit.inicio.toLong())
        else if (c.transcripcion.exists()) {
            val t = c.transcripcion.readText()
            val i = sinAcentos(t).indexOf(q)
            if (i >= 0) out += Resultado(c, "Transcripción", fragmento(t, i), null)
        } else if (c.envivo.exists()) {
            val t = c.envivo.readText()
            val i = sinAcentos(t).indexOf(q)
            if (i >= 0) out += Resultado(c, "En clase", fragmento(t, i), null)
        }
        Notas.leer(c).takeIf { it.isNotBlank() }?.let { t ->
            val i = sinAcentos(t).indexOf(q)
            if (i >= 0) out += Resultado(c, "Mis notas", fragmento(t, i), null)
        }
        if (out.size >= limite) break
    }
    return out
}

/* ============================= Guía de estudio ============================= */

class Guias(private val groq: IA) {

    fun generar(m: Materia, clases: List<Clase>, progreso: (String) -> Unit): String {
        val conApuntes = clases.filter { it.tieneApuntes && !it.esDiario }.sortedBy { it.fecha }
        if (conApuntes.isEmpty()) throw java.io.IOException("Esta materia todavía no tiene clases con apuntes.")

        // Quitar preguntas de repaso y referencias para ahorrar texto
        var material = conApuntes.joinToString("\n\n---\n\n") { c ->
            c.apuntes.readText().lines()
                .takeWhile { !it.startsWith("## Preguntas de repaso") && !it.startsWith("## $SEC_REFERENCIAS") }
                .joinToString("\n")
        }
        var ronda = 1
        while (palabras(material) > 6000) {
            val bloques = material.split(Regex("\\s+")).chunked(4500).map { it.joinToString(" ") }
            material = bloques.mapIndexed { i, b ->
                progreso("Resumiendo bloque ${i + 1} de ${bloques.size}" + if (ronda > 1) " (ronda $ronda)…" else "…")
                groq.chat("Condensa estos apuntes de la materia \"${m.nombre}\" en notas de estudio en viñetas, sin perder conceptos, autores ni definiciones:\n\n$b", 2500)
            }.joinToString("\n\n")
            ronda++
        }
        progreso("Escribiendo la guía de estudio…")
        val cuerpo = groq.chat(
            """
Eres un profesor universitario de pedagogía. Con los apuntes de ${conApuntes.size} clases de la materia "${m.nombre}", escribe una GUÍA DE ESTUDIO para el examen, en Markdown y en español, con exactamente estas secciones:

## Panorama del curso
(un párrafo que conecte los temas)
## Temas principales
(cada tema como "### Tema" con una explicación breve en viñetas)
## Conceptos clave
(- **Concepto**: definición)
## Autores y sus aportes
## Posibles preguntas de examen
(10 preguntas, cada una seguida de una respuesta breve)
## Plan de repaso de 5 días

Usa solo lo que está en los apuntes. No inventes autores ni datos.

APUNTES:
$material
""".trimIndent(), 6000
        )
        return "# Guía de estudio: ${m.nombre}\n" +
                (if (m.semestre.isNotBlank()) "_${m.semestre} · ${conApuntes.size} clases_\n\n" else "_${conApuntes.size} clases_\n\n") +
                cuerpo
    }

    private fun palabras(t: String) = t.split(Regex("\\s+")).count { it.isNotBlank() }
}
