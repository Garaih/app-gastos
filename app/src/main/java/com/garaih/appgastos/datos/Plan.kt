package com.garaih.appgastos.datos

import java.time.LocalDate

/** A qué parte del plan cuenta cada categoría. */
object TipoGasto {
    const val NECESIDAD = "necesidad"
    const val CAPRICHO = "capricho"
    const val AHORRO = "ahorro"

    val TODOS = listOf(NECESIDAD, CAPRICHO, AHORRO)

    fun nombre(tipo: String): String = when (tipo) {
        CAPRICHO -> "Caprichos"
        AHORRO -> "Ahorro"
        else -> "Necesidades"
    }

    fun emoji(tipo: String): String = when (tipo) {
        CAPRICHO -> "🍕"
        AHORRO -> "🐷"
        else -> "🏠"
    }

    fun normalizar(tipo: String?): String = if (tipo in TODOS) tipo!! else NECESIDAD

    /** Tipo por defecto de las categorías iniciales. */
    val INICIALES: Map<String, String> = mapOf(
        "restaurantes" to CAPRICHO,
        "ocio" to CAPRICHO,
        "online" to CAPRICHO,
    )
}

/** Porcentajes del sueldo para necesidades, caprichos y ahorro (suman 100). */
data class Reparto(val necesidades: Int, val caprichos: Int, val ahorro: Int) {
    val nombre: String get() = "$necesidades/$caprichos/$ahorro"

    fun de(tipo: String): Int = when (tipo) {
        TipoGasto.CAPRICHO -> caprichos
        TipoGasto.AHORRO -> ahorro
        else -> necesidades
    }

    companion object {
        val CLASICO = Reparto(50, 30, 20)
        val PREDEFINIDOS = listOf(CLASICO, Reparto(60, 20, 20), Reparto(70, 20, 10))

        /** Ajusta los dos primeros y deja el ahorro como lo que falta hasta 100. */
        fun con(necesidades: Int, caprichos: Int): Reparto {
            val n = necesidades.coerceIn(0, 100)
            val c = caprichos.coerceIn(0, 100 - n)
            return Reparto(n, c, 100 - n - c)
        }
    }
}

/**
 * Seguimiento del plan de economía doméstica en un periodo.
 *
 * - Necesidades y caprichos: lo gastado en categorías de ese tipo. Los gastos sin categoría
 *   cuentan como necesidad (aparecen aparte para poder clasificarlos).
 * - Ahorro: lo que queda (ingresos − necesidades − caprichos). Los gastos de categorías de tipo
 *   ahorro (traspasos a una cuenta de ahorro, aportaciones a un fondo) no restan: son ahorro.
 */
object Plan {

    data class Estado(
        val ingresos: Long,
        val necesidades: Long,
        val caprichos: Long,
        /** Gastos apuntados en categorías de tipo ahorro (ya incluidos en [ahorro]). */
        val traspasosAhorro: Long,
        /** Parte de [necesidades] que no tiene categoría. */
        val sinCategoria: Long,
        val reparto: Reparto,
        /** Gastado por categoría (null = sin categoría). */
        val porCategoria: Map<String?, Long>,
    ) {
        val ahorro: Long get() = ingresos - necesidades - caprichos
        val gastado: Long get() = necesidades + caprichos

        fun real(tipo: String): Long = when (tipo) {
            TipoGasto.CAPRICHO -> caprichos
            TipoGasto.AHORRO -> ahorro
            else -> necesidades
        }

        fun ideal(tipo: String): Long = ingresos * reparto.de(tipo) / 100

        /** Porcentaje real sobre los ingresos (0 si no hay ingresos). */
        fun porcentaje(tipo: String): Int =
            if (ingresos > 0) Math.round(real(tipo) * 100.0 / ingresos).toInt() else 0

        /** En gastos: no pasarse del ideal. En ahorro: llegar al ideal. */
        fun cumple(tipo: String): Boolean =
            if (tipo == TipoGasto.AHORRO) ahorro >= ideal(tipo) else real(tipo) <= ideal(tipo)

        /** Lo que queda por gastar de ese tipo hasta el ideal (negativo si te has pasado). */
        fun margen(tipo: String): Long = ideal(tipo) - real(tipo)

        val cumpleTodo: Boolean get() = TipoGasto.TODOS.all { cumple(it) }
        val conDatos: Boolean get() = ingresos > 0 || gastado > 0
    }

    fun calcular(
        periodo: Periodo,
        gastos: List<Gasto>,
        categorias: List<Categoria>,
        ingresos: Long,
        reparto: Reparto,
        fecha: (Long) -> LocalDate,
    ): Estado {
        val tipos = categorias.associate { it.clave to TipoGasto.normalizar(it.tipo) }
        val del = gastos.filter { it.importeCentimos != null && periodo.contiene(fecha(it.fecha)) }
        val porCategoria = del.groupBy { g -> g.categoria?.takeIf { it in tipos } }
            .mapValues { (_, l) -> l.sumOf { it.importeCentimos!! } }
        var necesidades = 0L
        var caprichos = 0L
        var traspasos = 0L
        porCategoria.forEach { (clave, total) ->
            when (clave?.let { tipos[it] } ?: TipoGasto.NECESIDAD) {
                TipoGasto.CAPRICHO -> caprichos += total
                TipoGasto.AHORRO -> traspasos += total
                else -> necesidades += total
            }
        }
        return Estado(
            ingresos = ingresos,
            necesidades = necesidades,
            caprichos = caprichos,
            traspasosAhorro = traspasos,
            sinCategoria = porCategoria[null] ?: 0L,
            reparto = reparto,
            porCategoria = porCategoria,
        )
    }

    /** Ingresos sobre los que se calcula el plan: el sueldo de referencia si lo hay; si no, los reales. */
    fun ingresosPlan(reales: Long, referencia: Long): Long = if (referencia > 0) referencia else reales

    /** Aviso al cerrar un periodo: (título, texto), o null si no hay nada que contar. */
    fun avisoCierre(estado: Estado, nombrePeriodo: String, euros: (Long) -> String): Pair<String, String>? {
        if (!estado.conDatos) return null
        val titulo = "Periodo de $nombrePeriodo cerrado"
        if (estado.ingresos <= 0) {
            return titulo to "Gastaste ${euros(estado.gastado)}. Añade tus ingresos en Ahorro para compararlo con tu plan."
        }
        val r = estado.reparto
        val marca = { t: String -> if (estado.cumple(t)) "✅" else "⚠️" }
        val ahorro = if (estado.ahorro >= 0) "Ahorraste ${euros(estado.ahorro)}" else "Gastaste ${euros(-estado.ahorro)} más de lo que entró"
        val texto = "$ahorro: ${estado.porcentaje(TipoGasto.AHORRO)} % (plan ${r.ahorro} %) ${marca(TipoGasto.AHORRO)}. " +
            "Necesidades ${estado.porcentaje(TipoGasto.NECESIDAD)} % (plan ${r.necesidades} %) ${marca(TipoGasto.NECESIDAD)}. " +
            "Caprichos ${estado.porcentaje(TipoGasto.CAPRICHO)} % (plan ${r.caprichos} %) ${marca(TipoGasto.CAPRICHO)}."
        return titulo to texto
    }
}
