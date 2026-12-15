package com.crishunk.eduapuntes

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class RedaccionTest {

    private val bueno = "Bourdieu señala que la escuela reproduce las desigualdades sociales cuando premia el capital cultural que algunos niños ya traen de casa. " +
        "En mis prácticas en una primaria de la Huasteca observé que los alumnos que hablaban mejor el español recibían más atención de la maestra. " +
        "Los niños que hablaban náhuatl en casa participaban poco y casi nunca pasaban al pizarrón durante las actividades del día. " +
        "Esta situación, sin embargo, no depende solo de la maestra, porque el programa también exige resultados rápidos en lectura y escritura. " +
        "Por eso creo que el docente necesita reconocer la lengua de sus alumnos como un recurso para aprender y no como un problema."

    @Test fun parrafoQueCumple() {
        val r = Redaccion.revisar("## Introducción\n\n$bueno\n")
        assertEquals(1, r.parrafos)
        assertTrue(r.observaciones.toString(), r.todoBien)
    }

    @Test fun detectaParrafoCortoYFraseProhibida() {
        val r = Redaccion.revisar("## Reflexión\n\nEn conclusión, la escuela importa mucho. Cabe destacar que todo cambia.\n")
        assertEquals(0, r.cumplen)
        assertTrue(r.observaciones.any { it.texto.contains("palabras (mínimo 100)") })
        assertTrue(r.observaciones.any { it.texto.contains("en conclusión") })
        assertTrue(r.observaciones.any { it.texto.contains("cabe destacar") })
    }

    @Test fun detectaOracionLarga() {
        val larga = (1..30).joinToString(" ") { "palabra" } + "."
        val r = Redaccion.revisar("$bueno $larga")
        assertTrue(r.observaciones.any { it.texto.contains("máximo 25") })
    }

    @Test fun ignoraListasYReferencias() {
        val md = "## Ideas\n\n- una viñeta corta\n\n## Referencias\n\nBourdieu, P. (1979). La distinción. Taurus.\n"
        assertEquals(0, Redaccion.revisar(md).parrafos)
    }

    @Test fun noCortaAbreviaturas() {
        assertEquals(2, Redaccion.oraciones("Lo dice el Dr. Pérez en la p. 12 del libro. Luego explica otra idea.").size)
    }
}
