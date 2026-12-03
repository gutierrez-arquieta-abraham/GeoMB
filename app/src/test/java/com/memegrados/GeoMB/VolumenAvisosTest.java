package com.memegrados.GeoMB;

import static org.junit.Assert.assertEquals;

import org.junit.Test;

public class VolumenAvisosTest {
    @Test
    public void curvaCuadratica() {
        assertEquals(1f, Modos.gananciaAvisos(100), 1e-6);
        assertEquals(0.25f, Modos.gananciaAvisos(50), 1e-6);
        assertEquals(0.0625f, Modos.gananciaAvisos(25), 1e-6);
        assertEquals(1f, Modos.gananciaAvisos(150), 1e-6);
        assertEquals(0f, Modos.gananciaAvisos(-5), 1e-6);
    }
}
