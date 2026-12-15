package com.crishunk.eduapuntes

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class RepasoTest {

    private fun t(caja: Int, proxima: String) = Tarjeta("k$caja$proxima", "C", "D", "Clase", caja, proxima)

    @Test fun aciertoSubeDeCajaYEspera() {
        val r = Leitner.responder(t(0, ""), sabia = true, hoy = "2026-12-14")
        assertEquals(1, r.caja); assertEquals("2026-12-15", r.proxima)
        val r2 = Leitner.responder(r, sabia = true, hoy = "2026-12-15")
        assertEquals(2, r2.caja); assertEquals("2026-12-18", r2.proxima)
    }

    @Test fun errorRegresaALaCajaUno() {
        val r = Leitner.responder(t(4, "2026-12-14"), sabia = false, hoy = "2026-12-14")
        assertEquals(1, r.caja); assertEquals("2026-12-14", r.proxima)
    }

    @Test fun noPasaDeLaCajaCinco() {
        assertEquals(5, Leitner.responder(t(5, "2026-12-14"), sabia = true, hoy = "2026-12-14").caja)
    }

    @Test fun soloTocanLasVencidasYLasNuevas() {
        assertTrue(Leitner.toca(t(0, ""), "2026-12-14"))
        assertTrue(Leitner.toca(t(2, "2026-12-10"), "2026-12-14"))
        assertFalse(Leitner.toca(t(2, "2026-12-20"), "2026-12-14"))
    }

    @Test fun primeroLasQueVanMal() {
        val lista = Repaso.deHoy(listOf(t(0, ""), t(3, "2000-01-01"), t(1, "2000-01-01")))
        assertEquals(listOf(1, 3, 0), lista.map { it.caja })
    }
}
