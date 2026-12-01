package com.memegrados.GeoMB;

import static org.junit.Assert.*;

import org.junit.Test;

public class EpisodioVelocidadTest {
    @Test public void calculaMaximaTiemposYCoordenadas() {
        EpisodioVelocidad e = new EpisodioVelocidad(60f, 0L, 19.40, -99.10, 62f);
        e.agregar(10_000L, 19.41, -99.10, 75f);   // máxima
        e.agregar(20_000L, 19.42, -99.10, 72f);   // cerca de la máxima (>= 70)
        e.agregar(30_000L, 19.43, -99.10, 58f);   // ya bajo 60, aún no termina
        e.terminar(40_000L, 19.44, -99.10, 50f);
        assertEquals(75f, e.maxKmh(), 0.01);
        assertEquals(10_000L, e.maxMs());
        assertEquals(20_000L, e.msCercaDeMax());       // lecturas de 75 y 72: 10 s cada una
        assertEquals(30_000L, e.msArribaDelUmbral());  // 62, 75, 72
        assertEquals(40_000L, e.finMs() - e.inicioMs());
        assertEquals(19.44, e.fin()[0], 1e-9);
        assertTrue(e.metros() > 4000 && e.metros() < 5000);   // ~4.4 km
        String d = e.descripcion();
        assertTrue(d.contains("75 km/h"));
        assertTrue(d.contains("19.40000, -99.10000"));
        assertTrue(d.contains("19.44000, -99.10000"));
    }

    @Test public void formatoDeDuracion() {
        assertEquals("45 s", EpisodioVelocidad.duracion(45_000));
        assertEquals("1 min 25 s", EpisodioVelocidad.duracion(85_000));
    }
}
