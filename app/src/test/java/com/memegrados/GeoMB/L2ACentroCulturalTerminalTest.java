package com.memegrados.GeoMB;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

/** L2A: Libertadores de América NO es terminal (el circuito vuelve a Las Américas) y Centro Cultural
 *  suena en el andén aunque el GPS se desvíe, pero no en la calle del norte (sentido contrario). */
public class L2ACentroCulturalTerminalTest {
    // Cabecera de Centro Cultural en AndenesMxb: {línea, lat, lon, ax, ay, limIzq}
    private static final double[] CC = {112, 19.579027, -99.022646, 0.8988, -0.4384, 8};
    // Puntos a la izquierda del sentido A (norte), a ~13 m: GPS desviado en el andén, o la calle del norte.
    private static final double LAT_13M_IZQ = 19.579027 + 13 * 0.8988 / 111320.0;
    private static final double LON_13M_IZQ = -99.022646 + 13 * 0.4384 / (111320.0 * Math.cos(Math.toRadians(19.579027)));

    @Test public void libertadoresNoEsTerminalDeL2A() {
        assertFalse(Planificador.esTerminalDe(112, "MXB Libertadores de América"));
        assertTrue(Planificador.esTerminalDe(112, "MXB Las Américas"));
    }

    @Test public void sinRumboSeQuedaElLimiteDe8m() {
        assertTrue(Planificador.fueraPorLimiteLateral(CC, LAT_13M_IZQ, LON_13M_IZQ, Float.NaN));
        assertFalse(Planificador.fueraPorLimiteLateral(CC, 19.579027, -99.022646, Float.NaN));
    }

    @Test public void aFavorDelAndenCuentaConGpsDesviado() {
        float rumboA = (float) Math.toDegrees(Math.atan2(0.8988, -0.4384));   // hacia el sentido A (ESE)
        assertFalse(Planificador.fueraPorLimiteLateral(CC, LAT_13M_IZQ, LON_13M_IZQ, rumboA));
    }

    @Test public void aContraflujoEnLaCalleDelNorteNoCuenta() {
        float rumboB = (float) Math.toDegrees(Math.atan2(-0.8988, 0.4384));   // sentido contrario (ONO)
        assertTrue(Planificador.fueraPorLimiteLateral(CC, LAT_13M_IZQ, LON_13M_IZQ, rumboB));
    }
}
