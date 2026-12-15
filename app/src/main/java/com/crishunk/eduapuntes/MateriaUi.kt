package com.crishunk.eduapuntes

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Share
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp

/* =============================== Materia =============================== */

@Composable
fun MateriaScreen(vm: AppViewModel, id: String, abrirMenu: () -> Unit) {
    val ctx = LocalContext.current
    val m = vm.materia(id) ?: run { vm.pantalla = Pantalla.Hoy; return }
    val grabando by RecordingService.recording.collectAsState()
    var tab by remember(id) { mutableIntStateOf(0) }
    var tema by remember { mutableStateOf(false) }
    var menu by remember { mutableStateOf(false) }
    var editar by remember { mutableStateOf(false) }
    val v = vm.version
    val clases = vm.clasesDe(m.id)
    val minutos = clases.sumOf { it.duracionSeg } / 60
    val pestanas = listOf("Clases", "Repasar", "Guía", "Glosario", "Autores", "Tareas")

    Scaffold(
        topBar = {
            BarraMenu(m.nombre, abrirMenu,
                subtitulo = listOf(m.semestre, if (m.archivada) "Archivada" else null, "${clases.size} clases · $minutos min")
                    .filter { !it.isNullOrBlank() }.joinToString(" · ")) {
                Box {
                    IconButton(onClick = { menu = true }) { Icon(Icons.Filled.MoreVert, "Más") }
                    DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                        DropdownMenuItem(text = { Text("Compartir todos los apuntes") }, onClick = {
                            menu = false; compartir(ctx, "Apuntes de ${m.nombre}", vm.apuntesDeMateria(m))
                        })
                        DropdownMenuItem(text = { Text("PDF con todos los apuntes") }, onClick = {
                            menu = false; vm.pdf(ctx, "Apuntes ${m.nombre}", vm.apuntesDeMateria(m))
                        })
                        DropdownMenuItem(text = { Text("Editar materia") }, onClick = { menu = false; editar = true })
                        DropdownMenuItem(
                            text = { Text(if (m.archivada) "Restaurar (volver a activas)" else "Archivar (ya pasé este curso)") },
                            onClick = { menu = false; vm.archivar(m, !m.archivada) })
                    }
                }
            }
        },
        floatingActionButton = {
            if (tab == 0 && !m.archivada && !grabando) ExtendedFloatingActionButton(
                onClick = { tema = true },
                containerColor = Color(m.color), contentColor = Color.White,
                icon = { Icon(Icons.Filled.Add, null) }, text = { Text("Grabar clase") }
            )
        }
    ) { pad ->
        Column(Modifier.padding(pad).fillMaxSize()) {
            ScrollableTabRow(selectedTabIndex = tab, edgePadding = 8.dp) {
                pestanas.forEachIndexed { i, t -> Tab(selected = tab == i, onClick = { tab = i }, text = { Text(t) }) }
            }
            Box(Modifier.weight(1f).fillMaxWidth()) {
                when (tab) {
                    0 -> PestanaClases(vm, m, clases)
                    1 -> PestanaRepaso(vm, m, clases, v)
                    2 -> PestanaGuia(vm, m, v)
                    3 -> PestanaGlosario(vm, m, clases)
                    4 -> PestanaAutores(m, clases)
                    else -> PestanaTareas(vm, clases)
                }
            }
        }
    }

    if (tema) DialogoTema(m, diario = false, onCancel = { tema = false }) { t, tipo -> tema = false; vm.empezarClase(m, t, tipo) }
    if (editar) DialogoMateria(m, onCancel = { editar = false }) { n, s, col, a ->
        editar = false; vm.editarMateria(m.copy(nombre = n, semestre = s, color = col, asesor = a))
    }
}

@Composable
private fun PestanaClases(vm: AppViewModel, m: Materia, clases: List<Clase>) {
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        item { EstadoProceso(vm) }
        if (clases.isEmpty()) item {
            Text(if (m.archivada) "Este curso no tiene clases guardadas." else "Aún no hay clases. Toca «Grabar clase» cuando empiece.",
                color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        items(clases, key = { it.id }) { c -> TarjetaClase(vm, c, false) { vm.pantalla = Pantalla.Detalle(c.id, Pantalla.Materia(m.id)) } }
        item { Spacer(Modifier.height(72.dp)) }
    }
}

@Composable
private fun PestanaGuia(vm: AppViewModel, m: Materia, version: Int) {
    val ctx = LocalContext.current
    val guia = remember(version, m.id) { vm.guia(m) }
    val generando = vm.guiaDe == m.id
    Column(Modifier.fillMaxSize()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            if (guia == null && !generando) Text(
                "La guía junta los apuntes de todas las clases de la materia y arma: panorama del curso, temas, conceptos, autores, posibles preguntas de examen con respuesta y un plan de repaso de 5 días.",
                style = MaterialTheme.typography.bodySmall)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(onClick = { vm.generarGuia(m) }, enabled = !generando && vm.guiaDe == null) {
                    Text(if (guia == null) "Generar guía de estudio" else "Actualizar guía")
                }
                if (guia != null) {
                    OutlinedButton(onClick = { vm.pdf(ctx, "Guia ${m.nombre}", guia) }) { Text("PDF") }
                    IconButton(onClick = { compartir(ctx, "Guía de ${m.nombre}", guia) }) { Icon(Icons.Filled.Share, "Compartir") }
                }
            }
            if (generando) {
                LinearProgressIndicator(Modifier.fillMaxWidth())
                Text(vm.guiaProgreso, style = MaterialTheme.typography.bodySmall)
            }
        }
        if (guia != null) Markdown(guia, Modifier.weight(1f).fillMaxWidth())
    }
}

@Composable
private fun PestanaGlosario(vm: AppViewModel, m: Materia, clases: List<Clase>) {
    val ctx = LocalContext.current
    val todos = remember(clases) { glosario(clases) }
    var filtro by remember { mutableStateOf("") }
    val lista = if (filtro.isBlank()) todos else todos.filter { sinAcentos(it.nombre).contains(sinAcentos(filtro)) }
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        item {
            Row(verticalAlignment = Alignment.CenterVertically) {
                OutlinedTextField(filtro, { filtro = it }, label = { Text("Buscar concepto") }, singleLine = true, modifier = Modifier.weight(1f))
                if (todos.isNotEmpty()) TextButton(onClick = { vm.pdf(ctx, "Glosario ${m.nombre}", glosarioMd(m, todos)) }) { Text("PDF") }
            }
            Text("${todos.size} conceptos de ${clases.count { it.tieneApuntes }} clases",
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        if (todos.isEmpty()) item { Text("El glosario se llena solo con los conceptos de cada clase organizada.", color = MaterialTheme.colorScheme.onSurfaceVariant) }
        items(lista, key = { it.nombre }) { c ->
            Card(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(14.dp)) {
                    Text(c.nombre, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.primary)
                    c.definiciones.reversed().forEach { (def, clase) ->
                        Text(def, modifier = Modifier.padding(top = 4.dp))
                        Text(clase.tituloVisible, style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.clickable { vm.pantalla = Pantalla.Detalle(clase.id, Pantalla.Materia(m.id)) })
                    }
                }
            }
        }
    }
}

private fun glosarioMd(m: Materia, lista: List<Concepto>) = buildString {
    appendLine("# Glosario: ${m.nombre}")
    appendLine()
    lista.forEach { c -> appendLine("- **${c.nombre}**: ${c.definiciones.last().first}") }
}

@Composable
private fun PestanaAutores(m: Materia, clases: List<Clase>) {
    val ctx = LocalContext.current
    val refs = remember(clases) { referencias(clases) }
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        item {
            Text("Referencias en APA 7 de los autores que se mencionaron en clase. Verifica cada una en la biblioteca o en Google Académico antes de usarla en un trabajo: la IA puede equivocarse en años o títulos.",
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            if (refs.isNotEmpty()) TextButton(onClick = {
                compartir(ctx, "Referencias de ${m.nombre}", refs.joinToString("\n\n") { limpiar(it.texto).replace("*", "") })
            }) { Text("Copiar todas") }
        }
        if (refs.isEmpty()) item { Text("Aún no hay autores registrados en esta materia.", color = MaterialTheme.colorScheme.onSurfaceVariant) }
        items(refs) { r ->
            Card(Modifier.fillMaxWidth().clickable { compartir(ctx, "Referencia", limpiar(r.texto).replace("*", "")) }) {
                Column(Modifier.padding(14.dp)) {
                    Text(limpiar(r.texto).replace("*", ""))
                    Text("Mencionado en: " + r.clases.joinToString(", ") { it.tituloVisible },
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(top = 4.dp))
                }
            }
        }
    }
}

@Composable
private fun PestanaTareas(vm: AppViewModel, clases: List<Clase>) {
    val ctx = LocalContext.current
    val tareas = remember(clases) { clases.flatMap { tareasDe(it) } }
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        if (tareas.isEmpty()) item { Text("No se han detectado tareas en esta materia.", color = MaterialTheme.colorScheme.onSurfaceVariant) }
        items(tareas) { t ->
            FilaTarea(t, hecha = t.clave in vm.hechas, onHecha = { vm.alternarHecha(t) },
                onCalendario = { agregarAlCalendario(ctx, t) }, mostrarMateria = false)
        }
    }
}

/* =========================== Administrar materias ========================== */

@Composable
fun MateriasScreen(vm: AppViewModel, abrirMenu: () -> Unit) {
    var nueva by remember { mutableStateOf(false) }
    var editar by remember { mutableStateOf<Materia?>(null) }
    var borrar by remember { mutableStateOf<Materia?>(null) }

    Scaffold(
        topBar = { BarraMenu("Mis materias", abrirMenu) },
        floatingActionButton = {
            ExtendedFloatingActionButton(onClick = { nueva = true }, icon = { Icon(Icons.Filled.Add, null) }, text = { Text("Agregar materia") })
        }
    ) { pad ->
        LazyColumn(Modifier.padding(pad).fillMaxSize(), contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)) {
            item {
                Text("Agrega las materias del semestre y luego su horario en ☰ → Mi horario. Cuando termines un curso, archívalo: sus clases y apuntes se guardan en «Cursos archivados».",
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            if (vm.activas.isEmpty()) item { Text("No hay materias activas.", Modifier.padding(top = 16.dp)) }
            items(vm.activas, key = { it.id }) { m ->
                FilaMateria(vm, m,
                    onClick = { vm.pantalla = Pantalla.Materia(m.id) },
                    acciones = {
                        IconButton(onClick = { editar = m }) { Icon(Icons.Filled.Edit, "Editar") }
                        TextButton(onClick = { vm.archivar(m, true) }) { Text("Archivar") }
                    })
            }
            item { Spacer(Modifier.height(72.dp)) }
        }
    }

    if (nueva) DialogoMateria(null, onCancel = { nueva = false }) { n, s, c, a -> nueva = false; vm.agregarMateria(n, s, c, a) }
    editar?.let { m ->
        DialogoMateria(m, onCancel = { editar = null }, onEliminar = { editar = null; borrar = m }) { n, s, c, a ->
            editar = null; vm.editarMateria(m.copy(nombre = n, semestre = s, color = c, asesor = a))
        }
    }
    borrar?.let { m -> ConfirmarBorrarMateria(vm, m) { borrar = null } }
}

@Composable
fun ArchivadasScreen(vm: AppViewModel, abrirMenu: () -> Unit) {
    var borrar by remember { mutableStateOf<Materia?>(null) }
    val grupos = vm.archivadas.groupBy { it.semestre.ifBlank { "Sin semestre" } }
    Scaffold(topBar = { BarraMenu("Cursos archivados", abrirMenu) }) { pad ->
        LazyColumn(Modifier.padding(pad).fillMaxSize(), contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)) {
            if (grupos.isEmpty()) item {
                Text("Aquí aparecerán las materias que archives al terminar cada semestre.",
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            grupos.forEach { (sem, lista) ->
                item(key = "h$sem") { Titulo(sem) }
                items(lista, key = { it.id }) { m ->
                    FilaMateria(vm, m,
                        onClick = { vm.pantalla = Pantalla.Materia(m.id) },
                        acciones = {
                            TextButton(onClick = { vm.archivar(m, false) }) { Text("Restaurar") }
                            IconButton(onClick = { borrar = m }) { Icon(Icons.Filled.Delete, "Eliminar") }
                        })
                }
            }
        }
    }
    borrar?.let { m -> ConfirmarBorrarMateria(vm, m) { borrar = null } }
}

@Composable
fun FilaMateria(vm: AppViewModel, m: Materia, onClick: () -> Unit, acciones: @Composable RowScope.() -> Unit) {
    val n = vm.clasesDe(m.id).size
    Card(Modifier.fillMaxWidth().clickable(onClick = onClick)) {
        Row(Modifier.padding(start = 16.dp, end = 4.dp, top = 8.dp, bottom = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Punto(m.color, 14)
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(m.nombre, fontWeight = FontWeight.Medium)
                Text(listOf(m.semestre, "$n clases", m.horario.joinToString(", ") { it.texto })
                    .filter { it.isNotBlank() }.joinToString(" · "),
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            acciones()
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun DialogoMateria(
    inicial: Materia?,
    onCancel: () -> Unit,
    onEliminar: (() -> Unit)? = null,
    onOk: (String, String, Long, String) -> Unit,
) {
    var nombre by remember { mutableStateOf(inicial?.nombre ?: "") }
    var semestre by remember { mutableStateOf(inicial?.semestre ?: "") }
    var asesor by remember { mutableStateOf(inicial?.asesor ?: "") }
    var color by remember { mutableStateOf(inicial?.color ?: COLORES.random()) }
    AlertDialog(
        onDismissRequest = onCancel,
        title = { Text(if (inicial == null) "Nueva materia" else "Editar materia") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedTextField(nombre, { nombre = it }, label = { Text("Nombre") }, singleLine = true)
                OutlinedTextField(semestre, { semestre = it }, label = { Text("Semestre (ej. 3.er semestre)") }, singleLine = true)
                OutlinedTextField(asesor, { asesor = it }, label = { Text("Asesor(a) o maestro(a)") }, singleLine = true,
                    supportingText = { Text("Sale en la portada de los trabajos en PDF") })
                Text("Color", style = MaterialTheme.typography.labelLarge)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    COLORES.forEach { c ->
                        Box(
                            Modifier.size(34.dp).clip(CircleShape).background(Color(c))
                                .border(if (c == color) 3.dp else 0.dp, MaterialTheme.colorScheme.onSurface, CircleShape)
                                .clickable { color = c }
                        )
                    }
                }
                if (onEliminar != null) TextButton(onClick = onEliminar) {
                    Text("Eliminar materia y sus clases", color = MaterialTheme.colorScheme.error)
                }
            }
        },
        confirmButton = { Button(onClick = { onOk(nombre.trim(), semestre.trim(), color, asesor.trim()) }, enabled = nombre.isNotBlank()) { Text("Guardar") } },
        dismissButton = { TextButton(onClick = onCancel) { Text("Cancelar") } }
    )
}

@Composable
fun ConfirmarBorrarMateria(vm: AppViewModel, m: Materia, cerrar: () -> Unit) {
    val n = vm.clasesDe(m.id).size
    AlertDialog(
        onDismissRequest = cerrar,
        title = { Text("¿Eliminar ${m.nombre}?") },
        text = { Text(if (n == 0) "No tiene clases guardadas." else "Se borrarán también sus $n clases con audio y apuntes. Si solo ya pasaste el curso, mejor archívala.") },
        confirmButton = { TextButton(onClick = { cerrar(); vm.eliminarMateria(m) }) { Text("Eliminar", color = MaterialTheme.colorScheme.error) } },
        dismissButton = { TextButton(onClick = cerrar) { Text("Cancelar") } }
    )
}

/* ================================ Horario ================================ */

@Composable
fun HorarioScreen(vm: AppViewModel, abrirMenu: () -> Unit) {
    var agregar by remember { mutableStateOf(false) }
    val bloques = vm.activas.flatMap { m -> m.horario.map { m to it } }
    Scaffold(
        topBar = { BarraMenu("Mi horario", abrirMenu) },
        floatingActionButton = {
            if (vm.activas.isNotEmpty()) ExtendedFloatingActionButton(onClick = { agregar = true },
                icon = { Icon(Icons.Filled.Add, null) }, text = { Text("Agregar clase al horario") })
        }
    ) { pad ->
        LazyColumn(Modifier.padding(pad).fillMaxSize(), contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)) {
            item {
                Text("Con tu horario, la pantalla Hoy te muestra la materia que toca y la grabas con un solo toque.",
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            if (vm.activas.isEmpty()) item { Text("Primero agrega tus materias.") }
            (1..7).forEach { dia ->
                val delDia = bloques.filter { it.second.dia == dia }.sortedBy { it.second.desde }
                if (delDia.isNotEmpty()) {
                    item(key = "d$dia") { Titulo(DIAS[dia - 1], Modifier.padding(top = 8.dp)) }
                    items(delDia) { (m, b) ->
                        Card(Modifier.fillMaxWidth()) {
                            Row(Modifier.padding(start = 16.dp, end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                                Punto(m.color, 12)
                                Spacer(Modifier.width(12.dp))
                                Text("${b.inicio}–${b.fin}", fontWeight = FontWeight.Medium, modifier = Modifier.width(110.dp))
                                Text(m.nombre, Modifier.weight(1f))
                                IconButton(onClick = { vm.quitarBloque(m, b) }) { Icon(Icons.Filled.Delete, "Quitar") }
                            }
                        }
                    }
                }
            }
            item { Spacer(Modifier.height(72.dp)) }
        }
    }
    if (agregar) DialogoBloque(vm.activas, onCancel = { agregar = false }) { m, b -> agregar = false; vm.agregarBloque(m, b) }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun DialogoBloque(materias: List<Materia>, onCancel: () -> Unit, onOk: (Materia, Bloque) -> Unit) {
    var materia by remember { mutableStateOf(materias.first()) }
    var dia by remember { mutableIntStateOf(1) }
    var inicio by remember { mutableStateOf("08:00") }
    var fin by remember { mutableStateOf("10:00") }
    val reHora = Regex("^([01]?\\d|2[0-3]):[0-5]\\d$")
    val ok = reHora.matches(inicio) && reHora.matches(fin) &&
            Bloque(dia, inicio, fin).let { it.hasta > it.desde }

    AlertDialog(
        onDismissRequest = onCancel,
        title = { Text("Agregar al horario") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text("Materia", style = MaterialTheme.typography.labelLarge)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    materias.forEach { m -> FilterChip(selected = materia.id == m.id, onClick = { materia = m }, label = { Text(m.nombre) }) }
                }
                Text("Día", style = MaterialTheme.typography.labelLarge)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    DIAS.forEachIndexed { i, d -> FilterChip(selected = dia == i + 1, onClick = { dia = i + 1 }, label = { Text(d.take(3)) }) }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(inicio, { inicio = it }, label = { Text("Inicio") }, singleLine = true, modifier = Modifier.weight(1f))
                    OutlinedTextField(fin, { fin = it }, label = { Text("Fin") }, singleLine = true, modifier = Modifier.weight(1f))
                }
                Text("Formato 24 h, por ejemplo 14:30", style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        },
        confirmButton = {
            Button(onClick = { onOk(materia, Bloque(dia, normalizarHora(inicio), normalizarHora(fin))) }, enabled = ok) { Text("Agregar") }
        },
        dismissButton = { TextButton(onClick = onCancel) { Text("Cancelar") } }
    )
}

private fun normalizarHora(h: String) = h.split(":").let { "%02d:%s".format(it[0].toInt(), it[1]) }

/* ============================ Tarjetas de repaso ============================ */

@Composable
private fun PestanaRepaso(vm: AppViewModel, m: Materia, clases: List<Clase>, version: Int) {
    val repaso = remember(m.id) { vm.repaso(m) }
    val todas = remember(m.id, version, clases.size) { repaso.tarjetas(clases) }
    var cola by remember(todas) { mutableStateOf(Repaso.deHoy(todas)) }
    var falladas by remember(todas) { mutableStateOf(setOf<String>()) }
    var ver by remember { mutableStateOf(false) }
    var hechasHoy by remember(todas) { mutableIntStateOf(0) }
    val dominadas = todas.count { it.caja >= 4 }

    Column(Modifier.fillMaxSize().padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        if (todas.isEmpty()) {
            Text("Todavía no hay tarjetas. Salen solas de los conceptos de tus apuntes: organiza una clase con IA y aparecerán aquí.",
                color = MaterialTheme.colorScheme.onSurfaceVariant)
            return@Column
        }
        Text("${todas.size} conceptos · $dominadas dominados · ${cola.size} por repasar hoy",
            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        LinearProgressIndicator(progress = { if (todas.isEmpty()) 0f else dominadas / todas.size.toFloat() }, modifier = Modifier.fillMaxWidth())

        val t = cola.firstOrNull()
        if (t == null) {
            Card(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text("🎉 Listo por hoy", style = MaterialTheme.typography.titleLarge)
                    Text(if (hechasHoy > 0) "Repasaste $hechasHoy tarjetas." else "No te toca repasar nada hoy.")
                    todas.filter { it.caja > 0 }.minByOrNull { it.proxima }?.let {
                        Text("Siguiente repaso: ${it.proxima}", style = MaterialTheme.typography.bodySmall)
                    }
                }
            }
            return@Column
        }

        Card(Modifier.fillMaxWidth().weight(1f)) {
            Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(20.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(if (t.caja == 0) "Nueva" else "Caja ${t.caja} de 5", style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.primary)
                Text(t.frente, style = MaterialTheme.typography.headlineSmall)
                if (ver) {
                    HorizontalDivider()
                    Text(t.reverso, style = MaterialTheme.typography.bodyLarge)
                    Text("De: ${t.origen}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                } else Text("Intenta explicarlo con tus palabras antes de ver la respuesta.",
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        if (!ver) Button(onClick = { ver = true }, Modifier.fillMaxWidth().height(52.dp)) { Text("Ver respuesta") }
        else Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton(onClick = {
                repaso.guardar(Leitner.responder(t, sabia = false))
                // Se vuelve a preguntar al final de esta sesión (una vez)
                cola = cola.drop(1) + if (t.clave !in falladas) listOf(t) else emptyList()
                falladas = falladas + t.clave
                ver = false; hechasHoy++
            }, Modifier.weight(1f).height(52.dp)) { Text("No me la sabía") }
            Button(onClick = {
                if (t.clave !in falladas) repaso.guardar(Leitner.responder(t, sabia = true))
                cola = cola.drop(1); ver = false; hechasHoy++
            }, Modifier.weight(1f).height(52.dp)) { Text("Me la sabía") }
        }
    }
}
