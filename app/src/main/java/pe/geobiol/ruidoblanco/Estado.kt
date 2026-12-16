package pe.geobiol.ruidoblanco

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import org.json.JSONArray
import org.json.JSONObject
import pe.geobiol.ruidoblanco.audio.Catalogo
import pe.geobiol.ruidoblanco.audio.Mezcla

/** Lo que la pantalla muestra sobre la reproducción. */
data class Reproduccion(
    val sonando: Boolean = false,
    val pausado: Boolean = false,
    /** Milisegundos que faltan; -1 = sin parar. */
    val restanteMs: Long = -1L,
)

object Estado {
    val reproduccion = MutableStateFlow(Reproduccion())
    /** Sube cada vez que se carga una mezcla guardada (desde la app o la notificación). */
    val versionMezcla = MutableStateFlow(0)
}

/** Guarda la última mezcla y el temporizador para encontrarlos igual al volver a abrir. */
object Prefs {
    /** Duraciones ofrecidas, en minutos. 0 = sin parar. */
    val duraciones = listOf(30, 60, 120, 300, 480, 600, 720, 0)
    const val MAX_MINUTOS = 24 * 60

    internal fun sp(c: Context) = c.getSharedPreferences("ruido", Context.MODE_PRIVATE)

    fun activo(c: Context, i: Int) =
        sp(c).getBoolean("on_${Catalogo.sonidos[i].id}", i == 0)

    fun volumen(c: Context, i: Int) =
        sp(c).getFloat("vol_${Catalogo.sonidos[i].id}", 0.6f)

    fun guardarSonido(c: Context, i: Int, activo: Boolean, volumen: Float) {
        sp(c).edit()
            .putBoolean("on_${Catalogo.sonidos[i].id}", activo)
            .putFloat("vol_${Catalogo.sonidos[i].id}", volumen)
            .apply()
    }

    fun modo432(c: Context) = sp(c).getInt("modo432", 0)
    fun guardarModo432(c: Context, m: Int) = sp(c).edit().putInt("modo432", m).apply()

    /** Duración en minutos. Las versiones anteriores la guardaban en horas. */
    fun minutos(c: Context): Int {
        val p = sp(c)
        return when {
            p.contains("minutos") -> p.getInt("minutos", 480)
            p.contains("horas") -> p.getInt("horas", 8) * 60
            else -> 480
        }
    }
    fun guardarMinutos(c: Context, m: Int) = sp(c).edit().putInt("minutos", m).apply()

    /** Carga la mezcla guardada en el motor (por si el servicio arranca antes que la pantalla). */
    fun cargarMezcla(c: Context) {
        for (i in Catalogo.sonidos.indices) Mezcla.fijar(i, activo(c, i), volumen(c, i))
        Mezcla.modo432 = modo432(c)
    }

    fun textoDuracion(min: Int): String {
        if (min <= 0) return "Sin parar"
        val h = min / 60
        val m = min % 60
        return when {
            h > 0 && m > 0 -> "$h h $m min"
            h > 0 -> "$h h"
            else -> "$m min"
        }
    }

    fun textoRestante(ms: Long): String {
        if (ms < 0) return "Sin parar"
        val totalMin = (ms + 59_999) / 60_000
        val h = totalMin / 60
        val m = totalMin % 60
        return when {
            h > 0 && m > 0 -> "Quedan $h h $m min"
            h > 0 -> "Quedan $h h"
            else -> "Quedan $m min"
        }
    }
}

/** Una mezcla con nombre: qué sonidos suenan, a qué volumen, el modo de 432 Hz y la duración. */
data class MezclaGuardada(
    val nombre: String,
    val volumenes: Map<String, Float>,
    val modo432: Int,
    val minutos: Int,
)

/** Mezclas guardadas por el usuario, en el mismo almacenamiento que el resto de la app. */
object Mezclas {
    private const val CLAVE = "mezclas"
    private const val ACTUAL = "mezcla_actual"

    fun lista(c: Context): List<MezclaGuardada> {
        val texto = Prefs.sp(c).getString(CLAVE, null) ?: return emptyList()
        return try {
            val arr = JSONArray(texto)
            (0 until arr.length()).map { k ->
                val o = arr.getJSONObject(k)
                val s = o.getJSONObject("s")
                val vols = s.keys().asSequence().associateWith { s.getDouble(it).toFloat() }
                MezclaGuardada(o.getString("n"), vols, o.optInt("m", 0), o.optInt("d", 480))
            }
        } catch (_: Exception) {
            emptyList()
        }
    }

    private fun escribir(c: Context, lista: List<MezclaGuardada>) {
        val arr = JSONArray()
        lista.forEach { m ->
            val s = JSONObject()
            m.volumenes.forEach { (id, v) -> s.put(id, v.toDouble()) }
            arr.put(JSONObject().put("n", m.nombre).put("m", m.modo432).put("d", m.minutos).put("s", s))
        }
        Prefs.sp(c).edit().putString(CLAVE, arr.toString()).apply()
    }

    fun existe(c: Context, nombre: String) = lista(c).any { it.nombre.equals(nombre.trim(), ignoreCase = true) }

    /** Toma lo que está sonando ahora en la pantalla y lo guarda con ese nombre (reemplaza si ya existe). */
    fun guardarActual(c: Context, nombre: String) {
        val limpio = nombre.trim()
        val vols = Catalogo.sonidos.indices
            .filter { Prefs.activo(c, it) }
            .associate { Catalogo.sonidos[it].id to Prefs.volumen(c, it) }
        val nueva = MezclaGuardada(limpio, vols, Prefs.modo432(c), Prefs.minutos(c))
        val lista = lista(c).toMutableList()
        val k = lista.indexOfFirst { it.nombre.equals(limpio, ignoreCase = true) }
        if (k >= 0) lista[k] = nueva else lista.add(nueva)
        escribir(c, lista)
        fijarActual(c, limpio)
    }

    fun borrar(c: Context, nombre: String) {
        escribir(c, lista(c).filterNot { it.nombre == nombre })
        if (actual(c) == nombre) fijarActual(c, "")
    }

    fun actual(c: Context): String = Prefs.sp(c).getString(ACTUAL, "") ?: ""
    fun fijarActual(c: Context, nombre: String) = Prefs.sp(c).edit().putString(ACTUAL, nombre).apply()

    /**
     * Carga la mezcla: deja sus sonidos encendidos y el resto apagados (cada uno conserva su volumen).
     * Con [conTiempo] también toma su duración. Los cambios suenan en vivo.
     */
    fun aplicar(c: Context, m: MezclaGuardada, conTiempo: Boolean) {
        for (i in Catalogo.sonidos.indices) {
            val id = Catalogo.sonidos[i].id
            val v = m.volumenes[id]
            Prefs.guardarSonido(c, i, v != null, v ?: Prefs.volumen(c, i))
        }
        Prefs.guardarModo432(c, m.modo432)
        if (conTiempo) Prefs.guardarMinutos(c, m.minutos)
        fijarActual(c, m.nombre)
        Prefs.cargarMezcla(c)
        Estado.versionMezcla.value = Estado.versionMezcla.value + 1
    }

    /** La mezcla que sigue a la actual, en orden, volviendo a la primera al final. */
    fun siguiente(c: Context): MezclaGuardada? {
        val lista = lista(c)
        if (lista.isEmpty()) return null
        val k = lista.indexOfFirst { it.nombre == actual(c) }
        return lista[(k + 1) % lista.size]
    }
}
