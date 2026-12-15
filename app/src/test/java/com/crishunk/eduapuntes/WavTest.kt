package com.crishunk.eduapuntes

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class WavTest {

    @Test fun reparaUnaGrabacionCortada() {
        val f = File.createTempFile("clase", ".wav")
        // Encabezado que dice 0 bytes y 10 s de audio después (como si la app se hubiera cerrado)
        f.writeBytes(Wav.encabezado(0) + ByteArray(10 * BYTES_POR_SEG))
        assertTrue(encabezadoIncompleto(f))
        escribirEncabezado(f)
        assertFalse(encabezadoIncompleto(f))
        f.delete()
    }

    @Test fun unaGrabacionBienCerradaNoSeToca() {
        val f = File.createTempFile("clase", ".wav")
        f.writeBytes(Wav.encabezado(5 * BYTES_POR_SEG) + ByteArray(5 * BYTES_POR_SEG))
        assertFalse(encabezadoIncompleto(f))
        f.delete()
    }
}
