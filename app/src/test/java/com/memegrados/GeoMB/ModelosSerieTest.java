package com.memegrados.GeoMB;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;

import org.junit.Test;

public class ModelosSerieTest {
    @Test public void rangos23y33MandanSobreElCatalogo() {
        assertEquals("CE4-17M", Modelos.empresaPorSerie(2301, "CE4-17M"));
        assertEquals("CE4-17M", Modelos.empresaPorSerie(3340, "TSAJJ"));
        assertEquals("TSAJJ", Modelos.empresaPorSerie(2341, Modelos.SIN_ASIGNAR));
        assertEquals("TSAJJ", Modelos.empresaPorSerie(3353, "CTT"));
        assertEquals("CTT", Modelos.empresaPorSerie(2361, null));
        assertEquals("CTT", Modelos.empresaPorSerie(3380, null));
        assertEquals("COPSA", Modelos.empresaPorSerie(2381, null));
        assertEquals("COPSA", Modelos.empresaPorSerie(2399, null));
    }
    @Test public void serie93SoloLlenaHuecos() {
        assertNull(Modelos.empresaPorSerie(9301, "TSAJJ"));      // confirmada con foto
        assertNull(Modelos.empresaPorSerie(9379, "COPSA"));
        assertEquals("CE4-17M", Modelos.empresaPorSerie(9310, Modelos.SIN_ASIGNAR));
        assertEquals("TSAJJ", Modelos.empresaPorSerie(9345, Modelos.SIN_ASIGNAR));
        assertEquals("CTT", Modelos.empresaPorSerie(9365, Modelos.SIN_ASIGNAR));
        assertEquals("COPSA", Modelos.empresaPorSerie(9390, Modelos.SIN_ASIGNAR));
    }
    @Test public void otrasSeriesNoCambian() {
        assertNull(Modelos.empresaPorSerie(2300, null));
        assertNull(Modelos.empresaPorSerie(9401, null));
    }
    @Test public void ce4ConfirmadasYSeries3y13() {
        assertEquals("CE4-17M", Modelos.empresaPorSerie(321, null));
        assertEquals("CE4-17M", Modelos.empresaPorSerie(1314, null));
        assertEquals("CE4-17M", Modelos.empresaPorSerie(3305, "TSAJJ"));
        assertEquals("CTT", Modelos.empresaPorSerie(365, null));
        assertEquals("TSAJJ", Modelos.empresaPorSerie(1345, null));
        assertNull(Modelos.empresaPorSerie(300, null));
        assertNull(Modelos.empresaPorSerie(401, null));
    }
}
