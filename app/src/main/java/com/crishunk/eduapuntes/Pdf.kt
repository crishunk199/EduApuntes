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

/** Exporta Markdown sencillo a PDF tamaño carta (21.6 × 27.9 cm). */
object Pdf {
    private const val ANCHO = 612   // 8.5 in × 72
    private const val ALTO = 792    // 11 in × 72
    private const val MARGEN = 60f
    private const val PIE = 30f

    fun crear(ctx: Context, nombre: String, md: String): File {
        val dir = File(ctx.cacheDir, "pdf").apply { mkdirs() }
        val limpio = nombre.replace(Regex("[^\\p{L}\\p{N} ._-]"), "").trim().ifBlank { "apuntes" }.take(80)
        val file = File(dir, "$limpio.pdf")

        val doc = PdfDocument()
        val anchoTexto = (ANCHO - 2 * MARGEN).toInt()
        val limite = ALTO - MARGEN - PIE

        val cuerpo = TextPaint(Paint.ANTI_ALIAS_FLAG).apply { textSize = 11f; color = Color.rgb(30, 30, 30) }
        val h1 = TextPaint(cuerpo).apply { textSize = 18f; typeface = Typeface.DEFAULT_BOLD; color = Color.rgb(46, 94, 78) }
        val h2 = TextPaint(cuerpo).apply { textSize = 13.5f; typeface = Typeface.DEFAULT_BOLD; color = Color.rgb(46, 94, 78) }
        val h3 = TextPaint(cuerpo).apply { textSize = 12f; typeface = Typeface.DEFAULT_BOLD }
        val pie = TextPaint(cuerpo).apply { textSize = 8.5f; color = Color.GRAY }

        var numPagina = 0
        var pagina: PdfDocument.Page? = null
        var canvas: Canvas? = null
        var y = 0f

        fun cerrarPagina() {
            pagina?.let { p ->
                p.canvas.drawText("$nombre · página $numPagina", MARGEN, ALTO - MARGEN / 2, pie)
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

        fun bloque(texto: CharSequence, paint: TextPaint, sangria: Float = 0f, antes: Float = 0f, despues: Float = 4f) {
            if (canvas == null) nuevaPagina()
            if (y > MARGEN) y += antes
            val ancho = (anchoTexto - sangria).toInt()
            val layout = StaticLayout.Builder.obtain(texto, 0, texto.length, paint, ancho)
                .setAlignment(Layout.Alignment.ALIGN_NORMAL)
                .setLineSpacing(2f, 1f)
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
        for (raw in md.lines()) {
            val l = raw.trimEnd()
            when {
                l.startsWith("# ") -> bloque(negritas(l.drop(2)), h1, despues = 8f)
                l.startsWith("### ") -> bloque(negritas(l.drop(4)), h3, antes = 6f)
                l.startsWith("## ") -> bloque(negritas(l.drop(3)), h2, antes = 10f, despues = 5f)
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
