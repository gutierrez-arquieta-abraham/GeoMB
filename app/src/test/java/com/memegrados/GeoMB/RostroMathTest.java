package com.memegrados.GeoMB;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

public class RostroMathTest {

    private static float[] aplicar(float[] t, float x, float y) {
        return new float[]{t[0] * x - t[1] * y + t[2], t[1] * x + t[0] * y + t[3]};
    }

    @Test
    public void similitudLlevaLosOjosALaPlantilla() {
        // Ojos girados y escalados en una foto grande.
        float[] t = RostroMath.similitud(400, 520, 610, 470);
        float[] a = aplicar(t, 400, 520), b = aplicar(t, 610, 470);
        assertEquals(RostroMath.OJO_IZQ[0], a[0], 1e-3);
        assertEquals(RostroMath.OJO_IZQ[1], a[1], 1e-3);
        assertEquals(RostroMath.OJO_DER[0], b[0], 1e-3);
        assertEquals(RostroMath.OJO_DER[1], b[1], 1e-3);
    }

    @Test
    public void similitudOrdenaLosOjosPorX() {
        float[] t1 = RostroMath.similitud(100, 100, 200, 100);
        float[] t2 = RostroMath.similitud(200, 100, 100, 100);
        for (int i = 0; i < 4; i++) assertEquals(t1[i], t2[i], 1e-5);
        assertNull(RostroMath.similitud(5, 5, 5, 5));
    }

    @Test
    public void coseno() {
        assertEquals(1f, RostroMath.coseno(new float[]{1, 2, 3}, new float[]{2, 4, 6}), 1e-5);
        assertEquals(0f, RostroMath.coseno(new float[]{1, 0}, new float[]{0, 1}), 1e-5);
        assertEquals(-1f, RostroMath.coseno(new float[]{1, 0}, new float[]{1, 0, 0}), 0);
        assertEquals(-1f, RostroMath.coseno(new float[]{0, 0}, new float[]{1, 0}), 0);
    }

    @Test
    public void parpadeoRequiereSecuenciaCompleta() {
        RostroMath.Reto r = new RostroMath.Reto(RostroMath.PARPADEA);
        // Ojos cerrados desde el inicio (foto con ojos cerrados) no cuenta.
        assertFalse(r.lectura(0.1f, 0.1f, 0, 0));
        assertFalse(r.lectura(0.9f, 0.9f, 0, 0));
        assertFalse(r.lectura(0.5f, 0.5f, 0, 0));
        assertFalse(r.lectura(0.1f, 0.15f, 0, 0));
        assertTrue(r.lectura(0.95f, 0.9f, 0, 0));
        // Una foto fija (siempre abiertos) nunca cumple.
        RostroMath.Reto foto = new RostroMath.Reto(RostroMath.PARPADEA);
        for (int i = 0; i < 50; i++) assertFalse(foto.lectura(0.9f, 0.9f, 0, 0));
        // Sin medición del detector no avanza.
        assertFalse(new RostroMath.Reto(RostroMath.PARPADEA).lectura(-1, -1, 0, 0));
    }

    @Test
    public void giroIdaYVuelta() {
        RostroMath.Reto r = new RostroMath.Reto(RostroMath.GIRA);
        assertFalse(r.lectura(0.9f, 0.9f, 0, 2));
        assertFalse(r.lectura(0.9f, 0.9f, 0, 18));
        assertFalse(r.lectura(0.9f, 0.9f, 0, -30));
        assertTrue(r.lectura(0.9f, 0.9f, 0, 3));
    }

    @Test
    public void sonrisaDesdeSerio() {
        RostroMath.Reto r = new RostroMath.Reto(RostroMath.SONRIE);
        assertFalse(r.lectura(0.9f, 0.9f, 0.9f, 0));   // ya sonriendo: no cuenta
        assertFalse(r.lectura(0.9f, 0.9f, 0.1f, 0));
        assertTrue(r.lectura(0.9f, 0.9f, 0.85f, 0));
    }

    @Test
    public void deFrente() {
        assertTrue(RostroMath.deFrente(0.9f, 0.9f, 3, -2, 200, 480));
        assertFalse(RostroMath.deFrente(0.9f, 0.9f, 20, 0, 200, 480));   // de lado
        assertFalse(RostroMath.deFrente(0.2f, 0.9f, 0, 0, 200, 480));    // ojo cerrado
        assertFalse(RostroMath.deFrente(0.9f, 0.9f, 0, 0, 60, 480));     // muy lejos
    }
}
