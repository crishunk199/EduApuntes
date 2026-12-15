package com.crishunk.eduapuntes

/* Nombres de sección: Estudio.kt los usa para armar el glosario, la bibliografía y las tareas */
const val SEC_CONCEPTOS = "Conceptos y definiciones"
const val SEC_TAREAS = "Tareas, fechas e indicaciones"
const val SEC_REFERENCIAS = "Referencias sugeridas (APA 7)"
const val SEC_DUDAS = "Dudas para preguntar"
const val SEC_AUTORES = "Autores y teorías mencionados"

private fun seccionesClase(conDudas: Boolean, conAnterior: Boolean) = """
## Resumen
(un párrafo de 4 a 6 oraciones)
## Ideas clave
## $SEC_CONCEPTOS
(cada línea con el formato: - **Concepto**: definición breve)
## $SEC_AUTORES
(autor, teoría y qué se dijo de él en clase)
## Ejemplos dados en clase
""" + (if (conAnterior) "## Relación con la clase anterior\n(cómo continúa o cambia lo visto antes; solo si se nota en el material)\n" else "") + """
## $SEC_TAREAS
(cada línea: - [AAAA-MM-DD] descripción, si se puede saber la fecha; si no, - descripción)
""" + (if (conDudas) "## $SEC_DUDAS\n(las dudas que marcó el estudiante, redactadas como preguntas claras para el profesor)\n" else "") + """
## Preguntas de repaso
(5 preguntas)
## $SEC_REFERENCIAS
(solo de los autores mencionados; formato APA 7: - Apellido, I. (año). *Título de la obra*. Editorial. Usa la obra más conocida relacionada con lo que se dijo. Si no estás seguro de un dato, no lo inventes.)
"""

private val SECCIONES_DIARIO = """
## Datos generales
(escuela, grado y grupo, fecha y actividad, si se mencionan)
## Descripción de lo observado
(qué pasó, en orden, de forma objetiva)
## Análisis
(qué significa lo observado; relaciónalo con conceptos o autores de pedagogía solo si el estudiante los menciona o si la relación es muy clara)
## Reflexión personal
(en primera persona, lo que el estudiante sintió, aprendió o le preocupó)
## Propuestas de mejora
## Pendientes para la siguiente visita
"""

private const val REGLAS = """Usa viñetas con "- ". Si una sección no tiene información, escribe "No se mencionó". No inventes datos que no estén en el material. El material viene de una transcripción automática y puede tener errores de reconocimiento de voz, palabras sin acentos y sin puntuación: corrígelos por el contexto. Si aparecen etiquetas como [Hablante A], el que más habla suele ser el profesor y los demás son alumnos: usa esa diferencia (por ejemplo, para distinguir explicaciones del profesor de preguntas o participaciones del grupo) sin inventar nombres. Responde solo con el documento, sin comentarios extra."""

/** Reorganiza la transcripción de una clase en apuntes, por partes si es muy larga. */
class Organizer(private val groq: IA, private val practicas: String = "") {

    private val palabrasPorParte = 1500
    private val maxPalabrasFinal = 4000

    /** [anterior]: resumen de la clase anterior de la misma materia, para dar continuidad */
    fun organizar(clase: Clase, transcripcion: String, marcas: String, anterior: String = "", progreso: (String) -> Unit): String {
        var material = transcripcion
        var ronda = 1
        while (contar(material) > maxPalabrasFinal) {
            val partes = partir(material)
            material = partes.mapIndexed { i, p ->
                progreso("Leyendo parte ${i + 1} de ${partes.size}" + if (ronda > 1) " (ronda $ronda)…" else "…")
                groq.chat(promptNotas(clase, p, i + 1, partes.size), 1500)
            }.joinToString("\n\n")
            ronda++
        }
        progreso(if (clase.esDiario) "Escribiendo el diario de campo…" else "Escribiendo los apuntes…")
        val prompt = if (clase.esDiario) promptDiario(clase, material) else promptClase(clase, material, marcas, anterior)
        return encabezado(clase) + groq.chat(prompt)
    }

    private fun encabezado(c: Clase) = buildString {
        appendLine("# ${c.tituloVisible}")
        appendLine("**Materia:** ${c.materia} · **Fecha:** ${c.fechaTexto}")
        appendLine()
    }

    private fun contar(t: String) = t.split(Regex("\\s+")).count { it.isNotBlank() }

    private fun partir(t: String) =
        t.split(Regex("\\s+")).filter { it.isNotBlank() }.chunked(palabrasPorParte).map { it.joinToString(" ") }

    private fun promptNotas(c: Clase, parte: String, i: Int, n: Int) = """
Eres un asistente que toma apuntes de clases universitarias de pedagogía. Abajo está la parte $i de $n de la transcripción automática de una ${if (c.esDiario) "reflexión de prácticas" else "clase"} de "${c.materia}". Puede tener errores de reconocimiento de voz: corrígelos por el contexto.

Extrae en viñetas breves y en español: ideas principales, conceptos con su definición, autores o teorías mencionados, ejemplos importantes y tareas, fechas o indicaciones. No inventes nada que no esté en el texto.

TRANSCRIPCIÓN:
$parte
""".trimIndent()

    private fun promptClase(c: Clase, material: String, marcas: String, anterior: String) = """
Con base en el siguiente material de una clase universitaria de "${c.materia}"${if (c.titulo.isNotBlank()) " sobre \"${c.titulo}\"" else ""} (fecha de la clase: ${c.fechaIso}), escribe apuntes bien organizados en Markdown y en español, con exactamente estas secciones:
${seccionesClase(marcas.contains("DUDA"), anterior.isNotBlank())}
$REGLAS
Para las fechas de tareas, calcula la fecha real a partir de la fecha de la clase (por ejemplo, "para el viernes").
${if (anterior.isNotBlank()) "\nResumen de la clase anterior de esta materia (solo como contexto, no lo repitas):\n$anterior\n" else ""}${if (marcas.isNotBlank()) "\nEl estudiante marcó estos momentos durante la clase; dales más peso en los apuntes:\n$marcas\n" else ""}
MATERIAL:
$material
""".trimIndent()

    private fun promptDiario(c: Clase, material: String) = """
Eres asesor de prácticas profesionales de la Licenciatura en Pedagogía (UPN). Un estudiante grabó de voz su reflexión al salir de sus prácticas (fecha: ${c.fechaIso}). Con ese material redacta su DIARIO DE CAMPO en Markdown y en español, con exactamente estas secciones:
$SECCIONES_DIARIO
$REGLAS
${if (practicas.isNotBlank()) "Datos de las prácticas del estudiante (úsalos en «Datos generales» si el material no dice otra cosa): $practicas\n" else ""}Respeta la voz del estudiante (primera persona) en la reflexión. No juzgues a los niños ni a la docente; describe conductas observables.

MATERIAL:
$material
""".trimIndent()
}
