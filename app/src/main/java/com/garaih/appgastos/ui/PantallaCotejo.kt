package com.garaih.appgastos.ui

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.garaih.appgastos.cotejo.Cotejo
import com.garaih.appgastos.cotejo.LectorCapturas
import com.garaih.appgastos.cotejo.LectorMovimientos
import com.garaih.appgastos.cotejo.MovimientoBanco
import com.garaih.appgastos.datos.Gasto
import kotlinx.coroutines.launch
import java.time.LocalDate
import java.time.ZoneId

/** Estado del cotejo; vive fuera de la pantalla para no perderlo al ir a revisar un gasto. */
class EstadoCotejo {
    var movimientos by mutableStateOf<List<MovimientoBanco>?>(null)
    var anadidos by mutableStateOf(setOf<MovimientoBanco>())
    var descartados by mutableStateOf(setOf<MovimientoBanco>())
}

/** Cotejar con capturas de los movimientos del banco: qué falta y qué sobra en la app. */
@Composable
fun PantallaCotejo(
    estado: EstadoCotejo,
    gastos: List<Gasto>,
    onAnadir: (MovimientoBanco) -> Unit,
    onRevisar: (MovimientoBanco) -> Unit,
    onAbrirGasto: (Gasto) -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var leyendo by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var movimientos by estado::movimientos
    var anadidos by estado::anadidos
    var descartados by estado::descartados

    val elegir = rememberLauncherForActivityResult(ActivityResultContracts.PickMultipleVisualMedia(10)) { uris: List<Uri> ->
        if (uris.isEmpty()) return@rememberLauncherForActivityResult
        leyendo = true
        error = null
        scope.launch {
            try {
                val todos = uris.flatMap { LectorMovimientos.leer(LectorCapturas.leer(context, it)) }
                // Una misma operación puede salir en dos capturas que se solapan.
                movimientos = todos.distinct()
                anadidos = emptySet()
                descartados = emptySet()
                if (todos.isEmpty()) error = "No he encontrado movimientos en las capturas. Prueba con la lista de movimientos de la app del banco, sin recortar los importes."
            } catch (e: Exception) {
                error = "No se pudieron leer las capturas."
            } finally {
                leyendo = false
            }
        }
    }

    val resultado = movimientos?.let { Cotejo.comparar(it, gastos) }

    LazyColumn(
        modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        item {
            Seccion("Cotejar con el banco") {
                Text(
                    "Haz capturas de la lista de movimientos de la app de Santander y elígelas aquí. " +
                        "Las leo en el móvil (no se envían ni se guardan) y te digo qué gastos faltan o sobran.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Button(
                    onClick = { elegir.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) },
                    enabled = !leyendo,
                    modifier = Modifier.fillMaxWidth(),
                ) { Text(if (movimientos == null) "Elegir capturas" else "Elegir otras capturas") }
                if (leyendo) {
                    LinearProgressIndicator(Modifier.fillMaxWidth())
                    Text("Leyendo capturas…", style = MaterialTheme.typography.bodySmall)
                }
                error?.let { Text(it, color = ROJO, style = MaterialTheme.typography.bodySmall) }
            }
        }

        if (resultado != null) {
            val faltan = resultado.faltan.filter { it !in anadidos && it !in descartados }
            item {
                Seccion("Resultado") {
                    FilaDato("Movimientos leídos", "${movimientos!!.size}")
                    FilaDato("Ya estaban en la app", "${resultado.coinciden.size}", colorValor = VERDE)
                    FilaDato("Faltan en la app", "${faltan.size}", destacado = faltan.isNotEmpty(), colorValor = if (faltan.isEmpty()) VERDE else ROJO)
                    if (resultado.sobran.isNotEmpty()) FilaDato("En la app pero no en el banco", "${resultado.sobran.size}")
                    if (anadidos.isNotEmpty()) FilaDato("Añadidos ahora", "${anadidos.size}", colorValor = VERDE)
                }
            }
            if (faltan.isNotEmpty()) {
                item { Text("Faltan estos gastos", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold) }
                items(faltan, key = { "f" + it.hashCode() }) { m ->
                    Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.tertiaryContainer)) {
                        Column(Modifier.fillMaxWidth().padding(14.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Column(Modifier.weight(1f)) {
                                    Text(m.concepto, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                                    Text(m.fecha?.let { "${it.dayOfMonth}/${it.monthValue}/${it.year}" } ?: "Fecha no leída", style = MaterialTheme.typography.bodySmall)
                                }
                                Text(euros(m.importeCentimos), style = MaterialTheme.typography.titleMedium)
                            }
                            Text("Falta este gasto. ¿Añadir?", style = MaterialTheme.typography.bodySmall)
                            Row {
                                TextButton(onClick = { onAnadir(m); anadidos = anadidos + m }) { Text("Añadir") }
                                TextButton(onClick = { onRevisar(m) }) { Text("Revisar antes") }
                                TextButton(onClick = { descartados = descartados + m }) { Text("No") }
                            }
                        }
                    }
                }
            } else {
                item { Text("✅ No falta ningún gasto de las capturas.", style = MaterialTheme.typography.bodyMedium) }
            }
            if (resultado.sobran.isNotEmpty()) {
                item {
                    Text("En la app pero no en las capturas", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                    Text(
                        "Pueden ser duplicados, pagos en efectivo o de otra tarjeta. Tócalos para revisarlos.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                items(resultado.sobran, key = { "s" + it.id }) { g -> FilaGasto(g, onClick = { onAbrirGasto(g) }) }
            }
            if (resultado.ingresos.isNotEmpty()) {
                item {
                    Text(
                        "También he visto ${resultado.ingresos.size} ingresos (${euros(resultado.ingresos.sumOf { it.importeCentimos })}); " +
                            "esos no se añaden como gastos.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
    }
}

/** Gasto a partir de un movimiento del banco (a mediodía del día leído, o ahora). */
fun gastoDesdeMovimiento(m: MovimientoBanco): Gasto {
    val fecha = (m.fecha ?: LocalDate.now()).atTime(12, 0).atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()
    return Gasto(fecha = fecha, importeCentimos = m.importeCentimos, comercio = m.concepto, origen = Gasto.ORIGEN_MANUAL)
}
