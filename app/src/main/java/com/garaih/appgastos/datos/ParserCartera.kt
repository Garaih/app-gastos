package com.garaih.appgastos.datos

/**
 * Interpreta el texto de una notificación de pago de la cartera.
 * Flexible a propósito: el formato exacto se confirmará con un pago real.
 */
object ParserCartera {

    /**
     * importeCentimos solo se rellena si el importe está en euros. Si el pago es en otra moneda
     * (p. ej. "12,10 US$"), va en importeExtranjero y el importe en euros lo completa el aviso del banco.
     */
    data class Resultado(
        val importeCentimos: Long?,
        val moneda: String,
        val comercio: String?,
        val tarjeta: String?,
        val importeExtranjero: String? = null,
        /** El aviso es dinero que entra (Bizum recibido, devolución, abono...), no un gasto. */
        val esIngreso: Boolean = false,
    ) {
        val interpretado: Boolean get() = importeCentimos != null
    }

    // Número con separadores de miles y decimales en formato español o inglés.
    private const val NUMERO = """\d{1,3}(?:[.\s ]\d{3})+(?:[.,]\d{1,2})?|\d+(?:[.,]\d{1,2})?"""
    private const val MONEDA = """€|EUR|US\$|USD|\$|£|GBP"""
    private val IMPORTE_SUFIJO = Regex("""($NUMERO)\s?($MONEDA)""", RegexOption.IGNORE_CASE)
    private val IMPORTE_PREFIJO = Regex("""($MONEDA)\s?($NUMERO)""", RegexOption.IGNORE_CASE)

    private fun codigoMoneda(simbolo: String): String = when (simbolo.uppercase()) {
        "€", "EUR" -> "EUR"
        "£", "GBP" -> "GBP"
        else -> "USD"
    }
    private val TARJETA = Regex(
        """(?:[•*·]{2,}\s?|terminada en\s|acabada en\s|ending in\s|final\s)(\d{4})\b""",
        RegexOption.IGNORE_CASE
    )

    fun interpretar(titulo: String?, texto: String?, textoGrande: String?, subTexto: String?): Resultado {
        val cuerpo = listOfNotNull(texto, textoGrande, subTexto).joinToString("\n")
        val todo = listOfNotNull(titulo, cuerpo).joinToString("\n")

        val importe = buscarImporte(cuerpo) ?: buscarImporte(titulo.orEmpty())
        val enEuros = importe?.second == "EUR"
        val tarjeta = TARJETA.find(todo)?.groupValues?.get(1)

        // El comercio suele ir en el título; si el título es el importe o un texto genérico del
        // banco ("Compra con tarjeta", "Santander"...), se busca "... en COMERCIO ..." en el texto.
        val tituloLimpio = titulo?.trim()?.takeIf { it.isNotEmpty() }
        val tituloGenerico = tituloLimpio != null && GENERICO.containsMatchIn(tituloLimpio)
        val comercio = when {
            tituloLimpio != null && !tituloGenerico && buscarImporte(tituloLimpio) == null -> tituloLimpio
            else -> comercioEnTexto(cuerpo) ?: texto?.lineSequence()?.map { it.trim() }
                ?.firstOrNull { it.isNotEmpty() && buscarImporte(it) == null && !GENERICO.containsMatchIn(it) }
        }

        // Bizum: el comercio es la persona (y el concepto, si lo hay).
        val bizum = conceptoBizum(cuerpo)
        val esIngreso = esIngreso(titulo.orEmpty(), cuerpo)

        return Resultado(
            importeCentimos = if (enEuros) importe?.first else null,
            moneda = importe?.second ?: "EUR",
            comercio = bizum ?: comercio,
            esIngreso = esIngreso,
            tarjeta = tarjeta,
            importeExtranjero = if (importe != null && !enEuros) "%d,%02d %s".format(importe.first / 100, importe.first % 100, importe.second) else null,
        )
    }

    private val GENERICO = Regex(
        """(?i)\b(santander|compra|pago|tarjeta|cargo|operaci[oó]n|movimiento|wallet|aviso|alerta|bizum|recibido|enviado|transferencia)\b"""
    )

    /** Señales claras de dinero que entra (ganan aunque el texto mencione la compra original). */
    private val INGRESO_SEGURO = Regex(
        """(?i)(\bte ha(?:n)? enviado un bizum\b|\bbizum recibido\b|\bdevoluci[oó]n\b|\breembolso\b|\bte han devuelto\b|\bte han ingresado\b|\btransferencia recibida\b)"""
    )
    private val INGRESO = Regex("""(?i)(\bhas recibido (?:un|una) (?:bizum|transferencia|ingreso|abono)\b|\babono en tu cuenta\b|\bingreso recibido\b)""")
    private val GASTO = Regex("""(?i)(\bhas pagado\b|\bhas enviado\b|\bhas hecho un pago\b|\bcompra\b|\bretenci[oó]n\b|\bcargo\b)""")
    // Primero con "por <motivo>" (el nombre llega hasta " por "); si no, sin motivo.
    private val FIN = """(?:\.\s|\.?$|\s+pulsa)"""
    private val BIZUM_RECIBIDO = Regex("""(?i)^\s*(.+?)\s+te ha enviado un bizum de \S+(?:\s+(?:EUR|€))?(?:\s+por\s+(.+?))?$FIN""")
    private val BIZUM_ENVIADO_POR = Regex("""(?i)has enviado un bizum de \S+(?:\s+(?:EUR|€))?\s+a\s+(.+?)\s+por\s+(.+?)$FIN""")
    private val BIZUM_ENVIADO = Regex("""(?i)has enviado un bizum de \S+(?:\s+(?:EUR|€))?\s+a\s+(.+?)$FIN""")

    /** true si el aviso es dinero que entra. Un aviso que dice "has pagado/enviado" nunca lo es. */
    fun esIngreso(titulo: String, cuerpo: String): Boolean {
        val todo = "$titulo\n$cuerpo"
        if (INGRESO_SEGURO.containsMatchIn(todo)) return true
        return INGRESO.containsMatchIn(todo) && !GASTO.containsMatchIn(todo)
    }

    /** "Ana P. te ha enviado un BIZUM de 50.00 EUR por cena." -> "Bizum de Ana P. · cena". */
    internal fun conceptoBizum(cuerpo: String): String? {
        val linea = cuerpo.replace("\n", " ")
        BIZUM_RECIBIDO.find(linea)?.let { m ->
            return "Bizum de ${m.groupValues[1].trim()}" + m.groupValues[2].trim().takeIf { it.isNotEmpty() }?.let { " · $it" }.orEmpty()
        }
        (BIZUM_ENVIADO_POR.find(linea) ?: BIZUM_ENVIADO.find(linea))?.let { m ->
            val motivo = m.groupValues.getOrNull(2)?.trim().orEmpty()
            return "Bizum a ${m.groupValues[1].trim()}" + motivo.takeIf { it.isNotEmpty() }?.let { " · $it" }.orEmpty()
        }
        return null
    }
    private val EN_COMERCIO = Regex("""(?i)\ben\s+(?!con\b)(\S.*?)(?=\s+(?:con|el|por|desde|a las|mediante)\b|[.,;(]|$)""")

    /** "Compra de 12,34 € en MERCADONA con tu tarjeta" -> "MERCADONA". */
    internal fun comercioEnTexto(texto: String): String? =
        EN_COMERCIO.findAll(texto).map { it.groupValues[1].trim() }
            .firstOrNull { c ->
                c.isNotEmpty() && !c.first().isDigit() && !c.first().isWhitespace() &&
                    !c.startsWith("tu ", true) && !c.startsWith("tarjeta", true) && !c.startsWith("con ", true)
            }

    /** Devuelve (céntimos, moneda) o null. */
    internal fun buscarImporte(texto: String): Pair<Long, String>? {
        val sufijo = IMPORTE_SUFIJO.find(texto)
        val prefijo = IMPORTE_PREFIJO.find(texto)
        val numero = when {
            sufijo != null && (prefijo == null || sufijo.range.first <= prefijo.range.first) ->
                sufijo.groupValues[1]
            prefijo != null -> prefijo.groupValues[2]
            else -> return null
        }
        val simbolo = when {
            sufijo != null && (prefijo == null || sufijo.range.first <= prefijo.range.first) -> sufijo.groupValues[2]
            else -> prefijo!!.groupValues[1]
        }
        return aCentimos(numero)?.let { it to codigoMoneda(simbolo) }
    }

    /** "1.234,56" -> 123456, "1,234.56" -> 123456, "12,3" -> 1230, "1.234" -> 123400. */
    internal fun aCentimos(bruto: String): Long? {
        val s = bruto.replace(" ", "").replace(" ", "")
        val ultimoSep = maxOf(s.lastIndexOf(','), s.lastIndexOf('.'))
        val (entero, decimales) = if (ultimoSep >= 0 && s.length - ultimoSep - 1 in 1..2) {
            s.substring(0, ultimoSep) to s.substring(ultimoSep + 1)
        } else {
            s to ""
        }
        val enteroLimpio = entero.replace(".", "").replace(",", "")
        if (enteroLimpio.isEmpty() || !enteroLimpio.all { it.isDigit() }) return null
        val dec = decimales.padEnd(2, '0')
        return enteroLimpio.toLong() * 100 + dec.toLong()
    }
}
