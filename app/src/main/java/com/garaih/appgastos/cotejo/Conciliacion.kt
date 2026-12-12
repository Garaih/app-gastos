package com.garaih.appgastos.cotejo

import com.garaih.appgastos.datos.Duplicados
import com.garaih.appgastos.datos.Gasto
import com.garaih.appgastos.datos.MovimientoGuardado
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import kotlin.math.abs

/**
 * Cotejo persistente entre los movimientos importados del banco y los gastos de la app.
 *
 * - Emparejar: mismo importe y como mucho 3 días de diferencia (se guardan solos).
 * - Importe distinto: mismo comercio y fechas cercanas, pero otro importe (retenciones, propinas, divisa).
 * - Faltan: cargos del banco sin gasto en la app (pagos no capturados, recibos, transferencias).
 * - Sobran: gastos de la app en las fechas que cubre el fichero que no están en el banco (duplicados,
 *   efectivo u otra tarjeta). Los que marques como correctos no vuelven a salir.
 */
object Conciliacion {

    const val DIAS_MARGEN = 3L

    data class Diferencia(val movimiento: MovimientoGuardado, val gasto: Gasto)

    data class Estado(
        val emparejar: List<Pair<MovimientoGuardado, Gasto>>,
        val diferencias: List<Diferencia>,
        val faltan: List<MovimientoGuardado>,
        val sobran: List<Gasto>,
        val cotejados: Int,
        val ignorados: Int,
        val ingresos: Int,
        /** Último saldo que da el banco: (día, saldo). */
        val saldo: Pair<LocalDate, Long>?,
    ) {
        val pendientes: Int get() = emparejar.size + diferencias.size + faltan.size + sobran.size
    }

    /** Clave estable de cada movimiento: la misma si se importa otra vez el mismo fichero. */
    fun claves(movimientos: List<MovimientoBanco>): List<String> {
        val vistas = mutableMapOf<String, Int>()
        return movimientos.map { m ->
            val base = listOf(
                m.fecha?.toString() ?: "?",
                (if (m.esIngreso) "+" else "-") + m.importeCentimos,
                Importador.normalizar(m.concepto).replace(Regex("\\s+"), " "),
                m.saldoCentimos?.toString() ?: "",
            ).joinToString("|")
            val n = (vistas[base] ?: 0) + 1
            vistas[base] = n
            "$base|$n"
        }
    }

    fun calcular(
        movimientos: List<MovimientoGuardado>,
        gastos: List<Gasto>,
        gastosCorrectos: Set<Long>,
        noParecidos: Set<Long> = emptySet(),
        zona: ZoneId = ZoneId.systemDefault(),
    ): Estado {
        fun dia(g: Gasto) = Instant.ofEpochMilli(g.fecha).atZone(zona).toLocalDate().toEpochDay()
        val ids = gastos.map { it.id }.toSet()
        // Un movimiento unido a un gasto que ya no existe vuelve a estar pendiente.
        val unidos = movimientos.filter { it.estado in MovimientoGuardado.CON_GASTO && it.gastoId in ids }
        val usados = unidos.mapNotNull { it.gastoId }.toMutableSet()
        val pendientes = movimientos
            .filter { !it.esIngreso && (it.estado == MovimientoGuardado.PENDIENTE || (it.estado in MovimientoGuardado.CON_GASTO && it.gastoId !in ids)) }
            .sortedBy { it.dia }
        val libres = gastos.filter { it.importeCentimos != null && it.id !in usados }.toMutableList()

        val emparejar = mutableListOf<Pair<MovimientoGuardado, Gasto>>()
        val sinPareja = mutableListOf<MovimientoGuardado>()
        for (m in pendientes) {
            val g = libres
                .filter { it.importeCentimos == m.importeCentimos && abs(dia(it) - m.dia) <= DIAS_MARGEN }
                .minByOrNull { abs(dia(it) - m.dia) * 10 + if (Duplicados.mismoComercio(it.comercio, m.concepto)) 0 else 5 }
            if (g != null) {
                emparejar += m to g
                libres.remove(g)
            } else {
                sinPareja += m
            }
        }
        val diferencias = mutableListOf<Diferencia>()
        val faltan = mutableListOf<MovimientoGuardado>()
        for (m in sinPareja) {
            val g = if (m.id in noParecidos) null else libres
                .filter { abs(dia(it) - m.dia) <= DIAS_MARGEN && Duplicados.mismoComercio(it.comercio, m.concepto) }
                .minByOrNull { abs(dia(it) - m.dia) * 1_000_000 + abs(it.importeCentimos!! - m.importeCentimos) }
            if (g != null) {
                diferencias += Diferencia(m, g)
                libres.remove(g)
            } else {
                faltan += m
            }
        }
        // Fechas que cubre cada fichero importado: solo ahí tiene sentido decir que algo "sobra".
        val rangos = movimientos.groupBy { it.importado }.values.map { l -> l.minOf { it.dia }..l.maxOf { it.dia } }
        val sobran = libres.filter { g -> g.id !in gastosCorrectos && rangos.any { dia(g) in it } }
            .sortedByDescending { it.fecha }

        val conSaldo = movimientos.filter { it.saldoCentimos != null }
        val ultimo = conSaldo.maxWithOrNull(compareBy<MovimientoGuardado> { it.dia }.thenBy { -it.id })
        return Estado(
            emparejar = emparejar,
            diferencias = diferencias,
            faltan = faltan.sortedByDescending { it.dia },
            sobran = sobran,
            cotejados = unidos.size,
            ignorados = movimientos.count { it.estado == MovimientoGuardado.IGNORADO },
            ingresos = movimientos.count { it.esIngreso },
            saldo = ultimo?.let { LocalDate.ofEpochDay(it.dia) to it.saldoCentimos!! },
        )
    }
}
