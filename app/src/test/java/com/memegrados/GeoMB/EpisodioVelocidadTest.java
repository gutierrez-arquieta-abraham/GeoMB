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

    @Test public void toleranciaDelSeisPorCiento() {
        // 63 km/h (< 63.6) por 4 s: dentro de la tolerancia, no es exceso.
        EpisodioVelocidad corto = new EpisodioVelocidad(60f, 0L, 19.40, -99.10, 63f);
        corto.terminar(4_000L, 19.401, -99.10, 54f);
        assertFalse(corto.esExceso());
        // 64 km/h (> 63.6) aunque sea un instante: exceso.
        EpisodioVelocidad pico = new EpisodioVelocidad(60f, 0L, 19.40, -99.10, 64f);
        pico.terminar(2_000L, 19.401, -99.10, 54f);
        assertTrue(pico.esExceso());
        // 62 km/h sostenidos más de 1 min: exceso.
        EpisodioVelocidad largo = new EpisodioVelocidad(60f, 0L, 19.40, -99.10, 62f);
        largo.agregar(40_000L, 19.41, -99.10, 62.5f);
        largo.terminar(61_000L, 19.42, -99.10, 54f);
        assertTrue(largo.esExceso());
        assertTrue(largo.descripcion().contains("tolerancia del 6 %: hasta 63.6 km/h"));
    }

    @Test public void formatoDeDuracion() {
        assertEquals("45 s", EpisodioVelocidad.duracion(45_000));
        assertEquals("1 min 25 s", EpisodioVelocidad.duracion(85_000));
    }
}
