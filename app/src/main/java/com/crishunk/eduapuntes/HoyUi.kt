package com.crishunk.eduapuntes

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.DateRange
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp
import java.text.SimpleDateFormat
import java.util.Date

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun HoyScreen(vm: AppViewModel, abrirMenu: () -> Unit) {
    val ctx = LocalContext.current
    val grabando by RecordingService.recording.collectAsState()
    val idGrabando by RecordingService.currentId.collectAsState()
    var elegida by remember { mutableStateOf<Materia?>(null) }
    var diarioDe by remember { mutableStateOf<Materia?>(null) }
    var elegirDiario by remember { mutableStateOf(false) }
    val hoy = remember { SimpleDateFormat("EEEE d 'de' MMMM", ES_MX).format(Date()).replaceFirstChar { it.uppercase() } }
    @Suppress("UNUSED_VARIABLE") val v = vm.version

    val ahora = Horario.actual(vm.activas)
    val restantes = Horario.restantesHoy(vm.activas).filter { it.first.id != ahora?.first?.id }
    val entregas = proximasEntregas(vm.clases, vm.hechas).take(6)

    Scaffold(topBar = { BarraMenu("Hoy", abrirMenu, subtitulo = hoy) }) { pad ->
        LazyColumn(
            Modifier.padding(pad).fillMaxSize(),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            if (grabando && idGrabando != null) item {
                Card(
                    Modifier.fillMaxWidth().clickable { vm.pantalla = Pantalla.Grabar(idGrabando!!) },
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.errorContainer)
                ) { Text("● Grabando — toca para ver lo que se está guardando", Modifier.padding(16.dp)) }
            }

            if (!vm.tieneClave) item {
                Aviso("Configura tu clave gratuita de Groq",
                    "La necesitas para que la IA organice tus apuntes en casa. Para grabar no hace falta.") {
                    vm.pantalla = Pantalla.Ajustes
                }
            }
            if (!vm.modeloListo) item {
                Aviso("Activa el texto en vivo",
                    "Descarga una vez el modelo de voz (39 MB) para ver lo que se graba, sin internet.") {
                    vm.pantalla = Pantalla.Ajustes
                }
            }

            // Lo que toca según el horario
            if (ahora != null && !grabando) item {
                val (m, b) = ahora
                Card(
                    colors = CardDefaults.cardColors(containerColor = Color(m.color), contentColor = Color.White),
                    modifier = Modifier.fillMaxWidth().clickable { elegida = m }
                ) {
                    Row(Modifier.padding(20.dp), verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text("Ahora te toca", style = MaterialTheme.typography.labelLarge)
                            Text(m.nombre, style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
                            Text("${b.inicio} – ${b.fin}", style = MaterialTheme.typography.bodyMedium)
                        }
                        Text("Grabar ●", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                    }
                }
            }

            item { Titulo(if (ahora != null) "¿Otra clase?" else "¿Qué clase tienes?") }
            item {
                if (vm.activas.isEmpty()) {
                    Aviso("Agrega tus materias", "Toca aquí para dar de alta las materias de este semestre.") {
                        vm.pantalla = Pantalla.Materias
                    }
                } else FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    vm.activas.forEach { m ->
                        Button(
                            onClick = { elegida = m },
                            enabled = !grabando,
                            colors = ButtonDefaults.buttonColors(containerColor = Color(m.color), contentColor = Color.White),
                            contentPadding = PaddingValues(horizontal = 18.dp, vertical = 14.dp)
                        ) { Text(m.nombre) }
                    }
                    OutlinedButton(
                        onClick = { elegirDiario = true }, enabled = !grabando,
                        contentPadding = PaddingValues(horizontal = 18.dp, vertical = 14.dp)
                    ) { Text("📓 Diario de campo") }
                }
            }

            if (restantes.isNotEmpty()) item {
                Text("Más tarde: " + restantes.joinToString(" · ") { "${it.first.nombre} ${it.second.inicio}" },
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }

            if (entregas.isNotEmpty()) {
                item { Titulo("Próximas entregas") }
                items(entregas) { t ->
                    FilaTarea(t, hecha = t.clave in vm.hechas, onHecha = { vm.alternarHecha(t) },
                        onCalendario = { agregarAlCalendario(ctx, t) }, mostrarMateria = true)
                }
            }

            val pendientes = vm.pendientes
            if (pendientes.isNotEmpty()) {
                item {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Titulo("Por organizar (${pendientes.size})", Modifier.weight(1f))
                        TextButton(onClick = { vm.procesarPendientes() }) { Text("Procesar ahora") }
                    }
                    Text(
                        if (vm.prefs.autoWifi) "Se mandan solas a la IA cuando te conectes a Wi-Fi."
                        else "Toca «Procesar ahora» cuando tengas internet.",
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                item { EstadoProceso(vm) }
                items(pendientes, key = { "p" + it.id }) { c ->
                    TarjetaClase(vm, c, true) { vm.pantalla = Pantalla.Detalle(c.id, Pantalla.Hoy) }
                }
            }

            val recientes = vm.clases.filter { it.tieneApuntes }.take(8)
            if (recientes.isNotEmpty()) {
                item { Titulo("Apuntes recientes") }
                items(recientes, key = { "r" + it.id }) { c ->
                    TarjetaClase(vm, c, true) { vm.pantalla = Pantalla.Detalle(c.id, Pantalla.Hoy) }
                }
            }
            item { Spacer(Modifier.height(24.dp)) }
        }
    }

    elegida?.let { m ->
        DialogoTema(m, diario = false, onCancel = { elegida = null }) { tema, tipo -> elegida = null; vm.empezarClase(m, tema, tipo) }
    }
    diarioDe?.let { m ->
        DialogoTema(m, diario = true, onCancel = { diarioDe = null }) { tema, tipo -> diarioDe = null; vm.empezarClase(m, tema, tipo) }
    }
    if (elegirDiario) AlertDialog(
        onDismissRequest = { elegirDiario = false },
        title = { Text("¿De qué materia es el diario?") },
        text = {
            Column {
                Text("Normalmente la de prácticas u observación.", style = MaterialTheme.typography.bodySmall)
                Spacer(Modifier.height(8.dp))
                vm.activas.forEach { m ->
                    Row(Modifier.fillMaxWidth().clickable { elegirDiario = false; diarioDe = m }.padding(vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically) {
                        Punto(m.color, 14); Spacer(Modifier.width(12.dp)); Text(m.nombre)
                    }
                }
            }
        },
        confirmButton = {},
        dismissButton = { TextButton(onClick = { elegirDiario = false }) { Text("Cancelar") } }
    )
}

@Composable
fun FilaTarea(t: Tarea, hecha: Boolean, onHecha: () -> Unit, onCalendario: () -> Unit, mostrarMateria: Boolean) {
    Card(Modifier.fillMaxWidth()) {
        Row(Modifier.padding(start = 4.dp, end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            Checkbox(checked = hecha, onCheckedChange = { onHecha() })
            Column(Modifier.weight(1f).padding(vertical = 10.dp)) {
                Text(t.texto, textDecoration = if (hecha) TextDecoration.LineThrough else null)
                val sub = listOfNotNull(if (mostrarMateria) t.clase.materia else null, t.fechaLegible?.let { "para el $it" })
                if (sub.isNotEmpty()) Text(sub.joinToString(" · "), style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            IconButton(onClick = onCalendario) { Icon(Icons.Filled.DateRange, "Agregar al calendario") }
        }
    }
}

@Composable
fun DialogoTema(m: Materia, diario: Boolean, onCancel: () -> Unit, onOk: (String, TipoClase) -> Unit) {
    var tema by remember { mutableStateOf("") }
    var esDiario by remember { mutableStateOf(diario) }
    AlertDialog(
        onDismissRequest = onCancel,
        icon = { Punto(m.color, 18) },
        title = { Text(if (esDiario) "Diario de campo · ${m.nombre}" else "Clase de ${m.nombre}") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(tema, { tema = it }, singleLine = true,
                    label = { Text(if (esDiario) "Escuela o actividad (opcional)" else "Tema de hoy (opcional)") })
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text("Es diario de campo")
                        Text("Graba tu reflexión de prácticas; la IA la acomoda en formato de diario.",
                            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    Switch(checked = esDiario, onCheckedChange = { esDiario = it })
                }
            }
        },
        confirmButton = {
            Button(onClick = { onOk(tema, if (esDiario) TipoClase.DIARIO else TipoClase.CLASE) }) { Text("Empezar a grabar") }
        },
        dismissButton = { TextButton(onClick = onCancel) { Text("Cancelar") } }
    )
}
