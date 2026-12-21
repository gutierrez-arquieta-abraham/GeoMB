package com.memegrados.GeoMB;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;

import com.google.android.gms.maps.model.LatLng;

import org.json.JSONArray;
import org.json.JSONObject;
import org.junit.Test;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.List;

/**
 * Dirección = terminal del SERVICIO que te lleva sin bajarte y termina más cerca de donde bajas
 * (pedido del usuario), con los datos REALES de assets (lineas.json y horarios.json). Sin filtro de
 * horario (momento null): las rutas de prueba no cargan sus ventanas.
 */
public class HorariosTerminalServicioTest {

    private static String leer(String archivo) throws Exception {
        return new String(Files.readAllBytes(Paths.get("src/main/assets/" + archivo)), StandardCharsets.UTF_8);
    }

    private static Linea linea(int numero) throws Exception {
        JSONArray ls = new JSONObject(leer("lineas.json")).getJSONArray("lineas");
        for (int k = 0; k < ls.length(); k++) {
            JSONObject l = ls.getJSONObject(k);
            if (l.getInt("numero") != numero) continue;
            List<Estacion> est = new ArrayList<>();
            JSONArray es = l.getJSONArray("estaciones");
            for (int j = 0; j < es.length(); j++) {
                JSONObject e = es.getJSONObject(j);
                est.add(new Estacion(e.getString("n"), e.getDouble("lat"), e.getDouble("lon")));
            }
            return new Linea(numero, "L" + numero, "#D40D0D", est, new ArrayList<LatLng>());
        }
        throw new AssertionError("sin línea " + numero);
    }

    private static List<Horarios.Ruta> rutas(int numero) throws Exception {
        JSONArray rs = new JSONObject(leer("horarios.json")).getJSONArray("rutas");
        List<Horarios.Ruta> res = new ArrayList<>();
        for (int k = 0; k < rs.length(); k++) {
            JSONObject r = rs.getJSONObject(k);
            if (r.getInt("linea") != numero) continue;
            JSONArray ln = r.optJSONArray("lineas");
            int[] lineas = new int[ln == null ? 1 : ln.length()];
            if (ln == null) lineas[0] = numero; else for (int j = 0; j < ln.length(); j++) lineas[j] = ln.getInt(j);
            res.add(new Horarios.Ruta(numero, lineas, r.getString("origen"), r.getString("destino"),
                    r.optBoolean("mixta", false), r.optString("variante", null), null));
        }
        return res;
    }

    @Test
    public void deportivoAHamburgoVaDireccionInsurgentes() throws Exception {
        assertEquals("Insurgentes", Horarios.terminalServicio(linea(1), rutas(1), "Dep. 18 Mzo", "Hamburgo", null));
    }

    @Test
    public void chilpancingoACircuitoVaDireccionIndiosVerdes() throws Exception {
        // Buenavista–El Caminero se queda en Buenavista: no llega a Circuito.
        assertEquals("Indios Verdes", Horarios.terminalServicio(linea(1), rutas(1), "Chilpancingo", "Circuito", null));
    }

    @Test
    public void chilpancingoABuenavistaVaDireccionBuenavista() throws Exception {
        assertEquals("Buenavista", Horarios.terminalServicio(linea(1), rutas(1), "Chilpancingo", "Buenavista", null));
    }

    @Test
    public void haciaElSurMasAllaDeDrGalvezVaAElCaminero() throws Exception {
        assertEquals("El Caminero", Horarios.terminalServicio(linea(1), rutas(1), "Insurgentes", "La Joya", null));
    }

    @Test
    public void sinServicioQueCubraDevuelveNull() throws Exception {
        assertNull(Horarios.terminalServicio(linea(1), new ArrayList<Horarios.Ruta>(), "Chilpancingo", "Circuito", null));
        assertNull(Horarios.terminalServicio(linea(1), rutas(1), "Chilpancingo", "Chilpancingo", null));
    }
}
