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
    data object Preguntar : Pantalla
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
    /** Mensaje de que algo salió bien (respaldo, espacio liberado…) */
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

    /** Última pestaña abierta de cada materia (para volver a ella desde una clase) */
    val pestanaDe = mutableMapOf<String, Int>()

    /** Materia que se pidió grabar desde el widget o el aviso de clase */
    var grabarDe by mutableStateOf<String?>(null)

    /** Trabajos con IA en curso (chat, examen, tarjetas, trabajos, lecturas): clave → mensaje de avance */
    var enCurso by mutableStateOf(mapOf<String, String>()); private set

    /** Respaldo, restauración o liberar espacio en curso */
    var mantenimiento by mutableStateOf<String?>(null); private set

    init {
        refrescar()
        runCatching { Recordatorios.programar(app) }
        runCatching { AvisoClase.programar(app) }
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
        runCatching { Widget.actualizar(getApplication()) }
    }

    /* ------------------------------ Materias ------------------------------ */

    fun agregarMateria(nombre: String, semestre: String, color: Long) {
        if (nombre.isBlank()) return
        repo.agregarMateria(nombre, semestre, color)
        refrescar()
    }

    fun editarMateria(m: Materia) {
        repo.actualizarMateria(m)
        refrescar()
        runCatching { AvisoClase.programar(getApplication()) }
    }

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
                withContext(Dispatchers.IO) { repo.guia(m.id).writeText(md) }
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
        if (!tieneClave) { error = "Primero configura tu IA gratuita (Gemini o Groq) en Ajustes."; return }
        Procesador.encolar(getApplication(), c.id, accion)
    }

    fun procesarPendientes() {
        if (!tieneClave) { error = "Primero configura tu IA gratuita (Gemini o Groq) en Ajustes."; return }
        Procesador.encolar(getApplication(), null, Accion.TODO)
    }

    fun guardarTranscripcion(c: Clase, texto: String) {
        c.transcripcion.writeText(texto)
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

    /* -------------------------- Funciones de estudio ------------------------- */

    fun dirMateria(m: Materia) = repo.dirMateria(m.id)
    fun archivoChat(m: Materia?) = if (m != null) java.io.File(dirMateria(m), "chat.json") else java.io.File(repo.base, "chat.json")
    fun archivoMazo(m: Materia) = java.io.File(dirMateria(m), "tarjetas.json")
    fun archivoExamenes(m: Materia) = java.io.File(dirMateria(m), "examenes.json")
    fun dirTrabajos(m: Materia) = java.io.File(dirMateria(m), "trabajos")
    fun lecturas(m: Materia): List<Lectura> = Lecturas.lista(dirMateria(m))
    fun todasLasLecturas(): List<Lectura> = materias.flatMap { lecturas(it) }

    private fun ia(clave: String) = IAConRespaldo(crearIA(prefs)) { p -> viewModelScope.launch { avance(clave, p) } }

    private fun avance(clave: String, msg: String) { if (clave in enCurso) enCurso = enCurso + (clave to msg) }

    /**
     * Corre un trabajo con IA en segundo plano. El resultado se guarda en archivos y la pantalla
     * se refresca al terminar (sigue aunque cambies de pestaña).
     */
    fun conIA(clave: String, inicial: String, necesitaIA: Boolean = true, bloque: (IA, (String) -> Unit) -> Unit) {
        if (necesitaIA && !tieneClave) { error = "Primero configura tu IA gratuita (Gemini o Groq) en Ajustes."; return }
        if (clave in enCurso) return
        enCurso = enCurso + (clave to inicial)
        viewModelScope.launch {
            try {
                withContext(Dispatchers.IO) { bloque(ia(clave)) { p -> viewModelScope.launch { avance(clave, p) } } }
            } catch (e: java.net.UnknownHostException) {
                error = "Necesitas internet para esto."
            } catch (e: Exception) {
                error = e.message ?: e.toString()
            } finally {
                enCurso = enCurso - clave
                version++
            }
        }
    }

    /** Pregunta a los apuntes de una materia (o de todas, si [m] es null) */
    fun preguntar(m: Materia?, pregunta: String) {
        if (pregunta.isBlank()) return
        val f = archivoChat(m)
        val clave = "chat:" + (m?.id ?: "todas")
        val historial = Conversacion.leer(f)
        Conversacion.guardar(f, historial + Mensaje(true, pregunta.trim()))
        version++
        conIA(clave, "Buscando en tus clases…") { ia, av ->
            val clases = if (m != null) repo.clasesDe(m.id) else repo.clases()
            val lect = if (m != null) lecturas(m) else todasLasLecturas()
            av("Pensando la respuesta…")
            val r = responderPregunta(ia, pregunta.trim(), m?.nombre, fragmentosDe(clases, lect), historial)
            Conversacion.guardar(f, Conversacion.leer(f) + r)
        }
    }

    fun borrarChat(m: Materia?) { archivoChat(m).delete(); version++ }

    /* Tarjetas */

    fun sincronizarGlosario(m: Materia): Int {
        val nuevas = glosario(repo.clasesDe(m.id)).map { it.nombre to it.definiciones.last().first }
        val (lista, n) = Mazo.agregar(Mazo.leer(archivoMazo(m)), nuevas, "glosario")
        if (n > 0) Mazo.guardar(archivoMazo(m), lista)
        version++
        return n
    }

    fun tarjetasIA(m: Materia, cuantas: Int = 15) = conIA("tarjetas:${m.id}", "Preparando el material…") { ia, av ->
        val material = materialEstudio(repo.clasesDe(m.id), lecturas(m), 4500)
        av("Creando $cuantas tarjetas…")
        val pares = Mazo.parsearIA(ia.chat(Mazo.promptIA(m.nombre, material, cuantas), 4000))
        val (lista, _) = Mazo.agregar(Mazo.leer(archivoMazo(m)), pares, "ia")
        Mazo.guardar(archivoMazo(m), lista)
    }

    fun calificarTarjeta(m: Materia, t: Tarjeta, g: Int) {
        val lista = Mazo.leer(archivoMazo(m)).map { if (it.id == t.id) Fsrs.repasar(it, g) else it }
        Mazo.guardar(archivoMazo(m), lista)
        version++
    }

    fun borrarTarjeta(m: Materia, t: Tarjeta) {
        Mazo.guardar(archivoMazo(m), Mazo.leer(archivoMazo(m)).filter { it.id != t.id })
        version++
    }

    fun exportarAnki(ctx: Context, m: Materia) {
        val lista = Mazo.leer(archivoMazo(m))
        if (lista.isEmpty()) { error = "Todavía no hay tarjetas."; return }
        val dir = java.io.File(ctx.cacheDir, "exportar").apply { mkdirs() }
        val f = java.io.File(dir, "Tarjetas ${m.nombre.replace(Regex("[^\\p{L}\\p{N} _-]"), "")}.txt")
        f.writeText(Mazo.aAnki(lista))
        compartirArchivo(ctx, f, "text/plain")
    }

    /* Examen */

    /** Preguntas del examen en curso por materia (no se guardan hasta terminar) */
    var examen by mutableStateOf(mapOf<String, List<Pregunta>>()); private set

    fun generarExamen(m: Materia, n: Int, soloErrores: Boolean) = conIA("examen:${m.id}", "Preparando el material…") { ia, av ->
        val material = materialEstudio(repo.clasesDe(m.id), lecturas(m), 5000)
        val enfoque = if (soloErrores) Examenes.errores(Examenes.leer(archivoExamenes(m)))
            .joinToString("\n") { "- ${it.pregunta.enunciado}" }.ifBlank { null } else null
        av("Escribiendo $n preguntas…")
        val preguntas = Examenes.parsear(ia.chat(Examenes.prompt(m.nombre, material, n, maxOf(1, n / 4), enfoque), 6000))
        if (preguntas.isEmpty()) throw java.io.IOException("La IA no regresó preguntas. Intenta de nuevo.")
        viewModelScope.launch { examen = examen + (m.id to preguntas) }
    }

    fun cancelarExamen(m: Materia) { examen = examen - m.id }

    /** Califica: opción múltiple aquí mismo y las abiertas con la IA (una sola petición) */
    fun entregarExamen(m: Materia, respuestas: List<String>) {
        val preguntas = examen[m.id] ?: return
        conIA("examen:${m.id}", "Calificando…", necesitaIA = preguntas.any { it.abierta }) { ia, _ ->
            val abiertas = preguntas.indices.filter { preguntas[it].abierta }
            val notas = if (abiertas.isEmpty()) emptyList()
            else Examenes.parsearCalificaciones(
                ia.chat(Examenes.promptCalificar(abiertas.map { preguntas[it] to respuestas.getOrElse(it) { "" } }), 3000),
                abiertas.size)
            val detalles = preguntas.mapIndexed { i, p ->
                val r = respuestas.getOrElse(i) { "" }
                if (p.abierta) {
                    val (pts, com) = notas[abiertas.indexOf(i)]
                    Respondida(p, r, pts, com)
                } else {
                    val ok = r == p.correcta.toString()
                    Respondida(p, r.toIntOrNull()?.let { p.opciones.getOrNull(it) } ?: "(sin contestar)", if (ok) 1.0 else 0.0,
                        if (ok) "¡Correcto!" else "La correcta es: ${p.opciones[p.correcta]}")
                }
            }
            Examenes.guardar(archivoExamenes(m), ResultadoExamen(System.currentTimeMillis(), detalles))
            viewModelScope.launch { examen = examen - m.id }
        }
    }

    /* Trabajos */

    fun generarTrabajo(m: Materia, tipo: TipoTrabajo, tema: String, indicaciones: String) =
        conIA("trabajo:${m.id}", "Preparando el material…") { ia, av ->
            val clases = repo.clasesDe(m.id)
            val material = materialEstudio(clases, lecturas(m), 5000)
            av("Escribiendo el borrador de ${tipo.nombre.lowercase()}…")
            val md = ia.chat(Trabajos.prompt(tipo, m.nombre, tema, indicaciones, material,
                referencias(clases).map { limpiar(it.texto).replace("*", "") }.take(25)), 6000)
            Trabajos.guardar(dirTrabajos(m), tipo, tema, md)
        }

    fun borrarArchivo(f: java.io.File) { f.deleteRecursively(); version++ }

    /* Lecturas */

    fun importarLectura(m: Materia, uri: android.net.Uri) =
        conIA("lectura:${m.id}", "Abriendo el PDF…", necesitaIA = false) { ia, av ->
            val l = Lecturas.importar(getApplication(), dirMateria(m), uri, av)
            if (tieneClave) {
                val apuntes = runCatching { materialEstudio(repo.clasesDe(m.id), maxPalabras = 1500) }.getOrDefault("")
                l.guardarResumen(Lecturas.resumir(ia, l, m.nombre, apuntes, av))
            }
        }

    fun resumirLectura(m: Materia, l: Lectura) = conIA("lectura:${m.id}", "Leyendo «${l.nombre}»…") { ia, av ->
        val apuntes = runCatching { materialEstudio(repo.clasesDe(m.id), maxPalabras = 1500) }.getOrDefault("")
        l.guardarResumen(Lecturas.resumir(ia, l, m.nombre, apuntes, av))
    }

    /* Notas */

    fun guardarNotas(c: Clase, texto: String) { Notas.guardar(c, texto); version++ }

    /* --------------------------- Respaldo y espacio -------------------------- */

    private fun mantener(inicial: String, bloque: ((String) -> Unit) -> String) {
        if (mantenimiento != null) return
        mantenimiento = inicial
        viewModelScope.launch {
            try {
                val msg = withContext(Dispatchers.IO) { bloque { p -> viewModelScope.launch { mantenimiento = p } } }
                refrescar()
                aviso = msg
            } catch (e: Exception) {
                error = e.message ?: e.toString()
            } finally {
                mantenimiento = null
            }
        }
    }

    fun exportarRespaldo(uri: android.net.Uri, conAudio: Boolean) = mantener("Preparando el respaldo…") { av ->
        CopiaSeguridad.exportar(getApplication(), uri, conAudio, av)
        "✓ Respaldo guardado. Guárdalo también en Drive o en tu computadora por si pierdes la tablet."
    }

    fun importarRespaldo(uri: android.net.Uri) = mantener("Leyendo el respaldo…") { av ->
        val n = CopiaSeguridad.importar(getApplication(), uri, av)
        hechas = prefs.tareasHechas
        "✓ Se restauraron $n archivos."
    }

    fun usoEspacio(): Long = Espacio.tamano(repo.base)

    fun liberarEspacio() = mantener("Buscando audios para comprimir…") { av ->
        val lista = repo.clases().filter { it.audio.exists() && it.transcripcion.exists() && it.id != RecordingService.currentId.value }
        var total = 0L
        lista.forEachIndexed { i, c ->
            av("Comprimiendo ${i + 1} de ${lista.size}: ${c.materia}…")
            total += runCatching { Espacio.liberar(c) }.getOrDefault(0L)
        }
        if (lista.isEmpty()) "No hay audios por comprimir: solo se comprimen las clases que ya están transcritas."
        else "✓ Se liberaron ${Espacio.legible(total)} en ${lista.size} clases."
    }

    fun guardarOpciones(liberar: Boolean, recordar: Boolean, aviso: Boolean) {
        prefs.liberarAudio = liberar
        prefs.recordarTareas = recordar
        prefs.avisoClase = aviso
        runCatching { AvisoClase.programar(getApplication()) }
    }

    /* ------------------------ Gemini con tu cuenta de Google ----------------------- */

    var googleCorreo by mutableStateOf(prefs.googleCorreo); private set
    var googleCliente by mutableStateOf(prefs.clienteGoogle); private set
    var googleEstado by mutableStateOf<String?>(null); private set

    fun cargarClienteGoogle(uri: android.net.Uri) {
        try {
            val txt = getApplication<android.app.Application>().contentResolver.openInputStream(uri)?.use { it.readBytes().decodeToString() }
                ?: throw java.io.IOException("No se pudo abrir el archivo.")
            val c = CuentaGoogle.leerCliente(txt)
            if (c.clientId != prefs.clienteGoogle?.clientId) CuentaGoogle.cerrarSesionLocal(prefs)
            prefs.clienteGoogle = c
            googleCliente = c
            googleCorreo = prefs.googleCorreo
        } catch (e: Exception) {
            error = e.message ?: e.toString()
        }
    }

    /** Abre el navegador para iniciar sesión; [abrir] recibe la dirección */
    fun entrarConGoogle(abrir: (String) -> Unit) {
        if (googleEstado != null) return
        googleEstado = "Abriendo el navegador…"
        viewModelScope.launch {
            try {
                val correo = withContext(Dispatchers.IO) {
                    CuentaGoogle.iniciarSesion(prefs,
                        abrir = { url -> viewModelScope.launch { abrir(url) } },
                        avance = { p -> viewModelScope.launch { googleEstado = p } })
                }
                googleCorreo = correo
                if (prefs.proveedor != "gemini") prefs.proveedor = "gemini"
                tieneClave = prefs.listo
                aviso = "✓ Gemini ya usa tu cuenta de Google" + (if (correo.isNotBlank()) " ($correo)" else "") + ". Toca «Probar todas» para comprobarlo."
            } catch (e: Exception) {
                error = e.message ?: e.toString()
            } finally {
                googleEstado = null
            }
        }
    }

    fun salirDeGoogle() {
        viewModelScope.launch {
            withContext(Dispatchers.IO) { CuentaGoogle.cerrarSesion(prefs) }
            googleCorreo = ""
            tieneClave = prefs.listo
        }
    }

    fun quitarClienteGoogle() {
        salirDeGoogle()
        prefs.clienteGoogle = null
        googleCliente = null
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
