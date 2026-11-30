package com.garaih.appgastos.cotejo

import com.garaih.appgastos.datos.Duplicados
import com.garaih.appgastos.datos.Gasto
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.temporal.ChronoUnit
import kotlin.math.abs

/** Compara los movimientos del banco con los gastos de la app. */
object Cotejo {

    data class Resultado(
        /** En el banco y no en la app: "falta este gasto". */
        val faltan: List<MovimientoBanco>,
        /** Pareados banco ↔ app. */
        val coinciden: List<Pair<MovimientoBanco, Gasto>>,
        /** En la app, dentro de las fechas de las capturas, pero no en el banco (¿duplicado o error?). */
        val sobran: List<Gasto>,
        /** Ingresos vistos en las capturas (no se tocan). */
        val ingresos: List<MovimientoBanco>,
    )

    fun comparar(
        banco: List<MovimientoBanco>,
        gastos: List<Gasto>,
        hoy: LocalDate = LocalDate.now(),
        zona: ZoneId = ZoneId.systemDefault(),
    ): Resultado {
        fun dia(g: Gasto) = Instant.ofEpochMilli(g.fecha).atZone(zona).toLocalDate()
        val salidas = banco.filter { !it.esIngreso }
        val fechas = salidas.mapNotNull { it.fecha }
        val desde = fechas.minOrNull() ?: hoy.minusDays(45)
        val hasta = fechas.maxOrNull() ?: hoy
        val disponibles = gastos
            .filter { it.importeCentimos != null && !dia(it).isBefore(desde.minusDays(3)) && !dia(it).isAfter(hasta.plusDays(3)) }
            .toMutableList()

        val coinciden = mutableListOf<Pair<MovimientoBanco, Gasto>>()
        val faltan = mutableListOf<MovimientoBanco>()
        // Primero los que tienen fecha, del más cercano al más lejano.
        for (m in salidas.sortedBy { it.fecha == null }) {
            val candidato = disponibles
                .filter { it.importeCentimos == m.importeCentimos }
                .filter { g -> m.fecha == null || abs(ChronoUnit.DAYS.between(m.fecha, dia(g))) <= 3 }
                .minByOrNull { g ->
                    val dias = m.fecha?.let { abs(ChronoUnit.DAYS.between(it, dia(g))) } ?: 0
                    dias * 10 + if (Duplicados.mismoComercio(g.comercio, m.concepto)) 0 else 5
                }
            if (candidato != null) {
                coinciden += m to candidato
                disponibles.remove(candidato)
            } else {
                faltan += m
            }
        }
        // Sobran: solo si las capturas tienen fechas, y dentro de ese rango exacto.
        val sobran = if (fechas.isEmpty()) emptyList() else disponibles.filter { g ->
            val d = dia(g)
            !d.isBefore(desde) && !d.isAfter(hasta)
        }
        return Resultado(faltan, coinciden, sobran.sortedByDescending { it.fecha }, banco.filter { it.esIngreso })
    }
}
