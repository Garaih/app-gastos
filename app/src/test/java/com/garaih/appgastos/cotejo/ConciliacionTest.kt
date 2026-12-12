package com.garaih.appgastos.cotejo

import com.garaih.appgastos.datos.Gasto
import com.garaih.appgastos.datos.MovimientoGuardado
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.ZoneOffset

/** Datos inventados. */
class ConciliacionTest {
    private val z = ZoneOffset.UTC
    private val d = LocalDate.of(2026, 12, 5)
    private fun g(id: Long, imp: Long, com: String, dia: LocalDate) =
        Gasto(id = id, fecha = dia.atTime(12, 0).toInstant(z).toEpochMilli(), importeCentimos = imp, comercio = com, origen = Gasto.ORIGEN_MANUAL)
    private fun m(id: Long, imp: Long, con: String, dia: LocalDate, estado: String = MovimientoGuardado.PENDIENTE, gastoId: Long? = null) =
        MovimientoGuardado(id = id, clave = "k$id", dia = dia.toEpochDay(), importeCentimos = imp, esIngreso = false, concepto = con,
            saldoCentimos = 1000 - id, estado = estado, gastoId = gastoId, importado = 1)

    private val movs = listOf(
        m(1, 450, "Pago Movil En Bar Inventado", d),
        m(2, 2000, "Pago Movil En Gasolinera Ficticia", d),
        m(3, 6010, "Recibo Luz Inventada", d.minusDays(2)),
    )
    private val gastos = listOf(
        g(10, 450, "Bar Inventado", d.plusDays(1)),
        g(11, 1950, "Gasolinera Ficticia", d),
        g(12, 999, "Duplicado", d.minusDays(1)),
        g(13, 777, "Fuera de fechas", d.minusDays(30)),
    )

    @Test fun clasifica() {
        val e = Conciliacion.calcular(movs, gastos, emptySet(), zona = z)
        assertEquals(listOf(1L to 10L), e.emparejar.map { it.first.id to it.second.id })
        assertEquals(listOf(2L to 11L), e.diferencias.map { it.movimiento.id to it.gasto.id })
        assertEquals(listOf(3L), e.faltan.map { it.id })
        assertEquals(listOf(12L), e.sobran.map { it.id }) // el de hace 30 días queda fuera del fichero
        assertEquals(d to 999L, e.saldo)
    }

    @Test fun recuerdaLoCotejadoYLoCorrecto() {
        val cotejados = movs.map { if (it.id == 1L) it.copy(estado = MovimientoGuardado.COINCIDE, gastoId = 10) else it }
        val e = Conciliacion.calcular(cotejados, gastos, gastosCorrectos = setOf(12L), noParecidos = setOf(2L), zona = z)
        assertTrue(e.emparejar.isEmpty())
        assertEquals(1, e.cotejados)
        assertTrue(e.diferencias.isEmpty())
        assertEquals(listOf(2L, 3L), e.faltan.map { it.id }.sorted())
        assertEquals(listOf(11L), e.sobran.map { it.id }) // el 12 está marcado como correcto
    }

    @Test fun gastoBorradoVuelveAPendiente() {
        val cotejados = listOf(m(1, 450, "Bar", d, MovimientoGuardado.ANADIDO, gastoId = 99))
        val e = Conciliacion.calcular(cotejados, emptyList(), emptySet(), zona = z)
        assertEquals(listOf(1L), e.faltan.map { it.id })
    }

    @Test fun clavesRepetidas() {
        val l = listOf(MovimientoBanco(d, "Cafe", 150, false), MovimientoBanco(d, "Cafe", 150, false))
        val c = Conciliacion.claves(l)
        assertEquals(2, c.toSet().size)
        assertEquals(c, Conciliacion.claves(l))
    }
}
