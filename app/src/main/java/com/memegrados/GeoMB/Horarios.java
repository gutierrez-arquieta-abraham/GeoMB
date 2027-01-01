package com.memegrados.GeoMB;

import android.content.Context;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Calendar;
import java.util.List;
import java.util.Locale;

/**
 * Horarios de servicio del Metrobús (assets/horarios.json): por cada RUTA de servicio guarda
 * primera/última salida por tipo de día (LJ=Lun-Jue, V=Vie, S=Sáb, D=Dom, LV=Lun-Vie) y por
 * sentido (ida=origen→destino, vuelta=destino→origen). Sirve para:
 *   · información adicional (ventana de servicio de hoy por línea/ruta), y
 *   · validar en el planificador si una línea aún circula a la hora actual.
 * Regla de defecto: si un viernes no tiene su propio bloque, hereda el de Lun-Jue.
 */
// ============================================================
// CLASE    : Horarios   (subclases Ventana y Ruta)
// PROYECTO : GeoMB
// ============================================================
//
// DESCRIPCIÓN:
//
// Horarios de servicio del Metrobús (assets/horarios.json). Por cada
// RUTA guarda primera/última salida por tipo de día (LJ, V, S, D, LV)
// y por sentido (ida = origen→destino, vuelta = destino→origen).
//
// SIRVE PARA:
//   - mostrar la ventana de servicio de hoy por línea/ruta, y
//   - validar en el planificador si una línea aún circula a esta hora.
//
// REGLA: si un viernes no tiene su propio bloque, hereda el de Lun-Jue.
//
// SUBCLASES:
//   - Ventana : rango [prim, ult] en minutos desde medianoche; si ult<prim
//               la ventana cruza medianoche (contiene() lo tolera).
//   - Ruta    : una ruta de servicio con sus horarios por día/sentido.
// ============================================================
public final class Horarios {

    /** Ventana de un sentido en minutos desde medianoche; ult<prim ⇒ cruza medianoche. */
    public static final class Ventana {
        public final int prim, ult;
        Ventana(int prim, int ult) { this.prim = prim; this.ult = ult; }
        /** ¿La hora (min) cae dentro de la ventana, tolerando el cruce de medianoche? */
        boolean contiene(int min) {
            return ult >= prim ? (min >= prim && min <= ult) : (min >= prim || min <= ult);
        }
    }

    /** Una ruta de servicio con sus horarios por día/sentido. */
    public static final class Ruta {
        public final int linea;
        public final int[] lineas;      // corredores que toca (mixtas: p. ej. {1,3})
        public final String origen, destino;
        public final boolean mixta;
        public final String variante, nota;   // pueden ser null
        /** Nombre del servicio para mostrar ("TR1", "TR3 Rosa", "Rosa exprés"…); null = usar {@link #variante}. */
        public final String servicio;
        // horarios[dia] = {ida, vuelta}; vuelta puede ser null.
        private final java.util.Map<String, Ventana[]> horarios = new java.util.HashMap<>();
        /** Paradas exactas por línea (ver {@link Horarios#paradasExactas}); vacío = sin secuencia. */
        final java.util.Map<Integer, int[]> paradasCache = new java.util.concurrent.ConcurrentHashMap<>();

        Ruta(int linea, int[] lineas, String origen, String destino, boolean mixta, String variante, String nota) {
            this(linea, lineas, origen, destino, mixta, variante, nota, null);
        }

        Ruta(int linea, int[] lineas, String origen, String destino, boolean mixta, String variante, String nota,
             String servicio) {
            this.linea = linea; this.lineas = lineas; this.origen = origen; this.destino = destino;
            this.mixta = mixta; this.variante = variante; this.nota = nota; this.servicio = servicio;
        }

        /** Copia con otra variante/nota/nombre de servicio; {@code conHorario}: conservar el horario. */
        Ruta copia(String variante, String nota, String servicio, boolean conHorario) {
            Ruta c = new Ruta(linea, lineas, origen, destino, mixta, variante, nota, servicio);
            if (conHorario) c.horarios.putAll(horarios);
            return c;
        }

        /** ¿Trae horario publicado? (los rosas sin horario propio, no). */
        public boolean tieneHorario() { return !horarios.isEmpty(); }

        /** "TR3 Rosa", "Exprés"… o null (troncal/ordinario sin nombre propio). */
        public String nombreServicio() { return servicio != null ? servicio : variante; }
        boolean tocaLinea(int n) { for (int x : lineas) if (x == n) return true; return linea == n; }
    }

    private static volatile List<Ruta> RUTAS = null;

    private Horarios() {}

    /** Carga perezosa (sincrónica) desde assets. Idempotente. */
    public static synchronized void cargar(Context ctx) {
        HorariosTemporales.cargarGuardado(ctx);
        if (RUTAS != null) return;
        List<Ruta> lista = new ArrayList<>();
        try (InputStream is = ctx.getAssets().open("horarios.json")) {
            StringBuilder sb = new StringBuilder();
            BufferedReader br = new BufferedReader(new InputStreamReader(is, StandardCharsets.UTF_8));
            String ln; while ((ln = br.readLine()) != null) sb.append(ln);
            JSONArray arr = new JSONObject(sb.toString()).getJSONArray("rutas");
            for (int i = 0; i < arr.length(); i++) {
                JSONObject o = arr.getJSONObject(i);
                int linea = o.optInt("linea", 0);
                JSONArray la = o.optJSONArray("lineas");
                int[] lineas = la != null ? new int[la.length()] : new int[]{linea};
                if (la != null) for (int k = 0; k < la.length(); k++) lineas[k] = la.getInt(k);
                Ruta r = new Ruta(linea, lineas,
                        o.optString("origen", ""), o.optString("destino", ""),
                        o.optBoolean("mixta", false),
                        o.isNull("variante") ? null : o.optString("variante", null),
                        o.isNull("nota") ? null : o.optString("nota", null));
                JSONObject h = o.optJSONObject("horarios");
                if (h != null) {
                    java.util.Iterator<String> it = h.keys();
                    while (it.hasNext()) {
                        String dia = it.next();
                        JSONObject dd = h.getJSONObject(dia);
                        Ventana ida = parseVent(dd.optJSONObject("ida"));
                        Ventana vue = parseVent(dd.optJSONObject("vuelta"));
                        r.horarios.put(dia, new Ventana[]{ida, vue});
                    }
                }
                lista.add(r);
            }
        } catch (Exception e) {
            e.printStackTrace();
        }
        RUTAS = lista;
    }

    private static Ventana parseVent(JSONObject v) {
        if (v == null) return null;
        int p = min(v.optString("prim", null)), u = min(v.optString("ult", null));
        return (p >= 0 && u >= 0) ? new Ventana(p, u) : null;
    }

    /** "HH:MM" → minutos desde medianoche; -1 si inválido. */
    private static int min(String hhmm) {
        if (hhmm == null) return -1;
        String[] p = hhmm.trim().split(":");
        if (p.length != 2) return -1;
        try { return Integer.parseInt(p[0]) * 60 + Integer.parseInt(p[1]); }
        catch (NumberFormatException e) { return -1; }
    }

    /** Claves de día candidatas (en orden de preferencia) para una fecha. */
    private static String[] clavesDia(Calendar c) {
        switch (c.get(Calendar.DAY_OF_WEEK)) {
            case Calendar.SATURDAY: return new String[]{"S"};
            case Calendar.SUNDAY:   return new String[]{"D"};
            case Calendar.FRIDAY:   return new String[]{"V", "LV", "LJ"};   // viernes ausente hereda Lun-Jue
            default:                return new String[]{"LJ", "LV"};        // Lun-Jue
        }
    }

    /** Ventanas [ida,vuelta] aplicables hoy para una ruta, o null si no circula ese día. */
    private static Ventana[] ventanasHoy(Ruta r, Calendar c) {
        Ventana[] base = null;
        for (String k : clavesDia(c)) {
            Ventana[] v = r.horarios.get(k);
            if (v != null) { base = v; break; }
        }
        // Horario especial aprobado en el panel (p. ej. fin de año): va encima ese día.
        return HorariosTemporales.aplicar(r, c, base);
    }

    public static List<Ruta> deLinea(Context ctx, int linea) {
        cargar(ctx);
        List<Ruta> res = new ArrayList<>();
        for (Ruta r : RUTAS) if (r.tocaLinea(linea)) res.add(r);
        return res;
    }

    /**
     * Rutas de horario de {@code linea} tal como se muestran al usuario. En las troncales de Mexibús
     * (101–104) suma su exprés (12X), nombra cada ruta con el código oficial de su servicio
     * (servicios_mexibus.json: TR1/TR1 Rosa/TR3/TR4 en L1) y agrega los servicios rosas que el
     * catálogo da a la línea ("_prefijos: Rosa") pero horarios.json no lista aparte (L2/L4: rosa
     * ordinario y rosa exprés), sobre el recorrido de su servicio normal y sin horario (no publicado).
     */
    public static List<Ruta> conServicios(Context ctx, int linea) {
        List<Ruta> base = new ArrayList<>(deLinea(ctx, linea));
        if (linea < 101 || linea > 104) return base;
        base.addAll(deLinea(ctx, linea + 20));
        List<ServiciosMexibus.Svc> svcs = ServiciosMexibus.deLinea(ctx, linea);
        List<Ruta> res = new ArrayList<>();
        boolean hayRosaOrd = false, hayRosaExp = false;
        Ruta ord = null, exp = null;
        for (Ruta r : base) {
            String v = r.variante == null ? "" : r.variante.toLowerCase(Locale.ROOT);
            boolean rosa = v.contains("rosa"), ex = r.linea >= 121 || v.contains("expr");
            if (rosa) { if (ex) hayRosaExp = true; else hayRosaOrd = true; }
            else if (ex) { if (exp == null) exp = r; }
            else if (ord == null && r.linea == linea) ord = r;
            String cod = codigoServicio(svcs, r, ex, rosa);
            if (cod != null && rosa && !cod.toLowerCase(Locale.ROOT).contains("rosa")) cod += " Rosa";
            res.add(cod != null ? r.copia(r.variante, r.nota, cod, true) : r);
        }
        boolean rosaOrd = false, rosaExp = false;
        for (ServiciosMexibus.Svc s : svcs) if (s.prefijoRosa) { if ("express".equals(s.tipo)) rosaExp = true; else rosaOrd = true; }
        if (rosaOrd && !hayRosaOrd && ord != null)
            res.add(ord.copia("Rosa ordinario", ctx.getString(R.string.servicio_rosa_ordinario_nota),
                    ctx.getString(R.string.estacion_svc_rosa_ordinario), false));
        if (rosaExp && !hayRosaExp && exp != null)
            res.add(exp.copia("Exprés Rosa", ctx.getString(R.string.servicio_rosa_expres_nota),
                    ctx.getString(R.string.estacion_svc_rosa_expres), false));
        return res;
    }

    /** Código oficial ("TR1", "TR4"…) del servicio de la ruta, o null si el catálogo no lo nombra. */
    private static String codigoServicio(List<ServiciosMexibus.Svc> svcs, Ruta r, boolean ex, boolean rosa) {
        String unico = null; int n = 0;
        for (ServiciosMexibus.Svc s : svcs) {
            if (s.codigo == null || s.codigo.isEmpty()) continue;
            if ("express".equals(s.tipo) != ex || s.rosa != rosa) continue;
            if (s.origen != null && s.destino != null) {
                String a = ServiciosEstacion.clave(s.origen), b = ServiciosEstacion.clave(s.destino);
                String o = ServiciosEstacion.clave(r.origen), d = ServiciosEstacion.clave(r.destino);
                if ((ServiciosMexibus.mismoNombre(a, o) && ServiciosMexibus.mismoNombre(b, d))
                        || (ServiciosMexibus.mismoNombre(a, d) && ServiciosMexibus.mismoNombre(b, o))) return s.codigo;
            }
            unico = s.codigo; n++;
        }
        return n == 1 && !ex ? unico : null;   // el ordinario: único servicio de su tipo aunque no case terminales
    }

    /** ¿Existe alguna ruta con horario para este código de línea (p. ej. 124 exprés propio)? */
    public static boolean tieneLinea(Context ctx, int linea) {
        cargar(ctx);
        for (Ruta r : RUTAS) if (r.tocaLinea(linea)) return true;
        return false;
    }

    /** ¿Al menos un servicio de la línea circula en este momento? */
    public static boolean lineaCircula(Context ctx, int linea, Calendar ahora) {
        int m = ahora.get(Calendar.HOUR_OF_DAY) * 60 + ahora.get(Calendar.MINUTE);
        for (Ruta r : deLinea(ctx, linea)) {
            Ventana[] v = ventanasHoy(r, ahora);
            if (v == null) continue;
            if (v[0] != null && v[0].contiene(m)) return true;
            if (v[1] != null && v[1].contiene(m)) return true;
        }
        return false;
    }

    /** Servicios (rutas de horarios.json) de {@code linea} que paran en {@code nombreEstacion}: los
     *  que tocan la línea y cuyo tramo [origen, destino] sobre ella incluye la estación. Si la
     *  estación no se ubica en la línea, todos los de la línea (permisivo, como el resto de la clase). */
    public static List<Ruta> quePasanPor(Context ctx, int linea, String nombreEstacion) {
        List<Ruta> res = new ArrayList<>();
        Linea l = GtfsRepository.porNumero(ctx, linea);
        if (l == null || l.estaciones.isEmpty()) return res;
        int k = idxEnLinea(l, nombreEstacion);
        for (Ruta r : deLinea(ctx, linea)) {
            int[] ex = k < 0 ? null : paradasExactas(l, r);
            if (ex != null) {   // secuencia exacta (mixtas): solo donde de verdad para
                if (java.util.Arrays.binarySearch(ex, k) >= 0) res.add(r);
                continue;
            }
            int[] rg = k < 0 ? null : tramoEnLinea(ctx, linea, r);
            if (k < 0 || rg == null || (k >= rg[0] && k <= rg[1])) res.add(r);
        }
        return res;
    }

    /** Índices [desde, hasta] de las estaciones de {@code linea} que recorre el servicio {@code r}
     *  (null si no se puede ubicar). */
    public static int[] tramoEnLinea(Context ctx, int linea, Ruta r) {
        Linea l = GtfsRepository.porNumero(ctx, linea);
        if (l == null || l.estaciones.isEmpty()) return null;
        int oi = idxEnLinea(l, r.origen), di = idxEnLinea(l, r.destino);
        int[] ex = paradasExactas(l, r);
        if (ex != null) return new int[]{ex[0], ex[ex.length - 1]};
        if (r.mixta && (oi < 0) != (di < 0)) {
            // Mixta: el extremo que está en la OTRA línea entra a esta por el cruce entre ambas, no
            // por la punta contraria (lo que supone rangoDe para el planificador). P. ej. Tepalcates-
            // Colonia del Valle solo recorre la L1 desde el cruce con la L2, no desde Indios Verdes.
            int cruce = cruceCon(ctx, l, r);
            if (cruce >= 0) {
                int dentro = oi >= 0 ? oi : di;
                return new int[]{Math.min(dentro, cruce), Math.max(dentro, cruce)};
            }
        }
        return rangoDe(l, r, l.ultimaReal());
    }

    private static final int[] SIN_SECUENCIA = new int[0];

    /** Índices (ordenados) de las estaciones de {@code l} donde para {@code r} según su secuencia exacta
     *  de {@link RutasMixtas#SECUENCIAS} (mixtas, L4 Ruta Norte/Sur, L7 por sentido, H72, L3
     *  Tenayuca–Buenavista), más sus extremos que estén en esta línea. Null si ninguna secuencia lo
     *  describe: entonces vale el rango entre extremos. Sin esto, en líneas cuyo catálogo no es una
     *  lista lineal (L4 es lazo, L7 lista sus 2 sentidos) el rango metía paradas de otro servicio, y
     *  las mixtas entraban por el cruce más cercano (A31 omitía San Simón). Solo
     *  Metrobús; se calcula una vez por ruta y línea. */
    static int[] paradasExactas(Linea l, Ruta r) {
        if (l == null || l.numero >= 100) return null;
        int[] c = r.paradasCache.get(l.numero);
        if (c == null) {
            c = SIN_SECUENCIA;
            List<Object[]> seq = RutasMixtas.paradasDe(r.origen, r.destino, r.variante, r.lineas);
            if (seq != null) {
                java.util.TreeSet<Integer> ks = new java.util.TreeSet<>();
                for (Object[] p : seq) {
                    if ((Integer) p[0] != l.numero) continue;
                    int k = idxEnLinea(l, (String) p[1]);
                    if (k >= 0) ks.add(k);
                }
                if (!ks.isEmpty()) {
                    int oi = idxEnLinea(l, r.origen), di = idxEnLinea(l, r.destino);
                    if (oi >= 0) ks.add(oi);
                    if (di >= 0) ks.add(di);
                    c = new int[ks.size()];
                    int i = 0;
                    for (int k : ks) c[i++] = k;
                }
            }
            r.paradasCache.put(l.numero, c);
        }
        return c.length == 0 ? null : c;
    }

    /** {@link #paradasExactas(Linea, Ruta)} por número de línea (para el mapa y las listas). */
    public static int[] paradasExactas(Context ctx, int linea, Ruta r) {
        return r == null ? null : paradasExactas(GtfsRepository.porNumero(ctx, linea), r);
    }

    /** Índice de la estación de {@code l} más cercana a alguna estación de las OTRAS líneas que
     *  toca la mixta {@code r} (su punto de cruce), o -1. */
    private static int cruceCon(Context ctx, Linea l, Ruta r) {
        int mejor = -1;
        double dMin = Double.MAX_VALUE;
        for (int otra : r.lineas) {
            if (otra == l.numero) continue;
            Linea o = GtfsRepository.porNumero(ctx, otra);
            if (o == null) continue;
            for (int i = 0; i < l.estaciones.size(); i++)
                for (Estacion e : o.estaciones) {
                    double d = Linea.distancia(l.estaciones.get(i).posicion, e.posicion);
                    if (d < dMin) { dMin = d; mejor = i; }
                }
        }
        return mejor;
    }

    /** ¿Una unidad con este origen/destino (del feed en vivo) recorre el servicio {@code r}? En
     *  cualquier sentido. El feed abrevia ("Col. Del Valle", "San Lázaro Ote", "Alameda Ote") y a
     *  veces agrega la línea ("Etiopía L3"): se comparan nombres normalizados con esas abreviaturas
     *  expandidas, admitiendo que uno contenga al otro. */
    public static boolean unidadEsDeRuta(Ruta r, String origen, String destino) {
        if (r == null || origen == null || destino == null) return false;
        String o = nombreRuta(origen), d = nombreRuta(destino), a = nombreRuta(r.origen), b = nombreRuta(r.destino);
        return (parecido(o, a) && parecido(d, b)) || (parecido(o, b) && parecido(d, a));
    }

    private static String nombreRuta(String s) {
        String n = " " + Planificador.norm(s) + " ";
        n = n.replace(" col ", " colonia ").replace(" ote ", " oriente ").replace(" pte ", " poniente ")
                .replace(" sta ", " santa ").replace(" gral ", " general ").replaceAll(" l\\d+ ", " ");
        return n.trim();
    }

    private static boolean parecido(String x, String y) {
        return !x.isEmpty() && !y.isEmpty() && (x.equals(y) || x.contains(y) || y.contains(x));
    }

    /** El servicio de {@code linea} con ese origen y destino, o null. */
    public static Ruta buscar(Context ctx, int linea, String origen, String destino) {
        for (Ruta r : deLinea(ctx, linea))
            if (r.origen.equals(origen) && r.destino.equals(destino)) return r;
        return null;
    }

    /** Horario de HOY de una ruta, por sentido: "Ida 05:00–00:30 · Regreso 05:15–23:30" (con sus
     *  terminales en {@link Ruta#origen}/{@link Ruta#destino}). Null si no circula ese día. */
    public static String textoHoy(Ruta r, Calendar dia) {
        Ventana[] v = ventanasHoy(r, dia);
        if (v == null) return null;
        StringBuilder sb = new StringBuilder();
        if (v[0] != null) sb.append("Ida ").append(hhmm(v[0].prim)).append("–").append(hhmm(v[0].ult));
        if (v.length > 1 && v[1] != null) {
            if (sb.length() > 0) sb.append(" · ");
            sb.append("Regreso ").append(hhmm(v[1].prim)).append("–").append(hhmm(v[1].ult));
        }
        return sb.length() > 0 ? sb.toString() : null;
    }

    /** Salidas de HOY de una ruta, por terminal: {"Desde Origen", "05:00–00:30"}, {"Desde Destino", …}.
     *  Vacío si no circula ese día. */
    public static List<String[]> salidasHoy(Ruta r, Calendar dia) {
        List<String[]> res = new ArrayList<>();
        Ventana[] v = ventanasHoy(r, dia);
        if (v == null) return res;
        if (v[0] != null) res.add(new String[]{r.origen, hhmm(v[0].prim) + "–" + hhmm(v[0].ult)});
        if (v.length > 1 && v[1] != null) res.add(new String[]{r.destino, hhmm(v[1].prim) + "–" + hhmm(v[1].ult)});
        return res;
    }

    /** Ventana de servicio de HOY para la línea: [primera salida más temprana, última más tardía]. */
    public static String ventanaHoy(Context ctx, int linea, Calendar dia) {
        int prim = Integer.MAX_VALUE, ult = Integer.MIN_VALUE;
        for (Ruta r : deLinea(ctx, linea)) {
            Ventana[] v = ventanasHoy(r, dia);
            if (v == null) continue;
            for (Ventana w : v) {
                if (w == null) continue;
                prim = Math.min(prim, w.prim);
                // La última que cruza medianoche cuenta como más tardía (+24 h).
                int fin = w.ult >= w.prim ? w.ult : w.ult + 24 * 60;
                ult = Math.max(ult, fin);
            }
        }
        if (prim == Integer.MAX_VALUE) return null;
        return hhmm(prim) + "–" + hhmm(ult % (24 * 60));
    }

    private static String hhmm(int min) {
        int h = (min / 60) % 24, m = min % 60;
        return String.format(Locale.US, "%02d:%02d", h, m);
    }

    // ---------------------------------------------------------------- terminal por dirección
    // (compartido por RecorridoService -- voz -- y Planificador -- chip "Aborda · Dirección").

    /** Alias de nombres de estación para casar horarios ↔ datos de línea (siglas/abreviaturas). */
    private static String aliasEst(String q) {
        if (q.equals("ipn") || q.equals("i p n") || q.contains("politecnico")) return "instituto politecnico nacional";
        if (q.contains("18 de marzo") || q.contains("18 mzo") || q.contains("18 mar")) return "dep 18 mzo";
        // Abreviaturas ("Dr. Márquez" = "Doctor Márquez", "Pueblo Sta. Cruz Atoyac" = "... Santa ...").
        return (" " + q + " ").replace(" dr ", " doctor ").replace(" sta ", " santa ")
                .replace(" gral ", " general ").trim();
    }

    /** Índice en la línea de la estación cuyo nombre (normalizado, sin MXB, con alias) coincide con el de
     *  la parada. Aplica alias para siglas comunes de horarios (p. ej. "IPN" → Instituto Politécnico). */
    public static int idxEnLinea(Linea l, String nombreParada) {
        String q = aliasEst(Planificador.norm(Planificador.sinMxb(nombreParada)));
        for (int k = 0; k < l.estaciones.size(); k++)
            if (aliasEst(Planificador.norm(Planificador.sinMxb(l.estaciones.get(k).nombre))).equals(q)) return k;
        for (int k = 0; k < l.estaciones.size(); k++) {
            String nn = aliasEst(Planificador.norm(Planificador.sinMxb(l.estaciones.get(k).nombre)));
            if (!nn.isEmpty() && !q.isEmpty() && (nn.contains(q) || q.contains(nn))) return k;
        }
        return -1;
    }

    /**
     * Dirección (terminal en tu sentido) del SERVICIO que de verdad te lleva de {@code a} a {@code b} en
     * esta línea de Metrobús: entre los servicios de horarios.json que paran en las dos estaciones, el
     * que termina MÁS CERCA de {@code b} (pedido del usuario: "terminales de la ruta que se está tomando y
     * no de la línea general"). Deportivo 18 de Marzo → Hamburgo: "Insurgentes" (Indios Verdes–
     * Insurgentes). Chilpancingo → Circuito: "Indios Verdes" (Buenavista–El Caminero se queda en
     * Buenavista y no llega a Circuito). Se prefieren los servicios que circulan en {@code momento}
     * (null = no filtra por horario); las mixtas no cuentan (su unidad sale de la línea: tienen su
     * propia terminal en el planificador). Null si ninguno cubre el tramo o no se ubican las estaciones.
     */
    public static String terminalServicio(Context ctx, int linea, String a, String b, Calendar momento) {
        if (linea <= 0 || linea >= 100 || linea == 4) return null;   // L4: rutas Norte/Sur con su propia lógica
        Linea l = GtfsRepository.porNumero(ctx, linea);
        return l == null ? null : terminalServicio(l, deLinea(ctx, linea), a, b, momento);
    }

    /** {@link #terminalServicio(Context, int, String, String, Calendar)} sin Context (pruebas). */
    static String terminalServicio(Linea l, List<Ruta> rutas, String a, String b, Calendar momento) {
        if (l == null || l.estaciones == null || l.estaciones.isEmpty() || rutas == null) return null;
        int ia = idxEnLinea(l, a), ib = idxEnLinea(l, b);
        if (ia < 0 || ib < 0 || ia == ib) return null;
        boolean avanza = ib > ia;
        int mejorTerm = -1, mejorDist = Integer.MAX_VALUE;
        boolean mejorAbierta = false;
        for (Ruta r : rutas) {
            if (r.mixta || r.linea != l.numero) continue;
            int io = idxEnLinea(l, r.origen), id = idxEnLinea(l, r.destino);
            if (io < 0 || id < 0 || io == id) continue;
            int lo = Math.min(io, id), hi = Math.max(io, id);
            if (Math.min(ia, ib) < lo || Math.max(ia, ib) > hi) continue;
            int[] ex = paradasExactas(l, r);   // servicios con secuencia propia: deben parar en ambas
            if (ex != null && ex.length > 0
                    && (java.util.Arrays.binarySearch(ex, ia) < 0 || java.util.Arrays.binarySearch(ex, ib) < 0)) continue;
            int term = avanza ? hi : lo;
            int dist = Math.abs(term - ib);
            boolean abierta = momento == null || rutaAbierta(r, momento);
            boolean mejor = mejorTerm < 0
                    || (abierta && !mejorAbierta)
                    || (abierta == mejorAbierta && dist < mejorDist);
            if (mejor) { mejorTerm = term; mejorDist = dist; mejorAbierta = abierta; }
        }
        return mejorTerm < 0 ? null : nomNombre(l.estaciones.get(mejorTerm).nombre);
    }

    /** Nombre para mostrar/hablar desde un String de estación (sin "MXB " ni el paréntesis de conexión). */
    public static String nomNombre(String nombre) {
        if (nombre == null) return "";
        String s = Planificador.sinMxb(nombre);
        int par = s.indexOf('(');
        return par >= 0 ? s.substring(0, par).trim() : s;
    }

    /** ¿La ruta de horarios sigue circulando (en ida o vuelta) en el momento dado? (una vuelta corta
     *  que ya dejó de circular por hoy no cuenta). */
    private static boolean rutaAbierta(Ruta r, Calendar momento) {
        Ventana[] v = ventanasHoy(r, momento);
        if (v == null) return false;
        int m = momento.get(Calendar.HOUR_OF_DAY) * 60 + momento.get(Calendar.MINUTE);
        return (v[0] != null && v[0].contiene(m)) || (v[1] != null && v[1].contiene(m));
    }

    /** Rango [lo,hi] (índices en {@code l}) que cubre la ruta {@code r}, o null si ninguno de sus
     *  extremos casa con una estación de esta línea (lo usa estacionAbierta). */
    private static int[] rangoDe(Linea l, Ruta r, int last) {
        int oi = idxEnLinea(l, r.origen), di = idxEnLinea(l, r.destino);
        if (oi < 0 && di < 0) return null;
        if (oi < 0) oi = (di <= last - di) ? last : 0;   // extremo mixto (fuera de la línea): al extremo opuesto
        if (di < 0) di = (oi <= last - oi) ? last : 0;
        return new int[]{Math.min(oi, di), Math.max(oi, di)};
    }

    /**
     * ¿Sigue circulando, en {@code momento}, ALGÚN patrón de la línea que cubra ESTA estación en
     * particular? A diferencia de {@link #lineaCircula} (que basta con que CUALQUIER ruta de la línea
     * siga abierta -- correcto para el aviso general "Servicio hoy", y para líneas troncales lineales
     * donde cada patrón es solo un tramo del mismo corredor), esto es necesario para decidir si se
     * puede ABORDAR esa línea en ESA estación exacta: p. ej. Metrobús L4 agrupa bajo el mismo número
     * patrones con recorridos FÍSICAMENTE DISTINTOS (Ruta Norte, Ruta Sur, Aeropuerto–Amajac, Terminal
     * 1–Terminal 2) -- que la lanzadera del aeropuerto siga circulando no significa que también lo haga
     * la Ruta Norte en una estación que solo ella sirve. Si NINGÚN patrón documentado cubre esa
     * estación (sin datos), se asume permisivo (true), igual que el resto de esta clase.
     */
    public static boolean estacionAbierta(Context ctx, int linea, Linea l, String nombreEstacion, Calendar momento) {
        if (l == null) return lineaCircula(ctx, linea, momento);
        int idx = idxEnLinea(l, nombreEstacion);
        if (idx < 0) return lineaCircula(ctx, linea, momento);
        int last = l.ultimaReal();
        boolean algunaCubre = false;
        for (Ruta r : deLinea(ctx, linea)) {
            int[] rango = rangoDe(l, r, last);
            if (rango == null || idx < rango[0] || idx > rango[1]) continue;
            algunaCubre = true;
            if (rutaAbierta(r, momento)) return true;
        }
        return !algunaCubre;   // ningún patrón documentado cubre esta estación: permisivo
    }
}
