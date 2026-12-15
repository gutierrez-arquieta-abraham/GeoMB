package com.memegrados.GeoMB;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

/** Regla de una sola unidad por sentido en Mexibús troncal (ver Planificador.mismaTroncalOtraUnidad). */
public class UnaUnidadPorSentidoTest {
    private static int[] n(int ruta) { return new int[]{ruta, 0}; }

    @Test public void ordinarioAExpresMismaLineaNoSePermite() {
        assertTrue(Planificador.mismaTroncalOtraUnidad(n(3), n(9), 103, 123));
        assertTrue(Planificador.mismaTroncalOtraUnidad(n(9), n(3), 123, 103));
    }

    @Test public void dosVariantesExpresMismaLineaNoSePermite() {
        // TR3 ↔ TR4 (L1 Exprés): misma línea 121, rutas distintas.
        assertTrue(Planificador.mismaTroncalOtraUnidad(n(10), n(11), 121, 121));
    }

    @Test public void otrasCombinacionesSiSePermiten() {
        assertFalse(Planificador.mismaTroncalOtraUnidad(n(3), n(4), 103, 104));   // otra línea
        assertFalse(Planificador.mismaTroncalOtraUnidad(n(1), n(2), 101, 111));   // ramal 1A
        assertFalse(Planificador.mismaTroncalOtraUnidad(n(1), n(5), 1, 101));     // Metrobús ↔ Mexibús
        assertFalse(Planificador.mismaTroncalOtraUnidad(n(1), n(2), 1, 1));       // Metrobús: sin cambio
    }
}
