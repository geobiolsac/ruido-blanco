package pe.geobiol.ruidoblanco

import android.Manifest
import android.annotation.SuppressLint
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.PowerManager
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Toys
import androidx.compose.material.icons.filled.BatteryAlert
import androidx.compose.material.icons.filled.Terrain
import androidx.compose.material.icons.filled.Flight
import androidx.compose.material.icons.filled.GraphicEq
import androidx.compose.material.icons.filled.LocalLaundryService
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material.icons.filled.Umbrella
import androidx.compose.material.icons.filled.Waves
import androidx.compose.material.icons.filled.Whatshot
import androidx.compose.material.icons.filled.Grain
import androidx.compose.material.icons.filled.BlurOn
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import pe.geobiol.ruidoblanco.audio.Catalogo
import pe.geobiol.ruidoblanco.audio.Mezcla

private val Fondo = Color(0xFF0E1424)
private val Tarjeta = Color(0xFF16213E)
private val Acento = Color(0xFF8FB8FF)
private val Luna = Color(0xFFF4D58D)

private val esquema = darkColorScheme(
    primary = Acento,
    onPrimary = Color(0xFF0E1424),
    secondary = Luna,
    background = Fondo,
    surface = Tarjeta,
    surfaceVariant = Tarjeta,
)

private val iconos: List<ImageVector> = listOf(
    Icons.Filled.GraphicEq,          // 432 Hz
    Icons.Filled.Grain,              // blanco
    Icons.Filled.BlurOn,             // rosa
    Icons.Filled.Terrain,            // marrón
    Icons.Filled.Toys,               // ventilador
    Icons.Filled.LocalLaundryService,// secadora de ropa
    Icons.Filled.Whatshot,           // secadora de pelo
    Icons.Filled.LocalLaundryService,// lavadora
    Icons.Filled.Umbrella,           // lluvia
    Icons.Filled.Waves,              // olas
    Icons.Filled.Flight,             // avión
)

class MainActivity : ComponentActivity() {

    private var pidioPermiso = false
    private val bateriaLibre = mutableStateOf(true)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        Prefs.cargarMezcla(this)
        setContent {
            MaterialTheme(colorScheme = esquema) {
                Pantalla(
                    bateriaLibre = bateriaLibre.value,
                    pedirBateria = { pedirBateria() },
                    antesDeSonar = { pedirNotificaciones() },
                )
            }
        }
    }

    override fun onResume() {
        super.onResume()
        val pm = getSystemService(POWER_SERVICE) as PowerManager
        bateriaLibre.value = pm.isIgnoringBatteryOptimizations(packageName)
    }

    private fun pedirNotificaciones() {
        if (Build.VERSION.SDK_INT >= 33 && !pidioPermiso &&
            checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) {
            pidioPermiso = true
            requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), 1)
        }
    }

    @SuppressLint("BatteryLife")
    private fun pedirBateria() {
        try {
            startActivity(
                Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS)
                    .setData(Uri.parse("package:$packageName"))
            )
        } catch (_: Exception) {
            startActivity(Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS))
        }
    }
}

@OptIn(ExperimentalLayoutApi::class, ExperimentalMaterial3Api::class)
@Composable
private fun Pantalla(bateriaLibre: Boolean, pedirBateria: () -> Unit, antesDeSonar: () -> Unit) {
    val ctx = androidx.compose.ui.platform.LocalContext.current
    val rep by Estado.reproduccion.collectAsState()

    val activos = remember {
        mutableStateListOf<Boolean>().apply { Catalogo.sonidos.indices.forEach { add(Prefs.activo(ctx, it)) } }
    }
    val volumenes = remember {
        mutableStateListOf<Float>().apply { Catalogo.sonidos.indices.forEach { add(Prefs.volumen(ctx, it)) } }
    }
    var modo432 by remember { mutableIntStateOf(Prefs.modo432(ctx)) }
    var horas by remember { mutableIntStateOf(Prefs.horas(ctx)) }

    fun aplicar(i: Int) {
        Mezcla.fijar(i, activos[i], volumenes[i])
        Prefs.guardarSonido(ctx, i, activos[i], volumenes[i])
    }

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .background(Fondo)
            .statusBarsPadding()
            .navigationBarsPadding()
            .padding(horizontal = 16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        item {
            Spacer(Modifier.height(12.dp))
            Text("Ruido Blanco", fontSize = 28.sp, fontWeight = FontWeight.Bold, color = Luna)
            Text("Mezcla los sonidos que quieras y elige cuánto tiempo suenan.", color = Color(0xFFB8C4E0))
        }

        // ───── Reproductor y temporizador ─────
        item {
            Card(
                colors = CardDefaults.cardColors(containerColor = Tarjeta),
                shape = RoundedCornerShape(20.dp),
            ) {
                Column(Modifier.fillMaxWidth().padding(16.dp)) {
                    Text("Duración", fontWeight = FontWeight.SemiBold, color = Color.White)
                    Spacer(Modifier.height(6.dp))
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Prefs.duraciones.forEach { h ->
                            FilterChip(
                                selected = horas == h,
                                onClick = {
                                    horas = h
                                    Prefs.guardarHoras(ctx, h)
                                    if (rep.sonando) ServicioSonido.enviar(ctx, ServicioSonido.ACCION_TEMPORIZADOR, h)
                                },
                                label = { Text(Prefs.textoDuracion(h)) },
                            )
                        }
                    }
                    Spacer(Modifier.height(12.dp))
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        FilledIconButton(
                            onClick = {
                                when {
                                    !rep.sonando -> {
                                        antesDeSonar()
                                        ServicioSonido.enviar(ctx, ServicioSonido.ACCION_INICIAR, horas)
                                    }
                                    rep.pausado -> ServicioSonido.enviar(ctx, ServicioSonido.ACCION_REANUDAR)
                                    else -> ServicioSonido.enviar(ctx, ServicioSonido.ACCION_PAUSAR)
                                }
                            },
                            modifier = Modifier.size(72.dp),
                            colors = IconButtonDefaults.filledIconButtonColors(containerColor = Acento),
                        ) {
                            Icon(
                                if (rep.sonando && !rep.pausado) Icons.Filled.Pause else Icons.Filled.PlayArrow,
                                contentDescription = if (rep.sonando && !rep.pausado) "Pausar" else "Reproducir",
                                modifier = Modifier.size(40.dp),
                                tint = Fondo,
                            )
                        }
                        Spacer(Modifier.width(12.dp))
                        if (rep.sonando) {
                            FilledIconButton(
                                onClick = { ServicioSonido.enviar(ctx, ServicioSonido.ACCION_DETENER) },
                                modifier = Modifier.size(56.dp),
                                colors = IconButtonDefaults.filledIconButtonColors(containerColor = Color(0xFF2A3A63)),
                            ) {
                                Icon(Icons.Filled.Stop, contentDescription = "Detener", tint = Color.White)
                            }
                            Spacer(Modifier.width(16.dp))
                        }
                        Column {
                            Text(
                                when {
                                    !rep.sonando -> "Listo para sonar"
                                    rep.pausado -> "En pausa"
                                    else -> "Sonando"
                                },
                                color = Color.White, fontWeight = FontWeight.SemiBold,
                            )
                            Text(
                                if (rep.sonando) Prefs.textoRestante(rep.restanteMs)
                                else if (horas == 0) "Sin parar" else "Durante $horas h",
                                color = Color(0xFFB8C4E0),
                            )
                        }
                    }
                    if (!activos.any { it }) {
                        Spacer(Modifier.height(8.dp))
                        Text("Activa al menos un sonido de la lista.", color = Luna, fontSize = 13.sp)
                    }
                }
            }
        }

        // ───── Aviso de batería (Xiaomi/Redmi cortan apps en segundo plano) ─────
        if (!bateriaLibre) {
            item {
                Card(
                    colors = CardDefaults.cardColors(containerColor = Color(0xFF3A2E14)),
                    shape = RoundedCornerShape(16.dp),
                ) {
                    Column(Modifier.fillMaxWidth().padding(14.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Filled.BatteryAlert, contentDescription = null, tint = Luna)
                            Spacer(Modifier.width(8.dp))
                            Text("Para que no se corte con la pantalla apagada", color = Color.White, fontWeight = FontWeight.SemiBold)
                        }
                        Spacer(Modifier.height(4.dp))
                        Text(
                            "Permite que la app funcione sin restricción de batería. En Redmi también conviene activar el Inicio automático de la app.",
                            color = Color(0xFFE8DDBF), fontSize = 13.sp,
                        )
                        Spacer(Modifier.height(8.dp))
                        OutlinedButton(onClick = pedirBateria) { Text("Permitir") }
                    }
                }
            }
        }

        item {
            Spacer(Modifier.height(4.dp))
            Text("Sonidos", fontWeight = FontWeight.SemiBold, color = Color.White, fontSize = 18.sp)
        }

        // ───── Lista de sonidos ─────
        itemsIndexed(Catalogo.sonidos) { i, s ->
            Card(
                colors = CardDefaults.cardColors(
                    containerColor = if (activos[i]) Color(0xFF1F2E57) else Tarjeta
                ),
                shape = RoundedCornerShape(16.dp),
            ) {
                Column(Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 10.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(
                            iconos.getOrElse(i) { Icons.Filled.Tune },
                            contentDescription = null,
                            tint = if (activos[i]) Luna else Color(0xFF7D8BB0),
                        )
                        Spacer(Modifier.width(12.dp))
                        Column(Modifier.weight(1f)) {
                            Text(s.nombre, color = Color.White, fontWeight = FontWeight.SemiBold)
                            Text(s.detalle, color = Color(0xFF9AA8C8), fontSize = 12.sp)
                        }
                        Switch(
                            checked = activos[i],
                            onCheckedChange = { activos[i] = it; aplicar(i) },
                        )
                    }
                    if (activos[i]) {
                        Slider(
                            value = volumenes[i],
                            onValueChange = { volumenes[i] = it; aplicar(i) },
                            valueRange = 0.05f..1f,
                        )
                        if (i == 0) {
                            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                Catalogo.modos432.forEachIndexed { m, nombre ->
                                    FilterChip(
                                        selected = modo432 == m,
                                        onClick = {
                                            modo432 = m
                                            Mezcla.modo432 = m
                                            Prefs.guardarModo432(ctx, m)
                                        },
                                        label = { Text(nombre) },
                                    )
                                }
                            }
                            if (modo432 == 2) {
                                Text(
                                    "Binaural: 432 Hz en un oído y 436 Hz en el otro. Solo funciona con audífonos.",
                                    color = Color(0xFF9AA8C8), fontSize = 12.sp,
                                )
                            }
                        }
                    }
                }
            }
        }

        item {
            Text(
                "Al terminar el tiempo, el sonido baja poco a poco durante minuto y medio. " +
                    "Puedes cambiar los sonidos y el volumen mientras suena.",
                color = Color(0xFF7D8BB0), fontSize = 12.sp,
                modifier = Modifier.padding(vertical = 12.dp),
            )
            Spacer(Modifier.height(16.dp))
        }
    }
}
