package com.memegrados.GeoMB;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import com.google.android.gms.maps.model.LatLng;

import org.junit.Test;

public class AndenesMbTest {

    private static final LatLng SJA = new LatLng(19.4797, -99.0976);   // punto centrado aproximado

    @Test
    public void haciaElNorte_usaElAndenDeIda() {
        LatLng norte = new LatLng(19.4834, -99.0960);
        LatLng a = AndenesMb.anden(5, "San Juan de Aragón", SJA, null, norte);
        assertEquals(19.479431, a.latitude, 1e-6);
        assertEquals(-99.097427, a.longitude, 1e-6);
    }

    @Test
    public void haciaElSur_usaElAndenDeVuelta() {
        LatLng sur = new LatLng(19.4760, -99.0992);
        LatLng a = AndenesMb.anden(5, "San Juan de Aragon", SJA, null, sur);
        assertEquals(19.480001, a.latitude, 1e-6);
        assertEquals(-99.097717, a.longitude, 1e-6);
    }

    @Test
    public void llegandoDesdeElSur_usaIda() {
        LatLng sur = new LatLng(19.4760, -99.0992);
        LatLng a = AndenesMb.anden(5, "San Juan de Aragón", SJA, sur, null);
        assertEquals(19.479431, a.latitude, 1e-6);
    }

    @Test
    public void sinSentidoOOtraEstacion_noCambia() {
        assertEquals(SJA, AndenesMb.anden(5, "San Juan de Aragón", SJA, null, null));
        assertFalse(AndenesMb.tiene(5, "Mixihuca"));
        assertFalse(AndenesMb.tiene(1, "San Juan de Aragón"));
        assertTrue(AndenesMb.tiene(5, "314 Memorial New's Divine"));
    }
}
