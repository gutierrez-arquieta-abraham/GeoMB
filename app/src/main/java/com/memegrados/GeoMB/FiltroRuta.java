package com.memegrados.GeoMB;

import com.google.android.gms.maps.model.LatLng;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;

/**
 * Con una ruta trazada, qué unidades se siguen mostrando en el mapa: solo las que van SOBRE el trazo
 * (a {@link #TOLERANCIA_M} o menos) y, si reportan línea, de una de las líneas de la ruta. El resto se
 * oculta para que el mapa no cargue cientos de marcadores que no sirven para ese viaje.
 */
final class FiltroRuta {
    static final double TOLERANCIA_M = 150;

    private final List<List<LatLng>> tramos;
    private final Set<Integer> lineas;
    private final double minLat, maxLat, minLon, maxLon;   // caja del trazo + tolerancia (descarte rápido)

    FiltroRuta(List<List<LatLng>> tramos, Set<Integer> lineas) {
        this.tramos = new ArrayList<>();
        this.lineas = lineas;
        double a = 90, b = -90, c = 180, d = -180;
        for (List<LatLng> t : tramos) {
            if (t == null || t.isEmpty()) continue;
            this.tramos.add(t);
            for (LatLng p : t) {
                a = Math.min(a, p.latitude); b = Math.max(b, p.latitude);
                c = Math.min(c, p.longitude); d = Math.max(d, p.longitude);
            }
        }
        double gLat = TOLERANCIA_M / 111320.0;
        double gLon = gLat / Math.max(0.2, Math.cos(Math.toRadians((a + b) / 2)));
        minLat = a - gLat; maxLat = b + gLat; minLon = c - gLon; maxLon = d + gLon;
    }

    boolean incluye(Integer linea, LatLng p) {
        if (p == null || tramos.isEmpty()) return false;
        if (linea != null && lineas != null && !lineas.isEmpty() && !lineas.contains(linea)) return false;
        if (p.latitude < minLat || p.latitude > maxLat || p.longitude < minLon || p.longitude > maxLon) return false;
        for (List<LatLng> t : tramos) {
            if (t.size() == 1 && distancia(p, t.get(0)) <= TOLERANCIA_M) return true;
            for (int i = 1; i < t.size(); i++)
                if (distSegmento(p, t.get(i - 1), t.get(i)) <= TOLERANCIA_M) return true;
        }
        return false;
    }

    private static double distancia(LatLng a, LatLng b) {
        double kx = Math.cos(Math.toRadians(a.latitude)) * 111320.0;
        double dx = (b.longitude - a.longitude) * kx, dy = (b.latitude - a.latitude) * 111320.0;
        return Math.sqrt(dx * dx + dy * dy);
    }

    /** Distancia (m, plano local) del punto p al segmento a-b. */
    static double distSegmento(LatLng p, LatLng a, LatLng b) {
        double kx = Math.cos(Math.toRadians(p.latitude)) * 111320.0, ky = 111320.0;
        double ax = (a.longitude - p.longitude) * kx, ay = (a.latitude - p.latitude) * ky;
        double bx = (b.longitude - p.longitude) * kx, by = (b.latitude - p.latitude) * ky;
        double vx = bx - ax, vy = by - ay;
        double l2 = vx * vx + vy * vy;
        double t = l2 == 0 ? 0 : Math.max(0, Math.min(1, -(ax * vx + ay * vy) / l2));
        double cx = ax + t * vx, cy = ay + t * vy;
        return Math.sqrt(cx * cx + cy * cy);
    }
}
