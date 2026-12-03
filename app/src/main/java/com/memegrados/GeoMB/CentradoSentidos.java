package com.memegrados.GeoMB;

import com.google.android.gms.maps.model.LatLng;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Estaciones en tramos donde la línea va por DOS calzadas separadas, una por sentido (L5 en Aragón y
 * en Eje 3 Oriente sur). El punto del catálogo suele estar pegado a uno de los dos carriles, así que
 * desde el otro sentido la estación quedaba lejos (hasta ~59 m) y el aviso de "llegando" se
 * retrasaba o no sonaba. También las que quedaron a un lado de un trazo compartido por ambos sentidos.
 * Aquí la estación se mueve al PUNTO MEDIO entre los dos carriles y su radio de
 * cobertura crece exactamente lo que se desplazó, para que ambos sentidos queden cubiertos igual.
 * Puro (sin Android) para probarlo con JUnit.
 */
final class CentradoSentidos {

    private CentradoSentidos() {}

    /** Separación mínima entre los dos carriles para considerar el tramo "separado por sentido". */
    static final double SEPARACION_MIN_M = 15.0;
    /** Estación a un lado del trazo (los dos sentidos por la MISMA calle) a esta distancia o más de
     *  ambos carriles: también se lleva al centro del trazo (L5: Talismán ~31 m, 314 Memorial ~60 m). */
    static final double FUERA_DEL_TRAZO_M = 15.0;
    /** Si la estación está más lejos que esto de alguno de los carriles, no es de ese tramo: no se toca. */
    static final double LEJANIA_MAX_M = 80.0;

    private static final double M_GRADO = 111320.0;

    /** "línea|estación" → metros extra de cobertura (lo que se movió). Lo llena GtfsRepository al
     *  cargar las líneas; vacío hasta entonces. */
    private static volatile Map<String, Float> cobertura = Collections.emptyMap();

    static void registrarCobertura(Map<String, Float> m) {
        cobertura = m == null ? Collections.emptyMap() : Collections.unmodifiableMap(new HashMap<>(m));
    }

    /** Metros que crece el radio de la estación (0 si no se centró). */
    static float coberturaExtra(int linea, String estacion) {
        Float f = cobertura.get(linea + "|" + estacion);
        return f != null ? f : 0f;
    }

    static final class Resultado {
        final List<Estacion> estaciones;
        /** Nombre de estación → metros extra de cobertura (lo que se desplazó). */
        final Map<String, Float> extraM;
        Resultado(List<Estacion> e, Map<String, Float> x) { estaciones = e; extraM = x; }
    }

    /**
     * @param est    estaciones de la línea en orden (las terminales, primera y última, no se tocan:
     *               ahí los dos sentidos se unen en el retorno).
     * @param ida    trazo de un sentido.
     * @param vuelta trazo del otro sentido.
     */
    static Resultado centrar(List<Estacion> est, List<LatLng> ida, List<LatLng> vuelta) {
        if (est == null || ida == null || vuelta == null || ida.size() < 2 || vuelta.size() < 2) {
            return new Resultado(est, Collections.emptyMap());
        }
        List<Estacion> res = new ArrayList<>(est.size());
        Map<String, Float> extra = new HashMap<>();
        for (int i = 0; i < est.size(); i++) {
            Estacion e = est.get(i);
            boolean terminal = i == 0 || i == est.size() - 1;
            LatLng qi = terminal ? null : proyectar(e.posicion, ida);
            LatLng qv = terminal ? null : proyectar(e.posicion, vuelta);
            if (qi == null || qv == null
                    || dist(e.posicion, qi) > LEJANIA_MAX_M || dist(e.posicion, qv) > LEJANIA_MAX_M
                    || (dist(qi, qv) < SEPARACION_MIN_M
                        && Math.min(dist(e.posicion, qi), dist(e.posicion, qv)) < FUERA_DEL_TRAZO_M)) {
                res.add(e);
                continue;
            }
            LatLng centro = new LatLng((qi.latitude + qv.latitude) / 2, (qi.longitude + qv.longitude) / 2);
            float movido = (float) dist(e.posicion, centro);
            res.add(new Estacion(e.nombre, centro.latitude, centro.longitude, e.icono, e.soloMapa));
            extra.put(e.nombre, movido);
        }
        return new Resultado(Collections.unmodifiableList(res), Collections.unmodifiableMap(extra));
    }

    /** Punto del trazo más cercano a p (proyección perpendicular sobre el tramo más cercano). */
    static LatLng proyectar(LatLng p, List<LatLng> ruta) {
        double k = Math.cos(Math.toRadians(p.latitude));
        double mejor = Double.MAX_VALUE;
        LatLng q = null;
        for (int i = 1; i < ruta.size(); i++) {
            LatLng a = ruta.get(i - 1), b = ruta.get(i);
            double ax = (a.longitude - p.longitude) * k, ay = a.latitude - p.latitude;
            double bx = (b.longitude - p.longitude) * k, by = b.latitude - p.latitude;
            double dx = bx - ax, dy = by - ay, l2 = dx * dx + dy * dy;
            double t = l2 == 0 ? 0 : Math.max(0, Math.min(1, -(ax * dx + ay * dy) / l2));
            double cx = ax + t * dx, cy = ay + t * dy, d = cx * cx + cy * cy;
            if (d < mejor) {
                mejor = d;
                q = new LatLng(a.latitude + t * (b.latitude - a.latitude), a.longitude + t * (b.longitude - a.longitude));
            }
        }
        return q;
    }

    static double dist(LatLng a, LatLng b) {
        double dy = (a.latitude - b.latitude) * M_GRADO;
        double dx = (a.longitude - b.longitude) * M_GRADO * Math.cos(Math.toRadians((a.latitude + b.latitude) / 2));
        return Math.hypot(dx, dy);
    }
}
