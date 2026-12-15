package com.crishunk.eduapuntes

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import java.util.UUID

val ES_MX: Locale = Locale("es", "MX")

val COLORES = listOf(
    0xFF2E7D6B, 0xFF3F6FB5, 0xFFB5523F, 0xFF8A5BB5,
    0xFFB58A2E, 0xFF4F8A3A, 0xFFB53F7A, 0xFF4A6E8A,
)

val DIAS = listOf("Lunes", "Martes", "Miércoles", "Jueves", "Viernes", "Sábado", "Domingo")

/** Un bloque del horario. dia: 1 = lunes … 7 = domingo. Horas en formato "HH:mm". */
data class Bloque(val dia: Int, val inicio: String, val fin: String) {
    fun minutos(h: String) = h.split(":").let { (it[0].toIntOrNull() ?: 0) * 60 + (it.getOrNull(1)?.toIntOrNull() ?: 0) }
    val desde get() = minutos(inicio)
    val hasta get() = minutos(fin)
    val texto get() = "${DIAS[dia - 1].take(3)} $inicio–$fin"
}

data class Materia(
    val id: String,
    val nombre: String,
    val semestre: String,
    val color: Long,
    val archivada: Boolean,
    val horario: List<Bloque> = emptyList(),
    /** Maestro o maestra que da la materia (va en la portada de los trabajos) */
    val asesor: String = "",
)

enum class TipoClase { CLASE, DIARIO }

data class Clase(
    val id: String,
    val dir: File,
    val materiaId: String,
    val materia: String,
    val titulo: String,
    val fecha: Long,
    val duracionSeg: Long,
    val tipo: TipoClase = TipoClase.CLASE,
) {
    val audio get() = File(dir, "audio.wav")
    /** Lo que se fue reconociendo sin internet durante la clase */
    val envivo get() = File(dir, "envivo.txt")
    /** Transcripción buena hecha por Whisper en casa */
    val transcripcion get() = File(dir, "transcripcion.txt")
    /** Existe si la transcripción se hizo en la tablet (sin internet); guarda el modelo usado */
    val marcaLocal get() = File(dir, "transcripcion_local.txt")
    /** Segmentos con tiempo de la transcripción (para saltar al audio) */
    val segmentos get() = File(dir, "segmentos.json")
    val marcadores get() = File(dir, "marcadores.json")
    val apuntes get() = File(dir, "apuntes.md")
    /** Reporte escrito con mi estilo de redacción (para entregar) */
    val reporte get() = File(dir, "reporte.md")
    /** Audio comprimido (AAC) cuando ya se procesó la clase, para ahorrar espacio */
    val audioComprimido get() = File(dir, "audio.m4a")
    /** El audio que se puede escuchar: el WAV original o, si ya se comprimió, el .m4a */
    val audioReproducible get() = if (audio.exists()) audio else audioComprimido
    val comprimido get() = !audio.exists() && audioComprimido.exists()

    val tieneApuntes get() = apuntes.exists() && apuntes.length() > 0
    val pendiente get() = audio.exists() && !tieneApuntes
    val esDiario get() = tipo == TipoClase.DIARIO

    val fechaTexto: String get() = SimpleDateFormat("d MMM yyyy, HH:mm", ES_MX).format(Date(fecha))
    val fechaIso: String get() = SimpleDateFormat("yyyy-MM-dd (EEEE)", ES_MX).format(Date(fecha))
    val tituloVisible: String
        get() = titulo.ifBlank {
            (if (esDiario) "Diario de campo del " else "Clase del ") + SimpleDateFormat("d 'de' MMMM", ES_MX).format(Date(fecha))
        }
}

/**
 * Escribe primero a un archivo temporal y luego lo cambia de nombre: si la app se cierra a la mitad,
 * queda el archivo anterior completo en lugar de uno cortado (y la clase no "desaparece").
 */
fun File.escribirSeguro(texto: String) {
    parentFile?.mkdirs()
    val tmp = File(parentFile, "$name.tmp")
    tmp.writeText(texto)
    if (!tmp.renameTo(this)) { delete(); if (!tmp.renameTo(this)) { writeText(texto); tmp.delete() } }
}

/* ------------------------------- Marcadores ------------------------------- */

enum class TipoMarca(val emoji: String, val nombre: String) {
    IMPORTANTE("⭐", "Importante"), TAREA("📌", "Tarea"), DUDA("❓", "Duda")
}

data class Marca(val seg: Long, val tipo: TipoMarca, val contexto: String)

object Marcas {
    fun leer(c: Clase): List<Marca> = try {
        val arr = JSONArray(c.marcadores.readText())
        (0 until arr.length()).map { i ->
            val j = arr.getJSONObject(i)
            Marca(j.getLong("seg"), TipoMarca.valueOf(j.getString("tipo")), j.optString("contexto"))
        }
    } catch (e: Exception) {
        emptyList()
    }

    fun agregar(c: Clase, m: Marca) {
        val arr = JSONArray()
        (leer(c) + m).forEach {
            arr.put(JSONObject().put("seg", it.seg).put("tipo", it.tipo.name).put("contexto", it.contexto))
        }
        c.marcadores.escribirSeguro(arr.toString(2))
    }
}

/* ----------------------- Segmentos de la transcripción ----------------------- */

data class Segmento(val inicio: Double, val fin: Double, val texto: String)

object Segmentos {
    fun leer(c: Clase): List<Segmento> = try {
        val arr = JSONArray(c.segmentos.readText())
        (0 until arr.length()).map { i ->
            val j = arr.getJSONObject(i)
            Segmento(j.getDouble("inicio"), j.getDouble("fin"), j.getString("texto"))
        }
    } catch (e: Exception) {
        emptyList()
    }

    fun guardar(c: Clase, lista: List<Segmento>) {
        val arr = JSONArray()
        lista.forEach { arr.put(JSONObject().put("inicio", it.inicio).put("fin", it.fin).put("texto", it.texto)) }
        c.segmentos.escribirSeguro(arr.toString())
    }

    /** Texto dicho alrededor de un momento (para los marcadores) */
    fun alrededor(lista: List<Segmento>, seg: Long, antes: Int = 40, despues: Int = 20): String =
        lista.filter { it.fin >= seg - antes && it.inicio <= seg + despues }.joinToString(" ") { it.texto.trim() }
}

/**
 * Todo se guarda en archivos dentro de la app:
 *   materias.json · materias/<id>/guia.md
 *   clases/<fecha>/meta.json, audio.wav, envivo.txt, transcripcion.txt, segmentos.json, marcadores.json, apuntes.md
 */
class Repo(ctx: Context) {

    private val base = (ctx.getExternalFilesDir(null) ?: ctx.filesDir)
    private val clasesDir = File(base, "clases").apply { mkdirs() }
    private val materiasFile = File(base, "materias.json")

    fun dirMateria(id: String) = File(base, "materias/$id").apply { mkdirs() }
    fun guia(id: String) = File(dirMateria(id), "guia.md")

    /* ------------------------------ Materias ------------------------------ */

    fun materias(): List<Materia> = try {
        val arr = JSONArray(materiasFile.readText())
        (0 until arr.length()).map { i ->
            val j = arr.getJSONObject(i)
            val h = j.optJSONArray("horario") ?: JSONArray()
            Materia(
                id = j.getString("id"),
                nombre = j.optString("nombre"),
                semestre = j.optString("semestre"),
                color = j.optLong("color", COLORES[0]),
                archivada = j.optBoolean("archivada"),
                asesor = j.optString("asesor"),
                horario = (0 until h.length()).map { k ->
                    val b = h.getJSONObject(k)
                    Bloque(b.getInt("dia"), b.getString("inicio"), b.getString("fin"))
                },
            )
        }
    } catch (e: Exception) {
        emptyList()
    }

    private fun guardarMaterias(lista: List<Materia>) {
        val arr = JSONArray()
        lista.forEach { m ->
            val h = JSONArray()
            m.horario.forEach { h.put(JSONObject().put("dia", it.dia).put("inicio", it.inicio).put("fin", it.fin)) }
            arr.put(
                JSONObject().put("id", m.id).put("nombre", m.nombre).put("semestre", m.semestre)
                    .put("color", m.color).put("archivada", m.archivada).put("horario", h).put("asesor", m.asesor)
            )
        }
        materiasFile.escribirSeguro(arr.toString(2))
    }

    fun agregarMateria(nombre: String, semestre: String, color: Long? = null, asesor: String = ""): Materia {
        val lista = materias()
        val m = Materia(
            id = UUID.randomUUID().toString().take(8),
            nombre = nombre.trim(),
            semestre = semestre.trim(),
            color = color ?: COLORES[lista.size % COLORES.size],
            archivada = false,
            asesor = asesor.trim(),
        )
        guardarMaterias(lista + m)
        return m
    }

    fun actualizarMateria(m: Materia) {
        guardarMaterias(materias().map { if (it.id == m.id) m else it })
        clasesDe(m.id).filter { it.materia != m.nombre }.forEach { guardarClase(it.copy(materia = m.nombre)) }
    }

    fun eliminarMateria(m: Materia) {
        clasesDe(m.id).forEach { eliminarClase(it) }
        File(base, "materias/${m.id}").deleteRecursively()
        guardarMaterias(materias().filter { it.id != m.id })
    }

    /* ------------------------------- Clases ------------------------------- */

    fun clases(): List<Clase> =
        (clasesDir.listFiles() ?: emptyArray())
            .filter { it.isDirectory }
            .mapNotNull { cargar(it) }
            .sortedByDescending { it.fecha }

    fun clasesDe(materiaId: String) = clases().filter { it.materiaId == materiaId }

    fun clase(id: String): Clase? = cargar(File(clasesDir, id))

    fun crearClase(m: Materia, titulo: String, tipo: TipoClase): Clase {
        val now = System.currentTimeMillis()
        val id = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date(now))
        val c = Clase(id, File(clasesDir, id).apply { mkdirs() }, m.id, m.nombre, titulo.trim(), now, 0, tipo)
        guardarClase(c)
        return c
    }

    fun guardarClase(c: Clase) {
        val j = JSONObject()
            .put("materiaId", c.materiaId)
            .put("materia", c.materia)
            .put("titulo", c.titulo)
            .put("fecha", c.fecha)
            .put("duracion", c.duracionSeg)
            .put("tipo", c.tipo.name)
        File(c.dir, "meta.json").escribirSeguro(j.toString(2))
    }

    /**
     * Arregla grabaciones que se cortaron de golpe (app cerrada, batería, Android las mató):
     * corrige el encabezado del WAV y la duración. Regresa cuántas se recuperaron.
     */
    fun reparar(excluirId: String?): Int {
        var n = 0
        clases().forEach { c ->
            if (c.id == excluirId || !c.audio.exists()) return@forEach
            var cambio = false
            if (encabezadoIncompleto(c.audio)) { runCatching { escribirEncabezado(c.audio) }; cambio = true }
            val d = Audio.duracionWav(c.audio)
            if (c.duracionSeg == 0L && d > 0) { guardarClase(c.copy(duracionSeg = d)); cambio = true }
            if (cambio) n++
        }
        return n
    }

    fun eliminarClase(c: Clase) {
        c.dir.deleteRecursively()
    }

    private fun cargar(dir: File): Clase? = try {
        val j = JSONObject(File(dir, "meta.json").readText())
        Clase(
            id = dir.name,
            dir = dir,
            materiaId = j.optString("materiaId"),
            materia = j.optString("materia"),
            titulo = j.optString("titulo"),
            fecha = j.optLong("fecha"),
            duracionSeg = j.optLong("duracion"),
            tipo = runCatching { TipoClase.valueOf(j.optString("tipo", "CLASE")) }.getOrDefault(TipoClase.CLASE),
        )
    } catch (e: Exception) {
        null
    }
}

/* -------------------------------- Horario -------------------------------- */

object Horario {
    private fun ahora(): Pair<Int, Int> {
        val cal = Calendar.getInstance()
        // Calendar: domingo = 1 … sábado = 7  →  lunes = 1 … domingo = 7
        val dia = ((cal.get(Calendar.DAY_OF_WEEK) + 5) % 7) + 1
        return dia to (cal.get(Calendar.HOUR_OF_DAY) * 60 + cal.get(Calendar.MINUTE))
    }

    /** Materia que toca ahora (desde 10 min antes de empezar hasta que termina) */
    fun actual(materias: List<Materia>): Pair<Materia, Bloque>? {
        val (dia, min) = ahora()
        materias.forEach { m ->
            m.horario.firstOrNull { it.dia == dia && min >= it.desde - 10 && min < it.hasta }?.let { return m to it }
        }
        return null
    }

    /** Lo que queda hoy, en orden */
    fun restantesHoy(materias: List<Materia>): List<Pair<Materia, Bloque>> {
        val (dia, min) = ahora()
        return materias.flatMap { m -> m.horario.filter { it.dia == dia && it.hasta > min }.map { m to it } }
            .sortedBy { it.second.desde }
    }
}
