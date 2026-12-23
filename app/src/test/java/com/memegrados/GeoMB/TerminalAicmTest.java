package com.memegrados.GeoMB;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

public class TerminalAicmTest {
    @Test public void soloLasTerminalesDelAicm() {
        assertTrue(Planificador.esTerminalAicm("Terminal 1 AICM"));
        assertTrue(Planificador.esTerminalAicm("Terminal 2"));
        assertTrue(Planificador.esTerminalAicm("terminal 1"));
        assertFalse(Planificador.esTerminalAicm("MXB Terminal de Pasajeros"));
        assertFalse(Planificador.esTerminalAicm("Insurgentes"));
        assertFalse(Planificador.esTerminalAicm("Terminal 10"));
    }
}
