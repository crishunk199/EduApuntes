package com.crishunk.eduapuntes

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.Data
import androidx.work.ExistingWorkPolicy
import androidx.work.ForegroundInfo
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException
import java.util.concurrent.TimeUnit

/** Estado del procesamiento, para mostrarlo en la app */
object Progreso {
    val claseId = MutableStateFlow<String?>(null)
    val mensaje = MutableStateFlow("")
    val error = MutableStateFlow<String?>(null)
    /** Aumenta cada vez que termina una clase, para refrescar las pantallas */
    val terminadas = MutableStateFlow(0)
}

enum class Accion { TODO, REHACER, TRANSCRIBIR, TRANSCRIBIR_SI_FALTA, ORGANIZAR, RAPIDO }

/**
 * TODO: Whisper transcribe el audio completo + la IA organiza.
 *       Si la transcripción ya se hizo en la tablet, no se vuelve a hacer.
 * REHACER: transcribe otra vez aunque ya exista, y organiza.
 * TRANSCRIBIR: solo la transcripción buena.
 * TRANSCRIBIR_SI_FALTA: lo mismo, pero solo si la clase aún no tiene transcripción
 *       (lo usa la transcripción automática en la tablet al terminar la clase).
 * ORGANIZAR: reorganiza con la transcripción que ya existe.
 * RAPIDO: organiza con el texto que se reconoció en clase, sin subir el audio (gasta pocos datos).
 *
 * Si en Ajustes está activado «Transcribir en la tablet», la transcripción se hace con
 * whisper.cpp sin internet; si no, con las IAs en la nube.
 */
class Procesador(private val ctx: Context, private val detenido: () -> Boolean = { false }) {

    companion object {
        private val lock = Mutex()
        private const val CANAL = "procesamiento"

        /** Al terminar una clase: se procesa sola en cuanto haya Wi-Fi */
        fun encolarAutomatico(ctx: Context) = encolar(ctx, null, Accion.TODO, soloWifi = true, nombre = "auto-wifi",
            politica = ExistingWorkPolicy.KEEP)

        /** Al terminar una clase: transcribir en la tablet, sin internet, si la batería no está baja */
        fun encolarLocal(ctx: Context, claseId: String) = encolar(ctx, claseId, Accion.TRANSCRIBIR_SI_FALTA,
            nombre = "local", politica = ExistingWorkPolicy.APPEND_OR_REPLACE)

        /** Botones de la app: con cualquier conexión */
        fun encolar(
            ctx: Context, claseId: String?, accion: Accion,
            soloWifi: Boolean = false, nombre: String = "manual",
            politica: ExistingWorkPolicy = ExistingWorkPolicy.APPEND_OR_REPLACE,
        ) {
            val datos = Data.Builder().putString("accion", accion.name)
            if (claseId != null) datos.putString("id", claseId)
            // Transcribir en la tablet no necesita internet, pero sí batería
            val sinRed = (accion == Accion.TRANSCRIBIR || accion == Accion.TRANSCRIBIR_SI_FALTA) && WhisperLocal.activa(ctx)
            val req = OneTimeWorkRequestBuilder<ProcesarWorker>()
                .setInputData(datos.build())
                .setConstraints(
                    Constraints.Builder()
                        .setRequiredNetworkType(
                            when {
                                sinRed -> NetworkType.NOT_REQUIRED
                                soloWifi -> NetworkType.UNMETERED
                                else -> NetworkType.CONNECTED
                            }
                        )
                        .setRequiresBatteryNotLow(sinRed)
                        .build()
                )
                .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 1, TimeUnit.MINUTES)
                .build()
            WorkManager.getInstance(ctx).enqueueUniqueWork(nombre, politica, req)
        }
    }

    private val repo = Repo(ctx)
    private val prefs = Prefs(ctx)
    private val cascada = crearIA(prefs)
    private val organizer = Organizer(IAConRespaldo(cascada) { Progreso.mensaje.value = it }, prefs.practicas)

    suspend fun ejecutar(c: Clase, accion: Accion) = withContext(Dispatchers.IO) {
        when (accion) {
            Accion.TODO -> {
                // Si ya se transcribió en la tablet, no hace falta subir el audio
                if (!(WhisperLocal.activa(ctx) && c.transcripcion.exists())) transcribir(c)
                organizar(c, c.transcripcion.readText())
            }
            Accion.REHACER -> { File(c.dir, "partes").deleteRecursively(); transcribir(c); organizar(c, c.transcripcion.readText()) }
            Accion.TRANSCRIBIR -> transcribir(c)
            Accion.TRANSCRIBIR_SI_FALTA -> if (!c.transcripcion.exists()) transcribir(c) else Unit
            Accion.ORGANIZAR -> organizar(c, mejorTexto(c))
            Accion.RAPIDO -> organizar(c, if (c.envivo.exists()) c.envivo.readText() else "")
        }
    }

    private fun mejorTexto(c: Clase) = when {
        c.transcripcion.exists() -> c.transcripcion.readText()
        c.envivo.exists() -> c.envivo.readText()
        else -> ""
    }

    private fun transcribir(c: Clase) {
        if (!c.audio.exists()) throw IOException("Esta clase no tiene audio.")
        if (WhisperLocal.activa(ctx)) return transcribirEnTablet(c)
        // Cada tramo ya transcrito se guarda: si se cae el internet a la mitad, se sigue desde ahí
        val carpeta = File(c.dir, "partes").apply { mkdirs(); listFiles()?.filter { it.extension == "m4a" }?.forEach { it.delete() } }
        val total = Audio.duracionWav(c.audio)
        if (total < 1) throw IOException("El audio está vacío.")
        val largo = 28 * 60L
        val n = ((total + largo - 1) / largo).toInt()
        val sb = StringBuilder()
        val segs = mutableListOf<Segmento>()
        for (k in 0 until n) {
            val desde = k * largo
            val hasta = minOf(total, desde + largo)
            if (detenido()) throw IOException("Se detuvo la transcripción.")
            val guardado = File(carpeta, "tramo_%03d.json".format(k))
            val (t, s) = leerTramo(guardado) ?: cascada.transcribirTramo(c.audio, desde, hasta, sb.toString(), carpeta) {
                Progreso.mensaje.value = if (n > 1) "Parte ${k + 1} de $n · $it" else it
            }.also { guardarTramo(guardado, it) }
            if (t.isNotBlank()) sb.append(if (sb.isEmpty()) "" else "\n\n").append(t)
            segs += s
        }
        carpeta.deleteRecursively()
        if (sb.isBlank()) throw IOException("La transcripción salió vacía. ¿Se grabó audio?")
        c.transcripcion.escribirSeguro(sb.toString())
        c.marcaLocal.delete()
        Segmentos.guardar(c, segs)
    }

    private var ultimaNotificacion = 0L

    /** Muestra el avance en la notificación (cada 5 s), para verlo sin abrir la app */
    private fun notificarAvance(msg: String) {
        val ahora = System.currentTimeMillis()
        if (ahora - ultimaNotificacion < 5_000) return
        ultimaNotificacion = ahora
        runCatching {
            ctx.getSystemService(NotificationManager::class.java).notify(2, notificacion(msg.substringBefore(" · conviene"), progreso = true))
        }
    }

    private fun guardarTramo(f: File, r: Pair<String, List<Segmento>>) {
        val arr = org.json.JSONArray()
        r.second.forEach { arr.put(org.json.JSONObject().put("inicio", it.inicio).put("fin", it.fin).put("texto", it.texto)) }
        f.escribirSeguro(org.json.JSONObject().put("texto", r.first).put("segmentos", arr).toString())
    }

    private fun leerTramo(f: File): Pair<String, List<Segmento>>? = runCatching {
        if (!f.exists()) return null
        val j = org.json.JSONObject(f.readText())
        val arr = j.getJSONArray("segmentos")
        j.getString("texto") to (0 until arr.length()).map { i ->
            val x = arr.getJSONObject(i)
            Segmento(x.getDouble("inicio"), x.getDouble("fin"), x.getString("texto"))
        }
    }.getOrNull()

    /** Con whisper.cpp en la tablet: el audio no sale del dispositivo */
    private fun transcribirEnTablet(c: Clase) {
        val m = ModeloWhisper.de(prefs.modeloWhisper)
        val tema = listOf(c.materia, c.titulo).filter { it.isNotBlank() }.joinToString(": ")
        val (texto, segs) = WhisperLocal.transcribir(ctx, m, c.audio, tema,
            avisar = { Progreso.mensaje.value = it; notificarAvance(it) }, detenido = detenido)
        if (texto.isBlank()) throw IOException("La transcripción salió vacía. ¿Se grabó audio?")
        c.transcripcion.escribirSeguro(texto)
        c.marcaLocal.writeText(m.clave)
        Segmentos.guardar(c, segs)
    }

    /** Texto de los marcadores para la IA: lo que se dijo alrededor de cada uno */
    private fun textoMarcas(c: Clase): String {
        val segs = Segmentos.leer(c)
        return Marcas.leer(c).joinToString("\n") { m ->
            val dicho = if (segs.isNotEmpty()) Segmentos.alrededor(segs, m.seg) else m.contexto
            "- ${m.tipo.name} (min ${m.seg / 60}): \"${dicho.take(600)}\""
        }
    }

    /** Resumen de la clase anterior de la misma materia (para que los apuntes tengan continuidad) */
    private fun resumenAnterior(c: Clase): String {
        if (c.esDiario) return ""
        val previa = repo.clasesDe(c.materiaId)
            .filter { it.fecha < c.fecha && it.tieneApuntes && !it.esDiario }
            .maxByOrNull { it.fecha } ?: return ""
        val md = previa.apuntes.readText()
        val resumen = md.substringAfter("## Resumen", "").substringBefore("\n## ").trim()
        return if (resumen.isBlank()) "" else "(${previa.fechaIso}, ${previa.tituloVisible}) ${resumen.take(900)}"
    }

    private fun organizar(c: Clase, texto: String) {
        if (texto.isBlank()) throw IOException("No hay texto para organizar todavía.")
        val md = organizer.organizar(c, texto, textoMarcas(c), resumenAnterior(c)) { Progreso.mensaje.value = it }
        c.apuntes.escribirSeguro(md)
        if (prefs.ahorrarEspacio) Audio.comprimirClase(c)
    }

    suspend fun lote(ids: List<String>?, accion: Accion): Int = lock.withLock {
        // Si no se pidió una clase concreta: todas las que tienen audio y aún no tienen apuntes
        val lista = ids?.mapNotNull { repo.clase(it) } ?: repo.clases().filter { it.pendiente }.reversed()
        var hechas = 0
        for (c0 in lista) {
            val c = repo.clase(c0.id) ?: continue
            if (ids == null && !c.pendiente) continue
            Progreso.claseId.value = c.id
            Progreso.mensaje.value = "Preparando ${c.materia}…"
            try {
                ejecutar(c, accion)
                hechas++
                Progreso.terminadas.value++
            } finally {
                Progreso.claseId.value = null
                Progreso.mensaje.value = ""
            }
        }
        hechas
    }

    fun avisoForeground(): ForegroundInfo {
        val n = notificacion("Organizando tus apuntes…", progreso = true)
        return if (Build.VERSION.SDK_INT >= 29) ForegroundInfo(2, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
        else ForegroundInfo(2, n)
    }

    fun avisarListos(n: Int, accion: Accion) {
        if (n <= 0) return
        val soloTexto = accion == Accion.TRANSCRIBIR || accion == Accion.TRANSCRIBIR_SI_FALTA
        val titulo = when {
            soloTexto && n == 1 -> "Transcripción lista"
            soloTexto -> "$n transcripciones listas"
            n == 1 -> "Tus apuntes están listos"
            else -> "$n clases con apuntes listos"
        }
        val nm = ctx.getSystemService(NotificationManager::class.java)
        nm.notify(3, notificacion(titulo, progreso = false))
    }

    private fun notificacion(titulo: String, progreso: Boolean): Notification {
        val nm = ctx.getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(NotificationChannel(CANAL, "Organizar apuntes", NotificationManager.IMPORTANCE_LOW))
        val open = PendingIntent.getActivity(
            ctx, 1, Intent(ctx, MainActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        return Notification.Builder(ctx, CANAL)
            .setContentTitle(titulo)
            .setSmallIcon(android.R.drawable.ic_menu_edit)
            .setContentIntent(open)
            .setOngoing(progreso)
            .setAutoCancel(!progreso)
            .apply { if (progreso) setProgress(0, 0, true) }
            .build()
    }
}

class ProcesarWorker(ctx: Context, params: WorkerParameters) : CoroutineWorker(ctx, params) {

    override suspend fun doWork(): Result {
        val p = Procesador(applicationContext) { isStopped }
        try {
            setForeground(p.avisoForeground())
        } catch (e: Exception) {
            // Algunos sistemas no dejan iniciarlo en segundo plano; seguimos de todos modos
        }
        val accion = Accion.valueOf(inputData.getString("accion") ?: Accion.TODO.name)
        val ids = inputData.getString("id")?.let { listOf(it) }
        return try {
            val n = p.lote(ids, accion)
            p.avisarListos(n, accion)
            Result.success()
        } catch (e: ErrorClave) {
            Progreso.error.value = e.message
            Result.failure()
        } catch (e: java.net.UnknownHostException) {
            Result.retry()   // se fue el internet: reintenta solo más tarde
        } catch (e: java.net.SocketTimeoutException) {
            Result.retry()
        } catch (e: Exception) {
            Progreso.error.value = e.message ?: e.toString()
            Result.failure()
        }
    }
}
