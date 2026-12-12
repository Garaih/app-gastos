package com.garaih.appgastos.ui

import android.content.Context
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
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
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.garaih.appgastos.cotejo.Conciliacion
import com.garaih.appgastos.cotejo.Importador
import com.garaih.appgastos.datos.Gasto
import com.garaih.appgastos.datos.GastosRepositorio
import com.garaih.appgastos.datos.MovimientoGuardado
import com.garaih.appgastos.datos.Preferencias
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.LocalDate
import java.time.ZoneId

private val VERDE_OK = Color(0xFF16A34A)
private val ROJO_MAL = Color(0xFFDC2626)

/** Estado de la importación; vive en AppGastos para poder importar también al compartir un fichero. */
class EstadoImportacion {
    var leyendo by mutableStateOf(false)
    var mensaje by mutableStateOf<String?>(null)
    var esError by mutableStateOf(false)
    /** Movimientos que el usuario dice que no son el gasto parecido que se le propuso. */
    var noParecidos by mutableStateOf(setOf<Long>())
}

/** Lee el fichero (Excel, CSV) y guarda los movimientos nuevos. Todo en el móvil. */
suspend fun importarFichero(context: Context, uri: Uri, repositorio: GastosRepositorio, estado: EstadoImportacion) {
    estado.leyendo = true
    estado.mensaje = null
    estado.esError = false
    try {
        val bytes = withContext(Dispatchers.IO) {
            context.contentResolver.openInputStream(uri)?.use { entrada ->
                val datos = entrada.readBytes()
                if (datos.size > 15_000_000) throw Importador.ErrorImportacion("El fichero es demasiado grande.")
                datos
            } ?: throw Importador.ErrorImportacion("No se pudo abrir el fichero.")
        }
        if (bytes.size > 4 && String(bytes, 0, 4, Charsets.ISO_8859_1) == "%PDF") {
            throw Importador.ErrorImportacion(
                "Es un PDF y no lo puedo leer. Descarga los movimientos en Excel (desde la web de Santander: " +
                    "cuenta → Movimientos → icono de descarga → Excel) o usa capturas."
            )
        }
        val lectura = withContext(Dispatchers.Default) { Importador.leer(bytes) }
        val (nuevos, repetidos) = repositorio.importarMovimientos(lectura.movimientos)
        val fechas = lectura.movimientos.mapNotNull { it.fecha }
        val rango = if (fechas.isEmpty()) "" else " del ${corta(fechas.min())} al ${corta(fechas.max())}"
        estado.mensaje = "Leídos ${lectura.movimientos.size} movimientos$rango: $nuevos nuevos" +
            (if (repetidos > 0) ", $repetidos ya estaban importados" else "") + ". Columnas: ${lectura.columnas}."
    } catch (e: Importador.ErrorImportacion) {
        estado.mensaje = e.message
        estado.esError = true
    } catch (e: Exception) {
        estado.mensaje = "No se pudo leer el fichero (${e.javaClass.simpleName}). Si es un Excel, prueba a descargarlo en CSV."
        estado.esError = true
    } finally {
        estado.leyendo = false
    }
}

private fun corta(d: LocalDate) = "${d.dayOfMonth}/${d.monthValue}"

/** Cotejo con el fichero de movimientos del banco: recuerda lo ya cotejado y resuelve cada diferencia de un toque. */
@Composable
fun PantallaConciliar(
    repositorio: GastosRepositorio,
    gastos: List<Gasto>,
    estadoImportacion: EstadoImportacion,
    onRevisar: (Gasto) -> Unit,
    onAbrirGasto: (Gasto) -> Unit,
    onCapturas: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val preferencias = remember { Preferencias(context) }
    val movimientos by repositorio.movimientosBanco.collectAsState(initial = null)
    var correctos by remember { mutableStateOf(preferencias.gastosCotejoCorrectos) }
    var borrarGasto by remember { mutableStateOf<Gasto?>(null) }
    var confirmarReinicio by remember { mutableStateOf(false) }

    val elegir = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) scope.launch { importarFichero(context, uri, repositorio, estadoImportacion) }
    }

    val lista = movimientos
    val estado = remember(lista, gastos, correctos, estadoImportacion.noParecidos) {
        lista?.let { Conciliacion.calcular(it, gastos, correctos, estadoImportacion.noParecidos) }
    }
    // Lo que coincide exactamente se une solo.
    LaunchedEffect(estado?.emparejar) {
        estado?.emparejar?.takeIf { it.isNotEmpty() }?.let { repositorio.unirMovimientos(it) }
    }

    LazyColumn(
        modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        item {
            Seccion("Movimientos del banco") {
                Text(
                    "Descarga los movimientos de tu cuenta en la app de Santander (cuenta → Filtros → descargar) " +
                        "o en Excel desde la web, y compártelos con Gastos o elígelos aquí. Se leen en el móvil y " +
                        "lo ya cotejado se recuerda: la próxima vez solo verás lo nuevo.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Button(
                    onClick = { elegir.launch(arrayOf("*/*")) },
                    enabled = !estadoImportacion.leyendo,
                    modifier = Modifier.fillMaxWidth(),
                ) { Text("Importar fichero de movimientos") }
                if (estadoImportacion.leyendo) LinearProgressIndicator(Modifier.fillMaxWidth())
                estadoImportacion.mensaje?.let {
                    Text(
                        it,
                        style = MaterialTheme.typography.bodySmall,
                        color = if (estadoImportacion.esError) ROJO_MAL else MaterialTheme.colorScheme.onSurface,
                    )
                }
                TextButton(onClick = onCapturas) { Text("Sin fichero: cotejar con capturas") }
            }
        }

        if (estado != null && lista!!.isNotEmpty()) {
            item {
                Seccion("Estado del cotejo") {
                    FilaDato("Cotejados", "${estado.cotejados}", colorValor = VERDE_OK)
                    val pendientes = estado.diferencias.size + estado.faltan.size + estado.sobran.size
                    FilaDato(
                        "Por revisar", "$pendientes", destacado = true,
                        colorValor = if (pendientes == 0) VERDE_OK else ROJO_MAL,
                    )
                    if (estado.ignorados > 0) FilaDato("Ignorados", "${estado.ignorados}")
                    if (estado.ingresos > 0) FilaDato("Ingresos (no se cotejan)", "${estado.ingresos}")
                    estado.saldo?.let { (dia, saldo) -> FilaDato("Saldo en el banco el ${corta(dia)}", euros(saldo)) }
                    if (pendientes == 0) Text("✅ Todo cuadra con el banco.", style = MaterialTheme.typography.bodyMedium)
                }
            }

            if (estado.diferencias.isNotEmpty()) {
                item { Titulo("Importe distinto (${estado.diferencias.size})", "Mismo comercio y fecha cercana, pero no cuadra el importe.") }
                items(estado.diferencias, key = { "d" + it.movimiento.id }) { d ->
                    TarjetaMovimiento(d.movimiento) {
                        Text(
                            "Banco ${euros(d.movimiento.importeCentimos)} · App ${euros(d.gasto.importeCentimos ?: 0)} en \"${d.gasto.comercio}\" (${fechaCorta(d.gasto.fecha)})",
                            style = MaterialTheme.typography.bodySmall,
                        )
                        Row {
                            TextButton(onClick = { scope.launch { repositorio.corregirConBanco(d.movimiento, d.gasto) } }) { Text("Usar el del banco") }
                            TextButton(onClick = { scope.launch { repositorio.unirSinCorregir(d.movimiento, d.gasto) } }) { Text("Dejar") }
                            TextButton(onClick = {
                                estadoImportacion.noParecidos = estadoImportacion.noParecidos + d.movimiento.id
                            }) { Text("No es este") }
                        }
                    }
                }
            }

            if (estado.faltan.isNotEmpty()) {
                item {
                    Titulo("Faltan en la app (${estado.faltan.size})", "Pagos no capturados, recibos, transferencias o Bizum enviados.")
                    if (estado.faltan.size > 1) {
                        OutlinedButton(
                            onClick = { scope.launch { estado.faltan.forEach { repositorio.anadirDesdeBanco(it) } } },
                            modifier = Modifier.fillMaxWidth().padding(top = 6.dp),
                        ) { Text("Añadir todos (${euros(estado.faltan.sumOf { it.importeCentimos })})") }
                    }
                }
                items(estado.faltan, key = { "f" + it.id }) { m ->
                    TarjetaMovimiento(m) {
                        Row {
                            TextButton(onClick = { scope.launch { repositorio.anadirDesdeBanco(m) } }) { Text("Añadir") }
                            TextButton(onClick = { onRevisar(gastoDesdeGuardado(m)) }) { Text("Revisar antes") }
                            TextButton(onClick = { scope.launch { repositorio.ignorarMovimiento(m) } }) { Text("Ignorar") }
                        }
                    }
                }
            }

            if (estado.sobran.isNotEmpty()) {
                item {
                    Titulo(
                        "En la app pero no en el banco (${estado.sobran.size})",
                        "Duplicados, efectivo u otra tarjeta. Si es correcto, márcalo y no volverá a salir.",
                    )
                }
                items(estado.sobran, key = { "s" + it.id }) { g ->
                    Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLowest)) {
                        Column {
                            FilaGasto(g, onClick = { onAbrirGasto(g) })
                            Row(Modifier.padding(start = 8.dp)) {
                                TextButton(onClick = { borrarGasto = g }) { Text("Borrar", color = ROJO_MAL) }
                                TextButton(onClick = {
                                    correctos = correctos + g.id
                                    preferencias.gastosCotejoCorrectos = correctos
                                }) { Text("Está bien") }
                            }
                        }
                    }
                }
            }

            item {
                TextButton(onClick = { confirmarReinicio = true }) { Text("Borrar el cotejo y empezar de cero") }
            }
        }
    }

    borrarGasto?.let { g ->
        AlertDialog(
            onDismissRequest = { borrarGasto = null },
            title = { Text("¿Borrar este gasto?") },
            text = { Text("\"${g.comercio}\" · ${euros(g.importeCentimos ?: 0)} · ${fechaCorta(g.fecha)}") },
            confirmButton = { TextButton(onClick = { scope.launch { repositorio.borrar(g) }; borrarGasto = null }) { Text("Borrar") } },
            dismissButton = { TextButton(onClick = { borrarGasto = null }) { Text("Cancelar") } },
        )
    }

    if (confirmarReinicio) {
        AlertDialog(
            onDismissRequest = { confirmarReinicio = false },
            title = { Text("¿Empezar el cotejo de cero?") },
            text = { Text("Se olvidan los movimientos importados y lo cotejado. Tus gastos no se tocan.") },
            confirmButton = {
                TextButton(onClick = {
                    scope.launch { repositorio.borrarCotejo() }
                    correctos = emptySet()
                    preferencias.gastosCotejoCorrectos = emptySet()
                    estadoImportacion.noParecidos = emptySet()
                    estadoImportacion.mensaje = null
                    confirmarReinicio = false
                }) { Text("Empezar de cero") }
            },
            dismissButton = { TextButton(onClick = { confirmarReinicio = false }) { Text("Cancelar") } },
        )
    }
}

@Composable
private fun Titulo(texto: String, ayuda: String) {
    Column(Modifier.padding(top = 6.dp)) {
        Text(texto, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
        Text(ayuda, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
private fun TarjetaMovimiento(m: MovimientoGuardado, acciones: @Composable () -> Unit) {
    Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.tertiaryContainer)) {
        Column(Modifier.fillMaxWidth().padding(start = 14.dp, end = 14.dp, top = 12.dp, bottom = 4.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(
                        Importador.limpiarConcepto(m.concepto),
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        LocalDate.ofEpochDay(m.dia).let { "${it.dayOfMonth}/${it.monthValue}/${it.year}" } + " · " + m.concepto,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                Text(euros(m.importeCentimos), style = MaterialTheme.typography.titleMedium)
            }
            acciones()
        }
    }
}

/** Gasto propuesto a partir del movimiento, para revisarlo antes de guardarlo. */
private fun gastoDesdeGuardado(m: MovimientoGuardado): Gasto = Gasto(
    fecha = LocalDate.ofEpochDay(m.dia).atTime(12, 0).atZone(ZoneId.systemDefault()).toInstant().toEpochMilli(),
    importeCentimos = m.importeCentimos,
    comercio = Importador.limpiarConcepto(m.concepto),
    origen = Gasto.ORIGEN_BANCO,
)
