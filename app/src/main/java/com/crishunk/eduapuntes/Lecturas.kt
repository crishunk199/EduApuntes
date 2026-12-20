package com.crishunk.eduapuntes

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import com.tom_roush.pdfbox.android.PDFBoxResourceLoader
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.text.PDFTextStripper
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.util.UUID

/* ============================================================================
 * Lecturas en PDF por materia (antologías, artículos). El texto se saca en la tablet,
 * sin internet; la IA hace el resumen y lo relaciona con lo visto en clase.
 *   materias/<id>/lecturas/<lectura>/meta.json, texto.txt, resumen.md
 * ========================================================================== */

data class Lectura(val dir: File, val nombre: String, val paginas: Int, val fecha: Long) {
    val id: String get() = dir.name
    private val fTexto get() = File(dir, "texto.txt")
    private val fResumen get() = File(dir, "resumen.md")
    fun texto(): String = if (fTexto.exists()) fTexto.readText() else ""
    fun resumen(): String? = fResumen.takeIf { it.exists() && it.length() > 0 }?.readText()
    fun guardarResumen(md: String) = fResumen.writeText(md)
    val palabras: Int get() = contarPalabras(texto())
}

object Lecturas {

    fun dir(base: File) = File(base, "lecturas")

    fun lista(base: File): List<Lectura> =
        (dir(base).listFiles() ?: emptyArray()).filter { it.isDirectory }.mapNotNull { d ->
            runCatching {
                val j = JSONObject(File(d, "meta.json").readText())
                Lectura(d, j.optString("nombre"), j.optInt("paginas"), j.optLong("fecha"))
            }.getOrNull()
        }.sortedByDescending { it.fecha }

    /** Copia el texto del PDF elegido. Si el PDF es escaneado (solo imágenes) no tiene texto que sacar. */
    fun importar(ctx: Context, base: File, uri: Uri, avance: (String) -> Unit): Lectura {
        PDFBoxResourceLoader.init(ctx.applicationContext)
        val nombre = nombreDe(ctx, uri).removeSuffix(".pdf").removeSuffix(".PDF")
        avance("Leyendo «$nombre»…")
        val (texto, paginas) = ctx.contentResolver.openInputStream(uri)?.use { input ->
            PDDocument.load(input).use { doc ->
                PDFTextStripper().getText(doc) to doc.numberOfPages
            }
        } ?: throw IOException("No se pudo abrir el PDF.")
        val limpio = texto.replace(Regex("[ \\t]+"), " ").replace(Regex("\\n{3,}"), "\n\n").trim()
        if (contarPalabras(limpio) < 30) throw IOException("Ese PDF no tiene texto que se pueda leer (parece escaneado como imagen).")
        val d = File(dir(base), UUID.randomUUID().toString().take(8)).apply { mkdirs() }
        File(d, "texto.txt").writeText(limpio)
        File(d, "meta.json").writeText(JSONObject().put("nombre", nombre).put("paginas", paginas).put("fecha", System.currentTimeMillis()).toString())
        return Lectura(d, nombre, paginas, System.currentTimeMillis())
    }

    private fun nombreDe(ctx: Context, uri: Uri): String =
        runCatching {
            ctx.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
                if (c.moveToFirst()) c.getString(0) else null
            }
        }.getOrNull() ?: "Lectura"

    /** Resume la lectura por partes (si es larga) y la relaciona con los apuntes de la materia */
    fun resumir(ia: IA, l: Lectura, materia: String, apuntes: String, avance: (String) -> Unit): String {
        var material = l.texto()
        var ronda = 1
        while (contarPalabras(material) > 6000) {
            val partes = material.split(Regex("\\s+")).filter { it.isNotBlank() }.chunked(4500).map { it.joinToString(" ") }
            material = partes.mapIndexed { i, p ->
                avance("Leyendo parte ${i + 1} de ${partes.size}" + if (ronda > 1) " (ronda $ronda)…" else "…")
                ia.chat("Resume en viñetas detalladas esta parte de una lectura universitaria de pedagogía. Conserva conceptos, definiciones, autores citados, argumentos y ejemplos:\n\n$p", 2000)
            }.joinToString("\n\n")
            ronda++
        }
        avance("Escribiendo el resumen…")
        return ia.chat("""
Eres profesor de pedagogía. Con el texto de la lectura "${l.nombre}" (materia "$materia") escribe en Markdown y en español, con exactamente estas secciones:
## Idea central
## Resumen
(4 a 8 párrafos breves)
## Conceptos clave
(- **Concepto**: definición según el autor)
## Autores y argumentos
## Relación con lo visto en clase
(conecta la lectura con los apuntes de la materia que van abajo; si no hay relación clara, dilo)
## Preguntas para comentar en clase
(5 preguntas)
Usa solo lo que está en la lectura y en los apuntes. No inventes datos.

LECTURA:
$material

APUNTES DE LA MATERIA (resumen):
${apuntes.ifBlank { "(todavía no hay apuntes)" }}
""".trimIndent(), 5000)
    }
}
