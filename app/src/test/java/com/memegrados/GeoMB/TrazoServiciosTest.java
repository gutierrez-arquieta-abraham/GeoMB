package com.memegrados.GeoMB;

import static org.junit.Assert.assertEquals;

import com.google.android.gms.maps.model.LatLng;

import org.junit.Test;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

public class TrazoServiciosTest {
    private static final int MORADO = 1, NARANJA = 2, ROJO = 3;

    @Test public void cadaTramoLlevaLosServiciosQueLoRecorren() {
        // 5 estaciones en línea recta: a b c d e (una por vértice).
        List<LatLng> ruta = new ArrayList<>();
        for (int i = 0; i < 5; i++) ruta.add(new LatLng(19.4, -99.0 + i * 0.01));
        List<String> nombres = Arrays.asList("a", "b", "c", "d", "e");
        List<TrazoServicios.Svc> svcs = Arrays.asList(
                new TrazoServicios.Svc(MORADO, Arrays.asList("a", "c", "e")),   // toda la línea (salta b, d)
                new TrazoServicios.Svc(NARANJA, Arrays.asList("c", "e")),       // de c en adelante
                new TrazoServicios.Svc(ROJO, Collections.emptyList()));         // toda la línea
        List<TrazoServicios.Tramo> t = TrazoServicios.tramos(ruta, nombres, ruta, svcs);
        assertEquals(4, t.size());
        assertEquals(Arrays.asList(MORADO, ROJO), t.get(0).colores);           // a-b
        assertEquals(Arrays.asList(MORADO, ROJO), t.get(1).colores);           // b-c
        assertEquals(Arrays.asList(MORADO, NARANJA, ROJO), t.get(2).colores);  // c-d
        assertEquals(Arrays.asList(MORADO, NARANJA, ROJO), t.get(3).colores);  // d-e
        assertEquals(2, t.get(0).puntos.size());
    }

    @Test public void unirContiguosJuntaTramosDelMismoColor() {
        List<LatLng> ruta = Arrays.asList(new LatLng(0, 0), new LatLng(0, 1), new LatLng(0, 2), new LatLng(0, 3), new LatLng(0, 4));
        List<String> nombres = Arrays.asList("a", "b", "c", "d", "e");
        List<TrazoServicios.Svc> svcs = Arrays.asList(
                new TrazoServicios.Svc(MORADO, Collections.emptyList()),
                new TrazoServicios.Svc(NARANJA, Arrays.asList("c", "e")),
                new TrazoServicios.Svc(ROJO, Collections.emptyList()));
        List<TrazoServicios.Tramo> t = TrazoServicios.unirContiguos(TrazoServicios.tramos(ruta, nombres, ruta, svcs));
        assertEquals(2, t.size());
        assertEquals(Arrays.asList(MORADO, ROJO), t.get(0).colores);
        assertEquals(3, t.get(0).puntos.size());             // a-b-c sin repetir b
        assertEquals(Arrays.asList(MORADO, NARANJA, ROJO), t.get(1).colores);
        assertEquals(3, t.get(1).puntos.size());             // c-d-e
    }
}
