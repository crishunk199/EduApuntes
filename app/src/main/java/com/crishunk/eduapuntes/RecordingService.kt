package com.crishunk.eduapuntes

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import android.os.PowerManager
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

/**
 * Graba en primer plano (sigue con la pantalla apagada) y muestra subtítulos en vivo sin internet.
 * Al terminar, deja la clase en cola para procesarse con IA cuando haya Wi-Fi.
 */
class RecordingService : Service() {

    companion object {
        private const val ACTION_START = "start"
        private const val ACTION_STOP = "stop"
        private const val ACTION_PAUSA = "pausa"
        private const val CHANNEL = "grabacion"

        val recording = MutableStateFlow(false)
        /** En pausa (receso): el tiempo y el audio no avanzan */
        val pausado = MutableStateFlow(false)
        val seconds = MutableStateFlow(0L)
        val currentId = MutableStateFlow<String?>(null)
        /** Frases ya reconocidas y frase en curso */
        val textoFinal = MutableStateFlow("")
        val parcial = MutableStateFlow("")
        val avisoSubtitulos = MutableStateFlow<String?>(null)
        val marcas = MutableStateFlow<List<Marca>>(emptyList())

        /** Guarda un marcador en el segundo actual, con lo último que se escuchó como contexto */
        fun marcar(ctx: Context, tipo: TipoMarca) {
            val id = currentId.value ?: return
            if (!recording.value) return
            val c = Repo(ctx).clase(id) ?: return
            val contexto = (textoFinal.value.trimEnd().takeLast(220) + " " + parcial.value).trim()
            val m = Marca(seconds.value, tipo, contexto)
            Marcas.agregar(c, m)
            marcas.value = marcas.value + m
        }

        fun start(ctx: Context, clase: Clase) {
            ctx.startForegroundService(
                Intent(ctx, RecordingService::class.java).setAction(ACTION_START).putExtra("id", clase.id)
            )
        }

        /** Pausa o reanuda la grabación */
        fun alternarPausa(ctx: Context) {
            ctx.startService(Intent(ctx, RecordingService::class.java).setAction(ACTION_PAUSA))
        }

        fun stop(ctx: Context) {
            ctx.startService(Intent(ctx, RecordingService::class.java).setAction(ACTION_STOP))
        }
    }

    private val scope = CoroutineScope(Dispatchers.IO + SupervisorJob())
    private var recorder: WavRecorder? = null
    private var subt: Subtitulador? = null
    private var tick: Job? = null
    private var wakeLock: PowerManager.WakeLock? = null
    private var clase: Clase? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_START -> Repo(this).clase(intent.getStringExtra("id") ?: "")?.let { iniciar(it) }
            ACTION_STOP -> detener()
            ACTION_PAUSA -> recorder?.let { r ->
                r.pausado = !r.pausado
                pausado.value = r.pausado
                val c = clase
                if (c != null) getSystemService(NotificationManager::class.java).notify(1,
                    notificacion((if (r.pausado) "⏸ En pausa: " else "Grabando: ") + c.materia))
            }
        }
        return START_NOT_STICKY
    }

    private fun iniciar(c: Clase) {
        if (recorder != null) return
        clase = c
        val n = notificacion(if (c.esDiario) "Grabando diario de campo" else "Grabando: ${c.materia}")
        if (Build.VERSION.SDK_INT >= 29) startForeground(1, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE)
        else startForeground(1, n)
        val pm = getSystemService(POWER_SERVICE) as PowerManager
        wakeLock = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "EduApuntes:grabar").apply { acquire() }

        pausado.value = false
        currentId.value = c.id
        textoFinal.value = ""
        parcial.value = ""
        seconds.value = 0
        avisoSubtitulos.value = null
        marcas.value = emptyList()

        subt = if (ModeloVoz.listo(this)) Subtitulador(
            ModeloVoz.dir(this),
            onFinal = { frase ->
                c.envivo.appendText(frase + "\n")
                textoFinal.value = textoFinal.value + frase + "\n"
            },
            onParcial = { parcial.value = it },
            onError = { avisoSubtitulos.value = it },
        ) else {
            avisoSubtitulos.value = "Para ver el texto en vivo, descarga el modelo de voz en Ajustes (una sola vez). El audio sí se está grabando."
            null
        }

        val r = WavRecorder(c.audio) { buf, n -> subt?.alimentar(buf, n) }
        try {
            r.start()
        } catch (e: Exception) {
            avisoSubtitulos.value = "No se pudo abrir el micrófono: ${e.message}. Cierra otras apps que lo usen y vuelve a intentar."
            detener()
            return
        }
        recorder = r
        recording.value = true

        // El tiempo sale del audio guardado: así las pausas no cuentan y los marcadores caen justo
        tick = scope.launch {
            while (isActive) {
                seconds.value = r.segundos
                r.error?.let { avisoSubtitulos.value = it }
                delay(500)
            }
        }
    }

    private fun detener() {
        val c = clase ?: run { stopSelf(); return }
        tick?.cancel()
        recorder?.let { it.stop(); seconds.value = it.segundos }
        recorder = null
        recording.value = false
        pausado.value = false
        scope.launch {
            subt?.cerrar()   // termina de reconocer lo último
            subt = null
            val repo = Repo(this@RecordingService)
            repo.clase(c.id)?.let { repo.guardarClase(it.copy(duracionSeg = seconds.value)) }

            val prefs = Prefs(this@RecordingService)
            // Con «Transcribir en la tablet» activado, se transcribe aquí mismo sin internet
            if (WhisperLocal.activa(this@RecordingService)) Procesador.encolarLocal(this@RecordingService, c.id)
            if (prefs.autoWifi && prefs.listo) Procesador.encolarAutomatico(this@RecordingService)

            wakeLock?.let { if (it.isHeld) it.release() }
            wakeLock = null
            currentId.value = null
            stopForeground(STOP_FOREGROUND_REMOVE)
            stopSelf()
        }
    }

    private fun notificacion(texto: String): Notification {
        val nm = getSystemService(NOTIFICATION_SERVICE) as NotificationManager
        nm.createNotificationChannel(
            NotificationChannel(CHANNEL, "Grabación de clase", NotificationManager.IMPORTANCE_LOW)
        )
        val open = PendingIntent.getActivity(
            this, 0, Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        return Notification.Builder(this, CHANNEL)
            .setContentTitle(texto)
            .setContentText("Toca para ver lo que se está grabando")
            .setSmallIcon(android.R.drawable.ic_btn_speak_now)
            .setContentIntent(open)
            .setOngoing(true)
            .build()
    }

    override fun onDestroy() {
        recorder?.stop()
        subt?.cerrar()
        scope.cancel()
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null
}
