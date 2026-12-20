package com.crishunk.eduapuntes

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class PreguntarTest {

    private val fragmentos = listOf(
        Fragmento("a", "Clase 1 · Resumen", "Piaget propone etapas del desarrollo cognitivo: sensoriomotora, preoperacional."),
        Fragmento("b", "Clase 2 · Resumen", "Vygotsky habla de la zona de desarrollo próximo y el andamiaje del docente.", 1200),
        Fragmento("c", "Clase 3 · Resumen", "La evaluación formativa sirve para retroalimentar el aprendizaje."),
    )

    @Test fun encuentraElFragmentoCorrecto() {
        val r = puntuar("¿Qué dijo la maestra sobre Vygotsky y el andamiaje?", fragmentos)
        assertEquals("b", r.first().first.claseId)
    }

    @Test fun parecidoSinAcentosNiTerminaciones() {
        val r = puntuar("evaluacion formativa", fragmentos)
        assertEquals("c", r.first().first.claseId)
    }

    @Test fun nadaEnComunNoRegresaNada() {
        assertTrue(puntuar("fotosíntesis cloroplasto", fragmentos).isEmpty())
    }

    @Test fun respetaElLimiteDeFuentes() {
        val muchos = (1..30).map { Fragmento("x$it", "C$it", "aprendizaje significativo número $it") }
        assertEquals(5, elegirFuentes("aprendizaje significativo", muchos, max = 5).size)
    }

    @Test fun citasValidasYSinRepetir() {
        assertEquals(listOf(2, 1), citas("Según [2] y [1][2], además [9].", 3))
    }
}
