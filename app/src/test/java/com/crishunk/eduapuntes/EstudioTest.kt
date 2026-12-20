package com.crishunk.eduapuntes

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class EstudioTest {

    @get:Rule val tmp = TemporaryFolder()

    private val apuntes = """
# Clase de prueba
## Resumen
Hablamos de Vygotsky.
## $SEC_CONCEPTOS
- **Zona de desarrollo próximo**: distancia entre lo que el alumno hace solo y con ayuda.
- **Andamiaje**: apoyo temporal del docente.
## $SEC_TAREAS
- [2026-12-21] Leer el capítulo 3
- Traer material
- No se mencionó nada más
## $SEC_REFERENCIAS
- Vygotsky, L. (1978). *Mind in society*. Harvard University Press.
""".trimIndent()

    private fun clase(id: String = "20261220_100000", md: String = apuntes): Clase {
        val dir = tmp.newFolder(id)
        val c = Clase(id, dir, "m1", "Didáctica", "Vygotsky", 0L, 3600)
        c.apuntes.writeText(md)
        return c
    }

    @Test fun seccionLeeLasVinetasYSaltaNoSeMenciono() {
        val tareas = seccion(apuntes, SEC_TAREAS)
        assertEquals(listOf("[2026-12-21] Leer el capítulo 3", "Traer material"), tareas)
    }

    @Test fun tareasSacanLaFecha() {
        val t = tareasDe(clase())
        assertEquals(2, t.size)
        assertEquals("2026-12-21", t[0].fecha)
        assertEquals("Leer el capítulo 3", t[0].texto)
        assertNull(t[1].fecha)
    }

    @Test fun glosarioJuntaConceptos() {
        val g = glosario(listOf(clase()))
        assertEquals(listOf("Andamiaje", "Zona de desarrollo próximo"), g.map { it.nombre })
    }

    @Test fun sinAcentosNormaliza() {
        assertEquals("evaluacion educacion", sinAcentos("Evaluación Educación"))
    }

    @Test fun recordatoriosSoloHoyYMananaSinRepetir() {
        val c = clase()
        val hoy = Tarea("Entregar ensayo", "2026-12-20", c)
        val manana = Tarea("Leer", "2026-12-21", c)
        val luego = Tarea("Examen", "2026-12-30", c)
        val r = Recordatorios.porAvisar(listOf(hoy, manana, luego), "2026-12-20", "2026-12-21", emptySet())
        assertEquals(2, r.size)
        val otraVez = Recordatorios.porAvisar(listOf(hoy, manana), "2026-12-20", "2026-12-21", r.map { it.second }.toSet())
        assertTrue(otraVez.isEmpty())
        // Al día siguiente, la de "mañana" se vuelve "hoy" y se avisa otra vez
        val diaSiguiente = Recordatorios.porAvisar(listOf(manana), "2026-12-21", "2026-12-22", r.map { it.second }.toSet())
        assertEquals(1, diaSiguiente.size)
    }

    @Test fun siguienteClaseDelHorario() {
        val m = Materia("m1", "Didáctica", "", 0L, false, listOf(Bloque(1, "08:00", "10:00"))) // lunes
        val cal = java.util.Calendar.getInstance().apply {
            set(2026, java.util.Calendar.DECEMBER, 20, 12, 0, 0) // domingo 20 dic 2026
        }
        val (mm, _, inicio) = AvisoClase.siguiente(listOf(m), cal)!!
        assertEquals("m1", mm.id)
        val c = java.util.Calendar.getInstance().apply { timeInMillis = inicio }
        assertEquals(21, c.get(java.util.Calendar.DAY_OF_MONTH))
        assertEquals(8, c.get(java.util.Calendar.HOUR_OF_DAY))
    }
}
