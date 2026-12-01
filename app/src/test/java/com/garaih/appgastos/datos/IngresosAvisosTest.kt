package com.garaih.appgastos.datos

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Formatos de los avisos de Santander con nombres, conceptos e importes inventados. */
class IngresosAvisosTest {

    @Test fun bizumRecibidoEsIngreso() {
        val r = ParserCartera.interpretar(
            "🎈¡BIZUM recibido!",
            "Ana P.G. te ha enviado un BIZUM de 25.00 EUR por cena. Pulsa para +info",
            null, null,
        )
        assertTrue(r.esIngreso)
        assertEquals(2500L, r.importeCentimos)
        assertEquals("Bizum de Ana P.G. · cena", r.comercio)
    }

    @Test fun bizumEnviadoEsGasto() {
        val r = ParserCartera.interpretar(
            "¡BIZUM enviado!",
            "Has enviado un BIZUM de 12.00 EUR a Luis R. por entradas. Pulsa para +info",
            null, null,
        )
        assertFalse(r.esIngreso)
        assertEquals(1200L, r.importeCentimos)
        assertEquals("Bizum a Luis R. · entradas", r.comercio)
    }

    @Test fun devolucionEsIngresoAunqueMencioneLaCompra() {
        assertTrue(ParserCartera.esIngreso("Devolución en tu tarjeta", "Te han devuelto 9.99 EUR de tu compra en Tienda Ficticia"))
    }

    @Test fun reciboDePagoNoEsIngreso() {
        assertFalse(ParserCartera.esIngreso("Servicio Ficticio", "Hemos recibido tu pago de 9,99 €"))
        assertFalse(ParserCartera.esIngreso("✅ ¡Has hecho un pago con tarjeta!", "Has pagado 8.50 EUR en BAR con tu tarjeta **1111."))
    }
}
