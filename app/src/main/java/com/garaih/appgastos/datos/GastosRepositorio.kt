package com.garaih.appgastos.datos

import android.content.Context
import com.garaih.appgastos.captura.NotificacionCruda
import kotlinx.coroutines.flow.Flow

class GastosRepositorio(
    private val dao: GastoDao,
    private val reglas: ReglaCategoriaDao,
    private val categoriasDao: CategoriaDao,
    private val finanzas: FinanzasDao,
    private val recurrentesDao: RecurrenteDao,
    private val movimientosDao: MovimientoDao,
) {
    // ---------- Cotejo con el fichero del banco ----------

    val movimientosBanco: Flow<List<MovimientoGuardado>> = movimientosDao.observarTodos()

    /** Guarda los movimientos leídos. Devuelve (nuevos, ya importados antes). */
    suspend fun importarMovimientos(lista: List<com.garaih.appgastos.cotejo.MovimientoBanco>): Pair<Int, Int> {
        val ahora = System.currentTimeMillis()
        val claves = com.garaih.appgastos.cotejo.Conciliacion.claves(lista)
        val filas = lista.zip(claves).mapNotNull { (m, clave) ->
            val fecha = m.fecha ?: return@mapNotNull null
            MovimientoGuardado(
                clave = clave,
                dia = fecha.toEpochDay(),
                importeCentimos = m.importeCentimos,
                esIngreso = m.esIngreso,
                concepto = m.concepto,
                saldoCentimos = m.saldoCentimos,
                estado = if (m.esIngreso) MovimientoGuardado.INGRESO else MovimientoGuardado.PENDIENTE,
                importado = ahora,
            )
        }
        val nuevos = movimientosDao.insertar(filas).count { it != -1L }
        return nuevos to (filas.size - nuevos)
    }

    suspend fun unirMovimientos(pares: List<Pair<MovimientoGuardado, Gasto>>) =
        movimientosDao.actualizar(pares.map { (m, g) -> m.copy(estado = MovimientoGuardado.COINCIDE, gastoId = g.id) })

    /** Crea el gasto que falta a partir del movimiento del banco y los une. */
    suspend fun anadirDesdeBanco(m: MovimientoGuardado) {
        val comercio = com.garaih.appgastos.cotejo.Importador.limpiarConcepto(m.concepto)
        val sug = sugerencia(comercio)
        val fecha = java.time.LocalDate.ofEpochDay(m.dia).atTime(12, 0)
            .atZone(java.time.ZoneId.systemDefault()).toInstant().toEpochMilli()
        val id = dao.insertar(
            Gasto(
                fecha = fecha,
                importeCentimos = m.importeCentimos,
                comercio = comercio,
                origen = Gasto.ORIGEN_BANCO,
                claveOrigen = "banco:" + m.clave,
                categoria = sug?.categoria,
                subcategoria = sug?.subcategoria,
            )
        )
        if (id != -1L) movimientosDao.actualizar(m.copy(estado = MovimientoGuardado.ANADIDO, gastoId = id))
    }

    /** El importe bueno es el del banco: se corrige el gasto y se unen. */
    suspend fun corregirConBanco(m: MovimientoGuardado, g: Gasto) {
        dao.actualizar(g.copy(importeCentimos = m.importeCentimos, interpretado = true, textoCrudo = null))
        movimientosDao.actualizar(m.copy(estado = MovimientoGuardado.CORREGIDO, gastoId = g.id))
    }

    /** Une el movimiento con un gasto ya existente aunque el importe no coincida (se deja el de la app). */
    suspend fun unirSinCorregir(m: MovimientoGuardado, g: Gasto) =
        movimientosDao.actualizar(m.copy(estado = MovimientoGuardado.COINCIDE, gastoId = g.id))

    suspend fun ignorarMovimiento(m: MovimientoGuardado) =
        movimientosDao.actualizar(m.copy(estado = MovimientoGuardado.IGNORADO, gastoId = null))

    suspend fun borrarCotejo() = movimientosDao.borrarTodos()

    val recurrentes: Flow<List<Recurrente>> = recurrentesDao.observarTodos()

    /** Apunta los cargos de gastos recurrentes que tocan hasta hoy. Se llama al abrir la app. */
    suspend fun generarRecurrentes(hoy: java.time.LocalDate = java.time.LocalDate.now()) {
        recurrentesDao.activos().forEach { r -> generar(r, hoy) }
    }

    private suspend fun generar(r: Recurrente, hoy: java.time.LocalDate) {
        var actual = r
        Recurrencia.pendientes(r, hoy).forEach { c ->
            val fecha = c.fecha.atTime(9, 0).atZone(java.time.ZoneId.systemDefault()).toInstant().toEpochMilli()
            val cargo = Gasto(
                fecha = fecha,
                importeCentimos = r.importeCentimos,
                comercio = r.comercio,
                origen = Gasto.ORIGEN_RECURRENTE,
                claveOrigen = "rec:${r.id}:${Recurrencia.aClave(c.mes)}",
                categoria = r.categoria,
                subcategoria = r.subcategoria,
                recurrenteId = r.id,
                plazo = c.plazo,
            )
            // Si el aviso del cargo (Wallet, banco, correo) ya llegó, se vincula en vez de duplicarlo.
            val cercanos = dao.entre(fecha - Duplicados.MARGEN_RECURRENTE_MS, fecha + Duplicados.MARGEN_RECURRENTE_MS)
            val aviso = Duplicados.buscarAvisoParaRecurrente(cargo, cercanos)
            if (aviso != null) {
                dao.actualizar(
                    aviso.copy(
                        recurrenteId = r.id,
                        plazo = c.plazo,
                        comercio = r.comercio,
                        categoria = aviso.categoria ?: r.categoria,
                        subcategoria = aviso.subcategoria ?: r.subcategoria,
                    )
                )
            } else {
                dao.insertar(cargo)
            }
            actual = actual.copy(ultimoMes = Recurrencia.aClave(c.mes))
        }
        if (Recurrencia.terminado(actual)) actual = actual.copy(activo = false)
        if (actual != r) recurrentesDao.actualizar(actual)
    }

    /**
     * Guarda un gasto y lo convierte en recurrente (plazos = null, sin fin) desde su fecha.
     * El propio gasto es el plazo 1; los meses siguientes se apuntan solos.
     */
    suspend fun guardarComoRecurrente(gasto: Gasto, plazos: Int?, recordarCategoria: Boolean) {
        val fecha = java.time.Instant.ofEpochMilli(gasto.fecha).atZone(java.time.ZoneId.systemDefault()).toLocalDate()
        val mes = Recurrencia.aClave(java.time.YearMonth.from(fecha))
        val id = recurrentesDao.insertar(
            Recurrente(
                comercio = gasto.comercio,
                importeCentimos = gasto.importeCentimos ?: 0,
                categoria = gasto.categoria,
                subcategoria = gasto.subcategoria,
                dia = fecha.dayOfMonth.coerceAtMost(28),
                inicioMes = mes,
                plazos = plazos,
                ultimoMes = mes,
            )
        )
        guardar(gasto.copy(recurrenteId = id, plazo = 1), recordarCategoria)
        recurrentesDao.porId(id)?.let { generar(it, java.time.LocalDate.now()) }
    }

    /** Cambios en la recurrencia: afectan a los cargos que aún no se han apuntado. */
    suspend fun guardarRecurrente(r: Recurrente) {
        val ajustado = r.copy(activo = r.activo && !Recurrencia.terminado(r))
        recurrentesDao.actualizar(ajustado)
        if (ajustado.activo) generar(ajustado, java.time.LocalDate.now())
    }

    suspend fun recurrentesActivos(): List<Recurrente> = recurrentesDao.activos()
    suspend fun marcarAvisado(r: Recurrente, mes: Int) = recurrentesDao.actualizar(r.copy(avisadoMes = mes))

    /**
     * Marca como recurrente una suscripción detectada: se crea desde el mes de su último pago
     * (así no se apuntan meses pasados) y se vinculan los pagos que ya había.
     */
    suspend fun aceptarSugerencia(s: Suscripciones.Sugerencia) {
        val zona = java.time.ZoneId.systemDefault()
        val mes = Recurrencia.aClave(java.time.YearMonth.from(java.time.Instant.ofEpochMilli(s.ultimo.fecha).atZone(zona)))
        val id = recurrentesDao.insertar(
            Recurrente(
                comercio = s.comercio,
                importeCentimos = s.importeCentimos,
                categoria = s.ultimo.categoria,
                subcategoria = s.ultimo.subcategoria,
                dia = s.dia,
                inicioMes = mes,
                ultimoMes = mes,
            )
        )
        s.gastos.forEach { dao.actualizar(it.copy(recurrenteId = id)) }
    }

    suspend fun finalizarRecurrente(r: Recurrente) = recurrentesDao.actualizar(r.copy(activo = false, recordarDias = null))

    /** Borra la recurrencia; los gastos ya apuntados se conservan. */
    suspend fun borrarRecurrente(r: Recurrente) = recurrentesDao.borrar(r)

    val presupuestos: Flow<List<Presupuesto>> = finanzas.presupuestos()
    val objetivos: Flow<List<Objetivo>> = finanzas.objetivos()
    val inversiones: Flow<List<Inversion>> = finanzas.inversiones()
    val ingresos: Flow<List<Ingreso>> = finanzas.ingresos()
    val ingresosFijos: Flow<List<IngresoFijo>> = finanzas.ingresosFijos()

    /**
     * Fija el importe de un ingreso fijo desde ese periodo en adelante (hasta el siguiente cambio).
     * Si se renombra, el nuevo nombre se aplica a todo su historial.
     */
    suspend fun cambiarIngresoFijo(conceptoAnterior: String?, concepto: String, importeCentimos: Long, periodo: Periodo) {
        if (conceptoAnterior != null && conceptoAnterior != concepto) finanzas.renombrarIngresoFijo(conceptoAnterior, concepto)
        val k = IngresosFijos.clave(periodo)
        val existente = finanzas.ingresoFijo(concepto, k)
        if (existente != null) finanzas.actualizarIngresoFijo(existente.copy(importeCentimos = importeCentimos))
        else finanzas.insertarIngresoFijo(IngresoFijo(concepto = concepto, importeCentimos = importeCentimos, desdeMes = k))
    }

    suspend fun presupuestoDe(categoria: String): Long? = finanzas.presupuesto(categoria)?.limiteCentimos

    suspend fun guardarPresupuesto(categoria: String, limiteCentimos: Long?) {
        if (limiteCentimos == null || limiteCentimos <= 0) finanzas.borrarPresupuesto(categoria)
        else finanzas.guardarPresupuesto(Presupuesto(categoria, limiteCentimos))
    }

    suspend fun guardarObjetivo(o: Objetivo) { if (o.id == 0L) finanzas.insertarObjetivo(o) else finanzas.actualizarObjetivo(o) }
    suspend fun borrarObjetivo(o: Objetivo) = finanzas.borrarObjetivo(o)

    suspend fun guardarInversion(i: Inversion) { if (i.id == 0L) finanzas.insertarInversion(i) else finanzas.actualizarInversion(i) }
    suspend fun borrarInversion(i: Inversion) = finanzas.borrarInversion(i)

    suspend fun guardarIngreso(i: Ingreso) { if (i.id == 0L) finanzas.insertarIngreso(i) else finanzas.actualizarIngreso(i) }
    suspend fun borrarIngreso(i: Ingreso) = finanzas.borrarIngreso(i)


    val gastos: Flow<List<Gasto>> = dao.observarTodos()
    val categorias: Flow<List<Categoria>> = categoriasDao.observarTodas()

    /** Regla del usuario para ese comercio; si no hay, palabras clave de las categorías. */
    suspend fun sugerencia(comercio: String): Clasificador.Sugerencia? {
        reglas.buscar(Clasificador.normalizar(comercio))?.let {
            return Clasificador.Sugerencia(it.categoria, it.subcategoria)
        }
        return Clasificador.sugerir(comercio, categoriasDao.todas())
    }

    /** Convierte una notificación de la cartera en Gasto y lo guarda. Devuelve false si era duplicado. */
    suspend fun guardarDesdeNotificacion(
        n: NotificacionCruda,
        claveOrigen: String,
        origen: String = Gasto.ORIGEN_CARTERA,
    ): Boolean {
        val r = ParserCartera.interpretar(n.titulo, n.texto, n.textoGrande, n.subTexto)
        if (r.esIngreso) {
            // Dinero que entra (Bizum recibido, devolución...): suma, no resta.
            val importe = r.importeCentimos ?: return false
            return finanzas.insertarIngresoSiNuevo(
                Ingreso(
                    fecha = n.momento,
                    importeCentimos = importe,
                    concepto = r.comercio ?: n.titulo?.trim()?.takeIf { it.isNotEmpty() } ?: "Ingreso",
                    claveOrigen = claveOrigen,
                )
            ) != -1L
        }
        val comercio = r.comercio ?: Duplicados.SIN_COMERCIO
        val sug = if (r.comercio != null) sugerencia(comercio) else null
        val crudo = listOfNotNull(n.titulo, n.texto, n.textoGrande, n.subTexto).joinToString(" | ")
        val gasto = Gasto(
            fecha = n.momento,
            importeCentimos = r.importeCentimos,
            moneda = r.moneda,
            comercio = comercio,
            tarjeta = r.tarjeta,
            origen = origen,
            claveOrigen = claveOrigen,
            textoCrudo = when {
                r.interpretado -> null
                r.importeExtranjero != null ->
                    "Pago en otra moneda (${r.importeExtranjero}). Se completará con el importe en euros del aviso del banco; si no llega, ponlo a mano."
                else -> crudo
            },
            interpretado = r.interpretado,
            categoria = sug?.categoria,
            subcategoria = sug?.subcategoria,
        )
        // Si es el mismo pago que otro aviso ya guardado (Wallet, banco, correo o recibo recurrente),
        // se completa el existente en vez de duplicarlo.
        val cercanos = dao.entre(gasto.fecha - Duplicados.VENTANA_MAXIMA_MS, gasto.fecha + Duplicados.VENTANA_MAXIMA_MS)
        val existente = Duplicados.buscarDeNotificacion(gasto, cercanos) ?: Duplicados.buscarPorTarjeta(gasto, cercanos)
        if (existente != null) {
            var unido = Duplicados.unir(existente, gasto)
            if (unido.comercio != existente.comercio && existente.categoria == null) {
                sugerencia(unido.comercio)?.let { unido = unido.copy(categoria = it.categoria, subcategoria = it.subcategoria) }
            }
            if (unido != existente) dao.actualizar(unido)
            return false
        }
        return dao.insertar(gasto) != -1L
    }

    /** Gasto parecido ya guardado (mismo importe el mismo día), para avisar antes de un alta manual. */
    suspend fun posibleDuplicado(g: Gasto): Gasto? {
        val zona = java.time.ZoneId.systemDefault()
        val dia = java.time.Instant.ofEpochMilli(g.fecha).atZone(zona).toLocalDate()
        val desde = dia.atStartOfDay(zona).toInstant().toEpochMilli()
        val hasta = dia.plusDays(1).atStartOfDay(zona).toInstant().toEpochMilli() - 1
        return Duplicados.buscarParaManual(g, dao.entre(desde, hasta)) { _, _ -> true }
    }

    /** Alta o edición manual. Si recordar, la categoría se aplica a ese comercio en adelante. */
    suspend fun guardar(gasto: Gasto, recordarCategoria: Boolean) {
        val corregido = if (gasto.importeCentimos != null) gasto.copy(interpretado = true, textoCrudo = null) else gasto
        if (corregido.id == 0L) dao.insertar(corregido) else dao.actualizar(corregido)

        val cat = corregido.categoria
        if (recordarCategoria && cat != null) {
            val clave = Clasificador.normalizar(corregido.comercio)
            reglas.guardar(ReglaCategoria(clave, cat, corregido.subcategoria))
            // También a los gastos de ese comercio que aún no tienen categoría.
            dao.sinCategoria()
                .filter { Clasificador.normalizar(it.comercio) == clave }
                .forEach { dao.actualizar(it.copy(categoria = cat, subcategoria = corregido.subcategoria)) }
        }
    }

    suspend fun borrar(gasto: Gasto) = dao.borrar(gasto)

    suspend fun guardarCategoria(c: Categoria) {
        val conOrden = if (c.orden == 0) c.copy(orden = categoriasDao.ordenMaximo() + 1) else c
        categoriasDao.guardar(conOrden)
        // Aplica las palabras clave nuevas a los gastos que aún no tienen categoría.
        val todas = categoriasDao.todas()
        dao.sinCategoria().filter { it.interpretado }.forEach { g ->
            Clasificador.sugerir(g.comercio, todas)?.let {
                dao.actualizar(g.copy(categoria = it.categoria, subcategoria = it.subcategoria))
            }
        }
    }

    /** Borra la categoría; sus gastos quedan sin categoría. */
    suspend fun borrarCategoria(c: Categoria) {
        dao.quitarCategoria(c.clave)
        reglas.borrarDeCategoria(c.clave)
        categoriasDao.borrar(c)
        finanzas.borrarPresupuesto(c.clave)
    }

    suspend fun insertarEjemplo() {
        dao.insertar(
            Gasto(
                fecha = System.currentTimeMillis(),
                importeCentimos = 1234,
                comercio = "Comercio de prueba",
                tarjeta = "0000",
                origen = Gasto.ORIGEN_PRUEBA,
                categoria = "otros",
            )
        )
    }

    suspend fun borrarPruebas() = dao.borrarPorOrigen(Gasto.ORIGEN_PRUEBA)

    companion object {
        fun de(context: Context): GastosRepositorio {
            val db = BaseDatos.obtener(context)
            return GastosRepositorio(db.gastoDao(), db.reglaDao(), db.categoriaDao(), db.finanzasDao(), db.recurrenteDao(), db.movimientoDao())
        }
    }
}
