package com.garaih.appgastos.cotejo

import java.io.ByteArrayInputStream
import java.text.Normalizer
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.zip.ZipInputStream
import javax.xml.parsers.DocumentBuilderFactory
import org.w3c.dom.Element

/**
 * Lee el fichero de movimientos que descarga el banco (Excel .xlsx, el "Excel" antiguo que en
 * realidad es una tabla HTML, o CSV) y lo convierte en movimientos. No depende de Android para
 * poder probarlo; la lectura del fichero (Uri) se hace en la pantalla.
 *
 * Busca la fila de cabecera (Fecha, Concepto, Importe, Saldo...) y lee las filas de debajo.
 */
object Importador {

    class ErrorImportacion(mensaje: String) : Exception(mensaje)

    data class Lectura(val movimientos: List<MovimientoBanco>, val columnas: String)

    fun leer(bytes: ByteArray): Lectura {
        val tabla = when {
            bytes.size >= 4 && bytes[0] == 'P'.code.toByte() && bytes[1] == 'K'.code.toByte() -> tablaXlsx(bytes)
            bytes.size >= 4 && (bytes[0].toInt() and 0xFF) == 0xD0 && (bytes[1].toInt() and 0xFF) == 0xCF ->
                throw ErrorImportacion(
                    "Este Excel es del formato antiguo (.xls) y no lo puedo leer. Descárgalo en otro formato " +
                        "o ábrelo y guárdalo como .xlsx o CSV."
                )
            else -> {
                val texto = decodificar(bytes)
                if (texto.contains("<tr", ignoreCase = true)) tablaHtml(texto) else tablaCsv(texto)
            }
        }
        return interpretar(tabla)
    }

    // ---------- De tabla a movimientos ----------

    private data class Columnas(
        val fecha: Int,
        val concepto: Int?,
        val importe: Int?,
        val cargo: Int?,
        val abono: Int?,
        val saldo: Int?,
    )

    fun interpretar(tabla: List<List<String>>): Lectura {
        val (fila, cols) = buscarCabecera(tabla) ?: throw ErrorImportacion(
            "No encuentro las columnas de fecha e importe. Primera fila del fichero: " +
                (tabla.firstOrNull { f -> f.any { it.isNotBlank() } }?.filter { it.isNotBlank() }?.joinToString(" | ")?.take(120) ?: "vacía")
        )
        val movimientos = tabla.drop(fila + 1).mapNotNull { f ->
            val fecha = fecha(f.getOrNull(cols.fecha)) ?: return@mapNotNull null
            val importe = when {
                cols.importe != null -> centimos(f.getOrNull(cols.importe))
                else -> {
                    val abono = centimos(f.getOrNull(cols.abono ?: -1))?.let { kotlin.math.abs(it) } ?: 0L
                    val cargo = centimos(f.getOrNull(cols.cargo ?: -1))?.let { kotlin.math.abs(it) } ?: 0L
                    if (abono == 0L && cargo == 0L) null else abono - cargo
                }
            } ?: return@mapNotNull null
            if (importe == 0L) return@mapNotNull null
            val concepto = cols.concepto?.let { f.getOrNull(it) }?.trim()?.replace(Regex("\\s+"), " ").orEmpty()
            MovimientoBanco(
                fecha = fecha,
                concepto = concepto.ifEmpty { "Movimiento del banco" },
                importeCentimos = kotlin.math.abs(importe),
                esIngreso = importe > 0,
                saldoCentimos = cols.saldo?.let { centimos(f.getOrNull(it)) },
            )
        }
        if (movimientos.isEmpty()) throw ErrorImportacion("He encontrado la cabecera pero ningún movimiento debajo.")
        val nombres = tabla[fila]
        val usadas = listOfNotNull(cols.fecha, cols.concepto, cols.importe, cols.cargo, cols.abono, cols.saldo)
        return Lectura(movimientos, usadas.joinToString(" · ") { nombres[it].trim() })
    }

    private fun buscarCabecera(tabla: List<List<String>>): Pair<Int, Columnas>? {
        tabla.take(40).forEachIndexed { i, fila ->
            val n = fila.map { normalizar(it) }
            var fechaCol = -1
            /** Primera columna que contenga la primera clave; si no hay, la segunda... (sin repetir la de fecha). */
            fun col(vararg claves: String): Int? = claves.firstNotNullOfOrNull { k ->
                n.indices.firstOrNull { j -> j != fechaCol && n[j].contains(k) }
            }
            val fecha = n.indexOfFirst { it.startsWith("fecha") && it.contains("operacion") }.takeIf { it >= 0 }
                ?: n.indexOfFirst { it.startsWith("fecha") && !it.contains("valor") }.takeIf { it >= 0 }
                ?: n.indexOfFirst { it.contains("fecha") }.takeIf { it >= 0 } ?: return@forEachIndexed
            fechaCol = fecha
            val importe = col("importe", "cantidad")
            val cargo = col("cargo", "debe", "gasto")
            val abono = col("abono", "haber", "ingreso")
            if (importe == null && (cargo == null || abono == null)) return@forEachIndexed
            val concepto = col("concepto", "descripcion", "detalle", "movimiento", "operacion")
            return i to Columnas(fecha, concepto, importe, cargo.takeIf { importe == null }, abono.takeIf { importe == null }, col("saldo"))
        }
        return null
    }

    fun normalizar(s: String): String =
        Normalizer.normalize(s.lowercase(), Normalizer.Form.NFD).replace(Regex("\\p{M}"), "").trim()

    private val FORMATOS_FECHA = listOf("d/M/yyyy", "d-M-yyyy", "d.M.yyyy", "yyyy-M-d", "d/M/yy", "d-M-yy").map { DateTimeFormatter.ofPattern(it) }

    fun fecha(texto: String?): LocalDate? {
        val t = texto?.trim()?.substringBefore(' ')?.substringBefore('T').orEmpty()
        if (t.isEmpty()) return null
        // Fecha guardada como número de Excel (días desde 1899-12-30).
        t.toDoubleOrNull()?.let { n -> return if (n in 20_000.0..80_000.0) LocalDate.of(1899, 12, 30).plusDays(n.toLong()) else null }
        for (f in FORMATOS_FECHA) {
            try {
                val d = LocalDate.parse(t, f)
                return if (d.year < 100) d.plusYears(2000) else d
            } catch (_: Exception) {
            }
        }
        return null
    }

    /** "-1.234,56 EUR", "-1234.56", "12,3", "12.339999999" (Excel) → céntimos con signo. */
    fun centimos(texto: String?): Long? {
        val crudo = texto?.trim()?.replace('\u2212', '-') ?: return null
        val negativo = crudo.contains('-') || (crudo.startsWith("(") && crudo.endsWith(")"))
        val t = crudo.filter { it.isDigit() || it == ',' || it == '.' }
        if (t.none { it.isDigit() }) return null
        val sep = maxOf(t.lastIndexOf(','), t.lastIndexOf('.'))
        val tras = if (sep >= 0) t.length - sep - 1 else 0
        val soloUnPunto = t.count { it == '.' } == 1 && ',' !in t
        val valor = when {
            sep >= 0 && tras in 1..2 ->
                (t.substring(0, sep).filter(Char::isDigit).ifEmpty { "0" }.toLongOrNull() ?: return null) * 100 +
                    t.substring(sep + 1).padEnd(2, '0').toLong()
            soloUnPunto && tras > 3 -> Math.round((t.toDoubleOrNull() ?: return null) * 100)
            else -> (t.filter(Char::isDigit).toLongOrNull() ?: return null) * 100
        }
        return if (negativo) -valor else valor
    }

    // ---------- Formatos de fichero ----------

    private fun decodificar(bytes: ByteArray): String {
        val utf8 = String(bytes, Charsets.UTF_8)
        return if (utf8.contains('�')) String(bytes, Charsets.ISO_8859_1) else utf8.removePrefix("﻿")
    }

    fun tablaCsv(texto: String): List<List<String>> {
        val lineas = texto.lines().filter { it.isNotBlank() }
        val muestra = lineas.take(20).joinToString("\n")
        val sep = listOf(';', '\t', ',').maxBy { c -> muestra.count { it == c } }
        return lineas.map { linea ->
            val celdas = mutableListOf<String>()
            val actual = StringBuilder()
            var comillas = false
            var i = 0
            while (i < linea.length) {
                val c = linea[i]
                when {
                    c == '"' && comillas && i + 1 < linea.length && linea[i + 1] == '"' -> { actual.append('"'); i++ }
                    c == '"' -> comillas = !comillas
                    c == sep && !comillas -> { celdas += actual.toString(); actual.clear() }
                    else -> actual.append(c)
                }
                i++
            }
            celdas += actual.toString()
            celdas
        }
    }

    fun tablaHtml(html: String): List<List<String>> =
        Regex("<tr[^>]*>(.*?)</tr>", setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL)).findAll(html).map { fila ->
            Regex("<t[dh][^>]*>(.*?)</t[dh]>", setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL))
                .findAll(fila.groupValues[1]).map { textoHtml(it.groupValues[1]) }.toList()
        }.toList()

    private fun textoHtml(s: String): String =
        s.replace(Regex("<[^>]+>"), " ")
            .replace("&nbsp;", " ").replace("&amp;", "&").replace("&lt;", "<").replace("&gt;", ">")
            .replace("&quot;", "\"").replace("&#39;", "'")
            .replace(Regex("&#(\\d+);")) { it.groupValues[1].toIntOrNull()?.toChar()?.toString() ?: "" }
            .replace(Regex("\\s+"), " ").trim()

    fun tablaXlsx(bytes: ByteArray): List<List<String>> {
        val entradas = mutableMapOf<String, ByteArray>()
        ZipInputStream(ByteArrayInputStream(bytes)).use { zip ->
            while (true) {
                val e = zip.nextEntry ?: break
                if (e.name == "xl/sharedStrings.xml" || (e.name.startsWith("xl/worksheets/sheet") && e.name.endsWith(".xml"))) {
                    entradas[e.name] = zip.readBytes()
                }
            }
        }
        val compartidas = entradas["xl/sharedStrings.xml"]?.let { xml ->
            val doc = documento(xml)
            val si = doc.getElementsByTagName("si")
            (0 until si.length).map { i ->
                val ts = (si.item(i) as Element).getElementsByTagName("t")
                (0 until ts.length).joinToString("") { ts.item(it).textContent }
            }
        } ?: emptyList()
        val hoja = entradas.keys.filter { it.startsWith("xl/worksheets/") }
            .minByOrNull { it.filter(Char::isDigit).toIntOrNull() ?: 999 }
            ?: throw ErrorImportacion("El Excel no tiene hojas.")
        val doc = documento(entradas.getValue(hoja))
        val filas = doc.getElementsByTagName("row")
        return (0 until filas.length).map { i ->
            val celdas = (filas.item(i) as Element).getElementsByTagName("c")
            val fila = mutableListOf<String>()
            for (j in 0 until celdas.length) {
                val c = celdas.item(j) as Element
                val col = columna(c.getAttribute("r")) ?: fila.size
                while (fila.size < col) fila += ""
                val v = c.getElementsByTagName("v").item(0)?.textContent
                val valor = when (c.getAttribute("t")) {
                    "s" -> v?.toIntOrNull()?.let { compartidas.getOrNull(it) }.orEmpty()
                    "inlineStr" -> c.getElementsByTagName("t").let { ts -> (0 until ts.length).joinToString("") { ts.item(it).textContent } }
                    else -> v.orEmpty()
                }
                if (fila.size == col) fila += valor else fila[col] = valor
            }
            fila
        }
    }

    /** "C12" → 2 (A = 0). */
    private fun columna(ref: String): Int? {
        val letras = ref.takeWhile { it.isLetter() }.uppercase()
        if (letras.isEmpty()) return null
        return letras.fold(0) { acc, ch -> acc * 26 + (ch - 'A' + 1) } - 1
    }

    private fun documento(xml: ByteArray) = DocumentBuilderFactory.newInstance().apply {
        isNamespaceAware = false
        try { setFeature("http://apache.org/xml/features/disallow-doctype-decl", true) } catch (_: Exception) {}
    }.newDocumentBuilder().parse(ByteArrayInputStream(xml))

    /** Quita los prefijos del banco para dejar el nombre del comercio: "Pago Movil En Bar X, Lugo" → "Bar X". */
    fun limpiarConcepto(concepto: String): String {
        var c = concepto.trim()
        val prefijos = listOf(
            "pago movil en", "pago móvil en", "compra en", "compra internet en", "pago en", "compra tarj.", "compra tarjeta",
            "recibo", "transferencia a favor de", "transferencia inmediata a favor de", "transferencia a", "bizum a favor de",
        )
        for (p in prefijos) {
            if (normalizar(c).startsWith(normalizar(p))) {
                c = c.substring(p.length).trimStart(' ', ':', '.', '-')
                break
            }
        }
        // "Compra Tarj. 5489xxxx1234 Comercio" → quita el número de tarjeta.
        c = c.replace(Regex("^[0-9xX*]{8,}\\s*"), "")
        // ", Lugo, Tarj. :*1234" y similares al final
        c = c.replace(Regex(",?\\s*tarj(eta)?\\.?\\s*:?\\s*[*x0-9]+\\s*$", RegexOption.IGNORE_CASE), "")
        c = c.substringBefore(", ").trim()
        return c.ifEmpty { concepto.trim() }
    }
}
