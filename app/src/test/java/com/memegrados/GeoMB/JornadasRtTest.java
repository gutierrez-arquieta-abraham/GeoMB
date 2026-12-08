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

    @Test
    public void parejaYTerminalesAcortanElAprendizaje() {
        JornadasRt rt = new JornadasRt();
        List<JornadasRt.LineaEst> ls = lineas();
        // 20895 baja (índices 3→7) y 20896 sube (8→4): ninguna se vio en una terminal
        for (int u = 0; u < 2; u++)
            for (int i = 3; i <= 7; i++) rt.observar("20895", "A" + u, 19.50 - i * 0.01, -99.12, ls, i * 1000L);
        for (int u = 0; u < 2; u++)
            for (int i = 8; i >= 4; i--) rt.observar("20896", "B" + u, 19.50 - i * 0.01, -99.12, ls, i * 1000L);
        java.util.Map<Integer, java.util.Set<String>> term = new java.util.HashMap<>();
        term.put(1, new java.util.HashSet<>(java.util.Arrays.asList("E1_1", "E1_10")));
        JornadasRt.Jornada ida = rt.resultado("20895", ls, term);
        JornadasRt.Jornada vuelta = rt.resultado("20896", ls, term);
        assertNotNull(ida);
        assertNotNull(vuelta);
        // extremos de las dos (3..8) estirados a las terminales conocidas E1_1 y E1_10
        assertEquals("E1_1", ida.origen);
        assertEquals("E1_10", ida.destino);
        assertEquals("E1_10", vuelta.origen);
        assertEquals("E1_1", vuelta.destino);
    }

    @Test
    public void sentidoDeLaParejaCuandoElPropioNoSeSabe() {
        JornadasRt rt = new JornadasRt();
        List<JornadasRt.LineaEst> ls = lineas();
        for (int u = 0; u < 3; u++)
            for (int i = 2; i <= 8; i++) rt.observar("101", "A" + u, 19.50 - i * 0.01, -99.12, ls, i * 1000L);
        // 102: 6 unidades detenidas (sin avance) en distintas estaciones
        for (int i = 2; i <= 7; i++) { rt.observar("102", "B" + i, 19.50 - i * 0.01, -99.12, ls, 1); rt.observar("102", "B" + i, 19.50 - i * 0.01, -99.12, ls, 2); }
        JornadasRt.Jornada j = rt.resultado("102", ls, null);
        assertNotNull(j);
        assertEquals("E1_2", j.destino);   // va al revés que la 101
    }

    @Test
    public void circuitoEmergenteSeBorraAlDiaSiguiente() {
        JornadasRt rt = new JornadasRt();
        List<JornadasRt.LineaEst> ls = lineas();
        long hoy = 1_796_755_000_000L;   // 8-dic-2026 ~13:00 CDMX
        for (int u = 0; u < 4; u++)
            for (int i = 2; i <= 9; i++) rt.observar("20896", "U" + u, 19.50 - i * 0.01, -99.12, ls, hoy + i * 1000L);
        assertNotNull(rt.resultado("20896", ls));
        rt.observar("20896", "U0", 19.45, -99.12, ls, hoy + 24L * 3600 * 1000);   // mañana: una sola lectura
        assertNull(rt.resultado("20896", ls));
    }
}
