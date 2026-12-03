package com.memegrados.GeoMB;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;

import com.google.android.gms.maps.model.LatLng;

import org.junit.Test;

import java.util.Arrays;
import java.util.List;

public class CentradoSentidosTest {

    // Dos carriles paralelos norte-sur, separados ~60 m en longitud (0.00057° ≈ 60 m a lat 19.4).
    private static final double LON_IDA = -99.10000, LON_VUELTA = -99.10057;
    private static final List<LatLng> IDA = Arrays.asList(new LatLng(19.40, LON_IDA), new LatLng(19.42, LON_IDA));
    private static final List<LatLng> VUELTA = Arrays.asList(new LatLng(19.42, LON_VUELTA), new LatLng(19.40, LON_VUELTA));

    @Test
    public void estacionPegadaAUnCarrilQuedaAlCentroYCreceSuCobertura() {
        List<Estacion> est = Arrays.asList(
                new Estacion("Terminal A", 19.400, LON_IDA),
                new Estacion("Medio", 19.410, LON_IDA, "ic_x", false),
                new Estacion("Terminal B", 19.420, LON_IDA));
        CentradoSentidos.Resultado r = CentradoSentidos.centrar(est, IDA, VUELTA);

        Estacion m = r.estaciones.get(1);
        assertEquals(19.410, m.posicion.latitude, 1e-7);
        assertEquals((LON_IDA + LON_VUELTA) / 2, m.posicion.longitude, 1e-7);
        assertEquals("ic_x", m.icono);
        // Queda a la misma distancia de los dos carriles...
        double di = CentradoSentidos.dist(m.posicion, CentradoSentidos.proyectar(m.posicion, IDA));
        double dv = CentradoSentidos.dist(m.posicion, CentradoSentidos.proyectar(m.posicion, VUELTA));
        assertEquals(di, dv, 0.1);
        // ...y su cobertura crece lo que se movió (~30 m).
        assertEquals(di, r.extraM.get("Medio"), 0.1);
        assertEquals(30, r.extraM.get("Medio"), 1.5);
        // Las terminales no se tocan.
        assertSame(est.get(0), r.estaciones.get(0));
        assertSame(est.get(2), r.estaciones.get(2));
        assertFalse(r.extraM.containsKey("Terminal A"));
    }

    @Test
    public void carrilesJuntosOEstacionLejanaNoSeMueven() {
        List<LatLng> vueltaPegada = Arrays.asList(new LatLng(19.42, LON_IDA - 0.00005), new LatLng(19.40, LON_IDA - 0.00005));
        List<Estacion> est = Arrays.asList(
                new Estacion("T1", 19.400, LON_IDA),
                new Estacion("Normal", 19.410, LON_IDA),
                new Estacion("T2", 19.420, LON_IDA));
        CentradoSentidos.Resultado r = CentradoSentidos.centrar(est, IDA, vueltaPegada);
        assertSame(est.get(1), r.estaciones.get(1));
        assertTrue(r.extraM.isEmpty());

        List<Estacion> lejos = Arrays.asList(
                new Estacion("T1", 19.400, LON_IDA),
                new Estacion("Lejana", 19.410, LON_IDA + 0.002),   // ~210 m del carril
                new Estacion("T2", 19.420, LON_IDA));
        r = CentradoSentidos.centrar(lejos, IDA, VUELTA);
        assertSame(lejos.get(1), r.estaciones.get(1));
        assertTrue(r.extraM.isEmpty());
    }

    @Test
    public void estacionAUnLadoDelTrazoCompartidoSeLlevaAlTrazo() {
        List<LatLng> mismaCalle = Arrays.asList(new LatLng(19.42, LON_IDA), new LatLng(19.40, LON_IDA));
        List<Estacion> est = Arrays.asList(
                new Estacion("T1", 19.400, LON_IDA),
                new Estacion("A un lado", 19.410, LON_IDA + 0.0003),   // ~31 m del trazo
                new Estacion("T2", 19.420, LON_IDA));
        CentradoSentidos.Resultado r = CentradoSentidos.centrar(est, IDA, mismaCalle);
        Estacion m = r.estaciones.get(1);
        assertEquals(LON_IDA, m.posicion.longitude, 1e-7);
        assertEquals(31.5, r.extraM.get("A un lado"), 1.5);
    }

    @Test
    public void registroDeCobertura() {
        CentradoSentidos.registrarCobertura(java.util.Collections.singletonMap("5|El Coyol", 20.7f));
        assertEquals(20.7f, CentradoSentidos.coberturaExtra(5, "El Coyol"), 1e-4);
        assertEquals(0f, CentradoSentidos.coberturaExtra(5, "Victoria"), 0);
        assertEquals(0f, CentradoSentidos.coberturaExtra(1, "El Coyol"), 0);
        CentradoSentidos.registrarCobertura(null);
        assertEquals(0f, CentradoSentidos.coberturaExtra(5, "El Coyol"), 0);
    }

    @Test
    public void sinTrazosNoHaceNada() {
        List<Estacion> est = Arrays.asList(new Estacion("A", 19.4, -99.1));
        CentradoSentidos.Resultado r = CentradoSentidos.centrar(est, null, VUELTA);
        assertSame(est, r.estaciones);
        assertTrue(r.extraM.isEmpty());
    }
}
