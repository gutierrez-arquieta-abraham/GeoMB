package com.memegrados.GeoMB;

import static org.junit.Assert.*;

import org.junit.Test;

/** Ligas de Google Drive → liga directa y permanente de la imagen. */
public class CartaUnidadUrlDirectaTest {
    private static final String ID = "1fBQgS0RdMVM6QwWykD3pf-9_j0vMl0aB";
    private static final String DIRECTA = "https://lh3.googleusercontent.com/d/" + ID + "=w1080";

    @Test public void ligaDeCompartir() {
        assertEquals(DIRECTA, CartaUnidad.urlDirecta("https://drive.google.com/file/d/" + ID + "/view?usp=sharing"));
        assertEquals(DIRECTA, CartaUnidad.urlDirecta("https://drive.google.com/file/d/" + ID + "/view?usp=drive_link"));
    }

    @Test public void ligaDelVisorConSesion() {
        assertEquals(DIRECTA, CartaUnidad.urlDirecta("https://lh3.google.com/u/0/d/" + ID + "=w880-h835-iv1?auditContext=prefetch"));
    }

    @Test public void ligasConId() {
        assertEquals(DIRECTA, CartaUnidad.urlDirecta("https://drive.google.com/open?id=" + ID));
        assertEquals(DIRECTA, CartaUnidad.urlDirecta("https://drive.google.com/uc?export=view&id=" + ID));
    }

    @Test public void otrasLigasNoCambian() {
        String fb = "https://live.staticflickr.com/8529/8684509316_3864beefd4.jpg";
        assertEquals(fb, CartaUnidad.urlDirecta(fb));
        String visor = "https://drive.google.com/u/0/drive-viewer/AKGpihaOBv-nv61P7knbeLn=s1600-rw-v1";
        assertEquals(visor, CartaUnidad.urlDirecta(visor));
    }

    @Test public void respaldoUc() {
        assertEquals("https://drive.google.com/uc?export=view&id=" + ID, CartaUnidad.urlDriveUc(DIRECTA));
        assertNull(CartaUnidad.urlDriveUc("https://example.com/a.jpg"));
    }
}
