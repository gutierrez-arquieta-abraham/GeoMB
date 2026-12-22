package com.memegrados.GeoMB;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

public class RendimientoTest {
    @Test public void hitoSoloLaPrimeraVezYMedidasConPeor() throws Exception {
        Rendimiento.marcarInicio();
        Rendimiento.hito("A");
        Long primero = Rendimiento.hitoMs("A");
        Thread.sleep(5);
        Rendimiento.hito("A");
        assertEquals(primero, Rendimiento.hitoMs("A"));
        long t0 = Rendimiento.ini();
        Thread.sleep(3);
        double ms = Rendimiento.fin("prueba", t0);
        Rendimiento.fin("prueba", Rendimiento.ini());
        assertTrue(ms >= 2.5);
        assertTrue(Rendimiento.peorMs("prueba") >= ms - 0.001);
        String r = Rendimiento.reporte("enc");
        assertNotNull(r);
        assertTrue(r.contains("prueba") && r.contains("A") && r.contains("· 2"));
    }
}
