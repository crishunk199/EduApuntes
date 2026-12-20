package com.crishunk.eduapuntes

import android.app.AlarmManager
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.widget.RemoteViews
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Locale
import java.util.concurrent.TimeUnit

/** Extra del Intent para abrir la app lista para grabar una materia */
const val EXTRA_GRABAR = "grabar"

/** Intent que abre la app y pregunta el tema para grabar [materiaId] */
fun intentGrabar(ctx: Context, materiaId: String?): PendingIntent {
    val i = Intent(ctx, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
    if (materiaId != null) i.putExtra(EXTRA_GRABAR, materiaId)
    return PendingIntent.getActivity(ctx, 100 + (materiaId?.hashCode() ?: 0) % 1000, i,
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
}

private fun canal(ctx: Context, id: String, nombre: String, importancia: Int = NotificationManager.IMPORTANCE_DEFAULT) {
    ctx.getSystemService(NotificationManager::class.java).createNotificationChannel(NotificationChannel(id, nombre, importancia))
}

/* ============================================================================
 * Recordatorios de entregas: un día antes y el mismo día
 * ========================================================================== */

object Recordatorios {
    private const val CANAL = "entregas"

    /** Revisa las entregas dos veces al día (WorkManager sigue programado aunque se reinicie la tablet) */
    fun programar(ctx: Context) {
        val req = PeriodicWorkRequestBuilder<TareasWorker>(12, TimeUnit.HOURS).build()
        WorkManager.getInstance(ctx).enqueueUniquePeriodicWork("recordar-tareas", ExistingPeriodicWorkPolicy.KEEP, req)
    }

    /** Las entregas de hoy o mañana de las que todavía no se avisó. Regresa (tarea, clave del aviso). */
    fun porAvisar(entregas: List<Tarea>, hoy: String, manana: String, avisadas: Set<String>): List<Pair<Tarea, String>> =
        entregas.filter { it.fecha == hoy || it.fecha == manana }
            .map { it to "${it.clave}|${it.fecha}|${if (it.fecha == hoy) "hoy" else "manana"}" }
            .filter { it.second !in avisadas }

    fun revisar(ctx: Context) {
        val prefs = Prefs(ctx)
        if (!prefs.recordarTareas) return
        val f = SimpleDateFormat("yyyy-MM-dd", Locale.US)
        val cal = Calendar.getInstance()
        val hoy = f.format(cal.time)
        cal.add(Calendar.DAY_OF_YEAR, 1)
        val manana = f.format(cal.time)
        val lista = porAvisar(proximasEntregas(Repo(ctx).clases(), prefs.tareasHechas), hoy, manana, prefs.tareasAvisadas)
        if (lista.isEmpty()) return

        canal(ctx, CANAL, "Recordatorios de entregas")
        val deHoy = lista.count { it.first.fecha == hoy }
        val titulo = when {
            deHoy > 0 && deHoy == lista.size -> if (deHoy == 1) "Hoy entregas una tarea" else "Hoy entregas $deHoy tareas"
            deHoy == 0 -> if (lista.size == 1) "Mañana entregas una tarea" else "Mañana entregas ${lista.size} tareas"
            else -> "Tienes ${lista.size} entregas entre hoy y mañana"
        }
        val estilo = Notification.InboxStyle()
        lista.take(6).forEach { (t, _) -> estilo.addLine("${if (t.fecha == hoy) "Hoy" else "Mañana"} · ${t.clase.materia}: ${t.texto.take(70)}") }
        val abrir = PendingIntent.getActivity(ctx, 5, Intent(ctx, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE)
        val n = Notification.Builder(ctx, CANAL)
            .setSmallIcon(android.R.drawable.ic_popup_reminder)
            .setContentTitle(titulo)
            .setContentText(lista.first().first.let { "${it.clase.materia}: ${it.texto.take(80)}" })
            .setStyle(estilo)
            .setContentIntent(abrir)
            .setAutoCancel(true)
            .build()
        runCatching { ctx.getSystemService(NotificationManager::class.java).notify(10, n) }
        prefs.tareasAvisadas = (prefs.tareasAvisadas + lista.map { it.second }).toList().takeLast(300).toSet()
    }
}

class TareasWorker(ctx: Context, params: WorkerParameters) : CoroutineWorker(ctx, params) {
    override suspend fun doWork(): Result {
        runCatching { Recordatorios.revisar(applicationContext) }
        runCatching { Widget.actualizar(applicationContext) }
        return Result.success()
    }
}

/* ============================================================================
 * Aviso de clase: 5 minutos antes de cada bloque del horario, con botón para grabar.
 * Android no deja empezar a usar el micrófono desde segundo plano, así que el aviso abre la app.
 * ========================================================================== */

object AvisoClase {
    private const val CANAL = "aviso-clase"
    private const val ANTES_MIN = 5

    /** Siguiente inicio de clase (ms) después de [desde], con su materia y bloque */
    fun siguiente(materias: List<Materia>, desde: Calendar): Triple<Materia, Bloque, Long>? {
        val opciones = materias.filter { !it.archivada }.flatMap { m -> m.horario.map { b -> m to b } }
        if (opciones.isEmpty()) return null
        return opciones.map { (m, b) ->
            val c = (desde.clone() as Calendar).apply {
                set(Calendar.HOUR_OF_DAY, b.desde / 60); set(Calendar.MINUTE, b.desde % 60)
                set(Calendar.SECOND, 0); set(Calendar.MILLISECOND, 0)
            }
            val hoy = ((desde.get(Calendar.DAY_OF_WEEK) + 5) % 7) + 1 // lunes = 1
            var dias = (b.dia - hoy + 7) % 7
            if (dias == 0 && c.timeInMillis <= desde.timeInMillis) dias = 7
            c.add(Calendar.DAY_OF_YEAR, dias)
            Triple(m, b, c.timeInMillis)
        }.minByOrNull { it.third }
    }

    private fun pendiente(ctx: Context) = PendingIntent.getBroadcast(ctx, 7, Intent(ctx, AvisoClaseReceiver::class.java),
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)

    fun programar(ctx: Context) {
        val am = ctx.getSystemService(AlarmManager::class.java)
        am.cancel(pendiente(ctx))
        if (!Prefs(ctx).avisoClase) return
        val ahora = Calendar.getInstance().apply { add(Calendar.MINUTE, ANTES_MIN + 1) }
        val (_, _, inicio) = siguiente(Repo(ctx).materias(), ahora) ?: return
        am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, inicio - ANTES_MIN * 60_000L, pendiente(ctx))
    }

    fun avisar(ctx: Context) {
        if (!Prefs(ctx).avisoClase || RecordingService.recording.value) return
        val ahora = Calendar.getInstance().apply { add(Calendar.MINUTE, -ANTES_MIN - 2) }
        val (m, b, inicio) = siguiente(Repo(ctx).materias(), ahora) ?: return
        if (inicio - System.currentTimeMillis() > 20 * 60_000L) return // la alarma se atrasó demasiado
        canal(ctx, CANAL, "Aviso antes de clase", NotificationManager.IMPORTANCE_HIGH)
        val n = Notification.Builder(ctx, CANAL)
            .setSmallIcon(android.R.drawable.ic_btn_speak_now)
            .setContentTitle("En $ANTES_MIN min: ${m.nombre}")
            .setContentText("${b.inicio}–${b.fin} · Toca para grabar la clase")
            .setContentIntent(intentGrabar(ctx, m.id))
            .addAction(Notification.Action.Builder(android.graphics.drawable.Icon.createWithResource(ctx, android.R.drawable.ic_btn_speak_now), "● Grabar", intentGrabar(ctx, m.id)).build())
            .setAutoCancel(true)
            .build()
        runCatching { ctx.getSystemService(NotificationManager::class.java).notify(11, n) }
    }
}

class AvisoClaseReceiver : BroadcastReceiver() {
    override fun onReceive(ctx: Context, intent: Intent) {
        runCatching { AvisoClase.avisar(ctx) }
        runCatching { AvisoClase.programar(ctx) }
        runCatching { Widget.actualizar(ctx) }
    }
}

/** Al prender la tablet: volver a programar el aviso de clase */
class ArranqueReceiver : BroadcastReceiver() {
    override fun onReceive(ctx: Context, intent: Intent) {
        if (intent.action != Intent.ACTION_BOOT_COMPLETED && intent.action != Intent.ACTION_MY_PACKAGE_REPLACED) return
        runCatching { AvisoClase.programar(ctx) }
        runCatching { Recordatorios.programar(ctx) }
        runCatching { Widget.actualizar(ctx) }
    }
}

/* ============================================================================
 * Widget de la pantalla de inicio: «Ahora: Didáctica · ● Grabar»
 * ========================================================================== */

class WidgetGrabar : AppWidgetProvider() {
    override fun onUpdate(ctx: Context, manager: AppWidgetManager, ids: IntArray) = Widget.actualizar(ctx)
}

object Widget {
    fun actualizar(ctx: Context) {
        val manager = AppWidgetManager.getInstance(ctx) ?: return
        val ids = manager.getAppWidgetIds(ComponentName(ctx, WidgetGrabar::class.java))
        if (ids.isEmpty()) return
        val materias = Repo(ctx).materias().filter { !it.archivada }
        val ahora = Horario.actual(materias)
        val sig = if (ahora == null) AvisoClase.siguiente(materias, Calendar.getInstance()) else null
        val v = RemoteViews(ctx.packageName, R.layout.widget_grabar)
        when {
            RecordingService.recording.value -> {
                v.setTextViewText(R.id.widget_titulo, "Grabando…")
                v.setTextViewText(R.id.widget_detalle, "Toca para ver la clase")
                v.setTextViewText(R.id.widget_boton, "Abrir")
                v.setOnClickPendingIntent(R.id.widget_raiz, intentGrabar(ctx, null))
            }
            ahora != null -> {
                v.setTextViewText(R.id.widget_titulo, "Ahora: ${ahora.first.nombre}")
                v.setTextViewText(R.id.widget_detalle, "${ahora.second.inicio}–${ahora.second.fin}")
                v.setTextViewText(R.id.widget_boton, "● Grabar")
                v.setInt(R.id.widget_boton, "setBackgroundColor", ahora.first.color.toInt())
                v.setOnClickPendingIntent(R.id.widget_raiz, intentGrabar(ctx, ahora.first.id))
            }
            else -> {
                v.setTextViewText(R.id.widget_titulo, "EduApuntes")
                v.setTextViewText(R.id.widget_detalle, sig?.let { (m, b, _) -> "Sigue: ${m.nombre} · ${DIAS[b.dia - 1].take(3)} ${b.inicio}" }
                    ?: "Toca para grabar una clase")
                v.setTextViewText(R.id.widget_boton, "● Grabar")
                v.setInt(R.id.widget_boton, "setBackgroundColor", Color.parseColor("#2E5E4E"))
                v.setOnClickPendingIntent(R.id.widget_raiz, intentGrabar(ctx, ""))
            }
        }
        manager.updateAppWidget(ids, v)
    }
}
