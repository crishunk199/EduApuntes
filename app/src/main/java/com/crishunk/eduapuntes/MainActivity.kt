package com.crishunk.eduapuntes

import android.Manifest
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.DateRange
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Menu
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {
    private val vm: AppViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            val esquema = if (isSystemInDarkTheme())
                darkColorScheme(primary = Color(0xFF8FD3B6), secondary = Color(0xFFE8C77A))
            else
                lightColorScheme(primary = Color(0xFF2E5E4E), secondary = Color(0xFF9A6B1E))
            MaterialTheme(colorScheme = esquema) {
                Surface(Modifier.fillMaxSize()) { App(vm) }
            }
        }
        if (savedInstanceState == null) leerIntent(intent)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        leerIntent(intent)
    }

    /** El widget y el aviso de clase abren la app con la materia que hay que grabar */
    private fun leerIntent(intent: Intent?) {
        val id = intent?.getStringExtra(EXTRA_GRABAR) ?: return
        intent.removeExtra(EXTRA_GRABAR)
        if (RecordingService.recording.value) {
            RecordingService.currentId.value?.let { vm.pantalla = Pantalla.Grabar(it) }
        } else if (id.isNotBlank() && vm.materia(id) != null) {
            vm.pantalla = Pantalla.Hoy
            vm.grabarDe = id
        } else vm.pantalla = Pantalla.Hoy
    }

    override fun onResume() {
        super.onResume()
        vm.refrescar()
    }
}

/* ================================ Raíz ================================ */

@Composable
fun App(vm: AppViewModel) {
    val permisos = remember {
        buildList {
            add(Manifest.permission.RECORD_AUDIO)
            if (Build.VERSION.SDK_INT >= 33) add(Manifest.permission.POST_NOTIFICATIONS)
        }.toTypedArray()
    }
    val pedir = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {}
    LaunchedEffect(Unit) { pedir.launch(permisos) }

    vm.aviso?.let { msg ->
        AlertDialog(
            onDismissRequest = { vm.aviso = null },
            confirmButton = { TextButton(onClick = { vm.aviso = null }) { Text("Entendido") } },
            title = { Text("Listo") },
            text = { Text(msg) }
        )
    }

    // Desde el widget o el aviso de clase: preguntar el tema y empezar a grabar
    vm.grabarDe?.let { id ->
        val m = vm.materia(id)
        if (m == null) vm.grabarDe = null
        else DialogoTema(m, diario = false, onCancel = { vm.grabarDe = null }) { tema, tipo ->
            vm.grabarDe = null; vm.empezarClase(m, tema, tipo)
        }
    }

    vm.error?.let { msg ->
        AlertDialog(
            onDismissRequest = { vm.error = null },
            confirmButton = { TextButton(onClick = { vm.error = null }) { Text("Entendido") } },
            title = { Text("Ups") },
            text = { Text(msg) }
        )
    }

    val drawer = rememberDrawerState(DrawerValue.Closed)
    val scope = rememberCoroutineScope()
    val p = vm.pantalla
    val principal = p is Pantalla.Hoy || p is Pantalla.Materias || p is Pantalla.Archivadas ||
            p is Pantalla.Ajustes || p is Pantalla.Materia || p is Pantalla.Buscar || p is Pantalla.MiHorario || p is Pantalla.Preguntar
    val abrirMenu: () -> Unit = { scope.launch { drawer.open() } }
    val ir: (Pantalla) -> Unit = { destino -> vm.pantalla = destino; scope.launch { drawer.close() } }

    ModalNavigationDrawer(
        drawerState = drawer,
        gesturesEnabled = principal,
        drawerContent = { ModalDrawerSheet { MenuLateral(vm, ir) } }
    ) {
        if (principal && p !is Pantalla.Hoy) BackHandler { vm.pantalla = Pantalla.Hoy }
        when (p) {
            Pantalla.Hoy -> HoyScreen(vm, abrirMenu)
            Pantalla.Materias -> MateriasScreen(vm, abrirMenu)
            Pantalla.Archivadas -> ArchivadasScreen(vm, abrirMenu)
            Pantalla.Ajustes -> AjustesScreen(vm, abrirMenu)
            Pantalla.Buscar -> BuscarScreen(vm, abrirMenu)
            Pantalla.MiHorario -> HorarioScreen(vm, abrirMenu)
            Pantalla.Preguntar -> PreguntarScreen(vm, abrirMenu)
            is Pantalla.Materia -> MateriaScreen(vm, p.id, abrirMenu)
            is Pantalla.Grabar -> GrabarScreen(vm, p.id)
            is Pantalla.Detalle -> DetalleScreen(vm, p.id, p.volverA, p.seek)
        }
    }
}

@Composable
fun MenuLateral(vm: AppViewModel, ir: (Pantalla) -> Unit) {
    val p = vm.pantalla
    Column(Modifier.verticalScroll(rememberScrollState()).padding(12.dp)) {
        Text("EduApuntes", style = MaterialTheme.typography.titleLarge, modifier = Modifier.padding(16.dp))
        NavigationDrawerItem(
            label = { Text("Hoy") }, selected = p is Pantalla.Hoy, onClick = { ir(Pantalla.Hoy) },
            icon = { Icon(Icons.Filled.Home, null) }
        )
        NavigationDrawerItem(
            label = { Text("Buscar en mis clases") }, selected = p is Pantalla.Buscar, onClick = { ir(Pantalla.Buscar) },
            icon = { Icon(Icons.Filled.Search, null) }
        )
        NavigationDrawerItem(
            label = { Text("Pregúntale a tus apuntes") }, selected = p is Pantalla.Preguntar, onClick = { ir(Pantalla.Preguntar) },
            icon = { Text("💬") }
        )
        NavigationDrawerItem(
            label = { Text("Mi horario") }, selected = p is Pantalla.MiHorario, onClick = { ir(Pantalla.MiHorario) },
            icon = { Icon(Icons.Filled.DateRange, null) }
        )
        Text("Mis materias", style = MaterialTheme.typography.labelLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(start = 16.dp, top = 16.dp, bottom = 8.dp))
        if (vm.activas.isEmpty()) Text("Aún no agregas materias", Modifier.padding(start = 16.dp, bottom = 8.dp),
            style = MaterialTheme.typography.bodySmall)
        vm.activas.forEach { m ->
            NavigationDrawerItem(
                label = { Text(m.nombre, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                badge = { val n = vm.clasesDe(m.id).size; if (n > 0) Text("$n") },
                selected = p is Pantalla.Materia && p.id == m.id,
                onClick = { ir(Pantalla.Materia(m.id)) },
                icon = { Punto(m.color) }
            )
        }
        HorizontalDivider(Modifier.padding(vertical = 8.dp))
        NavigationDrawerItem(
            label = { Text("Agregar y editar materias") }, selected = p is Pantalla.Materias,
            onClick = { ir(Pantalla.Materias) }, icon = { Icon(Icons.Filled.Edit, null) }
        )
        NavigationDrawerItem(
            label = { Text("Cursos archivados") }, selected = p is Pantalla.Archivadas,
            onClick = { ir(Pantalla.Archivadas) }, icon = { Icon(Icons.Filled.Check, null) },
            badge = { if (vm.archivadas.isNotEmpty()) Text("${vm.archivadas.size}") }
        )
        NavigationDrawerItem(
            label = { Text("Ajustes") }, selected = p is Pantalla.Ajustes,
            onClick = { ir(Pantalla.Ajustes) }, icon = { Icon(Icons.Filled.Settings, null) }
        )
    }
}

/* ============================ Piezas comunes ============================ */

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun BarraMenu(titulo: String, abrirMenu: () -> Unit, subtitulo: String? = null, actions: @Composable RowScope.() -> Unit = {}) {
    TopAppBar(
        title = {
            Column {
                Text(titulo, maxLines = 1, overflow = TextOverflow.Ellipsis)
                if (subtitulo != null) Text(subtitulo, style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        },
        navigationIcon = { IconButton(onClick = abrirMenu) { Icon(Icons.Filled.Menu, "Menú") } },
        actions = actions
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun BarraAtras(titulo: String, onBack: () -> Unit, actions: @Composable RowScope.() -> Unit = {}) {
    TopAppBar(
        title = { Text(titulo, maxLines = 1, overflow = TextOverflow.Ellipsis) },
        navigationIcon = { IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Atrás") } },
        actions = actions
    )
}

@Composable
fun EstadoProceso(vm: AppViewModel, soloClase: String? = null) {
    val id by Progreso.claseId.collectAsState()
    val msg by Progreso.mensaje.collectAsState()
    val actual = id ?: return
    if (soloClase != null && actual != soloClase) return
    val c = vm.clase(actual)
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(if (soloClase == null) "Organizando: ${c?.materia ?: ""} · ${c?.tituloVisible ?: ""}" else "Organizando con IA…",
                fontWeight = FontWeight.Medium)
            LinearProgressIndicator(Modifier.fillMaxWidth())
            Text(msg, style = MaterialTheme.typography.bodySmall)
        }
    }
}

@Composable
fun TarjetaClase(vm: AppViewModel, c: Clase, mostrarMateria: Boolean, onClick: () -> Unit) {
    val procesandoId by Progreso.claseId.collectAsState()
    val m = vm.materia(c.materiaId)
    val estado = when {
        procesandoId == c.id -> "Organizando…"
        c.tieneApuntes -> "✓ Listo"
        c.transcripcion.exists() -> "Transcrita"
        else -> "Por organizar"
    }
    Card(Modifier.fillMaxWidth().clickable(onClick = onClick)) {
        Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.width(4.dp).height(44.dp).clip(RoundedCornerShape(2.dp)).background(Color(m?.color ?: COLORES[0])))
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text((if (c.esDiario) "📓 " else "") + c.tituloVisible, style = MaterialTheme.typography.titleMedium,
                    maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text((if (mostrarMateria) "${c.materia} · " else "") + "${c.fechaTexto} · ${duracion(c.duracionSeg)}",
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Text(estado, style = MaterialTheme.typography.labelMedium,
                color = if (c.tieneApuntes) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.secondary)
        }
    }
}

@Composable
fun Aviso(titulo: String, texto: String, onClick: () -> Unit) {
    Card(
        Modifier.fillMaxWidth().clickable(onClick = onClick),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.secondaryContainer)
    ) {
        Column(Modifier.padding(16.dp)) {
            Text(titulo, style = MaterialTheme.typography.titleMedium)
            Text(texto, style = MaterialTheme.typography.bodySmall)
        }
    }
}

@Composable
fun Titulo(t: String, modifier: Modifier = Modifier) {
    Text(t, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold, modifier = modifier)
}

@Composable
fun Punto(color: Long, tam: Int = 12) {
    Box(Modifier.size(tam.dp).clip(CircleShape).background(Color(color)))
}

@Composable
fun Vacio(msg: String) {
    Text(msg, Modifier.padding(24.dp), color = MaterialTheme.colorScheme.onSurfaceVariant)
}

/** Markdown sencillo: títulos, viñetas, negritas, separadores y párrafos. */
@Composable
fun Markdown(md: String, modifier: Modifier = Modifier.fillMaxSize(), desplazable: Boolean = true) {
    SelectionContainer {
        val base = if (desplazable) modifier.verticalScroll(rememberScrollState()) else modifier
        Column(base.padding(16.dp)) {
            md.lines().forEach { raw ->
                val l = raw.trimEnd()
                when {
                    l.startsWith("# ") -> Text(limpiar(l.drop(2)), style = MaterialTheme.typography.headlineSmall,
                        modifier = Modifier.padding(bottom = 4.dp))
                    l.startsWith("### ") -> Text(limpiar(l.drop(4)), style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold, modifier = Modifier.padding(top = 8.dp, bottom = 2.dp))
                    l.startsWith("##") -> Text(limpiar(l.dropWhile { it == '#' }.trim()),
                        style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.primary, modifier = Modifier.padding(top = 14.dp, bottom = 4.dp))
                    l.trim() == "---" -> HorizontalDivider(Modifier.padding(vertical = 12.dp))
                    l.trimStart().startsWith("- ") || l.trimStart().startsWith("* ") -> Row(Modifier.padding(vertical = 2.dp)) {
                        Text("•  ")
                        Text(limpiar(l.trimStart().drop(2)))
                    }
                    l.isBlank() -> Spacer(Modifier.height(6.dp))
                    else -> Text(limpiar(l), Modifier.padding(vertical = 2.dp))
                }
            }
        }
    }
}

fun limpiar(s: String) = s.replace("**", "").replace("__", "")

fun compartir(ctx: Context, asunto: String, texto: String) {
    val i = Intent(Intent.ACTION_SEND).setType("text/plain")
        .putExtra(Intent.EXTRA_SUBJECT, asunto)
        .putExtra(Intent.EXTRA_TEXT, texto)
    ctx.startActivity(Intent.createChooser(i, "Compartir"))
}

fun compartirArchivo(ctx: Context, file: java.io.File, tipo: String) {
    val uri = androidx.core.content.FileProvider.getUriForFile(ctx, ctx.packageName + ".archivos", file)
    val i = Intent(Intent.ACTION_SEND).setType(tipo)
        .putExtra(Intent.EXTRA_STREAM, uri)
        .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    ctx.startActivity(Intent.createChooser(i, "Guardar o compartir"))
}

fun duracion(s: Long): String {
    val h = s / 3600; val m = (s % 3600) / 60; val sec = s % 60
    return if (h > 0) "%d:%02d:%02d".format(h, m, sec) else "%02d:%02d".format(m, sec)
}
