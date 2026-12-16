package pe.geobiol.ruidoblanco

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ServiceInfo
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.PowerManager
import pe.geobiol.ruidoblanco.audio.Catalogo
import pe.geobiol.ruidoblanco.audio.Mezcla
import pe.geobiol.ruidoblanco.audio.Motor
import pe.geobiol.ruidoblanco.audio.SR

/**
 * Servicio en primer plano: mantiene el sonido con la pantalla apagada,
 * muestra la notificación con los controles y respeta llamadas y audífonos.
 */
class ServicioSonido : Service() {

    companion object {
        const val ACCION_INICIAR = "pe.geobiol.ruidoblanco.INICIAR"
        const val ACCION_PAUSAR = "pe.geobiol.ruidoblanco.PAUSAR"
        const val ACCION_REANUDAR = "pe.geobiol.ruidoblanco.REANUDAR"
        const val ACCION_DETENER = "pe.geobiol.ruidoblanco.DETENER"
        const val ACCION_TEMPORIZADOR = "pe.geobiol.ruidoblanco.TEMPORIZADOR"
        const val ACCION_SIGUIENTE = "pe.geobiol.ruidoblanco.SIGUIENTE"
        const val EXTRA_MINUTOS = "minutos"
        private const val CANAL = "reproduccion"
        private const val ID_NOTIF = 432

        fun enviar(c: Context, accion: String, minutos: Int? = null) {
            val i = Intent(c, ServicioSonido::class.java).setAction(accion)
            if (minutos != null) i.putExtra(EXTRA_MINUTOS, minutos)
            if (accion == ACCION_INICIAR) {
                c.startForegroundService(i)
            } else {
                c.startService(i)
            }
        }
    }

    private val principal = Handler(Looper.getMainLooper())
    private var motor: Motor? = null
    private var bloqueo: PowerManager.WakeLock? = null
    private lateinit var audio: AudioManager
    private var pedidoFoco: AudioFocusRequest? = null
    private var pausadoPorFoco = false
    private var ultimoTextoNotif = ""

    private val ruidoso = object : BroadcastReceiver() {
        override fun onReceive(c: Context, i: Intent) {
            // Se desconectaron los audífonos: pausamos para que no suene por el parlante.
            if (i.action == AudioManager.ACTION_AUDIO_BECOMING_NOISY) pausar()
        }
    }
    private var receptorRegistrado = false

    private val alCambiarFoco = AudioManager.OnAudioFocusChangeListener { cambio ->
        when (cambio) {
            AudioManager.AUDIOFOCUS_LOSS_TRANSIENT,
            AudioManager.AUDIOFOCUS_LOSS -> {
                // Llamada u otra app que reproduce: pausamos y retomamos al terminar.
                if (motor?.pausado == false) { pausadoPorFoco = true; pausar() }
            }
            AudioManager.AUDIOFOCUS_GAIN -> {
                if (pausadoPorFoco) { pausadoPorFoco = false; reanudar() }
            }
        }
    }

    private val tic = object : Runnable {
        override fun run() {
            publicar()
            principal.postDelayed(this, 1000)
        }
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        audio = getSystemService(AUDIO_SERVICE) as AudioManager
        crearCanal()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACCION_INICIAR -> iniciar(intent.getIntExtra(EXTRA_MINUTOS, Prefs.minutos(this)))
            ACCION_PAUSAR -> pausar()
            ACCION_REANUDAR -> reanudar()
            ACCION_TEMPORIZADOR -> {
                val min = intent.getIntExtra(EXTRA_MINUTOS, 0)
                if (motor == null) { terminar(); return START_NOT_STICKY }
                motor?.fijarTemporizador(min)
                ajustarBloqueo(min)
                publicar()
            }
            ACCION_SIGUIENTE -> {
                if (motor == null) { terminar(); return START_NOT_STICKY }
                // Cambia los sonidos en vivo; el tiempo que falta sigue igual.
                Mezclas.siguiente(this)?.let { Mezclas.aplicar(this, it, conTiempo = false) }
                publicar()
            }
            ACCION_DETENER -> {
                val m = motor
                if (m == null || m.pausado) terminar() else m.detenerSuave()
            }
            else -> if (motor == null) { terminar(); return START_NOT_STICKY }
        }
        return START_NOT_STICKY
    }

    private fun iniciar(minutos: Int) {
        Prefs.cargarMezcla(this)
        primerPlano()
        if (!receptorRegistrado) {
            registerReceiver(ruidoso, IntentFilter(AudioManager.ACTION_AUDIO_BECOMING_NOISY))
            receptorRegistrado = true
        }
        pedirFoco()
        ajustarBloqueo(minutos)
        val m = motor ?: Motor { principal.post { terminar() } }.also { motor = it }
        if (m.pausado) m.reanudar()
        m.iniciar(minutos)
        principal.removeCallbacks(tic)
        principal.post(tic)
    }

    private fun pausar() {
        motor?.pausar()
        publicar()
    }

    private fun reanudar() {
        pedirFoco()
        motor?.reanudar()
        publicar()
    }

    private fun terminar() {
        principal.removeCallbacks(tic)
        motor?.detener()
        motor = null
        soltarFoco()
        bloqueo?.let { if (it.isHeld) it.release() }
        bloqueo = null
        if (receptorRegistrado) { unregisterReceiver(ruidoso); receptorRegistrado = false }
        Estado.reproduccion.value = Reproduccion()
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    override fun onDestroy() {
        if (motor != null) terminar()
        super.onDestroy()
    }

    // ───────── Bloqueo de suspensión: el procesador sigue despierto mientras suena ─────────

    private fun ajustarBloqueo(minutos: Int) {
        val pm = getSystemService(POWER_SERVICE) as PowerManager
        val b = bloqueo ?: pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "RuidoBlanco:sonido").also {
            it.setReferenceCounted(false)
            bloqueo = it
        }
        if (minutos > 0) b.acquire(minutos * 60_000L + 10 * 60_000L) else b.acquire()
    }

    // ───────── Foco de audio ─────────

    private fun pedirFoco() {
        val p = pedidoFoco ?: AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN)
            .setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_MEDIA)
                    .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                    .build()
            )
            .setOnAudioFocusChangeListener(alCambiarFoco, principal)
            .build().also { pedidoFoco = it }
        audio.requestAudioFocus(p)
    }

    private fun soltarFoco() {
        pedidoFoco?.let { audio.abandonAudioFocusRequest(it) }
    }

    // ───────── Notificación ─────────

    private fun crearCanal() {
        val canal = NotificationChannel(CANAL, "Reproducción", NotificationManager.IMPORTANCE_LOW).apply {
            description = "Controles mientras suena el ruido"
            setShowBadge(false)
            setSound(null, null)
        }
        (getSystemService(NOTIFICATION_SERVICE) as NotificationManager).createNotificationChannel(canal)
    }

    private fun primerPlano() {
        val n = notificacion()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            startForeground(ID_NOTIF, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK)
        } else {
            startForeground(ID_NOTIF, n)
        }
    }

    private fun restanteMs(): Long {
        val r = motor?.restantes ?: -1L
        return if (r < 0) -1L else r * 1000L / SR
    }

    private fun nombresActivos(): String {
        val nombres = Catalogo.sonidos.indices
            .filter { Mezcla.ganancia[it] > 0f }
            .map { Catalogo.sonidos[it].nombre }
        val lista = if (nombres.isEmpty()) "Ningún sonido activo" else nombres.joinToString(", ")
        val mezcla = Mezclas.actual(this)
        return if (mezcla.isBlank()) lista else "$mezcla · $lista"
    }

    private fun notificacion(): Notification {
        val pausado = motor?.pausado == true
        val abrir = PendingIntent.getActivity(
            this, 0, Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        fun accion(a: String, cod: Int) = PendingIntent.getService(
            this, cod, Intent(this, ServicioSonido::class.java).setAction(a),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        val ms = restanteMs()
        val b = Notification.Builder(this, CANAL)
        val titulo = if (pausado) "En pausa · ${Prefs.textoRestante(ms)}" else Prefs.textoRestante(ms)
        b.setSmallIcon(R.drawable.ic_stat_sonido)
            .setContentTitle(titulo)
            .setContentText(nombresActivos())
            .setContentIntent(abrir)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setVisibility(Notification.VISIBILITY_PUBLIC)
        if (!pausado && ms > 0) {
            // Cuenta regresiva en vivo (horas:minutos:segundos) sin abrir la app.
            b.setWhen(System.currentTimeMillis() + ms)
                .setShowWhen(true)
                .setUsesChronometer(true)
                .setChronometerCountDown(true)
        } else {
            b.setShowWhen(false)
        }
        b.addAction(
            Notification.Action.Builder(
                null as android.graphics.drawable.Icon?,
                if (pausado) "Reanudar" else "Pausar",
                accion(if (pausado) ACCION_REANUDAR else ACCION_PAUSAR, 1)
            ).build()
        )
        if (Mezclas.lista(this).isNotEmpty()) {
            b.addAction(
                Notification.Action.Builder(null as android.graphics.drawable.Icon?, "Siguiente mezcla", accion(ACCION_SIGUIENTE, 3)).build()
            )
        }
        b.addAction(Notification.Action.Builder(null as android.graphics.drawable.Icon?, "Detener", accion(ACCION_DETENER, 2)).build())
        return b.build()
    }

    /** Actualiza la pantalla cada segundo y la notificación solo cuando cambia el texto. */
    private fun publicar() {
        val m = motor ?: return
        val ms = restanteMs()
        Estado.reproduccion.value = Reproduccion(sonando = true, pausado = m.pausado, restanteMs = ms)
        val texto = "${m.pausado}|${Prefs.textoRestante(ms)}|${nombresActivos()}|${Mezclas.lista(this).size}"
        if (texto != ultimoTextoNotif) {
            ultimoTextoNotif = texto
            (getSystemService(NOTIFICATION_SERVICE) as NotificationManager).notify(ID_NOTIF, notificacion())
        }
    }
}
