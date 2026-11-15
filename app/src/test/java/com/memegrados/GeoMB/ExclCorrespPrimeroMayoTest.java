package com.memegrados.GeoMB;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

public class ExclCorrespPrimeroMayoTest {
    @Test public void primeroDeMayoL2NoConectaConL1() {
        String l2 = Planificador.norm("MXB 1° de Mayo");
        assertTrue(Planificador.excluidoCorresp(l2, Planificador.norm("MXB 1ro de Mayo")));
        assertTrue(Planificador.excluidoCorresp(Planificador.norm("MXB 1ro de Mayo"), l2));
        assertTrue(Planificador.excluidoCorresp(Planificador.norm("1° de Mayo"), Planificador.norm("MXB Hospital")));
        // El cruce real L1↔L2 sigue permitido.
        assertFalse(Planificador.excluidoCorresp(Planificador.norm("MXB 1ro de Mayo"), Planificador.norm("MXB Las Américas")));
    }
}
