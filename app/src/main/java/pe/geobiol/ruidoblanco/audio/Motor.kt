package pe.geobiol.ruidoblanco.audio

import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import kotlin.math.abs
import kotlin.math.min
import kotlin.math.tanh

/** Lista de sonidos que ofrece la app, en el orden en que se muestran. */
object Catalogo {
    data class Sonido(val id: String, val nombre: String, val detalle: String)

    val sonidos = listOf(
        Sonido("t432", "432 Hz", "Tono de 432 Hz"),
        Sonido("blanco", "Ruido blanco", "Parejo y brillante"),
        Sonido("rosa", "Ruido rosa", "Más suave que el blanco"),
        Sonido("marron", "Ruido marrón", "Grave y profundo"),
        Sonido("ventilador", "Ventilador", "Aire con vaivén de aspas"),
        Sonido("secadora", "Secadora de ropa", "Tambor girando"),
        Sonido("secadorpelo", "Secadora de pelo", "Chorro de aire y motor"),
        Sonido("lavadora", "Lavadora", "Agua que va y viene"),
        Sonido("lluvia", "Lluvia", "Lluvia fina con gotas"),
        Sonido("techo", "Lluvia en techo", "Golpeteo de gotas sobre el techo"),
        Sonido("olas", "Olas del mar", "Oleaje lento"),
        Sonido("avion", "Cabina de avión", "Rumor grave y constante"),
        Sonido("latido", "Latido de corazón", "Lub-dub grave y pausado"),
    )

    val modos432 = listOf("Suave", "Puro", "Binaural")

    fun crear(): List<Gen> = listOf(
        Tono432(), Blanco(), RuidoRosa(), RuidoMarron(), Ventilador(), SecadoraRopa(),
        SecadoraPelo(), Lavadora(), Lluvia(), LluviaTecho(), Olas(), Avion(), Latido(),
    )
}

/**
 * Lo que la pantalla le pide al motor. La pantalla escribe, el hilo de audio lee.
 * Los cambios se aplican en vivo, con rampas para que no haya chasquidos.
 */
object Mezcla {
    val ganancia = FloatArray(Catalogo.sonidos.size)
    @Volatile var modo432 = 0

    /** Volumen 0..1 del deslizador → ganancia con curva perceptual. */
    fun fijar(indice: Int, activo: Boolean, volumen: Float) {
        ganancia[indice] = if (activo) volumen * volumen else 0f
    }

    fun haySonido(): Boolean = ganancia.any { it > 0f }
}

/**
 * Motor de audio: genera la mezcla en un hilo propio y la envía a AudioTrack.
 * Lleva la cuenta del tiempo por muestras reproducidas, así el temporizador es exacto.
 */
class Motor(private val alTerminar: () -> Unit) {

    private val bloque = 2048
    private val gens = Catalogo.crear()
    private val gAnterior = FloatArray(gens.size)
    private val buf = FloatArray(bloque * 2)

    @Volatile private var corriendo = false
    @Volatile var pausado = false
        private set
    private val candado = Object()
    private var hilo: Thread? = null
    private var pista: AudioTrack? = null

    /** Muestras que faltan para terminar. -1 = sin parar. */
    @Volatile var restantes: Long = -1L
        private set

    // Volumen general para entradas y salidas suaves.
    private var maestro = 0f
    private var subida = 0f            // incremento por muestra al entrar
    @Volatile private var apagando = false
    private var bajadaRapida = 0f

    private val entradaSeg = 4f
    private val salidaSeg = 90f

    fun iniciar(minutos: Int) {
        fijarTemporizador(minutos)
        if (corriendo) return
        corriendo = true
        maestro = 0f
        subida = 1f / (entradaSeg * SR)
        hilo = Thread({ bucle() }, "motor-audio").apply {
            priority = Thread.MAX_PRIORITY
            start()
        }
    }

    fun fijarTemporizador(minutos: Int) {
        restantes = if (minutos <= 0) -1L else minutos.toLong() * 60L * SR
    }

    // La pausa la aplica el propio hilo de audio (así nunca queda bloqueado escribiendo).
    fun pausar() {
        pausado = true
    }

    fun reanudar() {
        synchronized(candado) {
            pausado = false
            candado.notifyAll()
        }
    }

    /** Baja el volumen en un segundo y medio y luego termina. */
    fun detenerSuave() {
        if (pausado) { detener(); return }
        bajadaRapida = 1f / (1.5f * SR)
        apagando = true
    }

    fun detener() {
        corriendo = false
        synchronized(candado) { candado.notifyAll() }
        hilo?.join(1500)
        hilo = null
    }

    private fun bucle() {
        // Calibración de volúmenes (una sola vez por proceso).
        calibrar()

        val minimo = AudioTrack.getMinBufferSize(SR, AudioFormat.CHANNEL_OUT_STEREO, AudioFormat.ENCODING_PCM_FLOAT)
        val pista = AudioTrack.Builder()
            .setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_MEDIA)
                    .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                    .build()
            )
            .setAudioFormat(
                AudioFormat.Builder()
                    .setSampleRate(SR)
                    .setEncoding(AudioFormat.ENCODING_PCM_FLOAT)
                    .setChannelMask(AudioFormat.CHANNEL_OUT_STEREO)
                    .build()
            )
            .setBufferSizeInBytes(maxOf(minimo, bloque * 2 * 4) * 4)
            .setTransferMode(AudioTrack.MODE_STREAM)
            .build()
        this.pista = pista
        pista.play()

        var terminado = false
        try {
            while (corriendo) {
                if (pausado) {
                    pista.pause()
                    pista.flush()
                    synchronized(candado) { while (pausado && corriendo) candado.wait(500) }
                    if (!corriendo) break
                    maestro = 0f
                    subida = 1f / (1.5f * SR)
                    pista.play()
                    continue
                }
                render()
                pista.write(buf, 0, buf.size, AudioTrack.WRITE_BLOCKING)

                if (restantes > 0) {
                    restantes -= bloque
                    if (restantes <= 0) { terminado = true; break }
                }
                if (apagando && maestro <= 0f) { terminado = true; break }
            }
        } finally {
            try { pista.stop() } catch (_: Exception) {}
            pista.release()
            this.pista = null
            corriendo = false
        }
        if (terminado) alTerminar()
    }

    private fun render() {
        java.util.Arrays.fill(buf, 0f)
        (gens[0] as Tono432).modo = Mezcla.modo432
        for (i in gens.indices) {
            val g1 = Mezcla.ganancia[i]
            val g0 = gAnterior[i]
            if (g0 == 0f && g1 == 0f) continue
            // Rampa limitada: el volumen cambia poco a poco (evita chasquidos).
            val paso = 0.05f
            val objetivo = if (abs(g1 - g0) > paso) g0 + paso * Math.signum(g1 - g0) else g1
            gens[i].render(buf, bloque, g0, objetivo)
            gAnterior[i] = objetivo
        }
        // Volumen general: entrada, salida al final del temporizador, apagado rápido.
        val salida = salidaSeg * SR
        var i = 0
        for (f in 0 until bloque) {
            var objetivo = 1f
            val r = restantes
            if (r > 0) objetivo = min(1f, (r - f) / salida)
            if (apagando) {
                maestro -= bajadaRapida
                if (maestro < 0f) maestro = 0f
            } else if (maestro < objetivo) {
                maestro = min(objetivo, maestro + subida)
            } else {
                maestro = objetivo
            }
            val k = maestro * 0.9f
            buf[i] = limitar(buf[i] * k)
            buf[i + 1] = limitar(buf[i + 1] * k)
            i += 2
        }
    }

    private fun limitar(x: Float): Float {
        val a = abs(x)
        if (a <= 0.8f) return x
        val y = 0.8f + 0.2f * tanh((a - 0.8f) / 0.2f)
        return if (x < 0) -y else y
    }

    private fun calibrar() {
        val hecho = normas
        if (hecho != null) {
            for (i in gens.indices) gens[i].norma = hecho[i]
            return
        }
        val n = FloatArray(gens.size)
        for (i in gens.indices) {
            val segundos = if (gens[i] is Olas || gens[i] is Lavadora || gens[i] is Latido) 12 else 4
            gens[i].calibrarA(0.16f, segundos)
            n[i] = gens[i].norma
        }
        normas = n
    }

    companion object {
        @Volatile private var normas: FloatArray? = null
    }
}
