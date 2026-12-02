package com.memegrados.GeoMB;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

public class BlindajeTest {

    private static RuntimeException conPila(String clase, String metodo) {
        RuntimeException e = new RuntimeException("x");
        e.setStackTrace(new StackTraceElement[]{
                new StackTraceElement("com.memegrados.GeoMB.Algo", "metodo", "Algo.java", 1),
                new StackTraceElement(clase, metodo, "F.java", 2)});
        return e;
    }

    @Test
    public void lanzarActivityEsCicloDeVida() {
        assertTrue(Blindaje.enCicloDeVida(conPila("android.app.ActivityThread", "performLaunchActivity")));
        assertTrue(Blindaje.enCicloDeVida(new RuntimeException("envuelta",
                conPila("android.app.ActivityThread", "handleCreateService"))));
    }

    @Test
    public void clicNoEsCicloDeVida() {
        assertFalse(Blindaje.enCicloDeVida(conPila("android.view.View", "performClick")));
        assertFalse(Blindaje.enCicloDeVida(conPila("android.os.Handler", "dispatchMessage")));
    }

    @Test
    public void resumenIncluyePilaYEsCorto() {
        String r = Blindaje.resumen(conPila("android.view.View", "performClick"));
        assertTrue(r.contains("RuntimeException: x"));
        assertTrue(r.contains("performClick"));
        assertTrue(r.length() <= 1500);
    }
}
