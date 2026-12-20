package com.crishunk.eduapuntes

import android.content.Intent
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext

/* ================================ Buscar ================================ */

@Composable
fun BuscarScreen(vm: AppViewModel, abrirMenu: () -> Unit) {
    val q = UltimaBusqueda.texto
    var resultados by remember { mutableStateOf<List<Resultado>>(emptyList()) }
    var buscando by remember { mutableStateOf(false) }

    LaunchedEffect(q, vm.version) {
        delay(350) // esperar a que termines de escribir
        buscando = true
        resultados = withContext(Dispatchers.IO) { buscar(vm.clases, q) }
        buscando = false
    }

    Scaffold(topBar = { BarraMenu("Buscar en mis clases", abrirMenu) }) { pad ->
        Column(Modifier.padding(pad).fillMaxSize()) {
            OutlinedTextField(q, { UltimaBusqueda.texto = it }, singleLine = true, label = { Text("Concepto, autor o frase") },
                modifier = Modifier.fillMaxWidth().padding(16.dp))
            if (buscando) LinearProgressIndicator(Modifier.fillMaxWidth().padding(horizontal = 16.dp))
            LazyColumn(contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                if (q.trim().length >= 3 && resultados.isEmpty() && !buscando) item {
                    Text("Sin resultados para «$q».", color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                if (q.trim().length < 3) item {
                    Text("Busca en los apuntes, transcripciones y texto en vivo de todas tus clases, incluidos los cursos archivados.",
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                items(resultados) { r ->
                    val m = vm.materia(r.clase.materiaId)
                    Card(Modifier.fillMaxWidth().clickable {
                        vm.pantalla = Pantalla.Detalle(r.clase.id, Pantalla.Buscar, r.seg)
                    }) {
                        Column(Modifier.padding(14.dp)) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Punto(m?.color ?: COLORES[0], 10)
                                Spacer(Modifier.width(8.dp))
                                Text("${r.clase.materia} · ${r.clase.tituloVisible}", fontWeight = FontWeight.Medium,
                                    modifier = Modifier.weight(1f))
                                Text(if (r.seg != null) "▶ ${duracion(r.seg)}" else r.fuente,
                                    style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary)
                            }
                            Text(limpiar(r.fragmento), style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(top = 4.dp))
                        }
                    }
                }
            }
        }
    }
}

/** El texto de búsqueda se conserva mientras la app siga abierta */
private object UltimaBusqueda { var texto by mutableStateOf("") }

/* ================================ Ajustes ================================ */

@Composable
fun AjustesScreen(vm: AppViewModel, abrirMenu: () -> Unit) {
    val ctx = LocalContext.current
    val pr = vm.prefs
    var proveedor by remember { mutableStateOf(pr.proveedor) }
    var gKey by remember { mutableStateOf(pr.geminiKey) }
    var gModelo by remember { mutableStateOf(pr.geminiModelo) }
    var gModeloVoz by remember { mutableStateOf(pr.geminiModeloVoz) }
    var clave by remember { mutableStateOf(pr.apiKey) }
    var mTexto by remember { mutableStateOf(pr.modeloTexto) }
    var mVoz by remember { mutableStateOf(pr.modeloVoz) }
    var mistral by remember { mutableStateOf(pr.mistralKey) }
    var cfCuenta by remember { mutableStateOf(pr.cfCuenta) }
    var cfToken by remember { mutableStateOf(pr.cfToken) }
    var ovh by remember { mutableStateOf(pr.usarOvh) }
    var respaldo by remember { mutableStateOf(pr.respaldo) }
    var auto by remember { mutableStateOf(pr.autoWifi) }
    var prueba by remember { mutableStateOf("") }
    var diag by remember { mutableStateOf("") }
    fun abrir(url: String) = ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
    /** Guarda lo escrito en las IAs de respaldo (lo demás lo guarda el ViewModel) */
    fun aplicarRespaldo() {
        pr.mistralKey = mistral; pr.cfCuenta = cfCuenta; pr.cfToken = cfToken
        pr.usarOvh = ovh; pr.respaldo = respaldo; pr.geminiModeloVoz = gModeloVoz
    }

    Scaffold(topBar = { BarraMenu("Ajustes", abrirMenu) }) { pad ->
        Column(
            Modifier.padding(pad).padding(16.dp).verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Titulo("Texto en vivo (sin internet)")
            if (vm.modeloListo) Text("✓ Modelo de voz en español instalado.")
            else {
                Text("Descarga una sola vez el modelo de voz (39 MB). Después funciona sin internet mientras grabas.",
                    style = MaterialTheme.typography.bodySmall)
                val d = vm.descarga
                if (d != null) {
                    LinearProgressIndicator(progress = { d / 100f }, modifier = Modifier.fillMaxWidth())
                    Text(if (d < 90) "Descargando… $d%" else "Instalando…", style = MaterialTheme.typography.bodySmall)
                } else Button(onClick = { vm.descargarModelo() }) { Text("Descargar modelo de voz") }
            }

            HorizontalDivider()
            Titulo("IA principal (gratis)")
            Text("Es la que se usa primero. Si falla o llega a su límite, la app pasa sola a las de respaldo.",
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf("gemini" to "Gemini", "mistral" to "Mistral", "cloudflare" to "Cloudflare", "groq" to "Groq").forEach { (k, n) ->
                    FilterChip(selected = proveedor == k, onClick = { proveedor = k; prueba = "" }, label = { Text(n) })
                }
            }

            Text("Google Gemini", fontWeight = FontWeight.Bold)
            Text("aistudio.google.com → «Create API key». Solo necesitas tu cuenta de Google.", style = MaterialTheme.typography.bodySmall)
            Row(verticalAlignment = Alignment.CenterVertically) {
                OutlinedTextField(gKey, { gKey = it }, label = { Text("Clave de Gemini") }, singleLine = true,
                    visualTransformation = PasswordVisualTransformation(), modifier = Modifier.weight(1f))
                TextButton(onClick = { abrir("https://aistudio.google.com/apikey") }) { Text("Abrir") }
            }
            ConGoogle(vm)

            HorizontalDivider()
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Titulo("IAs de respaldo")
                    Text("Configura las que quieras; entre más tengas, menos probable es quedarte sin apuntes.",
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                Switch(checked = respaldo, onCheckedChange = { respaldo = it })
            }

            Text("Mistral (Voxtral)", fontWeight = FontWeight.Bold)
            Text("console.mistral.ai → crea cuenta → plan gratuito «Experiment» → «API Keys» → «Create new key».",
                style = MaterialTheme.typography.bodySmall)
            Row(verticalAlignment = Alignment.CenterVertically) {
                OutlinedTextField(mistral, { mistral = it }, label = { Text("Clave de Mistral") }, singleLine = true,
                    visualTransformation = PasswordVisualTransformation(), modifier = Modifier.weight(1f))
                TextButton(onClick = { abrir("https://console.mistral.ai/api-keys") }) { Text("Abrir") }
            }

            Text("Cloudflare Workers AI", fontWeight = FontWeight.Bold)
            Text("dash.cloudflare.com → crea cuenta gratis → «AI» → «Workers AI» → «Use REST API». Ahí copias el ID de cuenta y creas un token (plantilla «Workers AI»). Unos 200 min de audio al día.",
                style = MaterialTheme.typography.bodySmall)
            Row(verticalAlignment = Alignment.CenterVertically) {
                OutlinedTextField(cfCuenta, { cfCuenta = it }, label = { Text("ID de cuenta") }, singleLine = true, modifier = Modifier.weight(1f))
                TextButton(onClick = { abrir("https://dash.cloudflare.com/?to=/:account/ai/workers-ai") }) { Text("Abrir") }
            }
            OutlinedTextField(cfToken, { cfToken = it }, label = { Text("Token de API") }, singleLine = true,
                visualTransformation = PasswordVisualTransformation(), modifier = Modifier.fillMaxWidth())

            Text("Groq", fontWeight = FontWeight.Bold)
            Text("console.groq.com → «API Keys». Si no te deja registrarte, prueba con un correo @gmail.com.",
                style = MaterialTheme.typography.bodySmall)
            Row(verticalAlignment = Alignment.CenterVertically) {
                OutlinedTextField(clave, { clave = it }, label = { Text("Clave de Groq") }, singleLine = true,
                    visualTransformation = PasswordVisualTransformation(), modifier = Modifier.weight(1f))
                TextButton(onClick = { abrir("https://console.groq.com/keys") }) { Text("Abrir") }
            }

            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("OVHcloud (sin registro)", fontWeight = FontWeight.Bold)
                    Text("Último recurso: no pide cuenta, pero es más lento y acepta pocas peticiones por minuto.",
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                Switch(checked = ovh, onCheckedChange = { ovh = it })
            }

            Row(Modifier.horizontalScroll(rememberScrollState()), verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(onClick = {
                    aplicarRespaldo()
                    prueba = "Probando todas las IAs…"
                    vm.probarIA(proveedor, gKey, gModelo, clave) { prueba = it }
                }) { Text("Probar todas") }
                OutlinedButton(onClick = {
                    aplicarRespaldo()
                    diag = "Revisando…"
                    vm.diagnosticar(proveedor, gKey, gModelo, clave) { diag = it }
                }) { Text("Diagnosticar conexión") }
            }
            if (prueba.isNotBlank()) Card(Modifier.fillMaxWidth()) {
                Text(prueba, style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(12.dp))
            }
            if (diag.isNotBlank()) Card(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(12.dp)) {
                    Text(diag, style = MaterialTheme.typography.bodySmall)
                    TextButton(onClick = { compartir(ctx, "Diagnóstico EduApuntes", diag) }) { Text("Copiar / compartir resultado") }
                }
            }

            HorizontalDivider()
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("Organizar al llegar a casa")
                    Text("Manda las clases nuevas a la IA en cuanto haya Wi-Fi (no gasta tus datos).",
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                Switch(checked = auto, onCheckedChange = { auto = it })
            }

            HorizontalDivider()
            TusDatos(vm)

            HorizontalDivider()
            Titulo("Modelos (avanzado)")
            Text("Cámbialos solo si un servicio retira un modelo. «Diagnosticar conexión» te sugiere los de Gemini.",
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            OutlinedTextField(gModelo, { gModelo = it }, label = { Text("Gemini · organizar") }, singleLine = true, modifier = Modifier.fillMaxWidth())
            OutlinedTextField(gModeloVoz, { gModeloVoz = it }, label = { Text("Gemini · transcribir") }, singleLine = true, modifier = Modifier.fillMaxWidth())
            OutlinedTextField(mTexto, { mTexto = it }, label = { Text("Groq · organizar") }, singleLine = true, modifier = Modifier.fillMaxWidth())
            OutlinedTextField(mVoz, { mVoz = it }, label = { Text("Groq · transcribir") }, singleLine = true, modifier = Modifier.fillMaxWidth())

            Button(
                onClick = { aplicarRespaldo(); vm.guardarAjustes(proveedor, gKey, gModelo, clave, mTexto, mVoz, auto) },
                modifier = Modifier.fillMaxWidth()
            ) { Text("Guardar") }
        }
    }
}

/* ====================== Ajustes: respaldo, espacio y avisos ====================== */

@Composable
private fun TusDatos(vm: AppViewModel) {
    val ctx = LocalContext.current
    val pr = vm.prefs
    var liberar by remember { mutableStateOf(pr.liberarAudio) }
    var recordar by remember { mutableStateOf(pr.recordarTareas) }
    var aviso by remember { mutableStateOf(pr.avisoClase) }
    var conAudio by remember { mutableStateOf(false) }
    var restaurar by remember { mutableStateOf<android.net.Uri?>(null) }
    val uso by produceState<Long?>(null, vm.version, vm.mantenimiento) { value = withContext(Dispatchers.IO) { vm.usoEspacio() } }
    val exportar = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/zip")) { uri ->
        if (uri != null) vm.exportarRespaldo(uri, conAudio)
    }
    val importar = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri -> restaurar = uri }
    fun guardar() = vm.guardarOpciones(liberar, recordar, aviso)
    val ocupado = vm.mantenimiento != null

    Titulo("Tus datos")
    Text("Tus clases ocupan " + (uso?.let { Espacio.legible(it) } ?: "…") + " en la tablet.",
        style = MaterialTheme.typography.bodySmall)
    if (pr.ultimoRespaldo > 0) Text("Último respaldo: " + java.text.SimpleDateFormat("d MMM yyyy, HH:mm", ES_MX).format(java.util.Date(pr.ultimoRespaldo)),
        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    else Text("⚠ Nunca has hecho un respaldo. Si desinstalas la app o se daña la tablet, se pierde todo.",
        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)

    Row(verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text("Incluir los audios en el respaldo")
            Text("El respaldo pesa mucho más. Sin audios se guardan apuntes, transcripciones, tarjetas, exámenes y lecturas.",
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Switch(checked = conAudio, onCheckedChange = { conAudio = it })
    }
    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Button(onClick = {
            val fecha = java.text.SimpleDateFormat("yyyy-MM-dd", java.util.Locale.US).format(java.util.Date())
            exportar.launch("EduApuntes-respaldo-$fecha.zip")
        }, enabled = !ocupado) { Text("Hacer respaldo") }
        OutlinedButton(onClick = { importar.launch(arrayOf("application/zip", "application/x-zip-compressed", "application/octet-stream")) },
            enabled = !ocupado) { Text("Restaurar respaldo") }
    }
    Text("Guárdalo en Drive o en Descargas y cópialo a tu computadora de vez en cuando.",
        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)

    Row(verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text("Comprimir el audio al terminar")
            Text("Cuando una clase ya está transcrita, el audio se guarda en .m4a (8 veces menos espacio) y se borra el WAV. Se puede seguir escuchando.",
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Switch(checked = liberar, onCheckedChange = { liberar = it; guardar() })
    }
    OutlinedButton(onClick = { vm.liberarEspacio() }, enabled = !ocupado) { Text("Comprimir ahora los audios ya transcritos") }
    vm.mantenimiento?.let {
        LinearProgressIndicator(Modifier.fillMaxWidth())
        Text(it, style = MaterialTheme.typography.bodySmall)
    }

    HorizontalDivider()
    Titulo("Avisos")
    Row(verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text("Recordar entregas")
            Text("Un aviso el día anterior y otro el mismo día de cada tarea con fecha.",
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Switch(checked = recordar, onCheckedChange = { recordar = it; guardar() })
    }
    Row(verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text("Avisar antes de cada clase")
            Text("5 minutos antes de cada clase de tu horario, con un botón para empezar a grabar.",
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Switch(checked = aviso, onCheckedChange = { aviso = it; guardar() })
    }
    Text("Tip: mantén presionada la pantalla de inicio → Widgets → EduApuntes para tener el botón «Grabar» a la mano.",
        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)

    val version = remember {
        runCatching { ctx.packageManager.getPackageInfo(ctx.packageName, 0).versionName }.getOrNull() ?: "?"
    }
    Text("EduApuntes v$version", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)

    restaurar?.let { uri ->
        AlertDialog(
            onDismissRequest = { restaurar = null },
            title = { Text("¿Restaurar este respaldo?") },
            text = { Text("Las clases y materias del respaldo se copian a la app. Si alguna ya existe, se reemplaza con la del respaldo; lo demás se conserva.") },
            confirmButton = { TextButton(onClick = { restaurar = null; vm.importarRespaldo(uri) }) { Text("Restaurar") } },
            dismissButton = { TextButton(onClick = { restaurar = null }) { Text("Cancelar") } }
        )
    }
}

/* ================= Ajustes: Gemini con tu cuenta de Google (OAuth) ================= */

@Composable
private fun ConGoogle(vm: AppViewModel) {
    val ctx = LocalContext.current
    fun abrir(url: String) { runCatching { ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url))) } }
    val elegir = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri -> if (uri != null) vm.cargarClienteGoogle(uri) }
    var pasos by remember { mutableStateOf(false) }
    val cliente = vm.googleCliente
    val correo = vm.googleCorreo
    val estado = vm.googleEstado

    Card(Modifier.fillMaxWidth(), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.secondaryContainer)) {
        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("O inicia sesión con tu cuenta de Google", fontWeight = FontWeight.Bold)
            when {
                cliente != null && correo.isNotBlank() -> {
                    Text("✓ Gemini usa tu cuenta: $correo")
                    Text("No necesitas clave. Si un día deja de funcionar, toca «Entrar con Google» otra vez.",
                        style = MaterialTheme.typography.bodySmall)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(onClick = { vm.entrarConGoogle(::abrir) }, enabled = estado == null) { Text("Volver a entrar") }
                        TextButton(onClick = { vm.salirDeGoogle() }) { Text("Cerrar sesión") }
                    }
                }
                cliente != null -> {
                    Text("Proyecto: ${cliente.proyecto.ifBlank { "(sin nombre)" }}", style = MaterialTheme.typography.bodySmall)
                    Button(onClick = { vm.entrarConGoogle(::abrir) }, enabled = estado == null, modifier = Modifier.fillMaxWidth()) {
                        Text("Entrar con Google")
                    }
                    TextButton(onClick = { vm.quitarClienteGoogle() }) { Text("Usar otro archivo de cliente") }
                }
                else -> {
                    Text("Se hace una sola vez en tu computadora (unos 10 min). Después solo tocas «Entrar con Google».",
                        style = MaterialTheme.typography.bodySmall)
                    TextButton(onClick = { pasos = !pasos }) { Text(if (pasos) "Ocultar pasos" else "Ver los pasos") }
                    if (pasos) Text(
                        """1. Abre console.cloud.google.com con tu cuenta y crea un proyecto (por ejemplo «EduApuntes»).
2. Busca «Generative Language API» y toca «Habilitar».
3. Ve a «Google Auth platform» → «Comenzar»: nombre de la app EduApuntes, tu correo, público «Externo».
4. En «Público» → «Usuarios de prueba» agrega tu correo de Gmail. Si tocas «Publicar app», la sesión ya no se vence cada 7 días.
5. En «Clientes» → «Crear cliente» → tipo «App de escritorio» → Crear → «Descargar JSON».
6. Pasa ese archivo a la tablet (Drive o cable) y elígelo aquí abajo.""",
                        style = MaterialTheme.typography.bodySmall)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(onClick = { abrir("https://console.cloud.google.com/projectcreate") }) { Text("Abrir Google Cloud") }
                        Button(onClick = { elegir.launch(arrayOf("application/json", "application/octet-stream", "text/plain")) }) { Text("Elegir archivo JSON") }
                    }
                }
            }
            if (estado != null) {
                LinearProgressIndicator(Modifier.fillMaxWidth())
                Text(estado, style = MaterialTheme.typography.bodySmall)
            }
        }
    }
}
