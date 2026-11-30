package com.garaih.appgastos.cotejo

import com.garaih.appgastos.datos.Gasto
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.ZoneOffset

/** Captura simulada de una lista de movimientos (datos inventados). Ancho 1080 px. */
class CotejoTest {
    private val hoy = LocalDate.of(2026, 11, 30)
    private fun l(t: String, x: Int, y: Int, x2: Int = x + 400) = LineaOcr(t, x, y, x2, y + 40)

    private val captura = listOf(
        l("Movimientos", 60, 100),
        l("Hoy", 60, 200),
        l("SUPERMERCADO FICTICIO", 160, 260, 700), l("-23,45 €", 820, 260, 1020),
        l("Saldo: 1.234,56 €", 820, 305, 1020),
        l("Ayer", 60, 400),
        l("BAR DE PRUEBA", 160, 460, 600), l("-8,50 €", 860, 460, 1020),
        l("Nómina Empresa X", 160, 560, 600), l("+1.500,00 €", 780, 560, 1020),
        l("27 nov", 60, 680),
        l("GASOLINERA INVENTADA", 160, 740, 700), l("-45,00 €", 840, 740, 1020),
    )

    @Test fun leeMovimientosConFechaYSigno() {
        val m = LectorMovimientos.leer(captura, hoy)
        assertEquals(4, m.size)
        val s = m.first { it.concepto == "SUPERMERCADO FICTICIO" }
        assertEquals(2345L, s.importeCentimos)
        assertEquals(hoy, s.fecha)
        assertEquals(hoy.minusDays(1), m.first { it.concepto == "BAR DE PRUEBA" }.fecha)
        assertTrue(m.first { it.concepto.startsWith("Nómina") }.esIngreso)
        assertEquals(LocalDate.of(2026, 11, 27), m.first { it.concepto.startsWith("GASOLINERA") }.fecha)
    }

    @Test fun fechasEnVariosFormatos() {
        assertEquals(LocalDate.of(2026, 11, 28), LectorMovimientos.leerFecha("Sábado, 28 de noviembre", hoy))
        assertEquals(LocalDate.of(2026, 11, 28), LectorMovimientos.leerFecha("28/11/2026", hoy))
        assertEquals(LocalDate.of(2025, 12, 31), LectorMovimientos.leerFecha("31 dic", hoy))
    }

    @Test fun dicesQueFaltaElQueNoEstaEnLaApp() {
        val ms = { d: LocalDate -> d.atTime(12, 0).toInstant(ZoneOffset.UTC).toEpochMilli() }
        val gastos = listOf(
            Gasto(id = 1, fecha = ms(hoy), importeCentimos = 2345, comercio = "Supermercado Ficticio", origen = Gasto.ORIGEN_CARTERA),
            Gasto(id = 2, fecha = ms(LocalDate.of(2026, 11, 27)), importeCentimos = 4500, comercio = "Gasolinera", origen = Gasto.ORIGEN_SANTANDER),
            Gasto(id = 3, fecha = ms(hoy.minusDays(1)), importeCentimos = 1200, comercio = "Duplicado", origen = Gasto.ORIGEN_MANUAL),
        )
        val r = Cotejo.comparar(LectorMovimientos.leer(captura, hoy), gastos, hoy, ZoneOffset.UTC)
        assertEquals(listOf("BAR DE PRUEBA"), r.faltan.map { it.concepto })
        assertEquals(2, r.coinciden.size)
        assertEquals(listOf(3L), r.sobran.map { it.id })
        assertEquals(1, r.ingresos.size)
    }
}
