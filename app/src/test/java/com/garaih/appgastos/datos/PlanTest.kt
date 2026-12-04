package com.garaih.appgastos.datos

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.YearMonth
import java.time.ZoneOffset

/** Datos inventados. */
class PlanTest {
    private val periodo = Periodo(YearMonth.of(2026, 11), 25)
    private val fecha = { millis: Long -> java.time.Instant.ofEpochMilli(millis).atZone(ZoneOffset.UTC).toLocalDate() }
    private fun dia(d: LocalDate) = d.atStartOfDay().toInstant(ZoneOffset.UTC).toEpochMilli()
    private fun gasto(importe: Long, categoria: String?, d: LocalDate = LocalDate.of(2026, 11, 1)) =
        Gasto(fecha = dia(d), importeCentimos = importe, comercio = "Comercio inventado", origen = Gasto.ORIGEN_MANUAL, categoria = categoria)

    private val categorias = listOf(
        Categoria("casa", "Casa", "🏠", 0, 1),
        Categoria("ocio", "Ocio", "🎮", 0, 2, tipo = TipoGasto.CAPRICHO),
        Categoria("hucha", "Hucha", "🐷", 0, 3, tipo = TipoGasto.AHORRO),
    )

    @Test fun repartoPorTipos() {
        val gastos = listOf(
            gasto(60_000, "casa"),
            gasto(10_000, null),
            gasto(20_000, "ocio"),
            gasto(15_000, "hucha"),
            gasto(99_999, "casa", LocalDate.of(2026, 11, 30)), // fuera del periodo
        )
        val e = Plan.calcular(periodo, gastos, categorias, 150_000, Reparto.CLASICO, fecha)
        assertEquals(70_000, e.necesidades) // incluye el gasto sin categoría
        assertEquals(10_000, e.sinCategoria)
        assertEquals(20_000, e.caprichos)
        assertEquals(15_000, e.traspasosAhorro)
        assertEquals(60_000, e.ahorro) // los traspasos no restan
        assertEquals(75_000, e.ideal(TipoGasto.NECESIDAD))
        assertEquals(30_000, e.ideal(TipoGasto.AHORRO))
        assertEquals(40, e.porcentaje(TipoGasto.AHORRO))
        assertTrue(e.cumpleTodo)
    }

    @Test fun pasarseDeCaprichos() {
        val e = Plan.calcular(periodo, listOf(gasto(50_000, "ocio")), categorias, 100_000, Reparto.CLASICO, fecha)
        assertFalse(e.cumple(TipoGasto.CAPRICHO))
        assertEquals(-20_000, e.margen(TipoGasto.CAPRICHO))
        assertTrue(e.cumple(TipoGasto.AHORRO))
    }

    @Test fun categoriaBorradaCuentaComoNecesidad() {
        val e = Plan.calcular(periodo, listOf(gasto(5_000, "ya-no-existe")), categorias, 0, Reparto.CLASICO, fecha)
        assertEquals(5_000, e.necesidades)
        assertEquals(5_000, e.sinCategoria)
    }

    @Test fun repartoSumaCien() {
        assertEquals(Reparto(70, 30, 0), Reparto.con(70, 50))
        assertEquals(Reparto(60, 20, 20), Reparto.con(60, 20))
    }

    @Test fun ingresosDeReferencia() {
        assertEquals(150_000, Plan.ingresosPlan(90_000, 150_000))
        assertEquals(90_000, Plan.ingresosPlan(90_000, 0))
    }

    @Test fun avisoDeCierre() {
        val euros = { c: Long -> "${c / 100} €" }
        val vacio = Plan.calcular(periodo, emptyList(), categorias, 0, Reparto.CLASICO, fecha)
        assertNull(Plan.avisoCierre(vacio, "noviembre", euros))
        val e = Plan.calcular(periodo, listOf(gasto(80_000, "casa")), categorias, 100_000, Reparto.CLASICO, fecha)
        val (titulo, texto) = Plan.avisoCierre(e, "noviembre", euros)!!
        assertEquals("Periodo de noviembre cerrado", titulo)
        assertTrue(texto.startsWith("Ahorraste 200 €: 20 %"))
        assertTrue(texto.contains("Necesidades 80 % (plan 50 %) ⚠️"))
    }
}
