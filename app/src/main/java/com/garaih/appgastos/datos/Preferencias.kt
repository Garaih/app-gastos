package com.garaih.appgastos.datos

import android.content.Context

/** Ajustes sencillos de la app (SharedPreferences, solo en el móvil). */
class Preferencias(context: Context) {
    private val prefs = context.applicationContext.getSharedPreferences("ajustes", Context.MODE_PRIVATE)

    var diaInicioPeriodo: Int
        get() = prefs.getInt(CLAVE_DIA, 25)
        set(valor) = prefs.edit().putInt(CLAVE_DIA, valor.coerceIn(1, 28)).apply()

    /** Leer también las notificaciones de compra de la app de Santander. */
    var leerSantander: Boolean
        get() = prefs.getBoolean(CLAVE_SANTANDER, true)
        set(valor) = prefs.edit().putBoolean(CLAVE_SANTANDER, valor).apply()

    /** Leer avisos de Gmail de los remitentes elegidos (recibos por correo). */
    var leerCorreo: Boolean
        get() = prefs.getBoolean(CLAVE_CORREO, true)
        set(valor) = prefs.edit().putBoolean(CLAVE_CORREO, valor).apply()

    /** Remitentes de correo aceptados, separados por comas. */
    var remitentesCorreo: String
        get() = prefs.getString(CLAVE_REMITENTES, null) ?: com.garaih.appgastos.captura.Correo.REMITENTES_POR_DEFECTO
        set(valor) = prefs.edit().putString(CLAVE_REMITENTES, valor).apply()

    /** Momento en que el sistema conectó por última vez el lector de notificaciones. */
    val lectorConectado: Long get() = prefs.getLong(CLAVE_CONECTADO, 0L)
    fun marcarLectorConectado() = prefs.edit().putLong(CLAVE_CONECTADO, System.currentTimeMillis()).apply()

    /** Último aviso aceptado (Wallet, Santander o correo). */
    val ultimoAviso: Long get() = prefs.getLong(CLAVE_ULTIMO_AVISO, 0L)
    fun marcarAvisoRecibido() = prefs.edit().putLong(CLAVE_ULTIMO_AVISO, System.currentTimeMillis()).apply()

    /** Saldo con el que empieza la cuenta global (céntimos). */
    var saldoInicial: Long
        get() = prefs.getLong(CLAVE_SALDO_INICIAL, 0L)
        set(valor) = prefs.edit().putLong(CLAVE_SALDO_INICIAL, valor).apply()

    /** Periodo (AAAAMM, mes en que termina) desde el que se acumula; 0 = automático. */
    var inicioSaldo: Int
        get() = prefs.getInt(CLAVE_INICIO_SALDO, 0)
        set(valor) = prefs.edit().putInt(CLAVE_INICIO_SALDO, valor).apply()

    /** Gastos que no están en el banco pero son correctos (efectivo, otra tarjeta): no se vuelven a señalar. */
    var gastosCotejoCorrectos: Set<Long>
        get() = prefs.getStringSet(CLAVE_COTEJO_OK, emptySet())!!.mapNotNull { it.toLongOrNull() }.toSet()
        set(valor) = prefs.edit().putStringSet(CLAVE_COTEJO_OK, valor.map { it.toString() }.toSet()).apply()

    /** Plan de economía doméstica: porcentajes de necesidades, caprichos y ahorro. */
    var reparto: Reparto
        get() = Reparto.con(prefs.getInt(CLAVE_PLAN_NEC, 50), prefs.getInt(CLAVE_PLAN_CAP, 30))
        set(valor) = prefs.edit().putInt(CLAVE_PLAN_NEC, valor.necesidades).putInt(CLAVE_PLAN_CAP, valor.caprichos).apply()

    /** Sueldo sobre el que se calcula el plan (céntimos); 0 = ingresos reales del periodo. */
    var ingresoReferencia: Long
        get() = prefs.getLong(CLAVE_PLAN_REF, 0L)
        set(valor) = prefs.edit().putLong(CLAVE_PLAN_REF, valor.coerceAtLeast(0L)).apply()

    /** Avisar con un resumen al cerrar cada periodo. */
    var avisoCierre: Boolean
        get() = prefs.getBoolean(CLAVE_AVISO_CIERRE, true)
        set(valor) = prefs.edit().putBoolean(CLAVE_AVISO_CIERRE, valor).apply()

    /** Último periodo cerrado (AAAAMM) del que ya se avisó. */
    var ultimoCierreAvisado: Int
        get() = prefs.getInt(CLAVE_ULTIMO_CIERRE, 0)
        set(valor) = prefs.edit().putInt(CLAVE_ULTIMO_CIERRE, valor).apply()

    private companion object {
        const val CLAVE_COTEJO_OK = "cotejo_gastos_correctos"
        const val CLAVE_PLAN_NEC = "plan_necesidades"
        const val CLAVE_PLAN_CAP = "plan_caprichos"
        const val CLAVE_PLAN_REF = "plan_ingreso_referencia"
        const val CLAVE_AVISO_CIERRE = "aviso_cierre"
        const val CLAVE_ULTIMO_CIERRE = "ultimo_cierre_avisado"
        const val CLAVE_SALDO_INICIAL = "saldo_inicial"
        const val CLAVE_INICIO_SALDO = "inicio_saldo"
        const val CLAVE_CONECTADO = "lector_conectado"
        const val CLAVE_ULTIMO_AVISO = "ultimo_aviso"
        const val CLAVE_CORREO = "leer_correo"
        const val CLAVE_REMITENTES = "remitentes_correo"
        const val CLAVE_DIA = "dia_inicio_periodo"
        const val CLAVE_SANTANDER = "leer_santander"
    }
}
