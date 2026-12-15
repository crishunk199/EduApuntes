package com.crishunk.eduapuntes

import android.content.Context
import android.content.Intent
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Typeface
import android.graphics.pdf.PdfDocument
import android.text.Layout
import android.text.SpannableStringBuilder
import android.text.StaticLayout
import android.text.TextPaint
import android.text.style.StyleSpan
import androidx.core.content.FileProvider
import java.io.File
import java.io.FileOutputStream

/** Datos de la portada de un trabajo escolar */
data class Portada(
    val escuela: String, val carrera: String, val grupo: String,
    val materia: String, val titulo: String,
    val presenta: String, val asesor: String, val lugarFecha: String,
)

/**
 * Exporta Markdown sencillo a PDF tamaño carta (21.6 × 27.9 cm).
 * Con [Portada]: formato de trabajo escolar (portada, letra de 12, interlineado 1.5,
 * títulos de sección en mayúsculas y centrados, márgenes de 2.5 cm).
 */
object Pdf {
    private const val ANCHO = 612   // 8.5 in × 72
    private const val ALTO = 792    // 11 in × 72
    private const val PIE = 30f

    fun crear(ctx: Context, nombre: String, md: String, portada: Portada? = null): File {
        val formal = portada != null
        val MARGEN = if (formal) 71f else 60f // 2.5 cm
        val dir = File(ctx.cacheDir, "pdf").apply { mkdirs() }
        val limpio = nombre.replace(Regex("[^\\p{L}\\p{N} ._-]"), "").trim().ifBlank { "apuntes" }.take(80)
        val file = File(dir, "$limpio.pdf")

        val doc = PdfDocument()
        val anchoTexto = (ANCHO - 2 * MARGEN).toInt()
        val limite = ALTO - MARGEN - PIE

        val cuerpo = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            textSize = if (formal) 12f else 11f; color = if (formal) Color.BLACK else Color.rgb(30, 30, 30)
            typeface = Typeface.SANS_SERIF
        }
        val acento = if (formal) Color.BLACK else Color.rgb(46, 94, 78)
        val h1 = TextPaint(cuerpo).apply { textSize = if (formal) 14f else 18f; typeface = Typeface.DEFAULT_BOLD; color = acento }
        val h2 = TextPaint(cuerpo).apply { textSize = if (formal) 12f else 13.5f; typeface = Typeface.DEFAULT_BOLD; color = acento }
        val h3 = TextPaint(cuerpo).apply { textSize = 12f; typeface = Typeface.DEFAULT_BOLD }
        val pie = TextPaint(cuerpo).apply { textSize = 8.5f; color = Color.GRAY }

        var numPagina = 0
        var pagina: PdfDocument.Page? = null
        var canvas: Canvas? = null
        var y = 0f

        fun cerrarPagina() {
            pagina?.let { p ->
                if (!(portada != null && numPagina == 1)) p.canvas.drawText(
                    if (portada != null) "${numPagina - 1}" else "$nombre · página $numPagina", MARGEN, ALTO - MARGEN / 2, pie)
                doc.finishPage(p)
            }
        }
        fun nuevaPagina() {
            cerrarPagina()
            numPagina++
            pagina = doc.startPage(PdfDocument.PageInfo.Builder(ANCHO, ALTO, numPagina).create())
            canvas = pagina!!.canvas
            y = MARGEN
        }

        fun bloque(texto: CharSequence, paint: TextPaint, sangria: Float = 0f, antes: Float = 0f, despues: Float = 4f,
                   centrado: Boolean = false) {
            if (canvas == null) nuevaPagina()
            if (y > MARGEN) y += antes
            val ancho = (anchoTexto - sangria).toInt()
            val layout = StaticLayout.Builder.obtain(texto, 0, texto.length, paint, ancho)
                .setAlignment(if (centrado) Layout.Alignment.ALIGN_CENTER else Layout.Alignment.ALIGN_NORMAL)
                .setLineSpacing(if (formal) 0f else 2f, if (formal) 1.5f else 1f)
                .build()
            for (i in 0 until layout.lineCount) {
                val top = layout.getLineTop(i).toFloat()
                val bottom = layout.getLineBottom(i).toFloat()
                if (y + (bottom - top) > limite) nuevaPagina()
                val c = canvas!!
                c.save()
                c.translate(MARGEN + sangria, y - top)
                c.clipRect(0f, top, ancho.toFloat(), bottom)
                layout.draw(c)
                c.restore()
                y += bottom - top
            }
            y += despues
        }

        nuevaPagina()
        if (portada != null) {
            // Portada: todo centrado y repartido en la página
            val grande = TextPaint(h1).apply { textSize = 15f }
            fun linea(t: String, p: TextPaint = cuerpo, despues: Float = 6f) { if (t.isNotBlank()) bloque(t, p, despues = despues, centrado = true) }
            linea(portada.escuela, grande)
            linea(portada.carrera, h2)
            linea(portada.grupo, despues = 70f)
            linea(portada.materia, h2, despues = 24f)
            linea(portada.titulo.uppercase(), grande, despues = 90f)
            if (portada.presenta.isNotBlank()) { linea("Presenta:", h2, 2f); linea(portada.presenta, despues = 20f) }
            if (portada.asesor.isNotBlank()) { linea("Asesor(a):", h2, 2f); linea(portada.asesor, despues = 60f) }
            linea(portada.lugarFecha)
            nuevaPagina()
        }
        var saltarTitulo = portada != null // el título ya está en la portada
        for (raw in md.lines()) {
            val l = raw.trimEnd()
            when {
                l.startsWith("# ") -> { if (saltarTitulo) saltarTitulo = false else bloque(negritas(l.drop(2)), h1, despues = 8f, centrado = formal) }
                l.startsWith("### ") -> bloque(negritas(l.drop(4)), h3, antes = 6f)
                l.startsWith("## ") -> if (formal) bloque(negritas(l.drop(3).uppercase()), h2, antes = 14f, despues = 6f, centrado = true)
                    else bloque(negritas(l.drop(3)), h2, antes = 10f, despues = 5f)
                formal && l.startsWith("**Materia:**") -> Unit // ya va en la portada
                l.trim() == "---" -> {
                    y += 6f
                    canvas?.drawLine(MARGEN, y, ANCHO - MARGEN, y, pie)
                    y += 10f
                }
                l.trimStart().startsWith("- ") || l.trimStart().startsWith("* ") -> {
                    val nivel = (l.length - l.trimStart().length) / 2
                    bloque(SpannableStringBuilder("•  ").append(negritas(l.trimStart().drop(2))), cuerpo, sangria = 12f + nivel * 12f)
                }
                l.isBlank() -> y += 4f
                else -> bloque(negritas(l.removePrefix("_").removeSuffix("_")), cuerpo)
            }
        }
        cerrarPagina()
        FileOutputStream(file).use { doc.writeTo(it) }
        doc.close()
        return file
    }

    /** Convierte **texto** en negritas */
    private fun negritas(s: String): CharSequence {
        val sb = SpannableStringBuilder()
        val partes = s.split("**")
        partes.forEachIndexed { i, p ->
            val inicio = sb.length
            sb.append(p.replace("__", ""))
            if (i % 2 == 1) sb.setSpan(StyleSpan(Typeface.BOLD), inicio, sb.length, 0)
        }
        return sb
    }

    fun compartir(ctx: Context, file: File) {
        val uri = FileProvider.getUriForFile(ctx, ctx.packageName + ".archivos", file)
        val i = Intent(Intent.ACTION_SEND).setType("application/pdf")
            .putExtra(Intent.EXTRA_STREAM, uri)
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        ctx.startActivity(Intent.createChooser(i, "Guardar o compartir PDF"))
    }
}
