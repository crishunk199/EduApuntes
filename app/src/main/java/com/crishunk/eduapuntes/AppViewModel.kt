package com.crishunk.eduapuntes

import android.app.Application
import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

sealed interface Pantalla {
    data object Hoy : Pantalla
    data object Materias : Pantalla
    data object Archivadas : Pantalla
    data object Ajustes : Pantalla
    data object Buscar : Pantalla
    data object MiHorario : Pantalla
    data class Materia(val id: String) : Pantalla
    data class Grabar(val id: String) : Pantalla
    data class Detalle(val id: String, val volverA: Pantalla, val seek: Long? = null) : Pantalla
}

class AppViewModel(app: Application) : AndroidViewModel(app) {

    private val repo = Repo(app)
    val prefs = Prefs(app)

    var materias by mutableStateOf(listOf<Materia>()); private set
    var clases by mutableStateOf(listOf<Clase>()); private set
    var pantalla by mutableStateOf<Pantalla>(Pantalla.Hoy)
    var error by mutableStateOf<String?>(null)
    /** Mensaje informativo (no es un error) */
    var aviso by mutableStateOf<String?>(null)
    var version by mutableStateOf(0); private set
    var tieneClave by mutableStateOf(prefs.listo); private set
    var modeloListo by mutableStateOf(ModeloVoz.listo(app)); private set
    var descarga by mutableStateOf<Int?>(null); private set
    var hechas by mutableStateOf(prefs.tareasHechas); private set

    /** Guía de estudio en proceso: id de la materia y mensaje */
    var guiaDe by mutableStateOf<String?>(null); private set
    var guiaProgreso by mutableStateOf(""); private set

    val activas get() = materias.filter { !it.archivada }
    val archivadas get() = materias.filter { it.archivada }
    val pendientes get() = clases.filter { it.pendiente && it.id != RecordingService.currentId.value }

    init {
        refrescar()
        // Recuperar grabaciones que se cortaron (por ejemplo, si Android cerró la app en plena clase)
        viewModelScope.launch {
            val n = withContext(Dispatchers.IO) {
                if (RecordingService.recording.value) 0 else repo.reparar(RecordingService.currentId.value)
            }
            if (n > 0) {
                refrescar()
                aviso = if (n == 1) "Se recuperó una grabación que se había cortado. El audio hasta ese momento está a salvo."
                    else "Se recuperaron $n grabaciones que se habían cortado."
                if (prefs.autoWifi && prefs.listo) Procesador.encolarAutomatico(getApplication())
            }
        }
        RecordingService.currentId.value?.let { if (RecordingService.recording.value) pantalla = Pantalla.Grabar(it) }
        viewModelScope.launch { Progreso.terminadas.collect { refrescar() } }
        viewModelScope.launch { Progreso.claseId.collect { refrescar() } }
        viewModelScope.launch {
            Progreso.error.collect { e -> if (e != null) { error = e; Progreso.error.value = null } }
        }
        viewModelScope.launch { RecordingService.recording.collect { if (!it) refrescar() } }
    }

    fun materia(id: String) = materias.firstOrNull { it.id == id }
    fun clase(id: String): Clase? = clases.firstOrNull { it.id == id } ?: repo.clase(id)
    fun clasesDe(materiaId: String) = clases.filter { it.materiaId == materiaId }

    fun refrescar() {
        materias = repo.materias()
        clases = repo.clases()
        version++
    }

    /* ------------------------------ Materias ------------------------------ */

    fun agregarMateria(nombre: String, semestre: String, color: Long, asesor: String = "") {
        if (nombre.isBlank()) return
        repo.agregarMateria(nombre, semestre, color, asesor)
        refrescar()
    }

    fun editarMateria(m: Materia) { repo.actualizarMateria(m); refrescar() }

    fun archivar(m: Materia, archivar: Boolean) {
        repo.actualizarMateria(m.copy(archivada = archivar))
        refrescar()
    }

    fun eliminarMateria(m: Materia) {
        repo.eliminarMateria(m)
        refrescar()
        pantalla = Pantalla.Materias
    }

    fun agregarBloque(m: Materia, b: Bloque) =
        editarMateria(m.copy(horario = (m.horario + b).sortedWith(compareBy({ it.dia }, { it.desde }))))

    fun quitarBloque(m: Materia, b: Bloque) = editarMateria(m.copy(horario = m.horario - b))

    /** Junta los apuntes de todas las clases de una materia (para estudiar o compartir) */
    fun apuntesDeMateria(m: Materia): String = buildString {
        appendLine("# ${m.nombre}")
        if (m.semestre.isNotBlank()) appendLine("_${m.semestre}_")
        appendLine()
        clasesDe(m.id).sortedBy { it.fecha }.forEach { c ->
            val txt = when {
                c.tieneApuntes -> c.apuntes.readText()
                c.transcripcion.exists() -> "# ${c.tituloVisible}\n\n${c.transcripcion.readText()}"
                else -> null
            }
            if (txt != null) { appendLine(txt.trim()); appendLine(); appendLine("---"); appendLine() }
        }
    }

    /* --------------------------- Guía de estudio --------------------------- */

    fun guia(m: Materia): String? = repo.guia(m.id).takeIf { it.exists() }?.readText()

    fun generarGuia(m: Materia) {
        if (!tieneClave) { error = "Primero configura tu IA gratuita (Gemini o Groq) en Ajustes."; return }
        if (guiaDe != null) return
        guiaDe = m.id
        guiaProgreso = "Preparando…"
        viewModelScope.launch {
            try {
                val md = withContext(Dispatchers.IO) {
                    Guias(IAConRespaldo(crearIA(prefs)) { p -> viewModelScope.launch { guiaProgreso = p } }).generar(m, repo.clasesDe(m.id)) { p -> viewModelScope.launch { guiaProgreso = p } }
                }
                withContext(Dispatchers.IO) { repo.guia(m.id).escribirSeguro(md) }
                version++
            } catch (e: java.net.UnknownHostException) {
                error = "Necesitas internet para generar la guía."
            } catch (e: Exception) {
                error = e.message ?: e.toString()
            } finally {
                guiaDe = null
                guiaProgreso = ""
            }
        }
    }

    /* ------------------------------- Clases ------------------------------- */

    fun empezarClase(m: Materia, tema: String, tipo: TipoClase = TipoClase.CLASE) {
        if (RecordingService.recording.value) { error = "Ya hay una grabación en curso."; return }
        val c = repo.crearClase(m, tema, tipo)
        RecordingService.start(getApplication(), c)
        refrescar()
        pantalla = Pantalla.Grabar(c.id)
    }

    fun terminarClase(id: String) {
        RecordingService.stop(getApplication())
        val c = clase(id)
        pantalla = Pantalla.Detalle(id, c?.let { Pantalla.Materia(it.materiaId) } ?: Pantalla.Hoy)
    }

    fun procesar(c: Clase, accion: Accion) {
        // Transcribir en la tablet no necesita ninguna IA en la nube
        if (accion == Accion.TRANSCRIBIR && WhisperLocal.activa(getApplication())) {
            Procesador.encolar(getApplication(), c.id, accion); return
        }
        if (!tieneClave) { error = "Primero configura tu IA gratuita (Gemini o Groq) en Ajustes."; return }
        Procesador.encolar(getApplication(), c.id, accion)
    }

    fun procesarPendientes() {
        if (!tieneClave) { error = "Primero configura tu IA gratuita (Gemini o Groq) en Ajustes."; return }
        Procesador.encolar(getApplication(), null, Accion.TODO)
    }

    fun guardarTranscripcion(c: Clase, texto: String) {
        c.transcripcion.escribirSeguro(texto)
        refrescar()
    }

    fun eliminarClase(c: Clase, volverA: Pantalla) {
        repo.eliminarClase(c)
        refrescar()
        pantalla = volverA
    }

    /* ------------------------------- Tareas ------------------------------- */

    fun alternarHecha(t: Tarea) {
        hechas = if (t.clave in hechas) hechas - t.clave else hechas + t.clave
        prefs.tareasHechas = hechas
    }

    /* -------------------------------- PDF -------------------------------- */

    fun pdf(ctx: Context, nombre: String, md: String) {
        viewModelScope.launch {
            try {
                val f = withContext(Dispatchers.IO) { Pdf.crear(ctx, nombre, md) }
                Pdf.compartir(ctx, f)
            } catch (e: Exception) {
                error = "No se pudo crear el PDF: ${e.message}"
            }
        }
    }

    /** PDF con formato de trabajo escolar: portada con mis datos y el asesor de la materia */
    fun pdfTrabajo(ctx: Context, c: Clase, titulo: String, md: String) {
        val portada = portadaDe(prefs, materia(c.materiaId), c, titulo)
        if (portada.presenta.isBlank()) aviso = "Tip: pon tu nombre y tu grupo en Ajustes → «Mis datos» para que salgan en la portada."
        viewModelScope.launch {
            try {
                val f = withContext(Dispatchers.IO) { Pdf.crear(ctx, "${c.materia} $titulo", md, portada) }
                Pdf.compartir(ctx, f)
            } catch (e: Exception) {
                error = "No se pudo crear el PDF: ${e.message}"
            }
        }
    }

    /* ------------------------- Reporte con mi estilo ------------------------- */

    var reporteDe by mutableStateOf<String?>(null); private set
    var reporteProgreso by mutableStateOf(""); private set

    fun escribirReporte(c: Clase, enfoque: String) {
        if (!tieneClave) { error = "Primero configura tu IA gratuita (Gemini o Groq) en Ajustes."; return }
        if (reporteDe != null) return
        reporteDe = c.id
        reporteProgreso = "Preparando…"
        viewModelScope.launch {
            try {
                val md = withContext(Dispatchers.IO) {
                    val avisar: (String) -> Unit = { p -> viewModelScope.launch { reporteProgreso = p } }
                    Reportes(IAConRespaldo(crearIA(prefs), avisar), prefs).escribir(c, enfoque, avisar)
                }
                withContext(Dispatchers.IO) { c.reporte.escribirSeguro(md) }
                version++
            } catch (e: java.net.UnknownHostException) {
                error = "Necesitas internet para escribir el reporte."
            } catch (e: Exception) {
                error = e.message ?: e.toString()
            } finally {
                reporteDe = null
                reporteProgreso = ""
            }
        }
    }

    fun guardarReporte(c: Clase, texto: String) {
        c.reporte.escribirSeguro(texto)
        version++
    }

    /* ---------------------------- Tarjetas de repaso ---------------------------- */

    fun repaso(m: Materia) = Repaso(java.io.File(repo.dirMateria(m.id), "repaso.json"))

    /* ------------------------------ Espacio ------------------------------ */

    /** Bytes que ocupan los WAV sin comprimir y cuántos de ellos ya se pueden comprimir */
    fun espacioAudios(): Pair<Long, Long> {
        val conWav = clases.filter { it.audio.exists() }
        return conWav.sumOf { it.audio.length() } to
            conWav.filter { it.tieneApuntes && it.transcripcion.exists() }.sumOf { it.audio.length() }
    }

    var comprimiendo by mutableStateOf(false); private set

    fun comprimirAudios() {
        if (comprimiendo) return
        val lista = clases.filter {
            it.audio.exists() && it.tieneApuntes && it.transcripcion.exists() &&
                it.id != Progreso.claseId.value && it.id != RecordingService.currentId.value
        }
        if (lista.isEmpty()) { aviso = "No hay grabaciones procesadas por comprimir."; return }
        comprimiendo = true
        viewModelScope.launch {
            var libre = 0L
            var n = 0
            withContext(Dispatchers.IO) {
                lista.forEach { c -> val b = Audio.comprimirClase(c); if (b > 0) { libre += b; n++ } }
            }
            comprimiendo = false
            refrescar()
            aviso = "Se comprimieron $n grabaciones y se liberaron ${"%.1f".format(libre / 1_048_576.0)} MB. Se siguen escuchando igual."
        }
    }

    /* ------------------------------- Ajustes ------------------------------ */

    fun guardarAjustes(
        proveedor: String, geminiKey: String, geminiModelo: String,
        clave: String, modeloTexto: String, modeloVoz: String, autoWifi: Boolean,
    ) {
        prefs.proveedor = proveedor
        prefs.geminiKey = geminiKey
        prefs.geminiModelo = geminiModelo
        prefs.apiKey = clave
        prefs.modeloTexto = modeloTexto
        prefs.modeloVoz = modeloVoz
        prefs.autoWifi = autoWifi
        tieneClave = prefs.listo
        if (autoWifi && tieneClave && repo.clases().any { it.pendiente }) Procesador.encolarAutomatico(getApplication())
        pantalla = Pantalla.Hoy
    }

    /** Guarda temporalmente lo escrito y prueba la conexión con la IA elegida */
    fun probarIA(proveedor: String, geminiKey: String, geminiModelo: String, clave: String, onResultado: (String) -> Unit) {
        prefs.proveedor = proveedor
        prefs.geminiKey = geminiKey
        prefs.geminiModelo = geminiModelo
        prefs.apiKey = clave
        tieneClave = prefs.listo
        viewModelScope.launch {
            val ia = crearIA(prefs)
            val r = withContext(Dispatchers.IO) { runCatching { ia.probarTodas() } }
            onResultado(r.fold({ it }, { e ->
                when (e) {
                    is java.net.UnknownHostException -> "✗ La app no puede salir a internet (${e.message}). Toca «Diagnosticar conexión»."
                    is java.net.SocketTimeoutException, is java.io.InterruptedIOException -> "✗ La IA tardó demasiado en responder. Toca «Diagnosticar conexión»."
                    else -> "✗ ${e.javaClass.simpleName}: ${e.message}"
                }
            }))
        }
    }

    fun diagnosticar(proveedor: String, geminiKey: String, geminiModelo: String, clave: String, avance: (String) -> Unit) {
        prefs.proveedor = proveedor
        prefs.geminiKey = geminiKey
        prefs.geminiModelo = geminiModelo
        prefs.apiKey = clave
        tieneClave = prefs.listo
        viewModelScope.launch {
            withContext(Dispatchers.IO) {
                Diagnostico.ejecutar(getApplication(), prefs) { txt -> viewModelScope.launch { avance(txt) } }
            }
        }
    }

    /* ------------------- Transcripción en la tablet (whisper.cpp) ------------------- */

    var descargaWhisper by mutableStateOf<Int?>(null); private set
    /** Cambia cuando se descarga o borra un modelo, para refrescar Ajustes */
    var versionWhisper by mutableStateOf(0); private set
    var probandoWhisper by mutableStateOf(false); private set

    fun descargarWhisper(m: ModeloWhisper) {
        if (descargaWhisper != null) return
        descargaWhisper = 0
        viewModelScope.launch {
            try {
                WhisperLocal.descargar(getApplication(), m) { p -> viewModelScope.launch { descargaWhisper = p } }
            } catch (e: Exception) {
                error = "No se pudo descargar el modelo «${m.titulo}»: ${e.message}"
            } finally {
                descargaWhisper = null
                versionWhisper++
            }
        }
    }

    fun borrarWhisper(m: ModeloWhisper) {
        WhisperLocal.borrar(getApplication(), m)
        versionWhisper++
    }

    /** Transcribe el primer minuto de la clase grabada más reciente y mide la velocidad */
    fun probarWhisper(m: ModeloWhisper, avance: (String) -> Unit) {
        if (probandoWhisper) return
        if (Progreso.claseId.value != null) { avance("Espera a que termine lo que se está procesando y vuelve a probar."); return }
        val c = repo.clases().firstOrNull { it.audio.exists() && Audio.duracionWav(it.audio) >= 10 }
            ?: run { avance("Primero graba una clase (aunque sea de prueba, de 1 minuto) para medir la velocidad."); return }
        probandoWhisper = true
        avance("Probando con «${c.materia} · ${c.tituloVisible}»…")
        viewModelScope.launch {
            val r = withContext(Dispatchers.Default) {
                runCatching {
                    WhisperLocal.probar(getApplication(), m, c.audio) { txt -> viewModelScope.launch { avance(txt) } }
                }
            }
            avance(r.getOrElse { "✗ ${it.message ?: it.javaClass.simpleName}" })
            probandoWhisper = false
        }
    }

    fun descargarModelo() {
        if (descarga != null) return
        descarga = 0
        viewModelScope.launch {
            try {
                ModeloVoz.descargar(getApplication()) { p -> viewModelScope.launch { descarga = p } }
                modeloListo = true
            } catch (e: Exception) {
                error = "No se pudo descargar el modelo de voz: ${e.message}"
            } finally {
                descarga = null
            }
        }
    }
}
