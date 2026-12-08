package com.crishunk.eduapuntes

import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.clickable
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
    var proveedor by remember { mutableStateOf(vm.prefs.proveedor) }
    var gKey by remember { mutableStateOf(vm.prefs.geminiKey) }
    var gModelo by remember { mutableStateOf(vm.prefs.geminiModelo) }
    var gModeloVoz by remember { mutableStateOf(vm.prefs.geminiModeloVoz) }
    var clave by remember { mutableStateOf(vm.prefs.apiKey) }
    var mTexto by remember { mutableStateOf(vm.prefs.modeloTexto) }
    var mVoz by remember { mutableStateOf(vm.prefs.modeloVoz) }
    var auto by remember { mutableStateOf(vm.prefs.autoWifi) }
    var prueba by remember { mutableStateOf("") }
    var diag by remember { mutableStateOf("") }
    fun abrir(url: String) = ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)))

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
            Titulo("IA para organizar (gratis)")
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilterChip(selected = proveedor == "gemini", onClick = { proveedor = "gemini"; prueba = "" },
                    label = { Text("Google Gemini") })
                FilterChip(selected = proveedor == "groq", onClick = { proveedor = "groq"; prueba = "" },
                    label = { Text("Groq") })
            }

            if (proveedor == "gemini") {
                Text("1. Abre Google AI Studio y entra con tu cuenta de Google.\n2. Toca «Create API key» (o «Crear clave de API»).\n3. Cópiala y pégala aquí.",
                    style = MaterialTheme.typography.bodySmall)
                OutlinedButton(onClick = { abrir("https://aistudio.google.com/apikey") }) { Text("Abrir Google AI Studio") }
                OutlinedTextField(gKey, { gKey = it }, label = { Text("Clave de Gemini (AIza…)") }, singleLine = true,
                    visualTransformation = PasswordVisualTransformation(), modifier = Modifier.fillMaxWidth())
            } else {
                Text("1. Entra a console.groq.com y crea una cuenta (no pide tarjeta).\n2. Ve a «API Keys» → «Create API Key».\n3. Cópiala y pégala aquí.",
                    style = MaterialTheme.typography.bodySmall)
                OutlinedButton(onClick = { abrir("https://console.groq.com/keys") }) { Text("Abrir console.groq.com") }
                OutlinedTextField(clave, { clave = it }, label = { Text("Clave de Groq (gsk_…)") }, singleLine = true,
                    visualTransformation = PasswordVisualTransformation(), modifier = Modifier.fillMaxWidth())
            }
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(onClick = {
                    prueba = "Probando…"
                    vm.probarIA(proveedor, gKey, gModelo, clave) { prueba = it }
                }) { Text("Probar") }
                OutlinedButton(onClick = {
                    diag = "Revisando…"
                    vm.diagnosticar(proveedor, gKey, gModelo, clave) { diag = it }
                }) { Text("Diagnosticar conexión") }
            }
            if (prueba.isNotBlank()) Text(prueba, style = MaterialTheme.typography.bodySmall,
                color = if (prueba.startsWith("✗")) MaterialTheme.colorScheme.error else Color.Unspecified)
            if (diag.isNotBlank()) Card(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(12.dp)) {
                    Text(diag, style = MaterialTheme.typography.bodySmall)
                    TextButton(onClick = { compartir(ctx, "Diagnóstico EduApuntes", diag) }) { Text("Copiar / compartir resultado") }
                }
            }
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
            if (proveedor == "gemini") {
                Text("Organizar: un Flash-Lite (rápido, más cuota gratis). Transcribir: el modelo dedicado, que separa quién habla. Cámbialos solo si Google los retira; «Diagnosticar conexión» te sugiere cuáles tienes.",
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                OutlinedTextField(gModelo, { gModelo = it }, label = { Text("Modelo para organizar") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                OutlinedTextField(gModeloVoz, { gModeloVoz = it }, label = { Text("Modelo para transcribir") }, singleLine = true, modifier = Modifier.fillMaxWidth())
            } else {
                Text("Si Groq retira un modelo, cámbialo por otro de console.groq.com/docs/models.",
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                OutlinedTextField(mTexto, { mTexto = it }, label = { Text("Modelo para organizar") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                OutlinedTextField(mVoz, { mVoz = it }, label = { Text("Modelo para transcribir") }, singleLine = true, modifier = Modifier.fillMaxWidth())
            }

            Button(
                onClick = { vm.guardarAjustes(proveedor, gKey, gModelo, clave, mTexto, mVoz, auto); vm.prefs.geminiModeloVoz = gModeloVoz },
                modifier = Modifier.fillMaxWidth()
            ) { Text("Guardar") }
        }
    }
}
