package com.memegrados.GeoMB;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;

import org.junit.Test;

public class VozZipRutaTest {
    @Test public void aceptaJerarquia() {
        assertEquals("Mia/_comunes/1a2b.mp3", VozZip.rutaValida("voz/Mia/_comunes/1a2b.mp3"));
        assertEquals("Mia/_estaciones/ff.mp3", VozZip.rutaValida("voz/Mia/_estaciones/ff.mp3"));
        assertEquals("Ximena/Metrobus/L1/Indios Verdes/9c.mp3",
                VozZip.rutaValida("voz/Ximena/Metrobus/L1/Indios Verdes/9c.mp3"));
        assertEquals("Mia/Mexibus/L1A/Ciudad Azteca (Ramal)/a.mp3",
                VozZip.rutaValida("/voz/Mia/Mexibus/L1A/Ciudad Azteca (Ramal)/a.mp3"));
    }
    @Test public void rechazaRutasPeligrosasOAjenas() {
        assertNull(VozZip.rutaValida("voz/../../databases/x.mp3"));
        assertNull(VozZip.rutaValida("voz/Mia/../x.mp3"));
        assertNull(VozZip.rutaValida("otro/Mia/_comunes/a.mp3"));
        assertNull(VozZip.rutaValida("voz/Mia/_comunes/a.txt"));
        assertNull(VozZip.rutaValida("voz/a.mp3"));
        assertNull(VozZip.rutaValida("voz/Mia//a.mp3"));
        assertNull(VozZip.rutaValida(null));
    }
}
