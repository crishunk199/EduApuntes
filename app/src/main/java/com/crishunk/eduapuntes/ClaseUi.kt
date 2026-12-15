package com.crishunk.eduapuntes

import android.media.MediaPlayer
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Share
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay
import java.io.File

/* =============================== Grabación =============================== */

@Composable
fun GrabarScreen(vm: AppViewModel, id: String) {
    val ctx = LocalContext.current
    val haptic = LocalHapticFeedback.current
    val seg by RecordingService.seconds.collectAsState()
    val grabando by RecordingService.recording.collectAsState()
    val texto by RecordingService.textoFinal.collectAsState()
    val parcial by RecordingService.parcial.collectAsState()
    val aviso by RecordingService.avisoSubtitulos.collectAsState()
    val marcas by RecordingService.marcas.collectAsState()
    val pausado by RecordingService.pausado.collectAsState()
    val c = vm.clase(id)
    val m = c?.let { vm.materia(it.materiaId) }
    BackHandler { vm.pantalla = Pantalla.Hoy } // la grabación sigue en segundo plano

    Column(Modifier.fillMaxSize().padding(16.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Punto(m?.color ?: COLORES[0], 14)
            Spacer(Modifier.width(10.dp))
            Column(Modifier.weight(1f)) {
                Text((if (c?.esDiario == true) "📓 Diario · " else "") + (c?.materia ?: ""), style = MaterialTheme.typography.titleLarge)
                if (!c?.titulo.isNullOrBlank()) Text(c!!.titulo, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Box(Modifier.size(12.dp).clip(CircleShape).background(if (grabando && !pausado) Color(0xFFD64545) else Color.Gray))
            Spacer(Modifier.width(8.dp))
            Text(duracion(seg), fontSize = 28.sp, fontWeight = FontWeight.Light)
        }
        Text(if (pausado) "⏸ En pausa: no se está guardando nada. Toca «Reanudar» al volver del receso."
            else "Se guarda el audio completo. Puedes apagar la pantalla.",
            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Spacer(Modifier.height(12.dp))

        // Lo que se va escuchando (sin internet)
        Card(Modifier.weight(1f).fillMaxWidth()) {
            val scroll = rememberScrollState()
            LaunchedEffect(texto.length, parcial.length) { scroll.animateScrollTo(scroll.maxValue) }
            Column(Modifier.fillMaxSize().verticalScroll(scroll).padding(16.dp)) {
                Text("Lo que se está grabando", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
                Spacer(Modifier.height(8.dp))
                if (aviso != null) Text(aviso!!, color = MaterialTheme.colorScheme.onSurfaceVariant)
                else if (texto.isBlank() && parcial.isBlank()) Text("Escuchando…", color = MaterialTheme.colorScheme.onSurfaceVariant)
                if (texto.isNotBlank()) Text(texto.trimEnd(), fontSize = 17.sp, lineHeight = 24.sp)
                if (parcial.isNotBlank()) Text(parcial, fontSize = 17.sp, fontStyle = FontStyle.Italic,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }

        // Marcadores
        if (marcas.isNotEmpty()) Row(Modifier.horizontalScroll(rememberScrollState()).padding(top = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            marcas.takeLast(12).forEach { mk -> AssistChip(onClick = {}, label = { Text("${mk.tipo.emoji} ${duracion(mk.seg)}") }) }
        }
        Row(Modifier.fillMaxWidth().padding(vertical = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            TipoMarca.entries.forEach { t ->
                FilledTonalButton(
                    onClick = {
                        RecordingService.marcar(ctx, t)
                        haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                    },
                    enabled = grabando && !pausado,
                    modifier = Modifier.weight(1f).height(52.dp)
                ) { Text("${t.emoji} ${t.nombre}", maxLines = 1) }
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton(
                onClick = { RecordingService.alternarPausa(ctx) }, enabled = grabando,
                modifier = Modifier.weight(1f).height(56.dp)
            ) { Text(if (pausado) "▶ Reanudar" else "⏸ Pausa", fontSize = 16.sp) }
            Button(
                onClick = { vm.terminarClase(id) },
                colors = ButtonDefaults.buttonColors(containerColor = Color(0xFFD64545)),
                modifier = Modifier.weight(2f).height(56.dp)
            ) { Text(if (c?.esDiario == true) "Terminar diario" else "Terminar clase", fontSize = 18.sp) }
        }
    }
}

/* ============================== Reproductor ============================== */

class Reproductor(file: File) {
    private val mp = MediaPlayer().apply { setDataSource(file.absolutePath); prepare() }
    var sonando by mutableStateOf(false); private set
    var pos by mutableLongStateOf(0L)
    val dur: Long = (mp.duration / 1000L).coerceAtLeast(1)

    /** Velocidad para repasar más rápido (el tono no cambia) */
    var velocidad by mutableFloatStateOf(1f); private set

    init { mp.setOnCompletionListener { sonando = false } }

    fun alternar() {
        if (sonando) mp.pause() else { mp.start(); aplicarVelocidad() }
        sonando = !sonando
    }

    fun siguienteVelocidad() {
        val opciones = listOf(1f, 1.25f, 1.5f, 1.75f, 2f)
        velocidad = opciones[(opciones.indexOf(velocidad) + 1) % opciones.size]
        if (sonando) aplicarVelocidad() // en pausa se aplica al reanudar (si no, empezaría a sonar solo)
    }

    private fun aplicarVelocidad() = runCatching { mp.playbackParams = mp.playbackParams.setSpeed(velocidad) }

    /** Saltar unos segundos hacia atrás o adelante */
    fun saltar(seg: Long) { actualizar(); ir(pos + seg) }

    fun ir(seg: Long) {
        val s = seg.coerceIn(0, dur)
        mp.seekTo((s * 1000).toInt())
        pos = s
        if (!sonando) alternar()
    }

    fun actualizar() { pos = mp.currentPosition / 1000L }
    fun liberar() = runCatching { mp.release() }
}

@Composable
fun rememberReproductor(file: File, activo: Boolean): Reproductor? {
    val r = remember(file.absolutePath, activo) {
        if (activo && file.exists() && file.length() > 44) runCatching { Reproductor(file) }.getOrNull() else null
    }
    DisposableEffect(r) { onDispose { r?.liberar() } }
    if (r != null) LaunchedEffect(r, r.sonando) {
        while (r.sonando) { r.actualizar(); delay(500) }
    }
    return r
}

@Composable
fun BarraReproductor(r: Reproductor) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        FilledTonalIconButton(onClick = { r.alternar() }) {
            if (r.sonando) Text("❚❚", fontWeight = FontWeight.Bold) else Icon(Icons.Filled.PlayArrow, "Reproducir")
        }
        Slider(
            value = r.pos.toFloat(), onValueChange = { r.pos = it.toLong() },
            onValueChangeFinished = { r.ir(r.pos) },
            valueRange = 0f..r.dur.toFloat(), modifier = Modifier.weight(1f).padding(horizontal = 8.dp)
        )
        Text("${duracion(r.pos)} / ${duracion(r.dur)}", style = MaterialTheme.typography.bodySmall)
        TextButton(onClick = { r.saltar(-10) }, contentPadding = PaddingValues(horizontal = 6.dp)) { Text("−10") }
        TextButton(onClick = { r.siguienteVelocidad() }, contentPadding = PaddingValues(horizontal = 6.dp)) {
            Text(if (r.velocidad == 1f) "1×" else "${r.velocidad}×".replace(".0×", "×"))
        }
    }
}

/* ================================ Detalle ================================ */

@Composable
fun DetalleScreen(vm: AppViewModel, id: String, volverA: Pantalla, seek: Long?) {
    val ctx = LocalContext.current
    val c = vm.clase(id) ?: run { vm.pantalla = volverA; return }
    BackHandler { vm.pantalla = volverA }
    val procesandoId by Progreso.claseId.collectAsState()
    val idGrabando by RecordingService.currentId.collectAsState()
    val cerrando = idGrabando == id // el servicio aún termina de guardar

    val v = vm.version
    val transcripcion = remember(v, id) { c.transcripcion.takeIf { it.exists() }?.readText() }
    val envivo = remember(v, id) { c.envivo.takeIf { it.exists() }?.readText() }
    val apuntes = remember(v, id) { c.apuntes.takeIf { it.exists() }?.readText() }
    val reporte = remember(v, id) { c.reporte.takeIf { it.exists() }?.readText() }
    val local = remember(v, id) { WhisperLocal.activa(ctx) }
    val hechaEnTablet = remember(v, id) { c.marcaLocal.exists() }
    val marcas = remember(v, id) { Marcas.leer(c) }
    val segmentos = remember(v, id) { Segmentos.leer(c) }
    val tareas = remember(v, id) { tareasDe(c) }
    var tab by remember(id) { mutableIntStateOf(0) }
    var borrar by remember { mutableStateOf(false) }
    var editando by remember { mutableStateOf(false) }
    val ocupado = procesandoId == id || cerrando
    val rep = rememberReproductor(c.audioReproducible, activo = !cerrando)
    LaunchedEffect(rep, seek) { if (rep != null && seek != null) rep.ir((seek - 2).coerceAtLeast(0)) }

    Scaffold(topBar = {
        BarraAtras((if (c.esDiario) "📓 " else "") + c.tituloVisible, { vm.pantalla = volverA }) {
            val doc = apuntes ?: transcripcion ?: envivo
            if (apuntes != null) TextButton(onClick = { vm.pdf(ctx, "${c.materia} ${c.tituloVisible}", apuntes) }) { Text("PDF") }
            if (doc != null) IconButton(onClick = { compartir(ctx, "${c.materia} · ${c.tituloVisible}", doc) }) {
                Icon(Icons.Filled.Share, "Compartir")
            }
            IconButton(onClick = { borrar = true }, enabled = !ocupado) { Icon(Icons.Filled.Delete, "Eliminar") }
        }
    }) { pad ->
        Column(Modifier.padding(pad).fillMaxSize()) {
            Column(Modifier.padding(horizontal = 16.dp, vertical = 6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text("${c.materia} · ${c.fechaTexto} · ${duracion(c.duracionSeg)}",
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                if (cerrando) Text("Guardando la grabación…", style = MaterialTheme.typography.bodySmall)
                if (rep != null) BarraReproductor(rep)
                if (marcas.isNotEmpty()) Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    marcas.forEach { mk ->
                        AssistChip(onClick = { rep?.ir((mk.seg - 15).coerceAtLeast(0)) },
                            label = { Text("${mk.tipo.emoji} ${duracion(mk.seg)}") })
                    }
                }
                Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (apuntes == null) {
                        Button(onClick = { vm.procesar(c, Accion.TODO) }, enabled = !ocupado && c.audio.exists()) { Text("Organizar con IA") }
                        if (local && transcripcion == null) OutlinedButton(onClick = { vm.procesar(c, Accion.TRANSCRIBIR) },
                            enabled = !ocupado && c.audio.exists()) { Text("Transcribir en la tablet") }
                        if (envivo != null) OutlinedButton(onClick = { vm.procesar(c, Accion.RAPIDO) }, enabled = !ocupado) {
                            Text("Rápido (sin subir audio)")
                        }
                    } else {
                        Button(onClick = { vm.procesar(c, Accion.ORGANIZAR) }, enabled = !ocupado) { Text("Reorganizar") }
                        OutlinedButton(onClick = { vm.procesar(c, Accion.REHACER) }, enabled = !ocupado && c.audio.exists()) {
                            Text("Transcribir de nuevo y organizar")
                        }
                    }
                }
                if (c.comprimido) Text("🗜 Audio comprimido para ahorrar espacio: se escucha igual, pero ya no se puede volver a transcribir.",
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                EstadoProceso(vm, soloClase = id)
            }

            TabRow(selectedTabIndex = tab) {
                Tab(selected = tab == 0, onClick = { tab = 0 }, text = { Text(if (c.esDiario) "Diario" else "Apuntes") })
                Tab(selected = tab == 1, onClick = { tab = 1 }, text = { Text("Transcripción") })
                Tab(selected = tab == 2, onClick = { tab = 2 }, text = { Text("En clase") })
                Tab(selected = tab == 3, onClick = { tab = 3 }, text = { Text("Reporte") })
            }

            Box(Modifier.weight(1f).fillMaxWidth()) {
                when (tab) {
                    0 -> if (apuntes != null) Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
                        if (tareas.isNotEmpty()) Column(Modifier.padding(start = 16.dp, end = 16.dp, top = 12.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Text("📌 Tareas de esta clase", fontWeight = FontWeight.Bold)
                            tareas.forEach { t ->
                                FilaTarea(t, hecha = t.clave in vm.hechas, onHecha = { vm.alternarHecha(t) },
                                    onCalendario = { agregarAlCalendario(ctx, t) }, mostrarMateria = false)
                            }
                        }
                        Markdown(apuntes, Modifier.fillMaxWidth(), desplazable = false)
                    } else Vacio("Todavía no hay apuntes. Se organizan solos al conectarte a Wi-Fi, o toca «Organizar con IA».")

                    1 -> if (transcripcion != null) Column(Modifier.fillMaxSize()) {
                        Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                            Text(if (hechaEnTablet) "📱 Hecha en la tablet, sin internet" else "", Modifier.weight(1f).padding(start = 8.dp),
                                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            TextButton(onClick = { editando = true }, enabled = !ocupado) {
                                Icon(Icons.Filled.Edit, null); Spacer(Modifier.width(4.dp)); Text("Corregir")
                            }
                        }
                        if (segmentos.isNotEmpty() && rep != null) ListaSegmentos(segmentos, rep)
                        else SelectionContainer { Text(transcripcion, Modifier.verticalScroll(rememberScrollState()).padding(16.dp)) }
                    } else Vacio(if (local) "Toca «Transcribir en la tablet»: se hace sin internet. Conviene dejar la tablet cargando."
                        else "La transcripción completa la hace la IA en casa.")

                    2 -> if (envivo != null) SelectionContainer {
                        Text(envivo, Modifier.verticalScroll(rememberScrollState()).padding(16.dp))
                    } else Vacio("No se guardó texto en vivo (falta el modelo de voz).")

                    else -> PestanaReporte(vm, c, reporte, puede = apuntes != null || transcripcion != null)
                }
            }
        }
    }

    if (borrar) AlertDialog(
        onDismissRequest = { borrar = false },
        title = { Text("¿Eliminar esta clase?") },
        text = { Text("Se borran el audio, la transcripción y los apuntes. No se puede deshacer.") },
        confirmButton = { TextButton(onClick = { borrar = false; vm.eliminarClase(c, volverA) }) { Text("Eliminar") } },
        dismissButton = { TextButton(onClick = { borrar = false }) { Text("Cancelar") } }
    )

    if (editando && transcripcion != null) {
        var texto by remember { mutableStateOf(transcripcion) }
        AlertDialog(
            onDismissRequest = { editando = false },
            title = { Text("Corregir transcripción") },
            text = { OutlinedTextField(texto, { texto = it }, Modifier.fillMaxWidth().heightIn(min = 200.dp, max = 420.dp)) },
            confirmButton = { TextButton(onClick = { vm.guardarTranscripcion(c, texto); editando = false }) { Text("Guardar") } },
            dismissButton = { TextButton(onClick = { editando = false }) { Text("Cancelar") } }
        )
    }
}

/** Transcripción por tiempos: tocar una frase lleva a ese momento del audio */
@Composable
private fun ListaSegmentos(segs: List<Segmento>, rep: Reproductor) {
    val estado = androidx.compose.foundation.lazy.rememberLazyListState()
    val actual = segs.indexOfLast { it.inicio <= rep.pos + 0.5 }
    LaunchedEffect(actual, rep.sonando) {
        if (rep.sonando && actual >= 0) estado.animateScrollToItem((actual - 2).coerceAtLeast(0))
    }
    androidx.compose.foundation.lazy.LazyColumn(state = estado, contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp)) {
        items(segs.size) { i ->
            val sg = segs[i]
            val esActual = i == actual && rep.sonando
            Row(
                Modifier.fillMaxWidth().clip(MaterialTheme.shapes.small)
                    .background(if (esActual) MaterialTheme.colorScheme.primaryContainer else Color.Transparent)
                    .clickable { rep.ir(sg.inicio.toLong()) }
                    .padding(horizontal = 6.dp, vertical = 6.dp)
            ) {
                Text(duracion(sg.inicio.toLong()), Modifier.width(52.dp), style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.primary)
                Text(sg.texto)
            }
        }
    }
}

/* ========================= Reporte con mi estilo ========================= */

@Composable
private fun PestanaReporte(vm: AppViewModel, c: Clase, reporte: String?, puede: Boolean) {
    val ctx = LocalContext.current
    var enfoque by remember(c.id) { mutableStateOf("") }
    var editando by remember { mutableStateOf(false) }
    var rehacer by remember { mutableStateOf(false) }
    val escribiendo = vm.reporteDe == c.id
    val revision = remember(reporte) { reporte?.let { Redaccion.revisar(it) } }
    val titulo = c.titulo.ifBlank { if (c.esDiario) "Análisis de mi práctica" else "Reporte de clase" }

    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        if (escribiendo) {
            LinearProgressIndicator(Modifier.fillMaxWidth())
            Text(vm.reporteProgreso, style = MaterialTheme.typography.bodySmall)
        }
        if (reporte == null || rehacer) {
            Text(if (c.esDiario) "Convierte tu diario en un análisis reflexivo listo para entregar."
                else "Convierte los apuntes en un reporte de clase listo para entregar, escrito con tus reglas de redacción.")
            OutlinedTextField(enfoque, { enfoque = it }, Modifier.fillMaxWidth(),
                label = { Text("Enfoque o indicación del profesor (opcional)") },
                placeholder = { Text(if (c.esDiario) "Ej. analízalo desde la teoría de Bourdieu" else "Ej. relaciónalo con Freire y mi comunidad") })
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(onClick = { rehacer = false; vm.escribirReporte(c, enfoque) }, enabled = puede && !escribiendo) {
                    Text(if (reporte == null) "Escribir reporte" else "Escribir de nuevo")
                }
                if (rehacer) TextButton(onClick = { rehacer = false }) { Text("Cancelar") }
            }
            if (!puede) Text("Primero organiza la clase con IA.", style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        if (reporte != null) {
            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(onClick = { vm.pdfTrabajo(ctx, c, titulo, reporte) }) { Text("PDF con portada") }
                OutlinedButton(onClick = { compartir(ctx, titulo, reporte) }) { Text("Compartir") }
                OutlinedButton(onClick = { editando = true }) { Text("Editar") }
                if (!rehacer) OutlinedButton(onClick = { rehacer = true }, enabled = !escribiendo) { Text("Rehacer") }
            }
            revision?.let { r ->
                Card(Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text(if (r.todoBien) "✓ Todos los párrafos cumplen tus reglas (${r.parrafos})"
                            else "Revisión de redacción: ${r.cumplen} de ${r.parrafos} párrafos cumplen",
                            fontWeight = FontWeight.Bold)
                        r.observaciones.take(8).forEach { o ->
                            Text("• Párrafo ${o.parrafo}: ${o.texto}", style = MaterialTheme.typography.bodySmall)
                        }
                        if (r.observaciones.size > 8) Text("… y ${r.observaciones.size - 8} más", style = MaterialTheme.typography.bodySmall)
                    }
                }
            }
            Markdown(reporte, Modifier.fillMaxWidth(), desplazable = false)
        }
    }

    if (editando && reporte != null) {
        var texto by remember { mutableStateOf(reporte) }
        AlertDialog(
            onDismissRequest = { editando = false },
            title = { Text("Editar reporte") },
            text = { OutlinedTextField(texto, { texto = it }, Modifier.fillMaxWidth().heightIn(min = 240.dp, max = 460.dp)) },
            confirmButton = { TextButton(onClick = { vm.guardarReporte(c, texto); editando = false }) { Text("Guardar") } },
            dismissButton = { TextButton(onClick = { editando = false }) { Text("Cancelar") } }
        )
    }
}
