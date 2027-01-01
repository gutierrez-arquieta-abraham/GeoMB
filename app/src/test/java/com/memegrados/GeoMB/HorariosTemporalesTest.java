package com.memegrados.GeoMB;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;

import org.junit.After;
import org.junit.Test;

import java.util.Calendar;
import java.util.Collections;

/** Horarios especiales del panel (/data/horarios_temporales.json) encima de assets/horarios.json. */
public class HorariosTemporalesTest {

    private static final String JSON = "{\"actualizado\":1,\"servicios\":["
            + "{\"fecha\":\"2026-12-31\",\"linea\":101,\"terminal\":\"Ojo de Agua\",\"prim\":\"04:00\",\"ult\":\"00:39\"},"
            + "{\"fecha\":\"2026-12-31\",\"linea\":101,\"terminal\":\"Ciudad Azteca\",\"prim\":\"04:46\",\"ult\":\"01:25\"},"
            + "{\"fecha\":\"2026-12-31\",\"linea\":201,\"terminal\":\"\",\"prim\":\"07:00\",\"ult\":\"23:00\"},"
            + "{\"fecha\":\"2026-12-31\",\"linea\":102,\"terminal\":\"La Quebrada\",\"prim\":\"4:59\",\"ult\":\"00:55\"}]}";

    private static Calendar dia(int y, int m, int d) {
        Calendar c = Calendar.getInstance();
        c.clear();
        c.set(y, m - 1, d, 12, 0);
        return c;
    }

    @After
    public void limpiar() { HorariosTemporales.fijar(Collections.emptyMap()); }

    @Test
    public void reemplazaIdaYRegresoPorTerminalDeSalida() throws Exception {
        HorariosTemporales.fijar(HorariosTemporales.parsear(JSON));
        // ruta de la app: origen Ciudad Azteca (ida) -> destino Ojo de Agua (regreso)
        Horarios.Ruta r = new Horarios.Ruta(101, new int[]{101}, "MXB Ciudad Azteca", "MXB Ojo de Agua", false, null, null);
        assertEquals("Ida 04:46–01:25 · Regreso 04:00–00:39", Horarios.textoHoy(r, dia(2026, 12, 31)));
        // otro día: sin cambios (esta ruta de prueba no trae horario propio)
        assertNull(Horarios.textoHoy(r, dia(2027, 1, 2)));
        assertTrue(HorariosTemporales.hayPara(101, dia(2026, 12, 31)));
        assertFalse(HorariosTemporales.hayPara(103, dia(2026, 12, 31)));
    }

    @Test
    public void sinTerminalValeParaLosDosSentidos() throws Exception {
        HorariosTemporales.fijar(HorariosTemporales.parsear(JSON));
        Horarios.Ruta r = new Horarios.Ruta(201, new int[]{201}, "Santa Clara", "La Cañada", false, null, null);
        assertEquals("Ida 07:00–23:00 · Regreso 07:00–23:00", Horarios.textoHoy(r, dia(2026, 12, 31)));
    }

    @Test
    public void rutaCuyaTerminalNoCasaNoCambia() throws Exception {
        HorariosTemporales.fijar(HorariosTemporales.parsear(JSON));
        Horarios.Ventana[] base = {new Horarios.Ventana(300, 1200), null};
        Horarios.Ruta corta = new Horarios.Ruta(101, new int[]{101}, "Central de Abastos", "Ecatepec", false, null, null);
        assertSame(base, HorariosTemporales.aplicar(corta, dia(2026, 12, 31), base));
        // la hora mal escrita ("4:59") se ignora: L2 sin cambios
        Horarios.Ruta l2 = new Horarios.Ruta(102, new int[]{102}, "Las Américas", "La Quebrada", false, null, null);
        assertSame(base, HorariosTemporales.aplicar(l2, dia(2026, 12, 31), base));
    }

    @Test
    public void conservaElSentidoQueNoMenciona() throws Exception {
        HorariosTemporales.fijar(HorariosTemporales.parsear("{\"servicios\":[{\"fecha\":\"2026-12-31\",\"linea\":101,"
                + "\"terminal\":\"ojo de agua\",\"prim\":\"04:00\",\"ult\":\"00:39\"}]}"));
        Horarios.Ventana ida = new Horarios.Ventana(270, 1380);
        Horarios.Ruta r = new Horarios.Ruta(101, new int[]{101}, "Ciudad Azteca", "Ojo de Agua", false, null, null);
        Horarios.Ventana[] v = HorariosTemporales.aplicar(r, dia(2026, 12, 31), new Horarios.Ventana[]{ida, null});
        assertSame(ida, v[0]);
        assertEquals(240, v[1].prim);
        assertEquals(39, v[1].ult);
    }
}
