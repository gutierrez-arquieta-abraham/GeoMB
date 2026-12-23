package com.memegrados.GeoMB;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import com.google.android.gms.maps.model.LatLng;

import org.junit.Test;

import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;

public class FiltroRutaTest {
    // Trazo recto hacia el norte por Insurgentes (~2.2 km), línea 1.
    private final FiltroRuta f = new FiltroRuta(
            Collections.singletonList(Arrays.asList(new LatLng(19.40, -99.17), new LatLng(19.42, -99.17))),
            new HashSet<>(Arrays.asList(1)));
    private static final double M_LON = 1 / (111320.0 * Math.cos(Math.toRadians(19.41)));

    @Test public void incluyeLasDeLaLineaSobreElTrazo() {
        assertTrue(f.incluye(1, new LatLng(19.41, -99.17)));
        assertTrue(f.incluye(1, new LatLng(19.41, -99.17 + 100 * M_LON)));   // 100 m al lado
        assertTrue(f.incluye(null, new LatLng(19.41, -99.17)));               // sin línea: solo por cercanía
    }

    @Test public void excluyeLasLejanasOOtraLinea() {
        assertFalse(f.incluye(1, new LatLng(19.41, -99.17 + 300 * M_LON)));  // 300 m al lado
        assertFalse(f.incluye(1, new LatLng(19.43, -99.17)));                // más allá del final
        assertFalse(f.incluye(2, new LatLng(19.41, -99.17)));                // otra línea en el cruce
    }
}
