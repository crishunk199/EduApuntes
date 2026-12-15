package com.crishunk.eduapuntes

import java.io.IOException
import java.text.SimpleDateFormat
import java.util.Date

/* ============================================================================
 * Reportes con mi estilo de redacción
 *  - La IA escribe el reporte a partir de los apuntes de la clase o del diario.
 *  - Revisor sin internet: comprueba las reglas de párrafo (palabras, oraciones,
 *    largo de cada oración, frases que suenan a IA). No depende de la IA:
 *    así sé si el texto de verdad cumple, en lugar de confiar en que lo hizo.
 * ========================================================================== */

/** Mis reglas para escribir párrafos legibles */
const val REGLAS_PARRAFO = """REGLAS DE REDACCIÓN (obligatorias en cada párrafo):
- Empieza con una frase temática que diga la idea del párrafo.
- Entre 100 y 150 palabras y entre 4 y 5 oraciones por párrafo.
- Cada oración de máximo 25 palabras, en orden sujeto–verbo–complemento.
- Usa comas solo en pareja alrededor de marcadores: ", además,", ", sin embargo,", ", por consiguiente,", ", es decir,", ", por ejemplo,". Evita las comas sueltas: mejor divide en dos oraciones.
- Atribuye las ideas a su autor de forma explícita: "Bourdieu señala que…", "Freire plantea que…".
- Tono académico y argumentativo, en primera persona cuando reflexiono, sin ser coloquial.
- No cierres con "en conclusión", "en resumen" ni "para finalizar".
- Prohibido sonar a IA: no uses "cabe destacar", "es importante señalar", "cabe mencionar", "juega un papel crucial", "en el vasto", "sin lugar a dudas", "en la actualidad", "fascinante", "sumergirse", "un sinfín"."""

/** Frases que delatan un texto hecho por IA o que rompen mis reglas */
val FRASES_PROHIBIDAS = listOf(
    "en conclusión", "en resumen", "para finalizar", "cabe destacar", "es importante señalar", "cabe mencionar",
    "juega un papel crucial", "juega un papel fundamental", "en el vasto", "sin lugar a dudas", "fascinante",
    "sumergirse", "un sinfín", "en la actualidad", "en definitiva", "a lo largo de la historia",
)

data class Observacion(val parrafo: Int, val texto: String)

data class Revision(val parrafos: Int, val cumplen: Int, val observaciones: List<Observacion>) {
    val todoBien get() = observaciones.isEmpty()
}

object Redaccion {

    private fun palabras(t: String) = t.split(Regex("\\s+")).count { it.any(Char::isLetterOrDigit) }

    /** Parte en oraciones por punto, signo de interrogación o exclamación (sin cortar abreviaturas comunes) */
    fun oraciones(p: String): List<String> {
        val protegido = p.replace(Regex("\\b(p|pp|ed|eds|vol|núm|cap|etc|Sr|Dr|Dra|Lic|Mtro|Mtra)\\."), "$1§")
        return protegido.split(Regex("(?<=[.!?…])\\s+(?=[¿¡\"«(A-ZÁÉÍÓÚÑ0-9])"))
            .map { it.replace("§", ".").trim() }.filter { palabras(it) > 0 }
    }

    /**
     * Revisa los párrafos de prosa del documento (salta títulos, listas y referencias).
     * Regresa qué párrafos no cumplen y por qué.
     */
    fun revisar(md: String): Revision {
        val obs = mutableListOf<Observacion>()
        var enReferencias = false
        val parrafos = mutableListOf<String>()
        for (bloque in md.split(Regex("\\n\\s*\\n"))) {
            val b = bloque.trim()
            if (b.startsWith("#")) {
                enReferencias = sinAcentos(b).contains("referencias")
                // un título seguido de texto en el mismo bloque
                val resto = b.lines().drop(1).joinToString(" ").trim()
                if (resto.isNotBlank() && !enReferencias && !resto.startsWith("-")) parrafos += resto
                continue
            }
            if (enReferencias || b.isBlank() || b.startsWith("-") || b.startsWith("*") || b.startsWith(">") || b.startsWith("_")) continue
            parrafos += b.replace(Regex("\\s*\\n\\s*"), " ")
        }
        var cumplen = 0
        parrafos.forEachIndexed { i, p ->
            val n = i + 1
            val antes = obs.size
            val w = palabras(p)
            val ors = oraciones(p)
            if (w < 100) obs += Observacion(n, "Tiene $w palabras (mínimo 100).")
            if (w > 150) obs += Observacion(n, "Tiene $w palabras (máximo 150).")
            if (ors.size !in 4..5) obs += Observacion(n, "Tiene ${ors.size} oraciones (deben ser 4 o 5).")
            ors.forEachIndexed { k, o ->
                val wo = palabras(o)
                if (wo > 25) obs += Observacion(n, "La oración ${k + 1} tiene $wo palabras (máximo 25): «${o.take(70)}…»")
            }
            val bajo = sinAcentos(p)
            FRASES_PROHIBIDAS.filter { sinAcentos(it) in bajo }.forEach { obs += Observacion(n, "Usa «$it».") }
            if (obs.size == antes) cumplen++
        }
        return Revision(parrafos.size, cumplen, obs)
    }

    /** Texto de las observaciones para pedirle a la IA que corrija */
    fun comoInstrucciones(r: Revision) = r.observaciones.joinToString("\n") { "- Párrafo ${it.parrafo}: ${it.texto}" }
}

/** Escribe el reporte de una clase o el análisis de un diario de campo con mi estilo */
class Reportes(private val ia: IA, private val prefs: Prefs) {

    fun escribir(c: Clase, enfoque: String, progreso: (String) -> Unit): String {
        val base = when {
            c.tieneApuntes -> c.apuntes.readText()
            c.transcripcion.exists() -> c.transcripcion.readText().take(40_000)
            else -> throw IOException("Primero organiza la clase con IA para tener de dónde escribir.")
        }
        val tipo = if (c.esDiario) "un ANÁLISIS REFLEXIVO DE MI PRÁCTICA a partir de mi diario de campo"
            else "un REPORTE DE CLASE (lo que se vio, cómo lo entiendo y qué relación tiene con mi formación)"
        val secciones = if (c.esDiario) """
## Introducción
(contexto de la práctica: escuela, grupo, fecha y propósito)
## Descripción de la situación observada
## Análisis
(interpreta lo observado con autores de pedagogía, citándolos con su apellido y año)
## Reflexión personal
(primera persona, crítica, ligada a mi contexto: la Huasteca hidalguense y la comunidad de la escuela)
## Propuestas de intervención
## Referencias
(APA 7, solo de los autores citados; si no estás seguro de un dato, no lo inventes)
""" else """
## Introducción
## Desarrollo
(las ideas principales de la clase, atribuidas a sus autores)
## Reflexión crítica
(primera persona: qué pienso, con qué no estoy de acuerdo y cómo se ve esto en mi contexto, Huejutla y la Huasteca)
## Referencias
(APA 7, solo de los autores mencionados; si no estás seguro de un dato, no lo inventes)
"""
        val practicas = prefs.practicas.takeIf { c.esDiario && it.isNotBlank() }
        val prompt = """
Soy estudiante de ${prefs.miCarrera.ifBlank { "la Licenciatura en Pedagogía" }}${prefs.miEscuela.takeIf { it.isNotBlank() }?.let { " en $it" } ?: ""}. Escribe $tipo para la materia "${c.materia}"${if (c.titulo.isNotBlank()) ", tema \"${c.titulo}\"" else ""}, en español de México, como si lo hubiera escrito yo. Usa Markdown con exactamente estas secciones (sin título principal):
$secciones
${if (prefs.miEstilo) REGLAS_PARRAFO else "Escribe párrafos claros, en tono académico."}
${practicas?.let { "\nDatos de mis prácticas: $it\n" } ?: ""}${if (enfoque.isNotBlank()) "\nIndicación del profesor o enfoque que quiero: $enfoque\n" else ""}
Usa solo lo que está en el material; no inventes datos, nombres de niños ni citas textuales. Responde solo con el documento.

MATERIAL (${if (c.esDiario) "mi diario de campo" else "mis apuntes de la clase"} del ${c.fechaIso}):
$base
""".trimIndent()

        progreso("Escribiendo el reporte con tu estilo…")
        var texto = ia.chat(prompt, 6000).trim()

        // Una vuelta de corrección: el revisor local dice qué párrafos no cumplen y la IA solo arregla eso
        if (prefs.miEstilo) {
            val r = Redaccion.revisar(texto)
            if (r.observaciones.size >= 2) {
                progreso("Corrigiendo ${r.parrafos - r.cumplen} párrafos que no cumplen tus reglas…")
                val corregido = runCatching {
                    ia.chat("""
Corrige este texto para que cumpla las reglas. Cambia solo lo necesario, conserva las secciones, el contenido y la voz.
$REGLAS_PARRAFO

PROBLEMAS DETECTADOS:
${Redaccion.comoInstrucciones(r)}

TEXTO:
$texto
""".trimIndent(), 6000).trim()
                }.getOrNull()
                if (corregido != null && corregido.length > texto.length / 2 &&
                    Redaccion.revisar(corregido).observaciones.size < r.observaciones.size) texto = corregido
            }
        }
        val titulo = c.titulo.ifBlank { if (c.esDiario) "Análisis de mi práctica" else "Reporte de clase" }
        return "# $titulo\n\n$texto\n"
    }
}

/** Portada del trabajo con mis datos y el asesor de la materia */
fun portadaDe(prefs: Prefs, m: Materia?, c: Clase, titulo: String): Portada {
    val fecha = SimpleDateFormat("d 'de' MMMM 'de' yyyy", ES_MX).format(Date())
    return Portada(
        escuela = prefs.miEscuela.ifBlank { "Universidad Pedagógica Nacional" },
        carrera = prefs.miCarrera.ifBlank { "Licenciatura en Pedagogía" },
        grupo = prefs.miGrupo,
        materia = c.materia,
        titulo = titulo,
        presenta = prefs.miNombre,
        asesor = m?.asesor.orEmpty(),
        lugarFecha = listOf(prefs.miLugar, fecha).filter { it.isNotBlank() }.joinToString(", a "),
    )
}
