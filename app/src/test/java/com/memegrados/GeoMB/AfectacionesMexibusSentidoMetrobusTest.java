package com.memegrados.GeoMB;

import org.junit.Test;

import java.util.Arrays;
import java.util.List;

import static org.junit.Assert.*;

/**
 * Respaldo del ruteo de Metrobús con el panel del servidor (ManifestacionesService
 * .estacionesSentidoMetrobus): solo el caso inequívoco -- cierre u obstrucción de carril con un
 * sentido explícito en estaciones nombradas tal cual -- bloquea un sentido. Caso real (ene-2027):
 * L5 Recreo, "Obstrucción de carril" + "Sin servicio en dirección a Preparatoria 1".
 */
public class AfectacionesMexibusSentidoMetrobusTest {

    private static final List<String> L5 = Arrays.asList("Preparatoria 1", "Oriente 116", "Recreo",
            "Metro Coyuya", "San Lázaro", "Río de los Remedios");

    @Test
    public void obstruccionDeCarril_conSentido_bloqueaEseSentidoEnLaEstacion() {
        String[] r = ManifestacionesService.estacionesSentidoMetrobus(5, "Obstrucción de carril", "Recreo",
                "Sin servicio en dirección a Preparatoria 1", L5);
        assertNotNull(r);
        assertEquals("preparatoria 1", r[0]);
        assertEquals(Arrays.asList("recreo"), Arrays.asList(r).subList(1, r.length));
    }

    @Test
    public void sinServicioHacia_listaDeEstaciones() {
        String[] r = ManifestacionesService.estacionesSentidoMetrobus(5, "Intervención en la estación",
                "Recreo y Metro Coyuya", "Sin servicio hacia Río de los Remedios", L5);
        assertNotNull(r);
        assertEquals("rio de los remedios", r[0]);
        assertEquals(Arrays.asList("recreo", "metro coyuya"), Arrays.asList(r).subList(1, r.length));
    }

    @Test
    public void sinSentido_retraso_ambos_rango_lineaCompleta_noBloquean() {
        assertNull(ManifestacionesService.estacionesSentidoMetrobus(5, "Obstrucción de carril", "Recreo",
                "Servicio lento", L5));
        assertNull(ManifestacionesService.estacionesSentidoMetrobus(5, "Retraso en el servicio", "Recreo",
                "Retraso en dirección a Preparatoria 1", L5));
        assertNull(ManifestacionesService.estacionesSentidoMetrobus(5, "Obstrucción de carril", "Recreo",
                "Sin servicio en ambos sentidos", L5));
        assertNull(ManifestacionesService.estacionesSentidoMetrobus(5, "Intervención en la estación",
                "Oriente 116 - Metro Coyuya", "Sin servicio en dirección a Preparatoria 1", L5));
        assertNull(ManifestacionesService.estacionesSentidoMetrobus(5, "Intervención en la estación",
                "Línea Completa", "Sin servicio en dirección a Preparatoria 1", L5));
        assertNull(ManifestacionesService.estacionesSentidoMetrobus(5, "Obstrucción de carril", "Recreo",
                "Sin servicio", L5));
    }

    @Test
    public void soloMetrobus_yEstacionDelCatalogo() {
        assertNull(ManifestacionesService.estacionesSentidoMetrobus(101, "Sin servicio", "Recreo",
                "Sin servicio en dirección a Preparatoria 1", L5));
        assertNull(ManifestacionesService.estacionesSentidoMetrobus(5, "Sin servicio", "Estación Inventada",
                "Sin servicio en dirección a Preparatoria 1", L5));
    }
}
