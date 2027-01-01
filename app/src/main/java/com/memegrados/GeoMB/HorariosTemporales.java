package com.memegrados.GeoMB;

import android.content.Context;
import android.content.SharedPreferences;

import org.json.JSONArray;
import org.json.JSONObject;

import java.text.Normalizer;
import java.util.ArrayList;
import java.util.Calendar;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Horarios especiales publicados desde el panel del servidor (GET /data/horarios_temporales.json):
 * los lee la IA de la imagen de un aviso («Te compartimos los horarios de servicio…», fin de año,
 * festivos) y el admin los revisa y aprueba antes de publicarlos.
 *
 * <p>Cada servicio dice fecha, línea, terminal de SALIDA (vacía = toda la línea, p. ej. Mexicable)
 * y primera/última salida. {@link #aplicar} lo pone en lugar del horario de assets/horarios.json
 * SOLO ese día y solo en las rutas de esa línea cuya terminal casa: desde el origen de la ruta es
 * la «ida», desde el destino el «regreso». Las demás rutas (vueltas cortas, otras líneas) no
 * cambian. Se guarda en preferencias para que funcione sin conexión.
 */
public final class HorariosTemporales {

    private static final String PREFS = "horarios_temporales";
    private static final String K_JSON = "json";
    private static final ExecutorService EXEC = Executors.newSingleThreadExecutor();
    private static final long MIN_ENTRE_DESCARGAS_MS = 10 * 60_000L;

    /** Un horario especial: {@code terminal} vacía = vale para los dos sentidos de toda la ruta. */
    static final class Svc {
        final int linea;
        final String terminal;
        final int prim, ult;
        Svc(int linea, String terminal, int prim, int ult) {
            this.linea = linea; this.terminal = terminal; this.prim = prim; this.ult = ult;
        }
    }

    /** fecha "AAAA-MM-DD" -> servicios de ese día. */
    private static volatile Map<String, List<Svc>> POR_FECHA = Collections.emptyMap();
    private static volatile boolean cargado = false;
    private static volatile long ultimaDescarga = 0;

    private HorariosTemporales() {}

    /** Carga lo guardado (sin red). Idempotente. */
    public static void cargarGuardado(Context ctx) {
        if (cargado || ctx == null) return;
        cargado = true;
        try {
            String js = ctx.getApplicationContext().getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                    .getString(K_JSON, null);
            if (js != null) POR_FECHA = parsear(js);
        } catch (Exception ignored) { }
    }

    /** Descarga en segundo plano (como mucho cada 10 min) y guarda. */
    public static void refrescar(Context ctx) {
        if (ctx == null) return;
        final Context app = ctx.getApplicationContext();
        cargarGuardado(app);
        long ahora = System.currentTimeMillis();
        if (ahora - ultimaDescarga < MIN_ENTRE_DESCARGAS_MS) return;
        ultimaDescarga = ahora;
        EXEC.execute(() -> {
            try {
                String js = Backend.descargar("/data/horarios_temporales.json");
                Map<String, List<Svc>> m = parsear(js);   // lanza si no es JSON válido: no pisa lo guardado
                POR_FECHA = m;
                SharedPreferences.Editor e = app.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit();
                e.putString(K_JSON, js).apply();
            } catch (Throwable t) {
                ultimaDescarga = 0;   // sin red: reintenta en la siguiente ocasión
            }
        });
    }

    static Map<String, List<Svc>> parsear(String json) throws org.json.JSONException {
        JSONArray arr = new JSONObject(json).optJSONArray("servicios");
        Map<String, List<Svc>> m = new HashMap<>();
        if (arr == null) return m;
        for (int i = 0; i < arr.length(); i++) {
            JSONObject o = arr.optJSONObject(i);
            if (o == null) continue;
            String fecha = o.optString("fecha", "");
            int prim = min(o.optString("prim", "")), ult = min(o.optString("ult", ""));
            int linea = o.optInt("linea", 0);
            if (fecha.length() != 10 || prim < 0 || ult < 0 || linea <= 0) continue;
            List<Svc> l = m.get(fecha);
            if (l == null) { l = new ArrayList<>(); m.put(fecha, l); }
            l.add(new Svc(linea, o.isNull("terminal") ? "" : o.optString("terminal", ""), prim, ult));
        }
        return m;
    }

    /** Solo para pruebas. */
    static void fijar(Map<String, List<Svc>> m) { POR_FECHA = m; cargado = true; }

    /**
     * Ventanas [ida, regreso] de la ruta ese día, con el horario especial encima de {@code base}
     * (que puede ser null si la ruta no circula ese día). Sin horario especial que le toque,
     * devuelve {@code base} tal cual.
     */
    static Horarios.Ventana[] aplicar(Horarios.Ruta r, Calendar dia, Horarios.Ventana[] base) {
        Map<String, List<Svc>> m = POR_FECHA;
        if (m.isEmpty() || r == null || dia == null) return base;
        List<Svc> hoy = m.get(fecha(dia));
        if (hoy == null) return base;
        Horarios.Ventana ida = null, vuelta = null;
        boolean toca = false;
        String o = norm(r.origen), d = norm(r.destino);
        for (Svc s : hoy) {
            if (s.linea != r.linea) continue;
            Horarios.Ventana v = new Horarios.Ventana(s.prim, s.ult);
            if (s.terminal.isEmpty()) { ida = v; vuelta = v; toca = true; continue; }
            String t = norm(s.terminal);
            if (t.equals(o)) { ida = v; toca = true; }
            else if (t.equals(d)) { vuelta = v; toca = true; }
        }
        if (!toca) return base;
        Horarios.Ventana[] out = new Horarios.Ventana[]{
                base != null && base.length > 0 ? base[0] : null,
                base != null && base.length > 1 ? base[1] : null};
        if (ida != null) out[0] = ida;
        if (vuelta != null) out[1] = vuelta;
        return out;
    }

    /** ¿Hay horario especial publicado para esa línea ese día? */
    public static boolean hayPara(int linea, Calendar dia) {
        List<Svc> hoy = POR_FECHA.get(fecha(dia));
        if (hoy == null) return false;
        for (Svc s : hoy) if (s.linea == linea) return true;
        return false;
    }

    static String fecha(Calendar c) {
        return String.format(Locale.US, "%04d-%02d-%02d",
                c.get(Calendar.YEAR), c.get(Calendar.MONTH) + 1, c.get(Calendar.DAY_OF_MONTH));
    }

    private static int min(String hhmm) {
        if (hhmm == null || !hhmm.matches("\\d{2}:\\d{2}")) return -1;
        int h = Integer.parseInt(hhmm.substring(0, 2)), mi = Integer.parseInt(hhmm.substring(3));
        return (h < 24 && mi < 60) ? h * 60 + mi : -1;
    }

    /** Sin "MXB "/"MXC ", sin paréntesis, sin acentos ni mayúsculas. */
    static String norm(String s) {
        if (s == null) return "";
        s = s.trim();
        if (s.startsWith("MXB ") || s.startsWith("MXC ")) s = s.substring(4);
        int par = s.indexOf('(');
        if (par >= 0) s = s.substring(0, par);
        s = Normalizer.normalize(s.toLowerCase(Locale.ROOT), Normalizer.Form.NFD).replaceAll("\\p{M}+", "");
        return s.replaceAll("[^a-z0-9]+", " ").trim();
    }
}
