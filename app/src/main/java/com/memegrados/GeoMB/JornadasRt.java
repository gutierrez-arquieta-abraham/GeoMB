package com.memegrados.GeoMB;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Aprende del TIEMPO REAL la jornada (línea, estación inicial y final) de los route_id que no vienen
 * en ningún catálogo -- en la práctica los CIRCUITOS EMERGENTES que Metrobús arma cuando hay
 * manifestaciones (rutas recortadas con route_id nuevo, sin GTFS estático), (ni el del servidor ni el GTFS estático de Sonda): p. ej. en dic-2026 la L1
 * circulaba con 20895/20896/20909/20910, que el estático no trae, y ~80 unidades salían sin letrero.
 *
 * <p>Cómo: cada lectura de una unidad con ese route_id se proyecta a la estación más cercana
 * (≤ {@link #RADIO_M} m) de cada línea Metrobús. Por route_id se acumula:
 * <ul>
 *   <li>votos de LÍNEA (la línea cuyas estaciones toca más veces; en corredores compartidos gana la
 *       que coincide en todo el recorrido);</li>
 *   <li>cuántas veces se vio una unidad en cada estación de esa línea → los EXTREMOS (la primera y
 *       la última con ≥ {@link #MIN_VISTAS} lecturas, para no creerle a un brinco de GPS) son la
 *       estación inicial y la final de la jornada;</li>
 *   <li>el SENTIDO: si las unidades avanzan hacia índices mayores o menores de la lista de
 *       estaciones de la línea → cuál extremo es el destino.</li>
 * </ul>
 * Mientras no hay datos suficientes ({@link #resultado}) devuelve null y la unidad sigue sin
 * letrero, en vez de inventarlo. Pura (sin Android) salvo el JSON de org.json para persistir.
 */
final class JornadasRt {

    /** Distancia máxima a una estación para contar la lectura (m). */
    static final double RADIO_M = 250;
    /** Lecturas mínimas en una estación para tomarla como extremo de la jornada. */
    static final int MIN_VISTAS = 2;
    /** Votos de línea mínimos para decidir la línea. */
    static final int MIN_VOTOS_LINEA = 5;
    /** Avances (cambios de estación) mínimos para decidir el sentido. */
    static final int MIN_AVANCES = 3;
    /** Separación mínima (en estaciones) entre los extremos. */
    static final int MIN_TRAMO = 3;
    /** Cuántas estaciones se puede estirar un extremo hacia una terminal conocida. */
    static final int ESTIRAR = 3;
    /** Cuántas estaciones se puede recortar un extremo hacia una terminal conocida. */
    static final int ENCOGER = 2;
    /** Un route_id que no se ve en este tiempo se olvida: son CIRCUITOS EMERGENTES (manifestaciones),
     *  cambian de un día a otro. */
    static final long OLVIDO_MS = 24L * 3600 * 1000;

    /** Estaciones de una línea, en el orden de su lista (sin las "solo mapa"). */
    static final class LineaEst {
        final int numero;
        final List<String> nombres = new ArrayList<>();
        final List<double[]> pos = new ArrayList<>();   // {lat, lon}
        LineaEst(int numero) { this.numero = numero; }
        void agregar(String nombre, double lat, double lon) { nombres.add(nombre); pos.add(new double[]{lat, lon}); }
    }

    /** Lo aprendido de un route_id. */
    static final class Estado {
        final int[] votosLinea = new int[8];
        /** línea → conteo de lecturas por índice de estación. */
        final Map<Integer, int[]> vistas = new HashMap<>();
        int sube, baja;
        long visto;
        /** Día (CDMX) de la última lectura: al cambiar de día se BORRA lo aprendido (el circuito
         *  emergente de ayer no dice nada del de hoy; con los atajos se reaprende en 1–2 min). */
        long dia = -1;
    }

    /** Resultado: línea, estación inicial y final. */
    static final class Jornada {
        final int linea; final String origen, destino;
        Jornada(int linea, String origen, String destino) { this.linea = linea; this.origen = origen; this.destino = destino; }
    }

    final Map<String, Estado> estados = new HashMap<>();
    /** Última estación (línea, índice) en la que se vio cada unidad con su route_id (para el sentido). */
    private final Map<String, int[]> ultimaPorUnidad = new HashMap<>();
    private final Map<String, String> rutaPorUnidad = new HashMap<>();

    /** Registra una lectura de la unidad {@code eco} con route_id {@code ruta}. */
    void observar(String ruta, String eco, double lat, double lon, List<LineaEst> lineas, long ahoraMs) {
        if (ruta == null || ruta.isEmpty()) return;
        Estado e = estados.get(ruta);
        if (e == null) { e = new Estado(); estados.put(ruta, e); }
        e.visto = ahoraMs;
        long dia = Math.floorDiv(ahoraMs - 6L * 3600 * 1000, 86_400_000L);   // CDMX ≈ UTC−6
        if (e.dia >= 0 && dia != e.dia) {
            java.util.Arrays.fill(e.votosLinea, 0);
            e.vistas.clear();
            e.sube = 0; e.baja = 0;
        }
        e.dia = dia;
        int[] cercanas = new int[8];
        java.util.Arrays.fill(cercanas, -1);
        for (LineaEst l : lineas) {
            if (l.numero < 1 || l.numero > 7) continue;
            int idx = masCercana(l, lat, lon);
            if (idx < 0) continue;
            cercanas[l.numero] = idx;
            e.votosLinea[l.numero]++;
            int[] v = e.vistas.get(l.numero);
            if (v == null || v.length < l.nombres.size()) {
                int[] nv = new int[l.nombres.size()];
                if (v != null) System.arraycopy(v, 0, nv, 0, v.length);
                v = nv;
                e.vistas.put(l.numero, v);
            }
            v[idx]++;
        }
        // Sentido: con la línea que va ganando, ¿la unidad pasó a una estación de índice mayor o menor?
        int lin = mejorLinea(e);
        String rutaAntes = rutaPorUnidad.get(eco);
        int[] antes = ultimaPorUnidad.get(eco);
        if (lin > 0 && cercanas[lin] >= 0) {
            int idx = cercanas[lin];
            if (antes != null && ruta.equals(rutaAntes) && antes[0] == lin && antes[1] != idx) {
                // solo saltos cortos (≤ 3 estaciones): uno largo es un GPS que brincó, no un avance
                int d = idx - antes[1];
                if (Math.abs(d) <= 3) { if (d > 0) e.sube++; else e.baja++; }
            }
            ultimaPorUnidad.put(eco, new int[]{lin, idx});
            rutaPorUnidad.put(eco, ruta);
        }
    }

    /** La jornada aprendida de {@code ruta}, o null si aún no hay datos suficientes. */
    Jornada resultado(String ruta, List<LineaEst> lineas) {
        return resultado(ruta, lineas, null);
    }

    /**
     * La jornada aprendida de {@code ruta}, o null si aún no hay datos suficientes. Dos atajos para no
     * tener que esperar a ver unidades en las dos terminales:
     * <ul>
     *   <li><b>Pareja ida/vuelta:</b> los route_id vienen en pares consecutivos (19497/19498,
     *       20895/20896…) con las mismas terminales al revés. Si el vecino (±1) es de la misma línea, sus
     *       lecturas cuentan para los extremos, y si esta ruta aún no tiene sentido claro se toma el
     *       contrario del vecino.</li>
     *   <li><b>Terminales conocidas:</b> {@code terminales} (línea → estaciones donde empieza o termina
     *       alguna ruta del GTFS estático): cada extremo se lleva a la terminal más cercana
     *       ({@link #ajustar}).</li>
     * </ul>
     */
    Jornada resultado(String ruta, List<LineaEst> lineas, Map<Integer, java.util.Set<String>> terminales) {
        Estado e = estados.get(ruta);
        if (e == null) return null;
        int lin = mejorLinea(e);
        if (lin <= 0 || e.votosLinea[lin] < MIN_VOTOS_LINEA) return null;
        LineaEst le = null;
        for (LineaEst l : lineas) if (l.numero == lin) le = l;
        int[] v = e.vistas.get(lin);
        if (le == null || v == null) return null;
        Estado par = pareja(ruta, lin);
        // sentido: el propio si es claro; si no, el contrario del de su pareja
        int sentido = sentido(e);
        if (sentido == 0 && par != null) sentido = -sentido(par);
        if (sentido == 0) return null;
        int n = le.nombres.size();
        int[] suma = new int[n];
        for (int i = 0; i < Math.min(n, v.length); i++) suma[i] += v[i];
        int[] vp = par != null ? par.vistas.get(lin) : null;
        if (vp != null) for (int i = 0; i < Math.min(n, vp.length); i++) suma[i] += vp[i];
        int lo = -1, hi = -1;
        for (int i = 0; i < n; i++) {
            if (suma[i] < MIN_VISTAS) continue;
            if (lo < 0) lo = i;
            hi = i;
        }
        if (lo < 0) return null;
        java.util.Set<String> ts = terminales != null ? terminales.get(lin) : null;
        if (ts != null && !ts.isEmpty()) {
            lo = ajustar(le, ts, lo, -1);
            hi = ajustar(le, ts, hi, +1);
        }
        if (hi - lo < MIN_TRAMO) return null;
        boolean subiendo = sentido > 0;
        return new Jornada(lin, le.nombres.get(subiendo ? lo : hi), le.nombres.get(subiendo ? hi : lo));
    }

    /** Lleva un extremo a una terminal conocida: primero hacia AFUERA (≤ {@link #ESTIRAR} estaciones: aún no
     *  se ven unidades llegando), si no, hacia ADENTRO (≤ {@link #ENCOGER}: unidades que esperan pasando la
     *  terminal, p. ej. en La Bombilla antes de Dr. Gálvez). Sin terminal cerca, se queda donde está. */
    private static int ajustar(LineaEst le, java.util.Set<String> ts, int idx, int afuera) {
        if (ts.contains(le.nombres.get(idx))) return idx;
        int n = le.nombres.size();
        for (int k = 1; k <= ESTIRAR; k++) {
            int i = idx + afuera * k;
            if (i < 0 || i >= n) break;
            if (ts.contains(le.nombres.get(i))) return i;
        }
        for (int k = 1; k <= ENCOGER; k++) {
            int i = idx - afuera * k;
            if (i < 0 || i >= n) break;
            if (ts.contains(le.nombres.get(i))) return i;
        }
        return idx;
    }

    /** +1 si las unidades avanzan a índices mayores, −1 a menores, 0 si aún no se sabe. */
    private static int sentido(Estado e) {
        if (e.sube + e.baja < MIN_AVANCES || e.sube == e.baja) return 0;
        return e.sube > e.baja ? 1 : -1;
    }

    /** El route_id vecino (±1) de la misma línea, o null. Si los dos vecinos califican, el de sentido
     *  contrario; empate: el que completa el par impar/par (19497/19498). */
    private Estado pareja(String ruta, int lin) {
        long r;
        try { r = Long.parseLong(ruta); } catch (NumberFormatException ex) { return null; }
        Estado propio = estados.get(ruta);
        Estado mejor = null;
        int puntosMejor = -1;
        for (long cand : new long[]{r - 1, r + 1}) {
            Estado p = estados.get(String.valueOf(cand));
            if (p == null || mejorLinea(p) != lin) continue;
            int puntos = 0;
            int sp = sentido(p), so = propio != null ? sentido(propio) : 0;
            if (sp != 0 && so != 0 && sp == -so) puntos += 2;
            if (sp != 0 && so != 0 && sp == so) continue;   // mismo sentido: no es su vuelta
            if ((r % 2 != 0) == (cand == r + 1)) puntos += 1;
            if (puntos > puntosMejor) { puntosMejor = puntos; mejor = p; }
        }
        return mejor;
    }

    /** Olvida los route_id que no se han visto en {@link #OLVIDO_MS}. */
    void purgar(long ahoraMs) {
        java.util.Iterator<Map.Entry<String, Estado>> it = estados.entrySet().iterator();
        while (it.hasNext()) if (ahoraMs - it.next().getValue().visto > OLVIDO_MS) it.remove();
    }

    private static int mejorLinea(Estado e) {
        int mejor = 0;
        for (int n = 1; n <= 7; n++) if (e.votosLinea[n] > e.votosLinea[mejor]) mejor = n;
        return e.votosLinea[mejor] > 0 ? mejor : 0;
    }

    private static int masCercana(LineaEst l, double lat, double lon) {
        int mejor = -1;
        double dMejor = RADIO_M;
        double cosLat = Math.cos(Math.toRadians(lat));
        for (int i = 0; i < l.pos.size(); i++) {
            double[] p = l.pos.get(i);
            double dy = (p[0] - lat) * 111320, dx = (p[1] - lon) * 111320 * cosLat;
            double d = Math.sqrt(dx * dx + dy * dy);
            if (d <= dMejor) { dMejor = d; mejor = i; }
        }
        return mejor;
    }

    // ---- persistencia (JSON) ----

    String aJson() {
        try {
            JSONObject o = new JSONObject();
            for (Map.Entry<String, Estado> en : estados.entrySet()) {
                Estado e = en.getValue();
                JSONObject j = new JSONObject();
                JSONArray vl = new JSONArray();
                for (int x : e.votosLinea) vl.put(x);
                j.put("l", vl);
                JSONObject vs = new JSONObject();
                for (Map.Entry<Integer, int[]> v : e.vistas.entrySet()) {
                    JSONArray a = new JSONArray();
                    for (int x : v.getValue()) a.put(x);
                    vs.put(String.valueOf(v.getKey()), a);
                }
                j.put("v", vs);
                j.put("s", e.sube);
                j.put("b", e.baja);
                j.put("t", e.visto);
                j.put("d", e.dia);
                o.put(en.getKey(), j);
            }
            return o.toString();
        } catch (Exception ex) {
            return "{}";
        }
    }

    void deJson(String s) {
        estados.clear();
        if (s == null || s.isEmpty()) return;
        try {
            JSONObject o = new JSONObject(s);
            java.util.Iterator<String> it = o.keys();
            while (it.hasNext()) {
                String k = it.next();
                JSONObject j = o.getJSONObject(k);
                Estado e = new Estado();
                JSONArray vl = j.optJSONArray("l");
                if (vl != null) for (int i = 0; i < Math.min(8, vl.length()); i++) e.votosLinea[i] = vl.optInt(i);
                JSONObject vs = j.optJSONObject("v");
                if (vs != null) {
                    java.util.Iterator<String> it2 = vs.keys();
                    while (it2.hasNext()) {
                        String ln = it2.next();
                        JSONArray a = vs.getJSONArray(ln);
                        int[] v = new int[a.length()];
                        for (int i = 0; i < v.length; i++) v[i] = a.optInt(i);
                        e.vistas.put(Integer.parseInt(ln), v);
                    }
                }
                e.sube = j.optInt("s");
                e.baja = j.optInt("b");
                e.visto = j.optLong("t");
                e.dia = j.optLong("d", -1);
                estados.put(k, e);
            }
        } catch (Exception ex) {
            estados.clear();   // dato corrupto: se vuelve a aprender
        }
    }
}
