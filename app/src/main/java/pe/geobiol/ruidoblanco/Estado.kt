package pe.geobiol.ruidoblanco

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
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
}

/** Guarda la última mezcla y el temporizador para encontrarlos igual al volver a abrir. */
object Prefs {
    /** Duraciones ofrecidas, en horas. 0 = sin parar. */
    val duraciones = listOf(1, 2, 5, 8, 10, 12, 0)

    private fun sp(c: Context) = c.getSharedPreferences("ruido", Context.MODE_PRIVATE)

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

    fun horas(c: Context) = sp(c).getInt("horas", 8)
    fun guardarHoras(c: Context, h: Int) = sp(c).edit().putInt("horas", h).apply()

    /** Carga la mezcla guardada en el motor (por si el servicio arranca antes que la pantalla). */
    fun cargarMezcla(c: Context) {
        for (i in Catalogo.sonidos.indices) Mezcla.fijar(i, activo(c, i), volumen(c, i))
        Mezcla.modo432 = modo432(c)
    }

    fun textoDuracion(h: Int) = if (h == 0) "Sin parar" else "$h h"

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
