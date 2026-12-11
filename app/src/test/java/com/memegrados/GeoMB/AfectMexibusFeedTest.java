package com.memegrados.GeoMB;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import java.util.List;
import org.junit.Test;

/** Casos reales del histórico de los feeds de Mexibús/Mexicable (dic-2026). */
public class AfectMexibusFeedTest {

    @Test
    public void l3_bloqueoConCircuitosYEmoji_esServicioParcialConTramos() {
        List<AfectMexibusFeed.Afect> r = AfectMexibusFeed.parsePost(
                "#MexibusLinea3, debido a bloqueo por manifestantes a la altura de Palacio Municipal, "
                + "se realizan circuitos:\n🚍 Chimalhuacán - Sor Juana\n🚍 Pantitlan - Adolfo López Mateos", 0);
        assertEquals(1, r.size());
        assertEquals(103, r.get(0).linea);
        assertEquals("Servicio parcial", r.get(0).estado);
        assertEquals(2, r.get(0).circuito.size());
    }

    @Test
    public void promocionesDeMexicable_noSonAfectacion() {
        assertTrue(AfectMexibusFeed.parsePost("¡Cumplimos 10 años conectando historias ! GRACIAS por tu "
                + "confianza diaria. Seguiremos trabajando para darte el viaje que mereces. #Mexicable L1", 0).isEmpty());
        assertTrue(AfectMexibusFeed.parsePost("Santa regresa este año del 12 al 25 de Diciembre al Pasaje "
                + "Comercial Mexicable en la Estación 4 Tablas del Pozo", 0).isEmpty());
    }

    @Test
    public void avisoRealDeMexicable_siSeDetecta() {
        List<AfectMexibusFeed.Afect> r = AfectMexibusFeed.parsePost(
                "La Línea Roja de #Mexicable iniciará este 18 de Julio su #MantenimientoAnual", 0);
        assertEquals(1, r.size());
        assertEquals(201, r.get(0).linea);
    }

    @Test
    public void feedL1_transitoCordial_nada_yBloqueo_siAfecta() {
        assertTrue(AfectMexibusFeed.parsePost("17:38\nINSURGENTES\nTránsito cordial", 101).isEmpty());
        assertEquals(101, AfectMexibusFeed.parsePost("17:58 Bloqueo en Adolfo López", 101).get(0).linea);
    }
}
