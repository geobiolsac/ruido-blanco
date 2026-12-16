package pe.geobiol.ruidoblanco.audio

import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.sin
import kotlin.math.sqrt

// Todos los sonidos se generan aquí mismo, muestra por muestra (síntesis).
// No hay archivos de audio: por eso la app pesa poco y nunca se oye un corte de bucle.

const val SR = 44100
private const val TWO_PI = 2.0 * PI

/** Generador de números pseudoaleatorios rápido (xorshift). Devuelve valores entre -1 y 1. */
class Rng(seed: Long) {
    private var s = if (seed == 0L) 0x2545F4914F6CDD1DL else seed
    fun next(): Float {
        s = s xor (s shl 13)
        s = s xor (s ushr 7)
        s = s xor (s shl 17)
        return (s ushr 40).toInt() / 8388608f - 1f
    }
    /** Entre 0 y 1. */
    fun uni(): Float = (next() + 1f) * 0.5f
}

/** Filtro pasa bajos de un polo. */
class PasaBajos(fc: Float) {
    private var a = coef(fc)
    var y = 0f
    fun corte(fc: Float) { a = coef(fc) }
    fun p(x: Float): Float { y += a * (x - y); return y }
    private fun coef(fc: Float) = (1.0 - exp(-TWO_PI * fc / SR)).toFloat()
}

/** Filtro pasa altos de un polo. */
class PasaAltos(fc: Float) {
    private val lp = PasaBajos(fc)
    fun p(x: Float): Float = x - lp.p(x)
}

/** Filtro pasa banda (biquad RBJ, ganancia 0 dB en el centro). */
class PasaBanda(fc: Float, q: Float) {
    private val b0: Float; private val b2: Float; private val a1: Float; private val a2: Float
    private var x1 = 0f; private var x2 = 0f; private var y1 = 0f; private var y2 = 0f
    init {
        val w0 = TWO_PI * fc / SR
        val alpha = sin(w0) / (2.0 * q)
        val a0 = 1.0 + alpha
        b0 = (alpha / a0).toFloat()
        b2 = (-alpha / a0).toFloat()
        a1 = (-2.0 * cos(w0) / a0).toFloat()
        a2 = ((1.0 - alpha) / a0).toFloat()
    }
    fun p(x: Float): Float {
        val y = b0 * x + b2 * x2 - a1 * y1 - a2 * y2
        x2 = x1; x1 = x; y2 = y1; y1 = y
        return y
    }
}

/** Ruido rosa (filtro de Paul Kellet, versión económica). */
class Rosa(seed: Long) {
    private val r = Rng(seed)
    private var b0 = 0f; private var b1 = 0f; private var b2 = 0f
    fun next(): Float {
        val w = r.next()
        b0 = 0.99765f * b0 + w * 0.0990460f
        b1 = 0.96300f * b1 + w * 0.2965164f
        b2 = 0.57000f * b2 + w * 1.0526913f
        return (b0 + b1 + b2 + w * 0.1848f) * 0.25f
    }
}

/** Ruido marrón (integrador con fuga). */
class Marron(seed: Long) {
    private val r = Rng(seed)
    private var b = 0f
    fun next(): Float {
        b = (b + 0.02f * r.next()) / 1.02f
        return b * 3.5f
    }
}

/** Oscilador senoidal con fase en doble precisión (no se desafina en horas). */
class Seno(var hz: Double) {
    private var fase = 0.0
    fun next(): Float {
        fase += TWO_PI * hz / SR
        if (fase >= TWO_PI) fase -= TWO_PI
        return sin(fase).toFloat()
    }
}

/** Base de todos los sonidos: cada tick deja una muestra estéreo en l y r. */
abstract class Gen {
    var l = 0f
    var r = 0f
    /** Normalización: los sonidos de ruido se calibran al arrancar para sonar parejo. */
    var norma = 1f
    abstract fun tick()
    open val calibrar: Boolean = true

    fun render(out: FloatArray, frames: Int, g0: Float, g1: Float) {
        val d = (g1 - g0) / frames
        var g = g0
        var i = 0
        for (f in 0 until frames) {
            tick()
            val k = g * norma
            out[i] += l * k
            out[i + 1] += r * k
            i += 2
            g += d
        }
    }

    /** Mide el volumen real (RMS) durante unos segundos y ajusta la normalización. */
    fun calibrarA(objetivo: Float, segundos: Int) {
        if (!calibrar) return
        val n = SR * segundos
        var suma = 0.0
        for (i in 0 until n) {
            tick()
            suma += (l * l + r * r) * 0.5
        }
        val rms = sqrt(suma / n).toFloat()
        norma = if (rms > 1e-6f) objetivo / rms else 1f
    }
}

// ───────────────────────────── Sonidos ─────────────────────────────

/** 432 Hz. Modos: 0 = suave (con armónicos y respiración lenta), 1 = puro, 2 = binaural (audífonos). */
class Tono432 : Gen() {
    override val calibrar = false
    @Volatile var modo = 0
    private val f = Seno(432.0)
    private val sub = Seno(216.0)
    private val h2 = Seno(864.0)
    private val h3 = Seno(1296.0)
    private val bin = Seno(436.0) // 4 Hz de diferencia: ritmo lento, de relajación
    private val respiracion = Seno(0.07)

    override fun tick() {
        val a = f.next()
        when (modo) {
            1 -> { l = a * 0.30f; r = l }
            2 -> { l = a * 0.30f; r = bin.next() * 0.30f }
            else -> {
                val s = 0.62f * a + 0.25f * sub.next() + 0.09f * h2.next() + 0.04f * h3.next()
                val env = 0.82f + 0.18f * respiracion.next()
                l = s * env * 0.30f; r = l
            }
        }
    }
}

class Blanco : Gen() {
    private val a = Rng(11); private val b = Rng(12)
    override fun tick() { l = a.next(); r = b.next() }
}

class RuidoRosa : Gen() {
    private val a = Rosa(21); private val b = Rosa(22)
    override fun tick() { l = a.next(); r = b.next() }
}

class RuidoMarron : Gen() {
    private val a = Marron(31); private val b = Marron(32)
    override fun tick() { l = a.next(); r = b.next() }
}

/** Ventilador: aire filtrado, un leve vaivén de las aspas y zumbido del motor. */
class Ventilador : Gen() {
    private val na = Rosa(41); private val nb = Rosa(42)
    private val la1 = PasaBajos(1300f); private val la2 = PasaBajos(1300f)
    private val lb1 = PasaBajos(1300f); private val lb2 = PasaBajos(1300f)
    private val vaiven = Seno(4.3)
    private val hum1 = Seno(50.0); private val hum2 = Seno(100.0)
    override fun tick() {
        val m = 1f + 0.07f * vaiven.next()
        val h = 0.012f * hum1.next() + 0.006f * hum2.next()
        l = la2.p(la1.p(na.next())) * m + h
        r = lb2.p(lb1.p(nb.next())) * m + h
    }
}

/** Secadora de ropa: retumbo del tambor, ropa que cae (golpes suaves), motor y aire. */
class SecadoraRopa : Gen() {
    private val rnd = Rng(51)
    private val ma = Marron(52); private val mb = Marron(53)
    private val lra = PasaBajos(260f); private val lrb = PasaBajos(260f)
    private val aa = Rosa(54); private val ab = Rosa(55)
    private val laa = PasaBajos(1800f); private val lab = PasaBajos(1800f)
    private val giro = Seno(1.0 / 1.35)
    private val motor = Seno(100.0); private val motor2 = Seno(200.0)
    private val golpeRuido = Marron(56)
    private val golpeFiltro = PasaBanda(140f, 1.2f)
    private var golpeEnv = 0f
    private var golpePan = 0.5f
    private val golpeCaida = exp(-1.0 / (0.07 * SR)).toFloat()
    private var hastaGolpe = SR

    override fun tick() {
        if (--hastaGolpe <= 0) {
            golpeEnv = 0.5f + 0.5f * rnd.uni()
            golpePan = 0.3f + 0.4f * rnd.uni()
            hastaGolpe = (SR * (0.55f + 0.4f * rnd.uni())).toInt()
        }
        val g = golpeFiltro.p(golpeRuido.next()) * golpeEnv * 3.0f
        golpeEnv *= golpeCaida
        val mod = 1f + 0.12f * giro.next()
        val h = 0.010f * motor.next() + 0.005f * motor2.next()
        l = lra.p(ma.next()) * 1.4f * mod + laa.p(aa.next()) * 0.35f + g * (1f - golpePan) + h
        r = lrb.p(mb.next()) * 1.4f * mod + lab.p(ab.next()) * 0.35f + g * golpePan + h
    }
}

/** Secadora de pelo: chorro de aire y silbido del motor. */
class SecadoraPelo : Gen() {
    private val a = Rng(61); private val b = Rng(62)
    private val la1 = PasaBajos(3500f); private val la2 = PasaBajos(5000f)
    private val lb1 = PasaBajos(3500f); private val lb2 = PasaBajos(5000f)
    private val oscila = Seno(0.3)
    private val m1 = Seno(330.0); private val m2 = Seno(660.0); private val m3 = Seno(990.0)
    private var cuenta = 0
    override fun tick() {
        if (++cuenta >= 64) {
            cuenta = 0
            val v = 1.0 + 0.006 * oscila.next()
            m1.hz = 330.0 * v; m2.hz = 660.0 * v; m3.hz = 990.0 * v
        }
        val silbido = 0.035f * m1.next() + 0.02f * m2.next() + 0.01f * m3.next()
        l = la2.p(la1.p(a.next())) + silbido
        r = lb2.p(lb1.p(b.next())) + silbido
    }
}

/** Lavadora: agua que va y viene (el tambor cambia de sentido), chapoteo grave y motor. */
class Lavadora : Gen() {
    private val rnd = Rng(71)
    private val wa = Rosa(72); private val wb = Rosa(73)
    private val ba = PasaBanda(450f, 0.8f); private val bb = PasaBanda(450f, 0.8f)
    private val ga = Marron(74); private val gb = Marron(75)
    private val lga = PasaBajos(220f); private val lgb = PasaBajos(220f)
    private val motor = Seno(55.0); private val motor2 = Seno(110.0)
    private var fase = 0f
    private var paso = 1f / (2.6f * SR)
    private var sentido = 1f

    override fun tick() {
        fase += paso
        if (fase >= 1f) {
            fase -= 1f
            sentido = -sentido
            paso = 1f / ((2.3f + 0.6f * rnd.uni()) * SR)
        }
        val s = sin(PI * fase).toFloat()
        val env = s * s
        val agua = 0.25f + 0.75f * env
        val panL = 1f - 0.35f * sentido * env
        val panR = 1f + 0.35f * sentido * env
        val chap = 0.4f + 0.6f * env
        val h = (0.012f * motor.next() + 0.006f * motor2.next()) * env
        l = ba.p(wa.next()) * 2.2f * agua * panL + lga.p(ga.next()) * 1.2f * chap + h
        r = bb.p(wb.next()) * 2.2f * agua * panR + lgb.p(gb.next()) * 1.2f * chap + h
    }
}

/** Lluvia: un fondo de lluvia fina y gotas sueltas que caen a izquierda y derecha. */
class Lluvia : Gen() {
    private val rnd = Rng(81)
    private val fa = Rosa(82); private val fb = Rosa(83)
    private val ha = PasaAltos(500f); private val hb = PasaAltos(500f)
    private val la = PasaBajos(6000f); private val lb = PasaBajos(6000f)
    private val gota = Rng(84)
    private val gotaHp = PasaAltos(2000f)
    private var env = 0f
    private var pan = 0.5f
    private val caida = exp(-1.0 / (0.008 * SR)).toFloat()
    private val prob = 45f / SR

    override fun tick() {
        if (rnd.uni() < prob) {
            val u = rnd.uni()
            val amp = u * u * 0.9f
            if (amp > env) { env = amp; pan = rnd.uni() }
        }
        val d = gotaHp.p(gota.next()) * env
        env *= caida
        l = la.p(ha.p(fa.next())) + d * (1f - pan)
        r = lb.p(hb.p(fb.next())) + d * pan
    }
}

/** Olas del mar: oleaje lento que crece y se retira, más brillante en la cresta. */
class Olas : Gen() {
    private val rnd = Rng(91)
    private val na = Rosa(92); private val nb = Rosa(93)
    private val ma = Marron(94); private val mb = Marron(95)
    private val la = PasaBajos(400f); private val lb = PasaBajos(400f)
    private var fase = 0f
    private var paso = 1f / (9f * SR)
    private var cuenta = 0
    private var envL = 0f
    private var envR = 0f

    private fun forma(f: Float): Float {
        val x = (1f - cos(2.0 * PI * f).toFloat()) * 0.5f
        return 0.12f + 0.88f * x * sqrt(x)
    }

    override fun tick() {
        fase += paso
        if (fase >= 1f) {
            fase -= 1f
            paso = 1f / ((7f + 5f * rnd.uni()) * SR)
        }
        if (++cuenta >= 32) {
            cuenta = 0
            envL = forma(fase)
            envR = forma((fase + 0.03f) % 1f)
            la.corte(250f + 2500f * envL)
            lb.corte(250f + 2500f * envR)
        }
        l = la.p(na.next()) * envL * 2.2f + ma.next() * 0.35f
        r = lb.p(nb.next()) * envR * 2.2f + mb.next() * 0.35f
    }
}

/** Cabina de avión: un rumor grave, constante y parejo. */
class Avion : Gen() {
    private val ma = Marron(101); private val mb = Marron(102)
    private val lma = PasaBajos(450f); private val lmb = PasaBajos(450f)
    private val pa = Rosa(103); private val pb = Rosa(104)
    private val lpa = PasaBajos(900f); private val lpb = PasaBajos(900f)
    private val zumbido = Seno(115.0)
    override fun tick() {
        val h = 0.006f * zumbido.next()
        l = lma.p(ma.next()) * 1.3f + lpa.p(pa.next()) * 0.6f + h
        r = lmb.p(mb.next()) * 1.3f + lpb.p(pb.next()) * 0.6f + h
    }
}

/** Lluvia en techo: golpeteo denso de gotas sobre el techo, retumbo grave y alguna gota gruesa. */
class LluviaTecho : Gen() {
    private val rnd = Rng(111)
    private val fa = Marron(112); private val fb = Marron(113)
    private val ra = PasaBajos(500f); private val rb = PasaBajos(500f)
    private val sa = Rosa(114); private val sb = Rosa(115)
    private val sba = PasaBanda(1800f, 0.7f); private val sbb = PasaBanda(1800f, 0.7f)
    // Gotas: un golpe corto de ruido que pasa por uno de tres filtros (tres "tonos" de techo).
    private val gotaRuido = Rng(116)
    private val bandas = arrayOf(PasaBanda(900f, 3f), PasaBanda(1600f, 3f), PasaBanda(2600f, 3f))
    private val envs = FloatArray(3)
    private val pans = FloatArray(3)
    private val caida = exp(-1.0 / (0.012 * SR)).toFloat()
    private val prob = 160f / SR
    // Gota gruesa (de una rama o la canaleta): más grave y larga, cada tanto.
    private val gruesa = PasaBanda(520f, 6f)
    private var envG = 0f
    private var panG = 0.5f
    private val caidaG = exp(-1.0 / (0.05 * SR)).toFloat()
    private val probG = 1.2f / SR
    private val vaiven = Seno(0.05)

    override fun tick() {
        val intensidad = 0.85f + 0.15f * vaiven.next()
        if (rnd.uni() < prob * intensidad) {
            val k = minOf(2, (rnd.uni() * 3f).toInt())
            val u = rnd.uni()
            val amp = 0.25f + 0.75f * u * u
            if (amp > envs[k]) { envs[k] = amp; pans[k] = rnd.uni() }
        }
        if (rnd.uni() < probG) {
            envG = 0.6f + 0.4f * rnd.uni()
            panG = 0.2f + 0.6f * rnd.uni()
        }
        val x = gotaRuido.next()
        var dl = 0f
        var dr = 0f
        for (k in 0 until 3) {
            val y = bandas[k].p(x) * envs[k]
            envs[k] *= caida
            dl += y * (1f - pans[k])
            dr += y * pans[k]
        }
        val g = gruesa.p(x) * envG * 2.5f
        envG *= caidaG
        dl += g * (1f - panG)
        dr += g * panG
        l = ra.p(fa.next()) * 1.1f * intensidad + sba.p(sa.next()) * 0.5f * intensidad + dl * 3f
        r = rb.p(fb.next()) * 1.1f * intensidad + sbb.p(sb.next()) * 0.5f * intensidad + dr * 3f
    }
}

/**
 * Latido de corazón: "lub-dub" grave y pausado, entre 56 y 64 pulsaciones por minuto,
 * con un fondo muy suave. Lleva un armónico para que se oiga también en parlantes pequeños.
 */
class Latido : Gen() {
    private val rnd = Rng(121)
    private val fondoA = Marron(122); private val fondoB = Marron(123)
    private val lfa = PasaBajos(180f); private val lfb = PasaBajos(180f)
    private var t = 0
    private var periodo = SR
    private val separacion = (0.30f * SR).toInt()
    private val largoLub = (0.16f * SR).toInt()
    private val largoDub = (0.12f * SR).toInt()
    private var faseA = 0.0
    private var faseB = 0.0

    override fun tick() {
        if (++t >= periodo) {
            t = 0
            periodo = (SR * 60f / (60f + 4f * rnd.next())).toInt()
            faseA = 0.0
        }
        var s = 0f
        // Primer golpe (lub): más fuerte y largo, baja de tono al apagarse.
        if (t < largoLub) {
            val x = t.toFloat() / SR
            val env = (1f - exp(-x / 0.006f)) * exp(-x / 0.045f)
            faseA += TWO_PI * (62.0 - 20.0 * t / largoLub) / SR
            s += (0.7f * sin(faseA).toFloat() + 0.3f * sin(2.0 * faseA).toFloat()) * env
        }
        // Segundo golpe (dub): más agudo, corto y suave.
        val t2 = t - separacion
        if (t2 == 0) faseB = 0.0
        if (t2 in 0 until largoDub) {
            val x = t2.toFloat() / SR
            val env = (1f - exp(-x / 0.004f)) * exp(-x / 0.03f) * 0.7f
            faseB += TWO_PI * (78.0 - 20.0 * t2 / largoDub) / SR
            s += (0.7f * sin(faseB).toFloat() + 0.3f * sin(2.0 * faseB).toFloat()) * env
        }
        l = s + lfa.p(fondoA.next()) * 0.25f
        r = s + lfb.p(fondoB.next()) * 0.25f
    }
}
