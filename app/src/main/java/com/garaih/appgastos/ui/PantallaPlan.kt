package com.garaih.appgastos.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.garaih.appgastos.datos.Categoria
import com.garaih.appgastos.datos.Gasto
import com.garaih.appgastos.datos.Ingreso
import com.garaih.appgastos.datos.IngresoFijo
import com.garaih.appgastos.datos.Periodo
import com.garaih.appgastos.datos.Plan
import com.garaih.appgastos.datos.Reparto
import com.garaih.appgastos.datos.Saldo
import com.garaih.appgastos.datos.TipoGasto
import java.time.LocalDate
import java.time.temporal.ChronoUnit
import kotlin.math.roundToInt

private val COLOR_NECESIDAD = Color(0xFF3B82F6)
private val COLOR_CAPRICHO = Color(0xFFF59E0B)
private val COLOR_AHORRO = Color(0xFF16A34A)
private val COLOR_MAL = Color(0xFFDC2626)

private fun colorTipo(tipo: String): Color = when (tipo) {
    TipoGasto.CAPRICHO -> COLOR_CAPRICHO
    TipoGasto.AHORRO -> COLOR_AHORRO
    else -> COLOR_NECESIDAD
}

/** Ajustes del plan que se editan desde esta pestaña. */
data class AjustesPlan(
    val reparto: Reparto,
    val ingresoReferencia: Long,
    val avisoCierre: Boolean,
)

/** Pestaña "Plan": seguimiento de las guías de economía doméstica (p. ej. 50/30/20). */
@Composable
fun PantallaPlan(
    gastos: List<Gasto>,
    categorias: List<Categoria>,
    ingresos: List<Ingreso>,
    ingresosFijos: List<IngresoFijo>,
    ajustes: AjustesPlan,
    periodo: Periodo,
    onCambiarPeriodo: (Periodo) -> Unit,
    onGuardarAjustes: (AjustesPlan) -> Unit,
    onCambiarTipo: (Categoria, String) -> Unit,
    onIrAhorro: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val hoy = LocalDate.now()
    val actual = Periodo.que(hoy, periodo.diaInicio)
    var dialogoAjustes by remember { mutableStateOf(false) }
    var dialogoTipos by remember { mutableStateOf(false) }

    fun estadoDe(p: Periodo): Plan.Estado {
        val reales = Saldo.ingresosDe(p, ingresos, ingresosFijos, ::aFechaLocal)
        return Plan.calcular(p, gastos, categorias, Plan.ingresosPlan(reales, ajustes.ingresoReferencia), ajustes.reparto, ::aFechaLocal)
    }

    val estado = remember(gastos, categorias, ingresos, ingresosFijos, ajustes, periodo) { estadoDe(periodo) }
    val historial = remember(gastos, categorias, ingresos, ingresosFijos, ajustes, periodo) {
        generateSequence(periodo) { it.anterior() }.take(6).map { it to estadoDe(it) }.filter { it.second.conDatos }.toList()
    }
    val porClave = categorias.associateBy { it.clave }

    LazyColumn(
        modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 24.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item { SelectorPeriodo(periodo, periodo.mes < actual.mes, onCambiarPeriodo) }

        // Plan elegido y reparto real frente al ideal
        item {
            Seccion(
                "Tu plan: ${ajustes.reparto.nombre}",
                accion = { TextButton(onClick = { dialogoAjustes = true }) { Text("Ajustar") } },
            ) {
                val base = if (ajustes.ingresoReferencia > 0) "sueldo de referencia" else "ingresos del periodo"
                FilaDato("Calculado sobre ($base)", euros(estado.ingresos), destacado = true)
                if (estado.ingresos <= 0) {
                    Text(
                        "No hay ingresos en este periodo. Añade tu nómina en la pestaña Ahorro " +
                            "o pon un sueldo de referencia en Ajustar.",
                        style = MaterialTheme.typography.bodyMedium,
                    )
                    TextButton(onClick = onIrAhorro) { Text("Ir a Ahorro") }
                } else {
                    BarraReparto("Plan", TipoGasto.TODOS.map { colorTipo(it) to estado.ideal(it) }, estado.ingresos)
                    val realAhorro = estado.ahorro.coerceAtLeast(0)
                    BarraReparto(
                        "Real",
                        listOf(
                            COLOR_NECESIDAD to estado.necesidades,
                            COLOR_CAPRICHO to estado.caprichos,
                            COLOR_AHORRO to realAhorro,
                        ),
                        maxOf(estado.ingresos, estado.gastado),
                        exceso = estado.gastado > estado.ingresos,
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                        TipoGasto.TODOS.forEach { Leyenda(colorTipo(it), TipoGasto.nombre(it)) }
                    }
                }
            }
        }

        // Un bloque por cada parte del plan
        if (estado.ingresos > 0) {
            TipoGasto.TODOS.forEach { tipo ->
                item(key = "bloque-$tipo") {
                    BloquePlan(tipo, estado, categorias, porClave, periodo == actual, hoy, periodo)
                }
            }
        }

        // Qué categoría cuenta como qué
        item {
            Seccion(
                "Qué cuenta como qué",
                accion = { TextButton(onClick = { dialogoTipos = true }) { Text("Cambiar") } },
            ) {
                TipoGasto.TODOS.forEach { tipo ->
                    val nombres = categorias.filter { TipoGasto.normalizar(it.tipo) == tipo }.joinToString(", ") { it.emoji + " " + it.nombre }
                    Row {
                        Text(
                            TipoGasto.emoji(tipo) + " " + TipoGasto.nombre(tipo) + ": ",
                            style = MaterialTheme.typography.bodyMedium,
                            fontWeight = FontWeight.SemiBold,
                        )
                        Text(nombres.ifEmpty { "—" }, style = MaterialTheme.typography.bodyMedium)
                    }
                }
                Text(
                    "Los gastos sin categoría cuentan como necesidad. En Ahorro van los traspasos a tu cuenta de ahorro " +
                        "o a inversiones si los apuntas como gasto: no restan, suman al ahorro.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }

        // Historial de los últimos periodos
        if (historial.size > 1) {
            item {
                Seccion("Últimos periodos") {
                    Row {
                        Text("", Modifier.weight(1.2f))
                        TipoGasto.TODOS.forEach {
                            Text(
                                TipoGasto.emoji(it), Modifier.weight(1f),
                                style = MaterialTheme.typography.bodyMedium,
                            )
                        }
                        Text("", Modifier.width(24.dp))
                    }
                    historial.forEach { (p, e) ->
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(
                                nombrePeriodoCorto(p) + if (p.mes.year != hoy.year) " ${p.mes.year % 100}" else "",
                                style = MaterialTheme.typography.bodyMedium,
                                modifier = Modifier.weight(1.2f),
                            )
                            TipoGasto.TODOS.forEach { t ->
                                Text(
                                    if (e.ingresos > 0) "${e.porcentaje(t)} %" else "—",
                                    style = MaterialTheme.typography.bodyMedium,
                                    fontWeight = FontWeight.SemiBold,
                                    color = if (e.ingresos <= 0) MaterialTheme.colorScheme.onSurfaceVariant
                                    else if (e.cumple(t)) COLOR_AHORRO else COLOR_MAL,
                                    modifier = Modifier.weight(1f),
                                )
                            }
                            Text(
                                if (e.ingresos <= 0) "" else if (e.cumpleTodo) "✅" else "⚠️",
                                modifier = Modifier.width(24.dp),
                            )
                        }
                    }
                    Text(
                        "Plan: ${ajustes.reparto.necesidades} % · ${ajustes.reparto.caprichos} % · ${ajustes.reparto.ahorro} %. " +
                            "En verde lo que cumple.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
    }

    if (dialogoAjustes) DialogoAjustesPlan(ajustes, onCerrar = { dialogoAjustes = false }, onGuardar = {
        onGuardarAjustes(it)
        dialogoAjustes = false
    })

    if (dialogoTipos) DialogoTipos(categorias, onCambiarTipo, onCerrar = { dialogoTipos = false })
}

@Composable
private fun BloquePlan(
    tipo: String,
    estado: Plan.Estado,
    categorias: List<Categoria>,
    porClave: Map<String, Categoria>,
    esActual: Boolean,
    hoy: LocalDate,
    periodo: Periodo,
) {
    val real = estado.real(tipo)
    val ideal = estado.ideal(tipo)
    val cumple = estado.cumple(tipo)
    val esAhorro = tipo == TipoGasto.AHORRO
    Seccion("${TipoGasto.emoji(tipo)} ${TipoGasto.nombre(tipo)}") {
        Row(verticalAlignment = Alignment.Bottom) {
            Text(
                euros(real),
                style = MaterialTheme.typography.headlineSmall,
                fontWeight = FontWeight.Bold,
                color = if (esAhorro && real < 0) COLOR_MAL else MaterialTheme.colorScheme.onSurface,
            )
            Text(
                "  de ${euros(ideal)} ${if (esAhorro) "objetivo" else "ideal"}",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.weight(1f).padding(bottom = 3.dp),
            )
            Text(
                "${estado.porcentaje(tipo)} % / ${estado.reparto.de(tipo)} %",
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.SemiBold,
                color = if (cumple) COLOR_AHORRO else COLOR_MAL,
                modifier = Modifier.padding(bottom = 3.dp),
            )
        }
        val fraccion = if (ideal > 0) real.toFloat() / ideal else if (real > 0) 2f else 0f
        val color = when {
            esAhorro -> if (cumple) COLOR_AHORRO else colorTipo(tipo).copy(alpha = 0.6f)
            fraccion > 1f -> COLOR_MAL
            fraccion > 0.9f -> COLOR_CAPRICHO
            else -> colorTipo(tipo)
        }
        Barra(fraccion, color)

        val margen = estado.margen(tipo)
        val mensaje = if (esAhorro) {
            when {
                real < 0 -> "Este periodo has gastado más de lo que ha entrado."
                cumple -> "Objetivo cumplido: ${euros(real - ideal)} por encima."
                esActual -> "Si no gastas más, te faltarían ${euros(-margen)} para el objetivo."
                else -> "Te faltaron ${euros(-margen)} para el objetivo."
            }
        } else {
            when {
                margen < 0 -> "Te has pasado ${euros(-margen)}."
                esActual -> {
                    val quedan = ChronoUnit.DAYS.between(hoy, periodo.finExclusivo).coerceAtLeast(1)
                    "Te quedan ${euros(margen)}: ${euros(margen / quedan)} al día durante $quedan días."
                }
                else -> "Sobraron ${euros(margen)}."
            }
        }
        Text(mensaje, style = MaterialTheme.typography.bodyMedium)

        if (esAhorro && estado.traspasosAhorro > 0) {
            FilaDato("Incluye traspasos apuntados", euros(estado.traspasosAhorro))
        }

        // Desglose por categoría de este tipo
        val filas = estado.porCategoria.entries
            .filter { (clave, _) ->
                val t = clave?.let { porClave[it]?.tipo }?.let { TipoGasto.normalizar(it) } ?: TipoGasto.NECESIDAD
                t == tipo
            }
            .sortedByDescending { it.value }
        filas.forEach { (clave, total) ->
            val cat = clave?.let { porClave[it] }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(8.dp).clip(CircleShape).background(cat?.let { Color(it.color) } ?: Color.Gray))
                Spacer(Modifier.width(8.dp))
                Text(
                    cat?.let { "${it.emoji} ${it.nombre}" } ?: "❔ Sin categoría",
                    style = MaterialTheme.typography.bodySmall,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                Text(euros(total), style = MaterialTheme.typography.bodySmall)
            }
        }
    }
}

/** Barra horizontal con varios tramos, proporcionales a [total]. */
@Composable
private fun BarraReparto(etiqueta: String, tramos: List<Pair<Color, Long>>, total: Long, exceso: Boolean = false) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(etiqueta, style = MaterialTheme.typography.bodySmall, modifier = Modifier.width(40.dp))
        Row(
            Modifier.weight(1f).height(16.dp).clip(RoundedCornerShape(4.dp))
                .background(MaterialTheme.colorScheme.surfaceVariant)
        ) {
            tramos.filter { it.second > 0 && total > 0 }.forEach { (color, valor) ->
                Box(Modifier.weight(valor.toFloat() / total).fillMaxHeight().background(color))
            }
            val resto = total - tramos.sumOf { it.second.coerceAtLeast(0) }
            if (resto > 0 && total > 0) Spacer(Modifier.weight(resto.toFloat() / total))
        }
        if (exceso) Text(" ⚠️", style = MaterialTheme.typography.bodySmall)
    }
}

@Composable
private fun Barra(fraccion: Float, color: Color) {
    Box(
        Modifier.fillMaxWidth().height(8.dp).clip(RoundedCornerShape(4.dp))
            .background(MaterialTheme.colorScheme.surfaceVariant)
    ) {
        if (fraccion > 0f) Box(Modifier.fillMaxWidth(fraccion.coerceIn(0f, 1f)).height(8.dp).background(color))
    }
}

@Composable
private fun Leyenda(color: Color, texto: String) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(10.dp).clip(CircleShape).background(color))
        Spacer(Modifier.width(6.dp))
        Text(texto, style = MaterialTheme.typography.bodySmall)
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun DialogoAjustesPlan(ajustes: AjustesPlan, onCerrar: () -> Unit, onGuardar: (AjustesPlan) -> Unit) {
    var necesidades by remember { mutableFloatStateOf(ajustes.reparto.necesidades.toFloat()) }
    var caprichos by remember { mutableFloatStateOf(ajustes.reparto.caprichos.toFloat()) }
    var referencia by remember { mutableStateOf(importeEditable(ajustes.ingresoReferencia.takeIf { it > 0 })) }
    var aviso by remember { mutableStateOf(ajustes.avisoCierre) }
    val reparto = Reparto.con(necesidades.roundToInt(), caprichos.roundToInt())

    AlertDialog(
        onDismissRequest = onCerrar,
        title = { Text("Ajustar el plan") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Reparto.PREDEFINIDOS.forEach { r ->
                        FilterChip(
                            selected = r == reparto,
                            onClick = { necesidades = r.necesidades.toFloat(); caprichos = r.caprichos.toFloat() },
                            label = { Text(r.nombre) },
                        )
                    }
                }
                Text("🏠 Necesidades: ${reparto.necesidades} %", style = MaterialTheme.typography.bodyMedium)
                Slider(
                    value = necesidades,
                    onValueChange = { necesidades = it; if (caprichos > 100 - it) caprichos = 100 - it },
                    valueRange = 0f..100f, steps = 19,
                )
                Text("🍕 Caprichos: ${reparto.caprichos} %", style = MaterialTheme.typography.bodyMedium)
                Slider(
                    value = caprichos,
                    onValueChange = { caprichos = it.coerceAtMost(100 - necesidades) },
                    valueRange = 0f..100f, steps = 19,
                )
                Text(
                    "🐷 Ahorro: ${reparto.ahorro} % (lo que queda)",
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.SemiBold,
                )
                CampoImporte(referencia, { referencia = it }, "Sueldo de referencia (opcional)")
                Text(
                    "Si lo rellenas, el plan se calcula sobre esta cantidad. Si no, sobre los ingresos de cada periodo.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        "Avisarme con un resumen al cerrar cada periodo",
                        style = MaterialTheme.typography.bodyMedium,
                        modifier = Modifier.weight(1f),
                    )
                    Switch(checked = aviso, onCheckedChange = { aviso = it })
                }
            }
        },
        confirmButton = {
            TextButton(onClick = {
                onGuardar(AjustesPlan(reparto, centimosDe(referencia) ?: 0L, aviso))
            }) { Text("Guardar") }
        },
        dismissButton = { TextButton(onClick = onCerrar) { Text("Cancelar") } },
    )
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun DialogoTipos(categorias: List<Categoria>, onCambiarTipo: (Categoria, String) -> Unit, onCerrar: () -> Unit) {
    AlertDialog(
        onDismissRequest = onCerrar,
        title = { Text("Qué cuenta como qué") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                categorias.forEach { c ->
                    val actual = TipoGasto.normalizar(c.tipo)
                    Column {
                        Text("${c.emoji} ${c.nombre}", style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold)
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            TipoGasto.TODOS.forEach { t ->
                                FilterChip(
                                    selected = actual == t,
                                    onClick = { if (actual != t) onCambiarTipo(c, t) },
                                    label = { Text(TipoGasto.emoji(t) + " " + TipoGasto.nombre(t)) },
                                )
                            }
                        }
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = onCerrar) { Text("Hecho") } },
    )
}

/** Selector de tipo para el editor de categorías. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SelectorTipoGasto(tipo: String, onCambio: (String) -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text("En el plan cuenta como", style = MaterialTheme.typography.titleSmall)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            TipoGasto.TODOS.forEach { t ->
                FilterChip(
                    selected = TipoGasto.normalizar(tipo) == t,
                    onClick = { onCambio(t) },
                    label = { Text(TipoGasto.emoji(t) + " " + TipoGasto.nombre(t)) },
                )
            }
        }
    }
}
