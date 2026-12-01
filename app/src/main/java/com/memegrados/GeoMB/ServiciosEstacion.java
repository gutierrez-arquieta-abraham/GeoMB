package com.memegrados.GeoMB;

import android.content.Context;

import java.util.ArrayList;
import java.util.List;

/**
 * Qué servicios para en una estación y con qué líneas tiene correspondencia. Lo usan la carta de
 * estación ({@link CartaEstacion}) y los puntos de servicio sobre el ícono del mapa.
 * <ul>
 *   <li>Mexibús: ordinario (su línea 10X/11X), exprés (la 12X de su línea) y rosa (servicios de
 *       {@code servicios_mexibus.json} marcados rosa que paran ahí, o "_prefijos: Rosa" = en toda la línea).</li>
 *   <li>Metrobús: no tiene exprés ni rosa; sus "servicios" son las rutas de Horarios que pasan por la
 *       estación (p. ej. "Indios Verdes – Insurgentes").</li>
 *   <li>Mexicable: un solo servicio.</li>
 * </ul>
 */
final class ServiciosEstacion {

    /** Colores de los puntos de servicio (el ordinario usa el de la línea). */
    static final int COLOR_EXPRES = 0xFF7B1FA2;   // morado
    static final int COLOR_ROSA = 0xFFEC407A;     // rosa

    final boolean ordinario, expres, rosa;
    /** Nombres de servicios/rutas concretos que paran ahí ("TR3", "Indios Verdes – Insurgentes"...). */
    final List<String> rutas;

    private ServiciosEstacion(boolean ordinario, boolean expres, boolean rosa, List<String> rutas) {
        this.ordinario = ordinario; this.expres = expres; this.rosa = rosa; this.rutas = rutas;
    }

    static ServiciosEstacion de(Context ctx, int linea, String nombre) {
        List<String> rutas = new ArrayList<>();
        if (linea >= 100 && linea < 200) {
            boolean esExpres = linea >= 121 && linea <= 124;
            boolean esRamal = linea >= 111 && linea <= 113;
            int ord = esExpres ? linea - 20 : linea;
            boolean ordinario = enLinea(ctx, ord, nombre);
            boolean expres = !esRamal && enLinea(ctx, (esExpres ? linea : linea + 20), nombre);
            boolean rosa = false;
            int base = esRamal ? 0 : ord;
            for (ServiciosMexibus.Svc s : ServiciosMexibus.deLinea(ctx, base)) {
                boolean exp = "express".equals(s.tipo);
                if (exp ? !expres : !ordinario) continue;
                if (!s.paraEn(nombre)) continue;
                if (s.rosa || s.prefijoRosa) rosa = true;
                if (s.codigo != null && !s.codigo.isEmpty() && !rutas.contains(s.codigo)) rutas.add(s.codigo);
            }
            return new ServiciosEstacion(ordinario || esRamal, expres, rosa, rutas);
        }
        if (linea < 100) {
            for (Horarios.Ruta r : Horarios.quePasanPor(ctx, linea, nombre)) {
                String t = r.origen + " – " + r.destino + (r.variante != null && !r.variante.isEmpty() ? " (" + r.variante + ")" : "");
                if (!rutas.contains(t)) rutas.add(t);
            }
        }
        return new ServiciosEstacion(true, false, false, rutas);
    }

    private static boolean enLinea(Context ctx, int linea, String nombre) {
        Linea l = GtfsRepository.porNumero(ctx, linea);
        if (l == null) return false;
        String q = clave(nombre);
        for (Estacion e : l.estaciones)
            if (!e.soloMapa && clave(e.nombre).equals(q)) return true;
        return false;
    }

    /** Nombre comparable entre líneas: sin "MXB ", sin el paréntesis de conexión, normalizado
     *  ("Pantitlán (conexión Metrobús L4)" = "Pantitlán"). */
    static String clave(String nombre) {
        String s = Planificador.sinMxb(nombre == null ? "" : nombre);
        int par = s.indexOf('(');
        return Planificador.norm(par >= 0 ? s.substring(0, par) : s);
    }
}
