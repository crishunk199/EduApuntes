package com.crishunk.eduapuntes

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File

class RespaldoTest {

    @get:Rule val tmp = TemporaryFolder()

    @Test fun rechazaRutasPeligrosas() {
        val base = tmp.newFolder("base")
        assertNull(CopiaSeguridad.rutaSegura(base, "../fuera.txt"))
        assertNull(CopiaSeguridad.rutaSegura(base, "/etc/passwd"))
        assertNull(CopiaSeguridad.rutaSegura(base, "clases/../../x"))
        assertEquals(File(base, "clases/a/meta.json").canonicalPath, CopiaSeguridad.rutaSegura(base, "clases/a/meta.json")!!.canonicalPath)
    }

    @Test fun respaldoIdaYVueltaSinAudio() {
        val origen = tmp.newFolder("origen")
        File(origen, "materias.json").writeText("""[{"id":"m1","nombre":"Didáctica"}]""")
        File(origen, "clases/c1").mkdirs()
        File(origen, "clases/c1/apuntes.md").writeText("# Apuntes")
        File(origen, "clases/c1/audio.wav").writeText("audio pesado")
        File(origen, "materias/m1").mkdirs()
        File(origen, "materias/m1/tarjetas.json").writeText("[]")

        val zip = ByteArrayOutputStream()
        CopiaSeguridad.escribir(origen, zip, conAudio = false, prefs = null)

        val destino = tmp.newFolder("destino")
        File(destino, "materias.json").writeText("""[{"id":"m2","nombre":"Otra"}]""")
        CopiaSeguridad.leer(destino, ByteArrayInputStream(zip.toByteArray()))

        assertEquals("# Apuntes", File(destino, "clases/c1/apuntes.md").readText())
        assertFalse(File(destino, "clases/c1/audio.wav").exists())
        assertTrue(File(destino, "materias/m1/tarjetas.json").exists())
        val materias = File(destino, "materias.json").readText()
        assertTrue("conserva la materia que ya existía", materias.contains("m2"))
        assertTrue(materias.contains("m1"))
        assertFalse(File(destino, ".restaurando").exists())
    }

    @Test(expected = java.io.IOException::class)
    fun rechazaZipQueNoEsRespaldo() {
        val zip = ByteArrayOutputStream()
        java.util.zip.ZipOutputStream(zip).use { z ->
            z.putNextEntry(java.util.zip.ZipEntry("foto.jpg")); z.write(1); z.closeEntry()
        }
        CopiaSeguridad.leer(tmp.newFolder("d"), ByteArrayInputStream(zip.toByteArray()))
    }
}
