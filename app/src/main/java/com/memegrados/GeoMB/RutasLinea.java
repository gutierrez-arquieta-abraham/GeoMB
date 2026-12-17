package com.memegrados.GeoMB;

import android.content.Context;

import com.google.android.gms.maps.model.LatLng;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * Rutas (servicios) de una línea tal como vienen en {@code horarios.json} -- no las del GTFS --
 * para el módulo Líneas: la de terminal a terminal primero y luego las demás de más a menos
 * estaciones. Las rosas (exprés y, en L2/L4 de Mexibús, también ordinario) solo se incluyen si se
 * piden (usuaria mujer).
 */
public final class RutasLinea {

    private RutasLinea() {}

    public static final int ORDINARIO = 0, ROSA_ORDINARIO = 1, EXPRES = 2, ROSA_EXPRES = 3;

    /** Un servicio listado. {@link #ruta} es la de horarios.json (o una copia para el rosa que el
     *  catálogo de servicios declara pero horarios.json no trae aparte). */
    public static final class Item {
        public final Horarios.Ruta ruta;
        public final int lineaBase;     // la línea en la que se lista (1..7, 101.., 201..)
        public final int tipo;          // ORDINARIO, ROSA_ORDINARIO, EXPRES, ROSA_EXPRES
        public final int estaciones;    // paradas del recorrido (0 = desconocido)
        public final boolean completa;  // recorre la línea de terminal a terminal

        Item(Horarios.Ruta ruta, int lineaBase, int tipo, int estaciones, boolean completa) {
            this.ruta = ruta; this.lineaBase = lineaBase; this.tipo = tipo;
            this.estaciones = estaciones; this.completa = completa;
        }

        /** L2A/L3A: circuito de una sola vía (sale de la terminal y regresa a ella). */
        public boolean circuito() { return esCircuito(ruta); }

        /** "Origen → Destino" ("Origen → Destino → Origen" en los circuitos). */
        public String trayecto() {
            return ruta.origen + " → " + ruta.destino + (circuito() ? " → " + ruta.origen : "");
        }

        public boolean rosa() { return tipo == ROSA_ORDINARIO || tipo == ROSA_EXPRES; }
        public boolean expres() { return tipo == EXPRES || tipo == ROSA_EXPRES; }

        /** Identifica el servicio dentro de su línea (para reabrirlo desde argumentos). */
        public String clave() {
            return ruta.linea + "|" + ruta.origen + "|" + ruta.destino + "|" + tipo + "|"
                    + (ruta.variante != null ? ruta.variante : "");
        }

        /** "Exprés 1", "Rosa ordinario"… o null para el ordinario sin variante. */
        public String etiqueta() {
            if (ruta.servicio != null && !ruta.servicio.isEmpty()) return ruta.servicio;   // "TR3 Rosa"…
            if (tipo == ROSA_ORDINARIO) return "Rosa ordinario";
            if (ruta.variante != null && !ruta.variante.isEmpty()) return ruta.variante;
            return tipo == EXPRES ? "Exprés" : tipo == ROSA_EXPRES ? "Exprés Rosa" : null;
        }
    }

    /** Una parada del recorrido, en orden origen → destino. */
    public static final class Parada {
        public final String nombre;
        public final int linea;
        public final String icono;
        public final LatLng posicion;

        Parada(String nombre, int linea, String icono, LatLng posicion) {
            this.nombre = nombre; this.linea = linea; this.icono = icono; this.posicion = posicion;
        }
    }

    /** Servicios de {@code linea} ordenados (ver la clase). {@code conRosa}: incluir los rosas. */
    public static List<Item> de(Context ctx, int linea, boolean conRosa) {
        // Troncal Mexibús: incluye su exprés (12X), los códigos TR y los rosas del catálogo.
        List<Horarios.Ruta> rutas = Horarios.conServicios(ctx, linea);
        boolean troncalMxb = linea >= 101 && linea <= 104;

        List<Item> res = new ArrayList<>();
        Set<String> vistas = new HashSet<>();
        boolean hayRosaExp = false;
        for (Horarios.Ruta r : rutas) {
            boolean exp = r.linea >= 121 && r.linea <= 124
                    || (r.variante != null && r.variante.toLowerCase(Locale.ROOT).contains("expr"));
            boolean rosa = esRosa(r);
            if (rosa) hayRosaExp |= exp;
            if (rosa && !conRosa) continue;
            int tipo = exp ? (rosa ? ROSA_EXPRES : EXPRES) : (rosa ? ROSA_ORDINARIO : ORDINARIO);
            agregar(ctx, res, vistas, r, linea, tipo);
        }
        if (troncalMxb && conRosa) {
            // Rosa que el catálogo (servicios_mexibus.json, "_prefijos: Rosa") da a la línea pero
            // horarios.json no lista aparte: mismo recorrido y horario que su servicio normal.
            boolean rosaOrd = false, rosaExp = false;
            for (ServiciosMexibus.Svc s : ServiciosMexibus.deLinea(ctx, linea)) {
                if (!s.prefijoRosa && !s.rosa) continue;
                if ("express".equals(s.tipo)) rosaExp = true; else rosaOrd = true;
            }
            for (Horarios.Ruta r : rutas) {
                if (esRosa(r)) continue;
                boolean exp = r.linea >= 121;
                if (exp ? (rosaExp && !hayRosaExp) : rosaOrd) {
                    Horarios.Ruta copia = new Horarios.Ruta(r.linea, r.lineas, r.origen, r.destino, r.mixta,
                            exp ? "Exprés Rosa" : "Rosa ordinario", "Exclusivo mujeres");
                    agregar(ctx, res, vistas, copia, linea, exp ? ROSA_EXPRES : ROSA_ORDINARIO);
                }
            }
        }
        Collections.sort(res, (a, b) -> {
            boolean ta = a.completa && !a.expres(), tb = b.completa && !b.expres();
            if (ta != tb) return ta ? -1 : 1;                       // terminal a terminal primero
            if (a.estaciones != b.estaciones) return b.estaciones - a.estaciones;   // más estaciones
            return a.tipo - b.tipo;                                  // ordinario, rosa ord., exprés, rosa exp.
        });
        return res;
    }

    /** Color del servicio (páginas oficiales, servicios_mexibus.json): rosa, el de su exprés o {@code porDefecto}. */
    public static int color(Context ctx, Item it, int porDefecto) {
        int base = it.lineaBase;
        if (it.rosa()) {
            // Rosa OFICIAL de su línea (servicios_mexibus.json). En L2/L4, que también tienen rosa ordinario,
            // el rosa EXPRÉS va en el tono oscuro, igual que el recuadro de estación y el trazo.
            if (base >= 101 && base <= 104) {
                int c = ServiciosMexibus.colorRosa(ctx, base, it.tipo == ROSA_EXPRES);
                if (c == 0) c = ServiciosEstacion.COLOR_ROSA;
                boolean conRosaOrd = ServiciosMexibus.colorRosa(ctx, base, false) != 0;
                return it.tipo == ROSA_EXPRES && conRosaOrd ? ServiciosEstacion.oscurecer(c) : c;
            }
            return ServiciosEstacion.COLOR_ROSA;
        }
        if (it.expres() && base >= 101 && base <= 104) {
            ServiciosMexibus.Svc s = svcExpres(ctx, base, it.ruta, false);
            if (s != null && s.color != 0 && !s.rosa) return s.color;
            return ServiciosMexibus.colorServicio(base + 20, porDefecto);
        }
        return porDefecto;
    }

    /** El servicio con esa {@link Item#clave()} en la línea, o null. */
    public static Item buscar(Context ctx, int linea, String clave) {
        for (Item it : de(ctx, linea, true)) if (it.clave().equals(clave)) return it;
        return null;
    }

    static boolean esCircuito(Horarios.Ruta r) {
        return !r.mixta && (r.linea == 112 || r.linea == 113) && r.lineas.length <= 1;
    }

    private static boolean esRosa(Horarios.Ruta r) {
        return r.variante != null && r.variante.toLowerCase(Locale.ROOT).contains("rosa");
    }

    private static void agregar(Context ctx, List<Item> res, Set<String> vistas, Horarios.Ruta r, int linea, int tipo) {
        if (!vistas.add(r.origen + "|" + r.destino + "|" + r.variante + "|" + tipo)) return;
        List<Parada> ps = paradas(ctx, linea, r, tipo);
        Linea l = GtfsRepository.porNumero(ctx, linea);
        boolean completa = false;
        if (l != null && !r.mixta && !l.estaciones.isEmpty()) {
            int a = Horarios.idxEnLinea(l, r.origen), b = Horarios.idxEnLinea(l, r.destino);
            int ult = l.ultimaReal();
            completa = (a == 0 && b == ult) || (a == ult && b == 0) || ps.size() >= distintas(l);
        }
        // Circuito: la terminal de salida se repite al final (cierre del bucle); no cuenta dos veces.
        int n = esCircuito(r) && ps.size() > 1 ? ps.size() - 1 : ps.size();
        res.add(new Item(r, linea, tipo, n, completa));
    }

    private static int distintas(Linea l) {
        Set<String> s = new HashSet<>();
        for (Estacion e : l.estaciones) s.add(Planificador.norm(e.nombre));
        return s.size();
    }

    /** Paradas del servicio en orden origen → destino. */
    public static List<Parada> paradas(Context ctx, int lineaBase, Horarios.Ruta r, int tipo) {
        List<Parada> res = new ArrayList<>();
        // 1) Recorrido armado a mano (L4, L7, L3 Tenayuca–Buenavista, mixtas): orden real.
        RutasMixtas.SeqMixta sm = secuencia(r);
        if (sm != null) {
            for (int k = 0; k < sm.estaciones.length; k++) {
                if (sm.posiciones[k] != null) {
                    res.add(new Parada(sm.estaciones[k], sm.lineas[k], sm.iconos[k], sm.posiciones[k]));
                } else {
                    Estacion e = estacion(ctx, sm.lineas[k], sm.estaciones[k]);
                    res.add(new Parada(sm.estaciones[k], sm.lineas[k], e != null ? e.icono : "",
                            e != null ? e.posicion : null));
                }
            }
            return dedupe(res);
        }
        // 2) Exprés de Mexibús con paradas propias en servicios_mexibus.json.
        if (esCircuito(r)) {
            // Circuito (L2A/L3A): los datos de la línea ya vienen en el orden del bucle (ida y
            // regreso), así que se listan TODAS sus estaciones y se cierra en la terminal de salida.
            Linea l = GtfsRepository.porNumero(ctx, r.linea);
            if (l != null && !l.estaciones.isEmpty()) {
                int i0 = Math.max(0, Horarios.idxEnLinea(l, r.origen));
                int n = l.estaciones.size();
                for (int k = 0; k <= n; k++) {
                    Estacion e = l.estaciones.get((i0 + k) % n);
                    res.add(new Parada(Planificador.nombreMostrar(ctx, e.nombre, r.linea), r.linea, e.icono, e.posicion));
                }
                return dedupe(res);
            }
        }
        boolean exp = tipo == EXPRES || tipo == ROSA_EXPRES;
        int base = lineaBase >= 101 && lineaBase <= 104 ? lineaBase : (r.linea >= 121 ? r.linea - 20 : r.linea);
        if (exp && base >= 101 && base <= 104) {
            ServiciosMexibus.Svc s = svcExpres(ctx, base, r, tipo == ROSA_EXPRES);
            if (s != null && !s.estaciones.isEmpty()) {
                List<String> ns = new ArrayList<>(s.estaciones);
                if (!ns.isEmpty() && mismo(ns.get(ns.size() - 1), r.origen)) Collections.reverse(ns);
                for (String n : ns) {
                    Estacion e = estacion(ctx, base, n);
                    res.add(new Parada(e != null ? e.nombre : n, base, e != null ? e.icono : "",
                            e != null ? e.posicion : null));
                }
                return dedupe(res);
            }
        }
        // 3) Tramo sobre cada línea que toca (en mixtas, primero la del origen).
        List<Integer> lineas = new ArrayList<>();
        for (int x : r.lineas) {
            int ln = x >= 121 && x <= 124 ? x - 20 : x;
            if (!lineas.contains(ln)) lineas.add(ln);
        }
        if (lineas.isEmpty()) lineas.add(base);
        if (lineas.size() > 1) {
            Linea l0 = GtfsRepository.porNumero(ctx, lineas.get(0));
            if (l0 != null && Horarios.idxEnLinea(l0, r.origen) < 0) Collections.reverse(lineas);
        }
        for (int i = 0; i < lineas.size(); i++) {
            int ln = lineas.get(i);
            Linea l = GtfsRepository.porNumero(ctx, ln);
            if (l == null || l.estaciones.isEmpty()) continue;
            int[] t = Horarios.tramoEnLinea(ctx, ln, r);
            if (t == null) t = new int[]{0, l.ultimaReal()};
            boolean asc;
            int oi = Horarios.idxEnLinea(l, r.origen), di = Horarios.idxEnLinea(l, r.destino);
            if (oi >= 0) asc = oi == t[0];
            else if (di >= 0) asc = di == t[1];
            else asc = true;
            if (i == 0 && oi < 0 && di < 0) asc = true;
            List<Parada> tramo = new ArrayList<>();
            for (int k = t[0]; k <= t[1] && k < l.estaciones.size(); k++) {
                Estacion e = l.estaciones.get(k);
                tramo.add(new Parada(Planificador.nombreMostrar(ctx, e.nombre, ln), ln, e.icono, e.posicion));
            }
            if (!asc) Collections.reverse(tramo);
            res.addAll(tramo);
        }
        return dedupe(res);
    }

    /** Secuencia de RutasMixtas cuyo inicio y fin son el origen y destino del servicio. */
    private static RutasMixtas.SeqMixta secuencia(Horarios.Ruta r) {
        // Con variante ("Ruta Norte") solo las secuencias que la nombran: Ruta Norte y Ruta Sur de L4
        // comparten terminales y antes Ruta Norte se armaba con las paradas de Ruta Sur.
        List<RutasMixtas.SeqMixta> cands = RutasMixtas.candidatas(r.variante, r.lineas);
        for (RutasMixtas.SeqMixta sm : cands) {
            if (sm.estaciones.length < 2) continue;
            String a = sm.estaciones[0], b = sm.estaciones[sm.estaciones.length - 1];
            if (RutasMixtas.mismoNombre(a, r.origen) && RutasMixtas.mismoNombre(b, r.destino)) return sm;
        }
        for (RutasMixtas.SeqMixta sm : cands) {   // en sentido contrario, si es de doble vía
            if (sm.estaciones.length < 2 || sm.unaVia) continue;
            String a = sm.estaciones[0], b = sm.estaciones[sm.estaciones.length - 1];
            if (RutasMixtas.mismoNombre(b, r.origen) && RutasMixtas.mismoNombre(a, r.destino)) return sm;
        }
        return null;
    }

    private static ServiciosMexibus.Svc svcExpres(Context ctx, int base, Horarios.Ruta r, boolean rosa) {
        List<ServiciosMexibus.Svc> cands = new ArrayList<>();
        for (ServiciosMexibus.Svc s : ServiciosMexibus.deLinea(ctx, base))
            if ("express".equals(s.tipo) && !s.estaciones.isEmpty()) cands.add(s);
        String var = r.variante != null ? Planificador.norm(r.variante).replace("expres", "express") : "";
        // 1) mismo código que la variante ("Exprés 1" ↔ "Express 1")
        for (ServiciosMexibus.Svc s : cands)
            if (s.codigo != null && !var.isEmpty() && Planificador.norm(s.codigo).equals(var)) return s;
        // 2) mismas terminales (y mismo carácter rosa si lo hay)
        ServiciosMexibus.Svc porTerm = null;
        for (ServiciosMexibus.Svc s : cands) {
            boolean term = (mismo(s.origen, r.origen) && mismo(s.destino, r.destino))
                    || (mismo(s.origen, r.destino) && mismo(s.destino, r.origen));
            if (!term) continue;
            if (s.rosa == rosa) return s;
            if (porTerm == null) porTerm = s;
        }
        if (porTerm != null) return porTerm;
        return cands.size() == 1 ? cands.get(0) : null;
    }

    private static boolean mismo(String a, String b) {
        if (a == null || b == null) return false;
        String x = Planificador.norm(a), y = Planificador.norm(b);
        return !x.isEmpty() && !y.isEmpty() && (x.equals(y) || x.contains(y) || y.contains(x));
    }

    private static Estacion estacion(Context ctx, int linea, String nombre) {
        Linea l = GtfsRepository.porNumero(ctx, linea);
        if (l == null) return null;
        String q = Planificador.norm(nombre);
        for (Estacion e : l.estaciones) if (Planificador.norm(e.nombre).equals(q)) return e;
        for (Estacion e : l.estaciones) {
            String n = Planificador.norm(e.nombre);
            if (n.contains(q) || q.contains(n)) return e;
        }
        return null;
    }

    /** Quita andenes repetidos seguidos (una estación con 2 andenes en los datos). */
    private static List<Parada> dedupe(List<Parada> ps) {
        List<Parada> res = new ArrayList<>();
        String prev = null;
        for (Parada p : ps) {
            String n = Planificador.norm(p.nombre);
            if (n.equals(prev)) continue;
            res.add(p);
            prev = n;
        }
        return res;
    }
}
