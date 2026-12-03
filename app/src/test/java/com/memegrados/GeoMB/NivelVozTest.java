package com.memegrados.GeoMB;

import static org.junit.Assert.assertEquals;

import org.junit.Test;

/** Nivelación de volumen de los avisos (RecorridoService.atenuacion). */
public class NivelVozTest {

    private static double db(float factor) { return 20 * Math.log10(factor); }

    @Test
    public void ximenaYJingleBajanAlNivelDeAvisos() {
        assertEquals(RecorridoService.NIVEL_LUFS - RecorridoService.LUFS_XIMENA,
                db(RecorridoService.atenuacion(RecorridoService.LUFS_XIMENA)), 0.01);
        assertEquals(RecorridoService.NIVEL_LUFS - RecorridoService.LUFS_JINGLE,
                db(RecorridoService.atenuacion(RecorridoService.LUFS_JINGLE)), 0.01);
        // Nunca amplifica (setVolume solo va de 0 a 1).
        assertEquals(1f, RecorridoService.atenuacion(-30f), 0f);
    }
}
