package com.garaih.appgastos.cotejo

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.time.LocalDate
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/** Todos los datos son inventados. */
class ImportadorTest {

    @Test fun importes() {
        assertEquals(-123456L, Importador.centimos("-1.234,56 EUR"))
        assertEquals(-123456L, Importador.centimos("-1234.56"))
        assertEquals(1230L, Importador.centimos("12,3"))
        assertEquals(1234L, Importador.centimos("12.339999999"))
        assertEquals(123400L, Importador.centimos("1.234"))
        assertEquals(-500L, Importador.centimos("−5,00 €"))
        assertNull(Importador.centimos(""))
        assertNull(Importador.centimos("EUR"))
    }

    @Test fun fechas() {
        assertEquals(LocalDate.of(2026, 12, 3), Importador.fecha("03/12/2026"))
        assertEquals(LocalDate.of(2026, 12, 3), Importador.fecha("3-12-26"))
        assertEquals(LocalDate.of(2026, 12, 3), Importador.fecha("2026-12-03"))
        assertEquals(LocalDate.of(2026, 12, 3), Importador.fecha("46359"))
        assertNull(Importador.fecha("Concepto"))
    }

    @Test fun csvConCabeceraYTitulos() {
        val csv = """
            Movimientos de la cuenta;;;;
            Cuenta: ES00 **** 0000;;;;
            Fecha operación;Fecha valor;Concepto;Importe;Saldo
            03/12/2026;03/12/2026;Pago Movil En Bar Inventado, Lugo;-4,50;1.000,00
            02/12/2026;02/12/2026;Nomina Empresa Ficticia;1.500,00;1.004,50
            01/12/2026;01/12/2026;"Recibo Compañía ""Luz"" Inventada";-60,10;-495,50
        """.trimIndent()
        val l = Importador.leer(csv.toByteArray())
        assertEquals(3, l.movimientos.size)
        val bar = l.movimientos[0]
        assertEquals(LocalDate.of(2026, 12, 3), bar.fecha)
        assertEquals(450L, bar.importeCentimos)
        assertEquals(false, bar.esIngreso)
        assertEquals(100000L, bar.saldoCentimos)
        assertTrue(l.movimientos[1].esIngreso)
        assertEquals("Recibo Compañía \"Luz\" Inventada", l.movimientos[2].concepto)
        assertEquals("Fecha operación · Concepto · Importe · Saldo", l.columnas)
    }

    @Test fun htmlDisfrazadoDeExcel() {
        val html = """
            <html><body><table>
            <tr><td colspan="4">Consulta de movimientos</td></tr>
            <tr><th>FECHA</th><th>CONCEPTO</th><th>IMPORTE EUR</th><th>SALDO</th></tr>
            <tr><td>05/12/2026</td><td>Compra en Tienda &amp; Cia</td><td>-12,00</td><td>88,00</td></tr>
            </table></body></html>
        """.trimIndent()
        val m = Importador.leer(html.toByteArray()).movimientos.single()
        assertEquals("Compra en Tienda & Cia", m.concepto)
        assertEquals(1200L, m.importeCentimos)
    }

    @Test fun cargoYAbonoSeparados() {
        val csv = "Fecha,Descripción,Cargo,Abono\n04/12/2026,Supermercado Inventado,23.10,\n05/12/2026,Bizum de Ana,,10.00\n"
        val m = Importador.leer(csv.toByteArray()).movimientos
        assertEquals(2310L, m[0].importeCentimos)
        assertEquals(false, m[0].esIngreso)
        assertTrue(m[1].esIngreso)
    }

    @Test fun xlsx() {
        val hoja = """<?xml version="1.0" encoding="UTF-8"?>
            <worksheet xmlns="http://schemas.openxmlformats.org/spreadsheetml/2006/main"><sheetData>
            <row r="1"><c r="A1" t="s"><v>0</v></c></row>
            <row r="3"><c r="A3" t="s"><v>1</v></c><c r="B3" t="s"><v>2</v></c><c r="D3" t="s"><v>3</v></c><c r="E3" t="s"><v>4</v></c></row>
            <row r="4"><c r="A4" s="1"><v>46359</v></c><c r="B4" t="inlineStr"><is><t>Pago Movil En Cafe Ficticio</t></is></c><c r="D4"><v>-2.3999999999999999</v></c><c r="E4"><v>500</v></c></row>
            </sheetData></worksheet>"""
        val compartidas = """<?xml version="1.0" encoding="UTF-8"?>
            <sst xmlns="http://schemas.openxmlformats.org/spreadsheetml/2006/main">
            <si><t>Movimientos</t></si><si><t>Fecha Operación</t></si><si><t>Concepto</t></si><si><t>Importe</t></si><si><t>Saldo</t></si></sst>"""
        val bytes = ByteArrayOutputStream().also { out ->
            ZipOutputStream(out).use { z ->
                z.putNextEntry(ZipEntry("xl/sharedStrings.xml")); z.write(compartidas.toByteArray()); z.closeEntry()
                z.putNextEntry(ZipEntry("xl/worksheets/sheet1.xml")); z.write(hoja.toByteArray()); z.closeEntry()
            }
        }.toByteArray()
        val m = Importador.leer(bytes).movimientos.single()
        assertEquals(LocalDate.of(2026, 12, 3), m.fecha)
        assertEquals(240L, m.importeCentimos)
        assertEquals(50000L, m.saldoCentimos)
        assertEquals("Pago Movil En Cafe Ficticio", m.concepto)
    }

    @Test fun limpiarConcepto() {
        assertEquals("Bar Inventado", Importador.limpiarConcepto("Pago Movil En Bar Inventado, Lugo"))
        assertEquals("Tienda Ficticia", Importador.limpiarConcepto("Compra Tarj. 5489xxxx1234 Tienda Ficticia"))
        assertEquals("Compañía Inventada", Importador.limpiarConcepto("Recibo Compañía Inventada"))
        assertEquals("Nomina Empresa", Importador.limpiarConcepto("Nomina Empresa"))
    }

    @Test(expected = Importador.ErrorImportacion::class) fun sinCabecera() {
        Importador.leer("hola;adios\n1;2\n".toByteArray())
    }
}
