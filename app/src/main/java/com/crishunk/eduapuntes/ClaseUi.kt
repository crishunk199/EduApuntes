package com.crishunk.eduapuntes

import android.media.MediaPlayer
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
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
    val c = vm.clase(id)
    val m = c?.let { vm.materia(it.materiaId) }
    BackHandler { vm.pantalla = Pantalla.Hoy } // la grabación sigue en segundo plano
    var notaRapida by remember { mutableStateOf(false) }

    Column(Modifier.fillMaxSize().padding(16.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Punto(m?.color ?: COLORES[0], 14)
            Spacer(Modifier.width(10.dp))
            Column(Modifier.weight(1f)) {
                Text((if (c?.esDiario == true) "📓 Diario · " else "") + (c?.materia ?: ""), style = MaterialTheme.typography.titleLarge)
                if (!c?.titulo.isNullOrBlank()) Text(c!!.titulo, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Box(Modifier.size(12.dp).clip(CircleShape).background(if (grabando) Color(0xFFD64545) else Color.Gray))
            Spacer(Modifier.width(8.dp))
            Text(duracion(seg), fontSize = 28.sp, fontWeight = FontWeight.Light)
        }
        Text("Se guarda el audio completo. Puedes apagar la pantalla.",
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
                    enabled = grabando,
                    modifier = Modifier.weight(1f).height(52.dp)
                ) { Text("${t.emoji} ${t.nombre}", maxLines = 1) }
            }
        }
        OutlinedButton(onClick = { notaRapida = true }, enabled = grabando, modifier = Modifier.fillMaxWidth().padding(bottom = 8.dp)) {
            Text("📝 Escribir una nota")
        }
        Button(
            onClick = { vm.terminarClase(id) },
            colors = ButtonDefaults.buttonColors(containerColor = Color(0xFFD64545)),
            modifier = Modifier.fillMaxWidth().height(56.dp)
        ) { Text(if (c?.esDiario == true) "Terminar diario" else "Terminar clase", fontSize = 18.sp) }
    }
    if (notaRapida) DialogoNota(onCancel = { notaRapida = false }) { t ->
        notaRapida = false
        if (c != null) Notas.agregar(c, seg, t)
    }
}

/** Notas escritas de la clase. La IA las toma en cuenta al organizar (toca «Reorganizar» después de cambiarlas). */
@Composable
fun EditorNotas(inicial: String, enabled: Boolean, guardar: (String) -> Unit) {
    var texto by remember(inicial) { mutableStateOf(inicial) }
    Column(Modifier.fillMaxSize().padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text("Escribe lo que quieras recordar de esta clase. La IA lo usa al organizar los apuntes; si los cambias, toca «Reorganizar».",
            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        OutlinedTextField(texto, { texto = it }, Modifier.fillMaxWidth().weight(1f), enabled = enabled,
            placeholder = { Text("Mis notas…") })
        Button(onClick = { guardar(texto) }, enabled = enabled && texto != inicial, modifier = Modifier.fillMaxWidth()) { Text("Guardar notas") }
    }
}

@Composable
private fun DialogoNota(onCancel: () -> Unit, onOk: (String) -> Unit) {
    var texto by remember { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = onCancel,
        title = { Text("Nota rápida") },
        text = {
            OutlinedTextField(texto, { texto = it }, Modifier.fillMaxWidth(), minLines = 3,
                placeholder = { Text("Se guarda con el minuto de la grabación") })
        },
        confirmButton = { TextButton(onClick = { onOk(texto) }, enabled = texto.isNotBlank()) { Text("Guardar") } },
        dismissButton = { TextButton(onClick = onCancel) { Text("Cancelar") } }
    )
}

/* ============================== Reproductor ============================== */

class Reproductor(file: File) {
    private val mp = MediaPlayer().apply { setDataSource(file.absolutePath); prepare() }
    var sonando by mutableStateOf(false); private set
    var pos by mutableLongStateOf(0L)
    val dur: Long = (mp.duration / 1000L).coerceAtLeast(1)

    init { mp.setOnCompletionListener { sonando = false } }

    fun alternar() {
        if (sonando) mp.pause() else mp.start()
        sonando = !sonando
    }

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
    val marcas = remember(v, id) { Marcas.leer(c) }
    val tareas = remember(v, id) { tareasDe(c) }
    val notas = remember(v, id) { Notas.leer(c) }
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
                        if (envivo != null) OutlinedButton(onClick = { vm.procesar(c, Accion.RAPIDO) }, enabled = !ocupado) {
                            Text("Rápido (sin subir audio)")
                        }
                    } else {
                        Button(onClick = { vm.procesar(c, Accion.ORGANIZAR) }, enabled = !ocupado) { Text("Reorganizar") }
                        OutlinedButton(onClick = { vm.procesar(c, Accion.TODO) }, enabled = !ocupado && c.audio.exists()) {
                            Text("Transcribir de nuevo y organizar")
                        }
                    }
                }
                EstadoProceso(vm, soloClase = id)
            }

            TabRow(selectedTabIndex = tab) {
                Tab(selected = tab == 0, onClick = { tab = 0 }, text = { Text(if (c.esDiario) "Diario" else "Apuntes") })
                Tab(selected = tab == 1, onClick = { tab = 1 }, text = { Text("Transcripción") })
                Tab(selected = tab == 2, onClick = { tab = 2 }, text = { Text("En clase") })
                Tab(selected = tab == 3, onClick = { tab = 3 }, text = { Text("Mis notas") })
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
                        Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp), horizontalArrangement = Arrangement.End) {
                            TextButton(onClick = { editando = true }, enabled = !ocupado) {
                                Icon(Icons.Filled.Edit, null); Spacer(Modifier.width(4.dp)); Text("Corregir")
                            }
                        }
                        SelectionContainer { Text(transcripcion, Modifier.verticalScroll(rememberScrollState()).padding(16.dp)) }
                    } else Vacio("La transcripción completa la hace la IA en casa.")

                    2 -> if (envivo != null) SelectionContainer {
                        Text(envivo, Modifier.verticalScroll(rememberScrollState()).padding(16.dp))
                    } else Vacio("No se guardó texto en vivo (falta el modelo de voz).")

                    else -> EditorNotas(notas, enabled = !ocupado) { vm.guardarNotas(c, it) }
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
