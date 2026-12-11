package com.crishunk.eduapuntes

import android.content.Intent
import android.net.Uri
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
            TranscribirEnTablet(vm)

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

/* ===================== Transcribir en la tablet (whisper.cpp) ===================== */

@Composable
private fun TranscribirEnTablet(vm: AppViewModel) {
    val ctx = LocalContext.current
    val pr = vm.prefs
    var activo by remember { mutableStateOf(pr.transcribirLocal) }
    var modelo by remember { mutableStateOf(ModeloWhisper.de(pr.modeloWhisper)) }
    var prueba by remember { mutableStateOf("") }
    val vw = vm.versionWhisper
    val listo = remember(vw, modelo) { WhisperLocal.listo(ctx, modelo) }
    val compatible = remember { WhisperLocal.compatible }

    Titulo("Transcribir en la tablet (sin internet)")
    Text("La transcripción completa se hace en tu dispositivo con whisper.cpp: el audio no se sube a ningún lado y no gasta datos. " +
        "Tarda más que en la nube, así que conviene dejar la tablet cargando. Los apuntes los sigue armando la IA cuando hay internet.",
        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)

    if (!compatible) {
        Text("Este dispositivo no es compatible (se necesita un procesador ARM de 64 bits).", color = MaterialTheme.colorScheme.error)
        return
    }

    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        ModeloWhisper.entries.forEach { m ->
            FilterChip(selected = modelo == m, onClick = {
                modelo = m; pr.modeloWhisper = m.clave; prueba = ""
            }, label = { Text("${m.titulo} · ${m.mb} MB") })
        }
    }
    Text(modelo.nota, style = MaterialTheme.typography.bodySmall)

    val d = vm.descargaWhisper
    when {
        d != null -> {
            LinearProgressIndicator(progress = { d / 100f }, modifier = Modifier.fillMaxWidth())
            Text("Descargando… $d %", style = MaterialTheme.typography.bodySmall)
        }
        !listo -> Button(onClick = { vm.descargarWhisper(modelo) }) { Text("Descargar modelo (${modelo.mb} MB)") }
        else -> Row(verticalAlignment = Alignment.CenterVertically) {
            Text("✓ Modelo «${modelo.titulo}» instalado.", Modifier.weight(1f))
            TextButton(onClick = {
                if (activo) { activo = false; pr.transcribirLocal = false }
                vm.borrarWhisper(modelo)
            }) { Text("Borrar") }
        }
    }

    Row(verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text("Usar la tablet para transcribir")
            Text(if (listo) "Al terminar cada clase se transcribe sola, sin internet, si la batería no está baja."
                else "Primero descarga el modelo.",
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Switch(checked = activo && listo, enabled = listo, onCheckedChange = { activo = it; pr.transcribirLocal = it })
    }

    if (listo) OutlinedButton(onClick = { vm.probarWhisper(modelo) { prueba = it } }, enabled = !vm.probandoWhisper) {
        Text(if (vm.probandoWhisper) "Midiendo…" else "Medir velocidad (1 min de tu última clase)")
    }
    if (prueba.isNotBlank()) Card(Modifier.fillMaxWidth()) {
        Text(prueba, style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(12.dp))
    }
}
