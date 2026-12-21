package com.memegrados.GeoMB;

import static org.junit.Assert.assertEquals;

import com.google.android.gms.maps.model.LatLng;

import org.junit.Test;

import java.util.Arrays;
import java.util.List;

/**
 * A31 (Indios Verdes → Pueblo Sta. Cruz Atoyac) pasa de L1 a L3 en la MISMA unidad: el planificador no
 * marca transbordo en Tlatelolco, así que la voz no debe pedir bajar ni "realizar su transbordo" en
 * San Simón. Un cambio real de línea (con transbordo marcado) sigue siendo cambio de línea.
 */
public class RecorridoServiceMixtaSinTransbordoTest {

    private static Planificador.Parada p(String n, int linea, boolean transbordo) {
        return new Planificador.Parada(n, linea, 0, transbordo, new LatLng(19.4, -99.1), null);
    }

    @Test
    public void a31DeL1aL3NoEsTransbordo() {
        List<Planificador.Parada> seq = Arrays.asList(
                p("Circuito", 1, false), p("San Simón", 1, false), p("Tlatelolco", 3, false), p("Ricardo Flores Magón", 3, false));
        assertEquals(0, RecorridoService.tipoCambio(seq, 2));
    }

    @Test
    public void cambioRealDeLineaSigueSiendoTransbordo() {
        List<Planificador.Parada> seq = Arrays.asList(
                p("La Raza", 1, false), p("Circuito", 1, false), p("Tlatelolco", 3, true), p("Ricardo Flores Magón", 3, false));
        assertEquals(1, RecorridoService.tipoCambio(seq, 2));
    }
}
