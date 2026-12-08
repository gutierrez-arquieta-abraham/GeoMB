package com.memegrados.GeoMB;

import android.content.Context;
import android.content.SharedPreferences;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Jornada (línea, estación inicial y final) de cada route_id del tiempo real, para que las unidades
 * tengan LETRERO aunque el servidor no mande su destino. Se resuelve, en orden:
 * <ol>
 *   <li>lo que ya trae la unidad (el servidor la interpretó);</li>
 *   <li>el catálogo de rutas de la app ({@link RutasRepository}: servidor → Sonda → assets/routes.json);</li>
 *   <li>{@code assets/jornadas.json}: TODAS las rutas del GTFS estático de Sonda (incluye las que el
 *       catálogo del servidor aún no trae, p. ej. L4 26268–26271 y 27371/27372);</li>
 *   <li>lo APRENDIDO del propio tiempo real ({@link JornadasRt}) para los route_id que no vienen en
 *       ningún catálogo: los CIRCUITOS EMERGENTES por manifestaciones (L1 20895/20896/20909/20910 el
 *       8-dic-2026). Se borra cada día y se reaprende en 1–2 min.</li>
 * </ol>
 * Se llama en cada lectura del feed (hilo de fondo de {@link RealtimeRepository}); lo aprendido se
 * guarda en SharedPreferences cada {@link #GUARDAR_CADA_MS}.
 */
final class Jornadas {

    private Jornadas() {}

    private static final String PREFS = "jornadas_rt";
    private static final String KEY = "estado";
    private static final long GUARDAR_CADA_MS = 60_000;

    private static Map<String, String[]> estatico;          // route_id → {linea, origen, destino}
    /** Semillas: jornadas aprendidas del tiempo real al generar el asset ("aprendidas" de jornadas.json),
     *  para que un teléfono recién instalado no espere a aprenderlas. Lo aprendido en el teléfono gana. */
    private static Map<String, String[]> semillas;
    /** Día (yyyy-MM-dd, CDMX) en que se tomaron las semillas: los circuitos emergentes solo valen ese día. */
    private static String fechaSemillas;
    /** Línea → estaciones terminales de alguna ruta del GTFS estático ("terminales" de jornadas.json). */
    private static Map<Integer, java.util.Set<String>> terminales;
    private static JornadasRt aprendido;
    private static List<JornadasRt.LineaEst> lineas;
    private static long ultimoGuardado;

    /** Devuelve la lista con línea/origen/destino completados donde faltaban (y aprende de ella). */
    static synchronized List<UnidadReal> completar(Context ctx, List<UnidadReal> lista) {
        if (ctx == null || lista == null || lista.isEmpty()) return lista;
        cargar(ctx);
        long ahora = System.currentTimeMillis();
        // 1) aprender de las unidades cuyo route_id no está en ningún catálogo
        if (lineas != null && !lineas.isEmpty()) {
            for (UnidadReal u : lista) {
                if (u.ruta == null || u.ruta.isEmpty() || deCatalogo(u.ruta) != null) continue;
                if (u.destino != null && !u.destino.isEmpty()) continue;
                boolean guardada;
                try { guardada = Patios.guardada(u); } catch (Exception e) { guardada = false; }
                if (guardada) continue;
                aprendido.observar(u.ruta, u.numero, u.posicion.latitude, u.posicion.longitude, lineas, ahora);
            }
            if (ahora - ultimoGuardado > GUARDAR_CADA_MS) {
                aprendido.purgar(ahora);
                ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putString(KEY, aprendido.aJson()).apply();
                ultimoGuardado = ahora;
            }
        }
        // 2) completar
        List<UnidadReal> res = new ArrayList<>(lista.size());
        for (UnidadReal u : lista) {
            if (u.ruta == null || u.ruta.isEmpty() || (u.destino != null && !u.destino.isEmpty() && u.linea != null)) {
                res.add(u);
                continue;
            }
            String[] j = resolver(u.ruta);
            if (j == null) { res.add(u); continue; }
            Integer linea = u.linea;
            if (linea == null) { try { int n = Integer.parseInt(j[0]); if (n >= 1 && n <= 7) linea = n; } catch (NumberFormatException ignore) {} }
            String origen = u.origen != null && !u.origen.isEmpty() ? u.origen : j[1];
            String destino = u.destino != null && !u.destino.isEmpty() ? u.destino : j[2];
            res.add(new UnidadReal(u.numero, linea, destino, origen, u.ruta, u.empresa, u.marca, u.modelo,
                    u.placa, u.posicion.latitude, u.posicion.longitude, u.rumbo, u.velMs, u.timestamp));
        }
        return res;
    }

    /** true si el route_id es un CIRCUITO EMERGENTE (manifestaciones): no viene en el catálogo de rutas ni en
     *  el GTFS estático, y su jornada se aprendió del tiempo real (o de la semilla del día). */
    static synchronized boolean esCircuitoEmergente(String ruta) {
        if (ruta == null || ruta.isEmpty() || RutasRepository.porRouteId(ruta) != null) return false;
        if (estatico == null || estatico.containsKey(ruta)) return false;
        return resolver(ruta) != null;
    }

    /** {linea, origen, destino} de un route_id, o null si no se sabe todavía. */
    static synchronized String[] resolver(String ruta) {
        String[] c = deCatalogo(ruta);
        if (c != null) return c;
        if (aprendido != null && lineas != null) {
            JornadasRt.Jornada j = aprendido.resultado(ruta, lineas, terminales);
            if (j != null) return new String[]{String.valueOf(j.linea), j.origen, j.destino};
        }
        if (semillas == null || fechaSemillas == null || !fechaSemillas.equals(hoyCdmx())) return null;
        return semillas.get(ruta);
    }

    private static String[] deCatalogo(String ruta) {
        Ruta r = RutasRepository.porRouteId(ruta);
        if (r != null && r.destino != null && !r.destino.isEmpty())
            return new String[]{String.valueOf(r.linea), r.origen, r.destino};
        return estatico != null ? estatico.get(ruta) : null;
    }

    private static String hoyCdmx() {
        java.text.SimpleDateFormat f = new java.text.SimpleDateFormat("yyyy-MM-dd", java.util.Locale.ROOT);
        f.setTimeZone(java.util.TimeZone.getTimeZone("America/Mexico_City"));
        return f.format(new java.util.Date());
    }

    private static void leer(JSONObject o, Map<String, String[]> m) throws org.json.JSONException {
        if (o == null) return;
        java.util.Iterator<String> it = o.keys();
        while (it.hasNext()) {
            String k = it.next();
            JSONArray a = o.getJSONArray(k);
            m.put(k, new String[]{String.valueOf(a.optInt(0)), a.optString(1), a.optString(2)});
        }
    }

    private static void cargar(Context ctx) {
        if (estatico == null) {
            Map<String, String[]> m = new HashMap<>(), sem = new HashMap<>();
            try (BufferedReader br = new BufferedReader(new InputStreamReader(
                    ctx.getAssets().open("jornadas.json"), StandardCharsets.UTF_8))) {
                StringBuilder sb = new StringBuilder();
                String ln;
                while ((ln = br.readLine()) != null) sb.append(ln).append('\n');
                JSONObject raiz = new JSONObject(sb.toString());
                leer(raiz.optJSONObject("rutas"), m);
                leer(raiz.optJSONObject("aprendidas"), sem);
                fechaSemillas = raiz.optString("fecha", null);
                JSONObject te = raiz.optJSONObject("terminales");
                Map<Integer, java.util.Set<String>> tm = new HashMap<>();
                if (te != null) {
                    java.util.Iterator<String> it = te.keys();
                    while (it.hasNext()) {
                        String k = it.next();
                        JSONArray a = te.getJSONArray(k);
                        java.util.Set<String> set = new java.util.HashSet<>();
                        for (int i = 0; i < a.length(); i++) set.add(a.optString(i));
                        tm.put(Integer.parseInt(k), set);
                    }
                }
                terminales = tm;
            } catch (Exception e) {
                // sin el asset: solo catálogo del servidor + lo aprendido
            }
            estatico = m;
            semillas = sem;
        }
        if (aprendido == null) {
            aprendido = new JornadasRt();
            SharedPreferences sp = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
            aprendido.deJson(sp.getString(KEY, null));
            ultimoGuardado = System.currentTimeMillis();
        }
        if (lineas == null || lineas.isEmpty()) {
            List<JornadasRt.LineaEst> ls = new ArrayList<>();
            try {
                for (int n = 1; n <= 7; n++) {
                    Linea l = GtfsRepository.porNumero(ctx, n);
                    if (l == null) continue;
                    JornadasRt.LineaEst le = new JornadasRt.LineaEst(n);
                    for (Estacion e : l.estaciones)
                        if (!e.soloMapa && e.posicion != null)
                            le.agregar(Planificador.sinMxb(e.nombre), e.posicion.latitude, e.posicion.longitude);
                    ls.add(le);
                }
            } catch (Exception e) {
                // datos de líneas aún no disponibles: se reintenta en la siguiente lectura
            }
            lineas = ls;
        }
    }
}
