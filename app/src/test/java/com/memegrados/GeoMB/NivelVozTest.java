package com.memegrados.GeoMB;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

/** Volumen de los avisos: nivelación entre voces y curva suave sobre la perilla de medios. */
public class NivelVozTest {

    private static double db(float factor) { return 20 * Math.log10(factor); }

    /** dB totales que oye el usuario (sistema + app) en esa posición de la perilla. */
    private static double total(float f) { return NivelVoz.dbSistema(f) + NivelVoz.dbExtra(f); }

    @Test
    public void nivelacionEntreVoces() {
        assertEquals(NivelVoz.NIVEL_LUFS - NivelVoz.LUFS_XIMENA, db(NivelVoz.atenuacion(NivelVoz.LUFS_XIMENA)), 0.01);
        assertEquals(NivelVoz.NIVEL_LUFS - NivelVoz.LUFS_JINGLE, db(NivelVoz.atenuacion(NivelVoz.LUFS_JINGLE)), 0.01);
        assertEquals(1f, NivelVoz.atenuacion(-30f), 0f);   // nunca amplifica
    }

    @Test
    public void bajoLaRodillaNoSeToca() {
        assertEquals(1f, NivelVoz.factorVolumen(0.2f), 0f);
        assertEquals(1f, NivelVoz.factorVolumen(NivelVoz.RODILLA), 0f);
        assertEquals(1f, NivelVoz.factorVolumen(Float.NaN), 0f);
        assertTrue(NivelVoz.dbExtra(0.5f) > -2f);   // a 50 % casi igual que el sistema
    }

    @Test
    public void parteAltaSuavizada() {
        // El sistema sube ~14 dB de 50 % a 80 %; el aviso, la mitad.
        double sistema = NivelVoz.dbSistema(0.8f) - NivelVoz.dbSistema(0.5f);
        double aviso = total(0.8f) - total(0.5f);
        assertTrue(sistema > 12);
        assertEquals(sistema / 2, aviso, 0.5);
        // A tope queda ~12 dB por debajo del máximo del sistema, y sigue subiendo con la perilla.
        assertTrue(total(1f) < -11);
        assertTrue(total(1f) > total(0.8f));
        assertTrue(total(0.8f) > total(0.6f));
    }

    @Test
    public void subidaDeSeisPorCiento() {
        // Ximena/jingle quedan 6 % más fuertes que con el nivel anterior de −20 LUFS.
        float antes = (float) Math.pow(10, (-20f - NivelVoz.LUFS_XIMENA) / 20.0);
        assertEquals(1.06f, NivelVoz.atenuacion(NivelVoz.LUFS_XIMENA) / antes, 0.001f);
        assertEquals(Math.round((-20f + 20 * Math.log10(1.06) - NivelVoz.LUFS_MIA) * 100), NivelVoz.MIA_REALCE_MB);
    }

    @Test
    public void volumenFinalEnRango() {
        for (float f = 0; f <= 1.001f; f += 0.05f) {
            float v = NivelVoz.volumen(NivelVoz.LUFS_XIMENA, f);
            assertTrue(v > 0 && v <= 1);
        }
    }
}
