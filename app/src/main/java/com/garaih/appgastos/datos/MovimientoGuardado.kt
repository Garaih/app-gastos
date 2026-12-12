package com.garaih.appgastos.datos

import androidx.room.Dao
import androidx.room.Entity
import androidx.room.Index
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.Update
import kotlinx.coroutines.flow.Flow

/**
 * Movimiento importado del fichero del banco, con su estado de cotejo. Se guarda para no tener
 * que cotejar dos veces lo mismo: al importar otra vez, solo entran los movimientos nuevos.
 */
@Entity(tableName = "movimientos_banco", indices = [Index(value = ["clave"], unique = true)])
data class MovimientoGuardado(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    /** fecha|importe|concepto|saldo|n.º de repetición: igual al volver a importar el mismo fichero. */
    val clave: String,
    /** Día del movimiento (LocalDate.toEpochDay). */
    val dia: Long,
    /** Siempre positivo; el signo lo da [esIngreso]. */
    val importeCentimos: Long,
    val esIngreso: Boolean,
    val concepto: String,
    val saldoCentimos: Long? = null,
    val estado: String = PENDIENTE,
    /** Gasto de la app con el que se ha cotejado. */
    val gastoId: Long? = null,
    /** Momento de la importación (agrupa los movimientos de un mismo fichero). */
    val importado: Long,
) {
    companion object {
        const val PENDIENTE = "pendiente"
        const val COINCIDE = "coincide"
        const val ANADIDO = "anadido"
        const val CORREGIDO = "corregido"
        const val IGNORADO = "ignorado"
        const val INGRESO = "ingreso"

        /** Estados en los que el movimiento está unido a un gasto. */
        val CON_GASTO = setOf(COINCIDE, ANADIDO, CORREGIDO)
    }
}

@Dao
interface MovimientoDao {
    @Query("SELECT * FROM movimientos_banco ORDER BY dia DESC, id")
    fun observarTodos(): Flow<List<MovimientoGuardado>>

    /** -1 en los que ya estaban. */
    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertar(m: List<MovimientoGuardado>): List<Long>

    @Update suspend fun actualizar(m: MovimientoGuardado)
    @Update suspend fun actualizar(m: List<MovimientoGuardado>)

    @Query("DELETE FROM movimientos_banco")
    suspend fun borrarTodos()
}
