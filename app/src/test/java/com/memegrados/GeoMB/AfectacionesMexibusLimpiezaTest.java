package com.memegrados.GeoMB;

import static org.junit.Assert.assertEquals;

import org.junit.Test;

public class AfectacionesMexibusLimpiezaTest {
    @Test public void lugarSinPrefijoEstacion() {
        assertEquals("Nuevo Laredo", TextoAfectacion.limpiarLugar("la estación Nuevo Laredo"));
        assertEquals("Río Churubusco", TextoAfectacion.limpiarLugar("Río Churubusco"));
    }

    @Test public void infoSinHoraInicial() {
        assertEquals("debido al intenso tráfico en la zona de Río Churubusco",
                TextoAfectacion.limpiarInfo("2:32 p.m.  , debido al intenso tráfico en la zona de Río Churubusco"));
        assertEquals("Sin servicio en ambos sentidos", TextoAfectacion.limpiarInfo("Sin servicio en ambos sentidos"));
    }
}
