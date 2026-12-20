package com.crishunk.eduapuntes

import android.content.Context
import android.net.Uri
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream

/* ============================================================================
 * Espacio: el WAV pesa ≈115 MB por hora. Una vez transcrita la clase se comprime
 * a .m4a (≈14 MB por hora) y se borra el WAV.
 * ========================================================================== */

object Espacio {

    /** Comprime el WAV de una clase a audio.m4a y borra el WAV. Regresa los bytes liberados. */
    fun liberar(c: Clase): Long {
        if (!c.audio.exists() || c.audio.length() <= 44) return 0
        val antes = c.audio.length()
        val tmp = File(c.dir, "audio.m4a.tmp")
        Audio.wavAM4a(c.audio, tmp)
        c.audioM4a.delete()
        if (!tmp.renameTo(c.audioM4a)) { tmp.delete(); throw IOException("No se pudo guardar el audio comprimido.") }
        c.audio.delete()
        return antes - c.audioM4a.length()
    }

    /** Tamaño en bytes de una carpeta */
    fun tamano(f: File): Long = if (f.isFile) f.length() else (f.listFiles() ?: emptyArray()).sumOf { tamano(it) }

    fun legible(bytes: Long): String = when {
        bytes >= 1L shl 30 -> "%.1f GB".format(bytes / (1024.0 * 1024 * 1024))
        bytes >= 1L shl 20 -> "%.0f MB".format(bytes / (1024.0 * 1024))
        else -> "%.0f KB".format(bytes / 1024.0)
    }
}

/* ============================== Notas escritas ============================== */

object Notas {
    fun leer(c: Clase): String = if (c.notas.exists()) c.notas.readText() else ""
    fun guardar(c: Clase, texto: String) {
        if (texto.isBlank()) c.notas.delete() else c.notas.writeText(texto.trimEnd() + "\n")
    }
    /** Agrega una nota rápida con el minuto de la grabación */
    fun agregar(c: Clase, seg: Long, texto: String) {
        if (texto.isBlank()) return
        c.notas.appendText("[${duracion(seg)}] ${texto.trim()}\n")
    }
}

/* ============================================================================
 * Respaldo: un .zip con materias, clases, apuntes, tarjetas, exámenes, etc.
 * Las claves de las IAs no se incluyen.
 * ========================================================================== */

object CopiaSeguridad {

    private val AUDIOS = setOf("audio.wav", "audio.m4a")
    private const val PREFS = "ajustes_respaldo.json"

    /** ¿Esta entrada del zip es segura para extraerse en [destino]? (evita rutas como ../../) */
    fun rutaSegura(destino: File, nombre: String): File? {
        if (nombre.startsWith("/") || nombre.contains('\\')) return null
        val f = File(destino, nombre)
        val raiz = destino.canonicalPath + File.separator
        return if (f.canonicalPath.startsWith(raiz)) f else null
    }

    fun exportar(ctx: Context, uri: Uri, conAudio: Boolean, avance: (String) -> Unit) {
        val base = Repo(ctx).base
        val out: OutputStream = ctx.contentResolver.openOutputStream(uri) ?: throw IOException("No se pudo crear el archivo.")
        out.use { escribir(base, it, conAudio, Prefs(ctx), avance) }
        Prefs(ctx).ultimoRespaldo = System.currentTimeMillis()
    }

    fun escribir(base: File, out: OutputStream, conAudio: Boolean, prefs: Prefs?, avance: (String) -> Unit = {}) {
        ZipOutputStream(out.buffered()).use { zip ->
            val archivos = base.walkTopDown()
                .filter { it.isFile }
                .filter { it.relativeTo(base).path.let { p -> p == "materias.json" || p.startsWith("materias/") || p.startsWith("clases/") } }
                .filter { conAudio || it.name !in AUDIOS }
                .filter { !it.name.endsWith(".tmp") && it.parentFile?.name != "partes" }
                .toList()
            archivos.forEachIndexed { i, f ->
                if (i % 20 == 0) avance("Guardando ${i + 1} de ${archivos.size} archivos…")
                zip.putNextEntry(ZipEntry(f.relativeTo(base).invariantSeparatorsPath))
                f.inputStream().use { it.copyTo(zip) }
                zip.closeEntry()
            }
            if (prefs != null) {
                zip.putNextEntry(ZipEntry(PREFS))
                val j = org.json.JSONObject()
                    .put("hechas", org.json.JSONArray(prefs.tareasHechas.toList()))
                zip.write(j.toString().toByteArray())
                zip.closeEntry()
            }
        }
    }

    /** Restaura un respaldo. Los archivos que ya existen se reemplazan; lo demás se conserva. Regresa cuántos archivos se restauraron. */
    fun importar(ctx: Context, uri: Uri, avance: (String) -> Unit): Int {
        val input = ctx.contentResolver.openInputStream(uri) ?: throw IOException("No se pudo abrir el respaldo.")
        val prefs = Prefs(ctx)
        return input.use { leer(Repo(ctx).base, it, avance) { hechas -> prefs.tareasHechas = prefs.tareasHechas + hechas } }
    }

    fun leer(base: File, input: InputStream, avance: (String) -> Unit = {}, onHechas: (Set<String>) -> Unit = {}): Int {
        // Primero se extrae aparte; solo si es un respaldo válido se pasa a la carpeta de la app
        val tmp = File(base, ".restaurando").apply { deleteRecursively(); mkdirs() }
        var hechas = emptySet<String>()
        try {
            ZipInputStream(input.buffered()).use { zip ->
                var n = 0
                while (true) {
                    val e = zip.nextEntry ?: break
                    if (e.isDirectory) continue
                    if (e.name == PREFS) {
                        val j = org.json.JSONObject(zip.readBytes().decodeToString())
                        val arr = j.optJSONArray("hechas") ?: org.json.JSONArray()
                        hechas = (0 until arr.length()).map { arr.getString(it) }.toSet()
                        continue
                    }
                    val destino = rutaSegura(tmp, e.name) ?: continue
                    destino.parentFile?.mkdirs()
                    destino.outputStream().use { zip.copyTo(it) }
                    if (++n % 20 == 0) avance("Leyendo el respaldo… $n archivos")
                }
            }
            val materiasNuevas = File(tmp, "materias.json")
            if (!materiasNuevas.exists()) throw IOException("Ese archivo no parece un respaldo de EduApuntes.")

            // materias.json se combina: se conservan las materias que no vienen en el respaldo
            val actual = File(base, "materias.json")
            val combinadas = org.json.JSONArray(materiasNuevas.readText())
            val ids = (0 until combinadas.length()).map { combinadas.getJSONObject(it).optString("id") }.toSet()
            if (actual.exists()) runCatching {
                val viejas = org.json.JSONArray(actual.readText())
                for (i in 0 until viejas.length()) viejas.getJSONObject(i).let { if (it.optString("id") !in ids) combinadas.put(it) }
            }
            actual.writeText(combinadas.toString(2))
            materiasNuevas.delete()

            var n = 0
            tmp.walkTopDown().filter { it.isFile }.forEach { f ->
                val destino = File(base, f.relativeTo(tmp).path)
                destino.parentFile?.mkdirs()
                f.copyTo(destino, overwrite = true)
                if (++n % 20 == 0) avance("Restaurando… $n archivos")
            }
            onHechas(hechas)
            return n + 1
        } finally {
            tmp.deleteRecursively()
        }
    }
}
