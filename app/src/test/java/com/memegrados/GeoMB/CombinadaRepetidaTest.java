package com.memegrados.GeoMB;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import java.util.Arrays;
import java.util.List;
import org.junit.Test;

/** La fila combinada del panel ("A / B") no debe salir como tarjeta extra si A y B ya están. */
public class CombinadaRepetidaTest {
    private static Manifestaciones.Afectacion af(int l, String lugar, String estado, String info) {
        return new Manifestaciones.Afectacion("", l, lugar, estado, "", info, false, Manifestaciones.C_ESTADO);
    }

    @Test public void combinadaConPartesPresentesSeOculta() {
        Manifestaciones.Afectacion a = af(2, "Goma", "Estación sin servicio", "obra");
        Manifestaciones.Afectacion b = af(2, "Etiopía", "Servicio lento", "");
        Manifestaciones.Afectacion c = af(2, "Goma / Etiopía", "Estación sin servicio / Servicio lento", "obra");
        List<Manifestaciones.Afectacion> todas = Arrays.asList(a, b, c);
        assertTrue(Manifestaciones.esCombinadaRepetida(c, todas));
        assertFalse(Manifestaciones.esCombinadaRepetida(a, todas));
    }

    @Test public void combinadaSinPartesSeQueda() {
        Manifestaciones.Afectacion a = af(2, "Goma", "Estación sin servicio", "");
        Manifestaciones.Afectacion c = af(2, "Goma / Etiopía", "Estación sin servicio / Servicio lento", "");
        assertFalse(Manifestaciones.esCombinadaRepetida(c, Arrays.asList(a, c)));   // falta "Servicio lento"
        assertFalse(Manifestaciones.esCombinadaRepetida(c, Arrays.asList(c)));
    }
}
