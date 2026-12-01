package com.memegrados.GeoMB;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotEquals;

import org.junit.Test;

/** La misma afectación llega del scraping local y del panel del servidor: no debe salir 2 veces. */
public class ManifestacionesDedupTest {
    private static Manifestaciones.Afectacion est(int ln, String estado, String lugar, String info) {
        return new Manifestaciones.Afectacion("", ln, lugar, estado, "", info, false, Manifestaciones.C_ESTADO);
    }

    @Test public void mismaAfectacionConOtraFormaDeEscribir_mismaClave() {
        assertEquals(Manifestaciones.claveDedup(est(2, "Intervención en la estación", "Goma", "a")),
                Manifestaciones.claveDedup(est(2, "intervencion en la estacion.", "GOMA", "otro texto")));
    }

    @Test public void distintaLineaOEstacion_claveDistinta() {
        assertNotEquals(Manifestaciones.claveDedup(est(2, "Retraso", "Goma", "")),
                Manifestaciones.claveDedup(est(4, "Retraso", "Goma", "")));
        assertNotEquals(Manifestaciones.claveDedup(est(4, "Eventos temporales", "Eduardo Molina", "")),
                Manifestaciones.claveDedup(est(4, "Eventos temporales", "San Lázaro", "")));
    }
}
