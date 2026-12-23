package com.memegrados.GeoMB;

import com.google.android.gms.maps.model.LatLng;

import java.util.ArrayList;
import java.util.List;

/**
 * Parte el trazo de una línea exprés de Mexibús en TRAMOS entre paradas, y dice qué servicios
 * (con su color) recorren cada tramo -- para dibujarlo con los colores de cada servicio intercalados
 * en el punteado (L3: Exprés 1 morado, 2 naranja, 3 azul, Rosa rojo; L1: TR3, TR4...).
 * Un servicio cubre desde su primera hasta su última parada (pasa por las que salta). Pura: sin
 * Android, para poder probarla.
 */
final class TrazoServicios {

    private TrazoServicios() {}

    /** Un servicio: su color y sus paradas (claves normalizadas; vacío = toda la línea). */
    static final class Svc {
        final int color;
        final List<String> paradas;
        Svc(int color, List<String> paradas) { this.color = color; this.paradas = paradas; }
    }

    /** Un tramo del trazo y los colores de los servicios que lo recorren (en orden fijo). */
    static final class Tramo {
        final List<LatLng> puntos;
        final List<Integer> colores;
        Tramo(List<LatLng> puntos, List<Integer> colores) { this.puntos = puntos; this.colores = colores; }
    }

    /**
     * @param ruta      puntos del trazo (en orden)
     * @param nombres   claves de las estaciones de la línea (mismo orden que {@code posiciones})
     * @param posiciones posición de cada estación
     */
    static List<Tramo> tramos(List<LatLng> ruta, List<String> nombres, List<LatLng> posiciones, List<Svc> servicios) {
        List<Tramo> res = new ArrayList<>();
        if (ruta == null || ruta.size() < 2 || servicios.isEmpty()) return res;
        int n = nombres.size();
        int[] idx = new int[n];
        for (int i = 0; i < n; i++) idx[i] = verticeMasCercano(ruta, posiciones.get(i));

        // Rango [desde, hasta] (en vértices de la ruta) de cada servicio.
        int[][] rango = new int[servicios.size()][];
        for (int s = 0; s < servicios.size(); s++) {
            Svc sv = servicios.get(s);
            int lo = Integer.MAX_VALUE, hi = Integer.MIN_VALUE;
            for (int i = 0; i < n; i++) {
                if (!sv.paradas.isEmpty() && !contiene(sv.paradas, nombres.get(i))) continue;
                lo = Math.min(lo, idx[i]); hi = Math.max(hi, idx[i]);
            }
            if (sv.paradas.isEmpty() || lo == Integer.MAX_VALUE) { lo = 0; hi = ruta.size() - 1; }
            rango[s] = new int[]{lo, hi};
        }

        // Cortes: inicio y fin del trazo + cada estación.
        java.util.TreeSet<Integer> cortes = new java.util.TreeSet<>();
        cortes.add(0);
        cortes.add(ruta.size() - 1);
        for (int v : idx) cortes.add(v);
        // Los extremos del trazo (antes de la primera estación / después de la última) cuentan
        // como parte del servicio que llega a esa estación extrema.
        int primera = cortes.higher(0) != null ? cortes.higher(0) : ruta.size() - 1;
        int ultima = cortes.lower(ruta.size() - 1) != null ? cortes.lower(ruta.size() - 1) : 0;
        Integer prev = null;
        for (int c : cortes) {
            if (prev != null && c > prev) {
                List<Integer> colores = new ArrayList<>();
                for (int s = 0; s < servicios.size(); s++) {
                    int lo = rango[s][0] <= primera ? 0 : rango[s][0];
                    int hi = rango[s][1] >= ultima ? ruta.size() - 1 : rango[s][1];
                    if (lo <= prev && hi >= c && !colores.contains(servicios.get(s).color)) colores.add(servicios.get(s).color);
                }
                if (!colores.isEmpty()) res.add(new Tramo(new ArrayList<>(ruta.subList(prev, c + 1)), colores));
            }
            prev = c;
        }
        return res;
    }

    /**
     * Une los tramos SEGUIDOS que llevan los mismos colores en uno solo (el punto final de uno es el
     * inicial del siguiente). El mapa queda igual, pero con muchas menos polylines: antes eran ~890 para
     * todo el Mexibús (una por tramo entre estaciones y por color) y cada addPolyline cuesta varios ms
     * en el hilo principal — en gama baja eran ~12 s de pantalla congelada al abrir.
     */
    static List<Tramo> unirContiguos(List<Tramo> tramos) {
        List<Tramo> res = new ArrayList<>();
        Tramo act = null;
        for (Tramo t : tramos) {
            if (act != null && act.colores.equals(t.colores) && !t.puntos.isEmpty() && !act.puntos.isEmpty()
                    && act.puntos.get(act.puntos.size() - 1).equals(t.puntos.get(0))) {
                act.puntos.addAll(t.puntos.subList(1, t.puntos.size()));
                continue;
            }
            act = new Tramo(new ArrayList<>(t.puntos), t.colores);
            res.add(act);
        }
        return res;
    }

    private static boolean contiene(List<String> paradas, String clave) {
        for (String p : paradas) if (ServiciosMexibus.mismoNombre(p, clave)) return true;
        return false;
    }

    static int verticeMasCercano(List<LatLng> ruta, LatLng p) {
        int mejor = 0;
        double dMejor = Double.MAX_VALUE;
        for (int i = 0; i < ruta.size(); i++) {
            LatLng q = ruta.get(i);
            double dy = q.latitude - p.latitude, dx = (q.longitude - p.longitude) * 0.94;   // cos(19.5°)
            double d = dx * dx + dy * dy;
            if (d < dMejor) { dMejor = d; mejor = i; }
        }
        return mejor;
    }
}
