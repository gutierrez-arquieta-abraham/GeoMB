package com.memegrados.GeoMB;

import static org.junit.Assert.*;

import org.junit.Test;

import java.util.Arrays;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/** Interpretación de avisos reales del Estado del Servicio (L4 y L1). */
public class ManifestacionesInterpretacionL1L4Test {

    private static final List<Estacion> L1 = Arrays.asList(
            new Estacion("Indios Verdes", 0, 0), new Estacion("Dep. 18 Mzo", 0, 0), new Estacion("Euzkaro", 0, 0),
            new Estacion("Potrero", 0, 0), new Estacion("La Raza", 0, 0), new Estacion("Circuito", 0, 0),
            new Estacion("San Simón", 0, 0), new Estacion("Manuel González", 0, 0), new Estacion("Buenavista", 0, 0));

    @Test public void l4RutaAicmHastaDefensoria_siguenConServicioDefensoriaYVocacional5() {
        Set<String> r = ManifestacionesService.rangoPorServicios(4, "Plaza de la República - Vocacional 5");
        Set<String> cerradas = ManifestacionesService.quitarAlcanzadosPorHasta(4, r,
                "Por manifestantes, Servicio Ruta Sur con desvío por Linea 3, Ruta AICM hasta defensoría Publica");
        assertEquals(new LinkedHashSet<>(Arrays.asList(
                Planificador.norm("Plaza de la República"), Planificador.norm("Amajac"))), cerradas);
    }

    @Test public void l4SinHasta_cierraElTramoCompleto() {
        Set<String> r = ManifestacionesService.rangoPorServicios(4, "Plaza de la República - Vocacional 5");
        assertEquals(r, ManifestacionesService.quitarAlcanzadosPorHasta(4, r, "Por manifestantes"));
    }

    @Test public void gonzalesConS_resuelveAManuelGonzalez() {
        assertArrayEquals(new int[]{0, 7},
                ManifestacionesService.rangoEstacionesCerradas("Indios Verdes - Manuel Gonzáles", L1));
    }

    @Test public void tramoDeLaExplicacion() {
        assertEquals("Indios Verdes - Manuel González", ManifestacionesService.tramoSinServicioEnTexto(
                "Por manifestación sin servicio de Indios Verdes a Manuel González en ambos sentidos"));
        assertArrayEquals(new int[]{0, 7}, ManifestacionesService.rangoEstacionesCerradas(
                ManifestacionesService.tramoSinServicioEnTexto("Sin servicio de Indios Verdes a Manuel Gonzáles."), L1));
        assertNull(ManifestacionesService.tramoSinServicioEnTexto("Retraso en el servicio por manifestantes"));
    }
}
