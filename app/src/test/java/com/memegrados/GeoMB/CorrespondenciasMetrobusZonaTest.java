package com.memegrados.GeoMB;

import static org.junit.Assert.*;

import com.google.android.gms.maps.model.LatLng;

import org.junit.Test;

/** La Raza (L1), Pantitlán y Calle 6 (L4): andén real por sentido y zona angosta como Indios Verdes. */
public class CorrespondenciasMetrobusZonaTest {

    private static Planificador.Parada p(String n, int linea, LatLng pos) {
        return new Planificador.Parada(n, linea, 0, false, pos, "ic_est");
    }

    private static final LatLng PANT_APP = new LatLng(19.41697, -99.07342);
    private static final LatLng C6_APP = new LatLng(19.42111, -99.05823);
    private static final LatLng AGN = new LatLng(19.41930, -99.08420);     // al poniente de Pantitlán
    private static final LatLng ALAMEDA = new LatLng(19.42330, -99.04900); // al oriente de Calle 6

    @Test public void pantitlan_alPoniente_usaAndenPantitlanPunto() {
        LatLng r = Planificador.plataformaIndiosVerdes(4, "Pantitlán", PANT_APP, -1, 4, null, AGN);
        assertEquals(Planificador.PANT_L4_PONIENTE, r);
        assertTrue(Planificador.tieneZona(p("Pantitlán", 4, r)));
    }

    @Test public void pantitlan_llegandoDesdeAgn_usaAndenOriente() {
        LatLng r = Planificador.plataformaIndiosVerdes(4, "Pantitlán", PANT_APP, 4, 104, AGN, null);
        assertEquals(Planificador.PANT_L4_ORIENTE, r);
    }

    @Test public void calle6_porSentido() {
        assertEquals(Planificador.C6_L4_PONIENTE,
                Planificador.plataformaIndiosVerdes(4, "Calle 6", C6_APP, -1, 4, null, PANT_APP));
        assertEquals(Planificador.C6_L4_ORIENTE,
                Planificador.plataformaIndiosVerdes(4, "Calle 6", C6_APP, -1, 4, null, ALAMEDA));
    }

    @Test public void sinSentido_dejaElPunto() {
        assertEquals(PANT_APP, Planificador.plataformaIndiosVerdes(4, "Pantitlán", PANT_APP, -1, 103, null, null));
    }

    @Test public void laRaza_techoLargoNorte_esZona() {
        Planificador.Parada raza = p("La Raza", 1, new LatLng(19.46893, -99.13874));
        assertTrue(Planificador.tieneZona(raza));
        // en el extremo suroeste del techo largo (≈70 m del punto) ya está sobre el andén
        assertTrue(Planificador.distanciaZona(raza, 19.468558, -99.139141) < 3);
        // la Mexibús L4 La Raza no toma esta zona
        assertFalse(Planificador.tieneZona(p("MXB La Raza", 104, new LatLng(19.46893, -99.13874))));
    }
}
