package com.garaih.appgastos.cotejo

import com.garaih.appgastos.datos.ParserCartera
import java.time.LocalDate
import java.time.Month
import kotlin.math.abs

/** Una línea de texto reconocida en la captura, con su posición en la imagen (píxeles). */
data class LineaOcr(val texto: String, val izquierda: Int, val arriba: Int, val derecha: Int, val abajo: Int) {
    val centroY: Int get() = (arriba + abajo) / 2
    val alto: Int get() = (abajo - arriba).coerceAtLeast(1)
}

/** Movimiento leído de una captura del banco. */
data class MovimientoBanco(
    val fecha: LocalDate?,
    val concepto: String,
    val importeCentimos: Long,
    val esIngreso: Boolean,
    /** Saldo de la cuenta tras el movimiento, si el fichero lo trae. */
    val saldoCentimos: Long? = null,
)

/**
 * Convierte las líneas reconocidas en una captura de la lista de movimientos del banco en
 * movimientos: importe a la derecha, concepto a su izquierda en la misma fila y la fecha del
 * último encabezado de día que haya encima.
 */
object LectorMovimientos {

    private val IMPORTE = Regex("""^([-−+]?)\s?(\d{1,3}(?:[.\s]\d{3})*,\d{2})\s?(€|EUR)?$""", RegexOption.IGNORE_CASE)
    private val FECHA_NUM = Regex("""\b(\d{1,2})[/.-](\d{1,2})(?:[/.-](\d{2,4}))?\b""")
    private val FECHA_TXT = Regex(
        """\b(\d{1,2})\s+(?:de\s+)?(ene|feb|mar|abr|may|jun|jul|ago|sep|sept|oct|nov|dic)[a-z]*\.?(?:\s+(?:de\s+)?(\d{4}))?\b""",
        RegexOption.IGNORE_CASE,
    )
    private val IGNORAR = Regex("""(?i)\b(saldo|disponible|retenido|pendiente de|total|buscar|filtrar|movimientos|cuenta|iban)\b""")
    private val MESES = mapOf(
        "ene" to Month.JANUARY, "feb" to Month.FEBRUARY, "mar" to Month.MARCH, "abr" to Month.APRIL,
        "may" to Month.MAY, "jun" to Month.JUNE, "jul" to Month.JULY, "ago" to Month.AUGUST,
        "sep" to Month.SEPTEMBER, "sept" to Month.SEPTEMBER, "oct" to Month.OCTOBER,
        "nov" to Month.NOVEMBER, "dic" to Month.DECEMBER,
    )

    /** Fecha si la línea es un encabezado de día ("Hoy", "Ayer", "28 nov", "28/11/2026"...). */
    fun leerFecha(texto: String, hoy: LocalDate): LocalDate? {
        val t = texto.trim().lowercase()
        if (t.startsWith("hoy")) return hoy
        if (t.startsWith("ayer")) return hoy.minusDays(1)
        FECHA_TXT.find(t)?.let { m ->
            val dia = m.groupValues[1].toInt()
            val mes = MESES[m.groupValues[2].lowercase().take(4).let { if (it == "sept") it else it.take(3) }] ?: return null
            return fechaValida(dia, mes.value, m.groupValues[3].toIntOrNull(), hoy)
        }
        FECHA_NUM.find(t)?.let { m ->
            val anio = m.groupValues[3].toIntOrNull()?.let { if (it < 100) 2000 + it else it }
            return fechaValida(m.groupValues[1].toInt(), m.groupValues[2].toInt(), anio, hoy)
        }
        return null
    }

    private fun fechaValida(dia: Int, mes: Int, anio: Int?, hoy: LocalDate): LocalDate? {
        if (mes !in 1..12 || dia !in 1..31) return null
        val a = anio ?: hoy.year
        val f = runCatching { LocalDate.of(a, mes, dia) }.getOrNull() ?: return null
        // Sin año y en el futuro: es del año pasado.
        return if (anio == null && f.isAfter(hoy)) f.minusYears(1) else f
    }

    fun leer(lineas: List<LineaOcr>, hoy: LocalDate = LocalDate.now()): List<MovimientoBanco> {
        if (lineas.isEmpty()) return emptyList()
        val ordenadas = lineas.sortedBy { it.arriba }
        val anchoImagen = lineas.maxOf { it.derecha }
        val importes = ordenadas.mapNotNull { l ->
            IMPORTE.find(l.texto.trim().replace(" ", " "))?.let { m -> l to m }
        }
        // Si la captura marca los gastos con "−", lo que no lo lleva son ingresos.
        val hayNegativos = importes.any { it.second.groupValues[1].isNotEmpty() && it.second.groupValues[1] != "+" }
        val usadas = mutableSetOf<LineaOcr>()
        val resultado = mutableListOf<MovimientoBanco>()
        var ultimoImporteY = Int.MIN_VALUE

        for ((linea, m) in importes) {
            // Debajo de un importe a veces va el saldo tras el movimiento: se descarta.
            if (abs(linea.arriba - ultimoImporteY) < linea.alto * 2 && ultimoImporteY != Int.MIN_VALUE) continue
            val signo = m.groupValues[1]
            val centimos = ParserCartera.aCentimos(m.groupValues[2]) ?: continue
            if (centimos == 0L) continue
            // Concepto: texto a la izquierda en la misma fila (o la línea justo encima).
            val candidatos = ordenadas.filter { c ->
                c !== linea && c !in usadas && c.derecha <= linea.izquierda + anchoImagen / 20 &&
                    abs(c.centroY - linea.centroY) <= linea.alto * 1.5 &&
                    IMPORTE.find(c.texto.trim()) == null && leerFecha(c.texto, hoy) == null &&
                    !IGNORAR.containsMatchIn(c.texto) && c.texto.any { it.isLetter() }
            }
            val concepto = candidatos.minByOrNull { abs(it.centroY - linea.centroY) * 2 + it.arriba / 1000 } ?: continue
            usadas += concepto
            ultimoImporteY = linea.arriba
            // Fecha: el encabezado de día más cercano por encima.
            val fecha = ordenadas.filter { it.abajo <= concepto.arriba + concepto.alto / 2 }
                .filter { IMPORTE.find(it.texto.trim()) == null }
                .mapNotNull { l -> leerFecha(l.texto, hoy)?.let { l to it } }
                .maxByOrNull { it.first.arriba }?.second
            val esIngreso = if (hayNegativos) signo.isEmpty() || signo == "+" else signo == "+"
            resultado += MovimientoBanco(fecha, concepto.texto.trim(), centimos, esIngreso)
        }
        return resultado
    }
}
