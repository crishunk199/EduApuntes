package com.crishunk.eduapuntes

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class TarjetasExamenTest {

    private val ahora = 1_800_000_000_000L

    @Test fun fsrsNuevaBienTocaEnDias() {
        val t = Fsrs.repasar(Tarjeta("1", "f", "r", "ia"), 3, ahora)
        assertEquals(1, t.repasos)
        assertTrue(t.toca > ahora + Fsrs.DIA)
    }

    @Test fun fsrsOtraVezTocaEnMinutos() {
        val t = Fsrs.repasar(Tarjeta("1", "f", "r", "ia"), 1, ahora)
        assertTrue(t.toca - ahora < Fsrs.DIA)
    }

    @Test fun fsrsFacilEsMasLejosQueDificil() {
        val base = Fsrs.repasar(Tarjeta("1", "f", "r", "ia"), 3, ahora)
        val luego = base.toca
        val dificil = Fsrs.repasar(base, 2, luego)
        val facil = Fsrs.repasar(base, 4, luego)
        assertTrue(facil.toca > dificil.toca)
        assertTrue(facil.estabilidad > base.estabilidad)
    }

    @Test fun fsrsOlvidarBajaLaEstabilidad() {
        val base = Fsrs.repasar(Fsrs.repasar(Tarjeta("1", "f", "r", "ia"), 3, ahora), 3, ahora + 5 * Fsrs.DIA)
        val olvido = Fsrs.repasar(base, 1, base.toca)
        assertTrue(olvido.estabilidad < base.estabilidad)
        assertEquals(1, olvido.olvidos)
    }

    @Test fun mazoNoDuplica() {
        val (l1, n1) = Mazo.agregar(emptyList(), listOf("Andamiaje" to "apoyo", "Andamiaje " to "otra"), "glosario")
        assertEquals(1, n1)
        val (_, n2) = Mazo.agregar(l1, listOf("ANDAMIAJE" to "x", "ZDP" to "y"), "glosario")
        assertEquals(1, n2)
    }

    @Test fun pendientesPrimeroLasVencidas() {
        val vencida = Tarjeta("v", "a", "b", "", repasos = 2, toca = ahora - 1)
        val futura = Tarjeta("f", "c", "d", "", repasos = 2, toca = ahora + Fsrs.DIA)
        val nueva = Tarjeta("n", "e", "f", "")
        assertEquals(listOf("v", "n"), Mazo.pendientes(listOf(nueva, futura, vencida), ahora).map { it.id })
    }

    @Test fun extraeJsonDeBloqueDeCodigo() {
        val r = "Claro, aquí está:\n```json\n{\"preguntas\":[]}\n```\nSuerte"
        assertEquals("{\"preguntas\":[]}", extraerJson(r).trim())
    }

    @Test fun parseaPreguntas() {
        val json = """{"preguntas":[
            {"tipo":"opcion","pregunta":"¿Quién propuso la ZDP?","opciones":["Piaget","Vygotsky","Ausubel","Bruner"],"correcta":1,"explicacion":"Vygotsky"},
            {"tipo":"abierta","pregunta":"Explica el andamiaje","respuesta":"Apoyo temporal","explicacion":""}]}"""
        val p = Examenes.parsear(json)
        assertEquals(2, p.size)
        assertEquals(1, p[0].correcta)
        assertTrue(p[1].abierta)
    }

    @Test fun calificacionesFaltantesValenCero() {
        val c = Examenes.parsearCalificaciones("""{"calificaciones":[{"n":2,"puntos":8,"comentario":"bien"}]}""", 2)
        assertEquals(0.0, c[0].first, 0.001)
        assertEquals(0.8, c[1].first, 0.001)
    }

    @Test fun ankiSeparaConTabuladores() {
        val txt = Mazo.aAnki(listOf(Tarjeta("1", "ZDP\tx", "zona", "")))
        assertTrue(txt.contains("ZDP x\tzona"))
    }
}
