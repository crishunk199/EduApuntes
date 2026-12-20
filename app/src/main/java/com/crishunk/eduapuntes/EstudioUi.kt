package com.crishunk.eduapuntes

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Share
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.snapshots.SnapshotStateList
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.text.SimpleDateFormat
import java.util.Date

/** Barra de avance de un trabajo con IA en curso */
@Composable
private fun EnCurso(vm: AppViewModel, clave: String) {
    val msg = vm.enCurso[clave] ?: return
    Column(Modifier.fillMaxWidth().padding(vertical = 6.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        LinearProgressIndicator(Modifier.fillMaxWidth())
        Text(msg, style = MaterialTheme.typography.bodySmall)
    }
}

@Composable
private fun Explicacion(t: String) {
    Text(t, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
}

/* ============================ Pregúntale a tus apuntes ============================ */

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun PestanaPreguntar(vm: AppViewModel, m: Materia?, volverA: Pantalla) {
    val v = vm.version
    val f = vm.archivoChat(m)
    val mensajes = remember(v, f.path) { Conversacion.leer(f) }
    val clave = "chat:" + (m?.id ?: "todas")
    val pensando = clave in vm.enCurso
    var texto by remember { mutableStateOf("") }
    val lista = rememberLazyListState()
    LaunchedEffect(mensajes.size, pensando) { if (mensajes.isNotEmpty()) lista.animateScrollToItem(mensajes.size) }
    fun enviar(q: String) { if (q.isNotBlank() && !pensando) { vm.preguntar(m, q); texto = "" } }

    Column(Modifier.fillMaxSize()) {
        LazyColumn(Modifier.weight(1f).fillMaxWidth(), state = lista, contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)) {
            item {
                Explicacion("Pregunta lo que quieras de tus clases${if (m != null) " de ${m.nombre}" else ""}. La IA contesta solo con tus apuntes, transcripciones, notas y lecturas, y te dice de qué clase lo sacó (toca la fuente para ir al minuto exacto).")
                if (mensajes.isEmpty()) {
                    Spacer(Modifier.height(10.dp))
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        listOf(
                            "¿Qué autores hemos visto y qué propone cada uno?",
                            "Explícame el concepto más importante de la última clase",
                            "¿Qué dijo el profesor sobre la evaluación?",
                            "¿Qué tareas o lecturas dejaron?",
                        ).forEach { s -> SuggestionChip(onClick = { enviar(s) }, label = { Text(s) }) }
                    }
                } else TextButton(onClick = { vm.borrarChat(m) }, enabled = !pensando) { Text("Borrar conversación") }
            }
            items(mensajes) { msg -> Burbuja(vm, msg, volverA) }
            if (pensando) item { EnCurso(vm, clave) }
        }
        Row(Modifier.fillMaxWidth().padding(8.dp), verticalAlignment = Alignment.CenterVertically) {
            OutlinedTextField(texto, { texto = it }, Modifier.weight(1f), placeholder = { Text("Escribe tu pregunta…") }, maxLines = 4)
            IconButton(onClick = { enviar(texto) }, enabled = texto.isNotBlank() && !pensando) {
                Icon(Icons.AutoMirrored.Filled.Send, "Enviar")
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun Burbuja(vm: AppViewModel, msg: Mensaje, volverA: Pantalla) {
    val ctx = LocalContext.current
    Row(Modifier.fillMaxWidth(), horizontalArrangement = if (msg.deMi) Arrangement.End else Arrangement.Start) {
        Card(
            Modifier.fillMaxWidth(if (msg.deMi) 0.85f else 1f),
            colors = CardDefaults.cardColors(
                containerColor = if (msg.deMi) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceVariant)
        ) {
            if (msg.deMi) Text(msg.texto, Modifier.padding(12.dp))
            else Column {
                Markdown(msg.texto, Modifier.fillMaxWidth(), desplazable = false)
                if (msg.fuentes.isNotEmpty()) FlowRow(Modifier.padding(start = 12.dp, end = 12.dp, bottom = 8.dp),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    msg.fuentes.forEachIndexed { i, f ->
                        AssistChip(
                            onClick = { f.claseId?.let { vm.pantalla = Pantalla.Detalle(it, volverA, f.seg) } },
                            enabled = f.claseId != null && vm.clase(f.claseId) != null,
                            label = { Text("[${i + 1}] " + f.titulo, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                        )
                    }
                }
                TextButton(onClick = { compartir(ctx, "Respuesta de EduApuntes", msg.texto) }, Modifier.padding(start = 4.dp)) { Text("Compartir") }
            }
        }
    }
}

/* ================================ Tarjetas de repaso ================================ */

@Composable
fun PestanaRepaso(vm: AppViewModel, m: Materia) {
    val ctx = LocalContext.current
    val v = vm.version
    val mazo = remember(v, m.id) { Mazo.leer(vm.archivoMazo(m)) }
    val hoy = remember(mazo) { Mazo.pendientes(mazo) }
    var enSesion by remember(m.id) { mutableStateOf(false) }
    var mostrar by remember(m.id) { mutableStateOf(false) }
    var verTodas by remember(m.id) { mutableStateOf(false) }
    var hechasHoy by remember(m.id) { mutableIntStateOf(0) }
    val clave = "tarjetas:${m.id}"
    val clasesConApuntes = vm.clasesDe(m.id).count { it.tieneApuntes }

    // La primera vez se llenan solas con el glosario
    LaunchedEffect(m.id) { if (mazo.isEmpty() && clasesConApuntes > 0) vm.sincronizarGlosario(m) }

    val actual = hoy.firstOrNull()
    if (enSesion && actual != null) {
        Column(Modifier.fillMaxSize().padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = { enSesion = false; mostrar = false }) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Terminar") }
                Text("Quedan ${hoy.size} · repasadas $hechasHoy", Modifier.weight(1f))
                if (actual.nueva) AssistChip(onClick = {}, label = { Text("Nueva") })
            }
            Card(Modifier.fillMaxWidth().weight(1f).clickable { mostrar = true }) {
                Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(24.dp),
                    verticalArrangement = Arrangement.spacedBy(16.dp)) {
                    Text(actual.frente, fontSize = 22.sp, fontWeight = FontWeight.Medium, textAlign = TextAlign.Center,
                        modifier = Modifier.fillMaxWidth())
                    if (mostrar) {
                        HorizontalDivider()
                        Text(actual.reverso, fontSize = 18.sp, lineHeight = 26.sp)
                    } else Text("Piensa la respuesta y toca para verla", style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth())
                }
            }
            if (!mostrar) Button(onClick = { mostrar = true }, Modifier.fillMaxWidth().height(52.dp)) { Text("Mostrar respuesta") }
            else Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                listOf(1 to "Otra vez", 2 to "Difícil", 3 to "Bien", 4 to "Fácil").forEach { (g, n) ->
                    val color = when (g) { 1 -> Color(0xFFD64545); 2 -> Color(0xFFB58A2E); 3 -> Color(0xFF2E7D6B); else -> Color(0xFF3F6FB5) }
                    Button(
                        onClick = { vm.calificarTarjeta(m, actual, g); mostrar = false; hechasHoy++ },
                        colors = ButtonDefaults.buttonColors(containerColor = color, contentColor = Color.White),
                        contentPadding = PaddingValues(4.dp),
                        modifier = Modifier.weight(1f).height(60.dp)
                    ) {
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            Text(n, maxLines = 1)
                            Text(Fsrs.cuando(actual, g), style = MaterialTheme.typography.labelSmall)
                        }
                    }
                }
            }
        }
        return
    }

    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        item {
            Explicacion("Tarjetas con repetición espaciada (FSRS): la app te pregunta cada concepto justo antes de que se te olvide. Unos minutos al día bastan.")
        }
        item {
            Card(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(if (hoy.isEmpty()) "¡Al día! No hay tarjetas para hoy." else "Para hoy: ${hoy.size} tarjetas",
                        style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                    Text("${mazo.size} en total · ${mazo.count { it.nueva }} nuevas · ${mazo.count { !it.nueva && it.estabilidad >= 21 }} ya dominadas",
                        style = MaterialTheme.typography.bodySmall)
                    if (sesionCompleta(enSesion, hoy)) Text("Terminaste por hoy: repasaste $hechasHoy.", style = MaterialTheme.typography.bodySmall)
                    Button(onClick = { enSesion = true; mostrar = false }, enabled = hoy.isNotEmpty(), modifier = Modifier.fillMaxWidth()) {
                        Text("Empezar repaso")
                    }
                }
            }
        }
        item {
            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(onClick = {
                    val n = vm.sincronizarGlosario(m)
                    vm.aviso = if (n == 0) "No hay conceptos nuevos en el glosario." else "Se agregaron $n tarjetas del glosario."
                }) { Text("Agregar del glosario") }
                OutlinedButton(onClick = { vm.tarjetasIA(m) }, enabled = clave !in vm.enCurso && clasesConApuntes > 0) { Text("Crear 15 con IA") }
                OutlinedButton(onClick = { vm.exportarAnki(ctx, m) }, enabled = mazo.isNotEmpty()) { Text("Exportar a Anki") }
            }
            EnCurso(vm, clave)
        }
        if (mazo.isEmpty()) item {
            Explicacion(if (clasesConApuntes == 0) "Cuando tengas clases con apuntes, aquí aparecen sus conceptos como tarjetas." else "Toca «Agregar del glosario» o «Crear 15 con IA».")
        }
        if (mazo.isNotEmpty()) item {
            TextButton(onClick = { verTodas = !verTodas }) { Text(if (verTodas) "Ocultar tarjetas" else "Ver todas las tarjetas (${mazo.size})") }
        }
        if (verTodas) items(mazo, key = { it.id }) { t ->
            Card(Modifier.fillMaxWidth()) {
                Row(Modifier.padding(start = 14.dp, top = 8.dp, bottom = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(t.frente, fontWeight = FontWeight.Medium)
                        Text(t.reverso, style = MaterialTheme.typography.bodySmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
                        Text(if (t.nueva) "Nueva" else "Siguiente repaso: " + SimpleDateFormat("d MMM", ES_MX).format(Date(t.toca)),
                            style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.primary)
                    }
                    IconButton(onClick = { vm.borrarTarjeta(m, t) }) { Icon(Icons.Filled.Delete, "Borrar tarjeta") }
                }
            }
        }
    }
}

private fun sesionCompleta(enSesion: Boolean, hoy: List<Tarjeta>) = enSesion && hoy.isEmpty()

/* ==================================== Examen ==================================== */

@Composable
fun PestanaExamen(vm: AppViewModel, m: Materia) {
    val v = vm.version
    val historial = remember(v, m.id) { Examenes.leer(vm.archivoExamenes(m)).reversed() }
    val preguntas = vm.examen[m.id]
    val clave = "examen:${m.id}"
    val ocupado = clave in vm.enCurso
    var n by remember { mutableIntStateOf(10) }
    var abierto by remember(m.id) { mutableStateOf<Long?>(null) }
    var vistos by remember(m.id) { mutableIntStateOf(historial.size) }
    // Al terminar de calificar se abre el resultado nuevo
    LaunchedEffect(historial.size) { if (historial.size > vistos) abierto = historial.firstOrNull()?.fecha; vistos = historial.size }

    if (preguntas != null) {
        val respuestas = remember(preguntas) { mutableStateListOf(*Array(preguntas.size) { "" }) }
        EnExamen(vm, m, preguntas, respuestas, ocupado, clave)
        return
    }

    val errores = remember(historial) { Examenes.errores(historial.reversed()) }
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        item {
            Explicacion("Un examen de práctica hecho con tus apuntes: opción múltiple y preguntas abiertas que la IA califica y te dice qué te faltó.")
        }
        item {
            Card(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("¿Cuántas preguntas?", fontWeight = FontWeight.Medium)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        listOf(5, 10, 15, 20).forEach { k -> FilterChip(selected = n == k, onClick = { n = k }, label = { Text("$k") }) }
                    }
                    Button(onClick = { vm.generarExamen(m, n, false) }, enabled = !ocupado, modifier = Modifier.fillMaxWidth()) {
                        Text("Hacer examen de práctica")
                    }
                    if (errores.isNotEmpty()) OutlinedButton(onClick = { vm.generarExamen(m, n, true) }, enabled = !ocupado,
                        modifier = Modifier.fillMaxWidth()) { Text("Examen de lo que fallé (${errores.size})") }
                    EnCurso(vm, clave)
                }
            }
        }
        if (historial.isNotEmpty()) {
            item { Titulo("Mis resultados") }
            item {
                val prom = historial.take(5).map { it.calificacion }.average()
                Explicacion("Promedio de los últimos ${minOf(5, historial.size)}: %.1f".format(prom))
            }
        }
        items(historial, key = { it.fecha }) { r ->
            val color = when { r.calificacion >= 8 -> Color(0xFF2E7D6B); r.calificacion >= 6 -> Color(0xFFB58A2E); else -> Color(0xFFD64545) }
            Card(Modifier.fillMaxWidth().clickable { abierto = if (abierto == r.fecha) null else r.fecha }) {
                Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("%.1f".format(r.calificacion), fontSize = 26.sp, fontWeight = FontWeight.Bold, color = color)
                        Spacer(Modifier.width(12.dp))
                        Column(Modifier.weight(1f)) {
                            Text("${r.detalles.count { it.bien }} de ${r.detalles.size} bien")
                            Text(r.fechaTexto, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        Text(if (abierto == r.fecha) "▲" else "▼")
                    }
                    if (abierto == r.fecha) r.detalles.forEachIndexed { i, d ->
                        HorizontalDivider()
                        Text("${i + 1}. ${d.pregunta.enunciado}", fontWeight = FontWeight.Medium)
                        Text((if (d.bien) "✓ " else "✗ ") + "Tu respuesta: " + d.tuRespuesta.ifBlank { "(en blanco)" },
                            color = if (d.bien) Color(0xFF2E7D6B) else Color(0xFFD64545))
                        if (d.pregunta.abierta) Text("Puntos: %.0f/10 · %s".format(d.puntos * 10, d.comentario), style = MaterialTheme.typography.bodySmall)
                        else if (!d.bien) Text(d.comentario, style = MaterialTheme.typography.bodySmall)
                        if (d.pregunta.abierta && d.pregunta.respuesta.isNotBlank()) Text("Respuesta modelo: " + d.pregunta.respuesta, style = MaterialTheme.typography.bodySmall)
                        if (d.pregunta.explicacion.isNotBlank()) Text(d.pregunta.explicacion, style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
        }
    }
}

@Composable
private fun EnExamen(vm: AppViewModel, m: Materia, preguntas: List<Pregunta>, respuestas: SnapshotStateList<String>, ocupado: Boolean, clave: String) {
    var salir by remember { mutableStateOf(false) }
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        item {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Examen de ${m.nombre}", style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
                TextButton(onClick = { salir = true }, enabled = !ocupado) { Text("Salir") }
            }
            Explicacion("Contestadas: ${respuestas.count { it.isNotBlank() }} de ${preguntas.size}")
        }
        itemsIndexed(preguntas) { i, p ->
            Card(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text("${i + 1}. ${p.enunciado}", fontWeight = FontWeight.Medium)
                    if (p.abierta) OutlinedTextField(respuestas[i], { respuestas[i] = it }, Modifier.fillMaxWidth(),
                        placeholder = { Text("Tu respuesta") }, minLines = 2, enabled = !ocupado)
                    else p.opciones.forEachIndexed { k, op ->
                        Row(Modifier.fillMaxWidth().selectable(selected = respuestas[i] == "$k", enabled = !ocupado) { respuestas[i] = "$k" }
                            .padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                            RadioButton(selected = respuestas[i] == "$k", onClick = null, enabled = !ocupado)
                            Spacer(Modifier.width(8.dp))
                            Text(op)
                        }
                    }
                }
            }
        }
        item {
            Button(onClick = { vm.entregarExamen(m, respuestas.toList()) }, enabled = !ocupado, modifier = Modifier.fillMaxWidth().height(52.dp)) {
                Text("Entregar y calificar")
            }
            EnCurso(vm, clave)
            Spacer(Modifier.height(24.dp))
        }
    }
    if (salir) AlertDialog(
        onDismissRequest = { salir = false },
        title = { Text("¿Salir del examen?") },
        text = { Text("Se pierden tus respuestas de este examen.") },
        confirmButton = { TextButton(onClick = { salir = false; vm.cancelarExamen(m) }) { Text("Salir") } },
        dismissButton = { TextButton(onClick = { salir = false }) { Text("Seguir contestando") } }
    )
}

/* ============================== Trabajos de la UPN ============================== */

@Composable
fun PestanaTrabajos(vm: AppViewModel, m: Materia) {
    val ctx = LocalContext.current
    val v = vm.version
    val lista = remember(v, m.id) { Trabajos.lista(vm.dirTrabajos(m)) }
    var tipo by remember { mutableStateOf(TipoTrabajo.PLANEACION) }
    var tema by remember { mutableStateOf("") }
    var indicaciones by remember { mutableStateOf("") }
    var abierto by remember(m.id) { mutableStateOf<Trabajo?>(null) }
    var borrar by remember { mutableStateOf<Trabajo?>(null) }
    val clave = "trabajo:${m.id}"

    abierto?.let { t ->
        if (!t.archivo.exists()) { abierto = null; return@let }
        val md = remember(t.archivo.path, v) { t.archivo.readText() }
        Column(Modifier.fillMaxSize()) {
            Row(Modifier.padding(horizontal = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = { abierto = null }) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Volver") }
                Text(t.titulo, Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                TextButton(onClick = { vm.pdf(ctx, t.titulo, md) }) { Text("PDF") }
                IconButton(onClick = { compartir(ctx, t.titulo, md) }) { Icon(Icons.Filled.Share, "Compartir") }
            }
            Markdown(md, Modifier.weight(1f).fillMaxWidth())
        }
        return
    }

    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        item {
            Explicacion("La IA arma un borrador con lo que viste en clase y los autores de la materia. Úsalo como punto de partida: revísalo, verifica las referencias y escríbelo con tu propia voz.")
        }
        item {
            Card(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        TipoTrabajo.entries.forEach { t -> FilterChip(selected = tipo == t, onClick = { tipo = t }, label = { Text(t.nombre) }) }
                    }
                    Explicacion(tipo.descripcion)
                    OutlinedTextField(tema, { tema = it }, Modifier.fillMaxWidth(), singleLine = true,
                        label = { Text(if (tipo == TipoTrabajo.PLANEACION) "Tema y grado (ej. fracciones, 4.º de primaria)" else "Tema") })
                    OutlinedTextField(indicaciones, { indicaciones = it }, Modifier.fillMaxWidth(), minLines = 2,
                        label = { Text("Indicaciones del profesor (opcional)") })
                    Button(onClick = { vm.generarTrabajo(m, tipo, tema, indicaciones) }, enabled = clave !in vm.enCurso,
                        modifier = Modifier.fillMaxWidth()) { Text("Generar borrador") }
                    EnCurso(vm, clave)
                }
            }
        }
        if (lista.isNotEmpty()) item { Titulo("Mis borradores") }
        items(lista, key = { it.archivo.path }) { t ->
            Card(Modifier.fillMaxWidth().clickable { abierto = t }) {
                Row(Modifier.padding(start = 14.dp, top = 6.dp, bottom = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(t.titulo, fontWeight = FontWeight.Medium, maxLines = 2, overflow = TextOverflow.Ellipsis)
                        Text(SimpleDateFormat("d MMM yyyy, HH:mm", ES_MX).format(Date(t.fecha)), style = MaterialTheme.typography.bodySmall)
                    }
                    IconButton(onClick = { borrar = t }) { Icon(Icons.Filled.Delete, "Borrar") }
                }
            }
        }
    }
    borrar?.let { t ->
        AlertDialog(
            onDismissRequest = { borrar = null },
            title = { Text("¿Borrar este borrador?") },
            text = { Text(t.titulo) },
            confirmButton = { TextButton(onClick = { borrar = null; vm.borrarArchivo(t.archivo) }) { Text("Borrar") } },
            dismissButton = { TextButton(onClick = { borrar = null }) { Text("Cancelar") } }
        )
    }
}

/* ==================================== Lecturas ==================================== */

@Composable
fun PestanaLecturas(vm: AppViewModel, m: Materia) {
    val ctx = LocalContext.current
    val v = vm.version
    val lista = remember(v, m.id) { vm.lecturas(m) }
    var abierta by remember(m.id) { mutableStateOf<Lectura?>(null) }
    var borrar by remember { mutableStateOf<Lectura?>(null) }
    val clave = "lectura:${m.id}"
    val ocupado = clave in vm.enCurso
    val elegir = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri -> if (uri != null) vm.importarLectura(m, uri) }

    abierta?.let { l ->
        if (!l.dir.exists()) { abierta = null; return@let }
        val resumen = remember(l.id, v) { l.resumen() }
        Column(Modifier.fillMaxSize()) {
            Row(Modifier.padding(horizontal = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = { abierta = null }) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Volver") }
                Text(l.nombre, Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                if (resumen != null) {
                    TextButton(onClick = { vm.pdf(ctx, "Lectura ${l.nombre}", "# ${l.nombre}\n\n$resumen") }) { Text("PDF") }
                    IconButton(onClick = { compartir(ctx, l.nombre, resumen) }) { Icon(Icons.Filled.Share, "Compartir") }
                }
            }
            Column(Modifier.padding(horizontal = 16.dp)) {
                Explicacion("${l.paginas} páginas · ${l.palabras} palabras")
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(onClick = { vm.resumirLectura(m, l) }, enabled = !ocupado) { Text(if (resumen == null) "Resumir con IA" else "Volver a resumir") }
                }
                EnCurso(vm, clave)
            }
            if (resumen != null) Markdown(resumen, Modifier.weight(1f).fillMaxWidth())
            else Text(l.texto().take(4000), Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(16.dp),
                style = MaterialTheme.typography.bodySmall)
        }
        return
    }

    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        item {
            Explicacion("Sube las lecturas de la materia en PDF (antologías, artículos). La IA las resume, las relaciona con tus clases y después puedes preguntarles en «Preguntar». Los PDF escaneados como foto no se pueden leer.")
            Spacer(Modifier.height(8.dp))
            Button(onClick = { elegir.launch(arrayOf("application/pdf")) }, enabled = !ocupado) { Text("Agregar lectura en PDF") }
            EnCurso(vm, clave)
        }
        if (lista.isEmpty()) item { Explicacion("Todavía no hay lecturas en esta materia.") }
        items(lista, key = { it.id }) { l ->
            Card(Modifier.fillMaxWidth().clickable { abierta = l }) {
                Row(Modifier.padding(start = 14.dp, top = 6.dp, bottom = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(l.nombre, fontWeight = FontWeight.Medium, maxLines = 2, overflow = TextOverflow.Ellipsis)
                        Text("${l.paginas} páginas · " + if (l.resumen() != null) "✓ Resumida" else "Sin resumen",
                            style = MaterialTheme.typography.bodySmall)
                    }
                    IconButton(onClick = { borrar = l }) { Icon(Icons.Filled.Delete, "Borrar") }
                }
            }
        }
    }
    borrar?.let { l ->
        AlertDialog(
            onDismissRequest = { borrar = null },
            title = { Text("¿Quitar esta lectura?") },
            text = { Text("Se borran su texto y su resumen de la app (tu PDF original no se toca).") },
            confirmButton = { TextButton(onClick = { borrar = null; vm.borrarArchivo(l.dir) }) { Text("Quitar") } },
            dismissButton = { TextButton(onClick = { borrar = null }) { Text("Cancelar") } }
        )
    }
}

/* ============================ Pantalla: preguntar a todo ============================ */

@Composable
fun PreguntarScreen(vm: AppViewModel, abrirMenu: () -> Unit) {
    Scaffold(topBar = { BarraMenu("Pregúntale a tus apuntes", abrirMenu, subtitulo = "Todas las materias") }) { pad ->
        Box(Modifier.padding(pad).fillMaxSize()) { PestanaPreguntar(vm, null, Pantalla.Preguntar) }
    }
}
