package com.memegrados.GeoMB;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;

import org.junit.Test;

import java.util.ArrayList;
import java.util.List;

public class JornadasRtTest {

    /** Línea recta norte→sur de 12 estaciones separadas ~1.1 km (índice 0 = norte). */
    private static JornadasRt.LineaEst linea(int n, double lon) {
        JornadasRt.LineaEst l = new JornadasRt.LineaEst(n);
        for (int i = 0; i < 12; i++) l.agregar("E" + n + "_" + i, 19.50 - i * 0.01, lon);
        return l;
    }

    private static List<JornadasRt.LineaEst> lineas() {
        List<JornadasRt.LineaEst> ls = new ArrayList<>();
        ls.add(linea(1, -99.12));
        ls.add(linea(2, -99.00));   // lejos: no debe votar
        return ls;
    }

    @Test
    public void aprendeExtremosYSentido() {
        JornadasRt rt = new JornadasRt();
        List<JornadasRt.LineaEst> ls = lineas();
        long t = 1_796_755_000_000L;
        // 4 unidades que bajan (norte→sur) de la estación 2 a la 9, una lectura por estación
        for (int u = 0; u < 4; u++)
            for (int i = 2; i <= 9; i++)
                rt.observar("20896", "U" + u, 19.50 - i * 0.01 + 0.0003, -99.12, ls, t + i * 60_000L);
        JornadasRt.Jornada j = rt.resultado("20896", ls);
        assertNotNull(j);
        assertEquals(1, j.linea);
        assertEquals("E1_2", j.origen);
        assertEquals("E1_9", j.destino);
    }

    @Test
    public void sinDatosSuficientesNoInventa() {
        JornadasRt rt = new JornadasRt();
        List<JornadasRt.LineaEst> ls = lineas();
        rt.observar("X", "U1", 19.47, -99.12, ls, 0);
        rt.observar("X", "U1", 19.46, -99.12, ls, 60_000);
        assertNull(rt.resultado("X", ls));
        assertNull(rt.resultado("noexiste", ls));
    }

    @Test
    public void brincoDeGpsNoCuentaComoExtremo() {
        JornadasRt rt = new JornadasRt();
        List<JornadasRt.LineaEst> ls = lineas();
        for (int u = 0; u < 3; u++)
            for (int i = 6; i >= 1; i--)   // suben (sur→norte) de 6 a 1
                rt.observar("R", "U" + u, 19.50 - i * 0.01, -99.12, ls, i * 1000L);
        rt.observar("R", "U9", 19.50 - 11 * 0.01, -99.12, ls, 9000);   // una sola lectura en la 11
        JornadasRt.Jornada j = rt.resultado("R", ls);
        assertNotNull(j);
        assertEquals("E1_6", j.origen);
        assertEquals("E1_1", j.destino);
    }

    @Test
    public void persisteEnJson() {
        JornadasRt rt = new JornadasRt();
        List<JornadasRt.LineaEst> ls = lineas();
        for (int u = 0; u < 4; u++)
            for (int i = 2; i <= 9; i++)
                rt.observar("20896", "U" + u, 19.50 - i * 0.01, -99.12, ls, i * 1000L);
        JornadasRt otro = new JornadasRt();
        otro.deJson(rt.aJson());
        JornadasRt.Jornada j = otro.resultado("20896", ls);
        assertNotNull(j);
        assertEquals("E1_9", j.destino);
    }
}
