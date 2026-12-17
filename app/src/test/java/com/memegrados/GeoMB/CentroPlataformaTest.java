package com.memegrados.GeoMB;

import static org.junit.Assert.*;

import com.google.android.gms.maps.model.LatLng;

import org.junit.Test;

/** Pictograma del mapa al centro de la plataforma medida (Planificador.centroPlataforma). */
public class CentroPlataformaTest {

    @Test public void mexibusUnTechoEsSuPuntoMedio() {
        // Ciudad Azteca L1: un solo techo repetido en los 4 lados → su punto medio.
        LatLng c = Planificador.centroPlataforma(101, new LatLng(19.534463, -99.027488), 0);
        assertNotNull(c);
        assertEquals(19.5342411, c.latitude, 1e-6);
        assertEquals(-99.0279101, c.longitude, 1e-6);
    }

    @Test public void mexibusDosAndenesQuedaEntreAmbos() {
        // Josefa Ortiz L1: un techo por sentido → entre los dos; con lado, el de ese sentido.
        LatLng pos = new LatLng(19.546381, -99.022486);
        LatLng c = Planificador.centroPlataforma(101, pos, 0);
        LatLng a = Planificador.centroPlataforma(101, pos, 1);
        LatLng b = Planificador.centroPlataforma(101, pos, 2);
        assertNotNull(c); assertNotNull(a); assertNotNull(b);
        assertEquals((a.latitude + b.latitude) / 2, c.latitude, 1e-7);
        assertEquals(19.54626055, a.latitude, 1e-6);
        assertTrue(Linea.distancia(a, b) > 20);
    }

    @Test public void metrobusCentroDeLaPlataforma() {
        LatLng c = Planificador.centroPlataforma(1, new LatLng(19.482552, -99.127596), 0);   // Euzkaro
        assertNotNull(c);
        assertTrue(Linea.distancia(c, new LatLng(19.482552, -99.127596)) < 30);
    }

    @Test public void sinTechosDevuelveNull() {
        assertNull(Planificador.centroPlataforma(1, new LatLng(19.0, -99.0), 0));
    }
}
