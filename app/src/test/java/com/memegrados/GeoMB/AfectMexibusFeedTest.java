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

    @Test
    public void extensionDeServicio_esInformativa_noCierraLaLinea() {
        List<AfectMexibusFeed.Afect> r = AfectMexibusFeed.parsePost("#MexibusLinea1 Por fin de año se extiende el "
                + "horario de servicio hasta las 02:00 h; el cierre de estaciones será a la 01:30.", 0);
        assertEquals(1, r.size());
        assertEquals(101, r.get(0).linea);
        assertEquals("Horario extendido", r.get(0).estado);
        assertTrue(AfectMexibusFeed.esInformativo(r.get(0).estado));
        r = AfectMexibusFeed.parsePost("#MexibusLinea4 Horario especial por día festivo: de 6:00 a 22:00 h.", 0);
        assertEquals("Horario especial", r.get(0).estado);
    }

    @Test
    public void avisosDeHorarioGenerales_mexibusYMexicable() {
        List<AfectMexibusFeed.Afect> r = AfectMexibusFeed.parsePost("👉 Te compartimos los horarios de servicio que "
                + "brindarán el #Mexicable y #Mexibús para este Jueves 31 de Diciembre y Viernes 1 de Enero del 2027.", 0);
        assertEquals(9, r.size());
        assertEquals("Horario especial", r.get(0).estado);
        r = AfectMexibusFeed.parsePost("Estimado usuario - Te recordamos que este próximo jueves #31deDiciembre y "
                + "viernes #1deEnero operaremos en horario reducido¡¡ 07:00 - 23:00hrs", 201);
        assertEquals(2, r.size());
        assertEquals("Horario reducido", r.get(0).estado);
    }

    @Test
    public void imagenSoloDeNuestroServidor() {
        String ok = "/data/imagen_aviso/" + "a".repeat(40) + ".jpg";
        assertEquals(ok, Manifestaciones.Afectacion.imagenSegura(ok));
        assertEquals("", Manifestaciones.Afectacion.imagenSegura("https://pbs.twimg.com/media/X.jpg"));
        assertEquals("", Manifestaciones.Afectacion.imagenSegura("/data/imagen_aviso/../x.jpg"));
    }
}
