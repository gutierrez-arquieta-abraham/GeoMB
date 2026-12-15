package com.memegrados.GeoMB;

import com.google.android.gms.maps.model.LatLng;

import java.util.HashMap;
import java.util.Map;

/**
 * Andenes separados por sentido en Metrobús: tramos donde cada sentido va por su propio carril y
 * su propio techo, a veces desfasado a lo largo de la calle (L5 en Eduardo Molina, de Río Consulado
 * a 314 Memorial: los techos hacia el norte quedan a 23-72 m del techo hacia el sur). El catálogo
 * tiene un solo punto por estación (sobre el techo hacia el sur), así que el aviso de llegada hacia
 * el norte podía quedar fuera del radio. Los puntos hacia el norte se tomaron de la imagen satelital
 * y se ajustaron sobre el carril de ida.
 *
 * <p>Cada fila: estación, andén de IDA (lat, lon), andén de VUELTA (lat, lon) y dirección de la ida
 * en la estación (dLat, dLon normalizados, con dLon ya escalado por cos(lat)).
 */
final class AndenesMb {

    private AndenesMb() {}

    private static final String[][] L5 = {
            {"Río Consulado", "19.45363", "-99.1083", "19.45361", "-99.1086", "0.922", "0.387"},
            {"Río Santa Coleta", "19.456026", "-99.107371", "19.4561", "-99.10758", "0.924", "0.382"},
            {"Oriente 101", "19.460908", "-99.105336", "19.4609", "-99.10572", "0.932", "0.362"},
            {"Victoria", "19.467305", "-99.102646", "19.46746", "-99.10296", "0.929", "0.371"},
            {"Talismán", "19.470901", "-99.101122", "19.47105", "-99.10146", "0.928", "0.373"},
            {"Río de Guadalupe", "19.475925", "-99.098936", "19.47608", "-99.09932", "0.927", "0.374"},
            {"San Juan de Aragón", "19.479431", "-99.097427", "19.48001", "-99.09774", "0.927", "0.375"},
            {"Preparatoria 3", "19.483171", "-99.095842", "19.4834", "-99.09631", "0.927", "0.376"},
            {"El Coyol", "19.487499", "-99.093948", "19.48765", "-99.09442", "0.928", "0.373"},
            {"Vasco de Quiroga", "19.493237", "-99.091523", "19.49336", "-99.092", "0.927", "0.375"},
            {"5 de Mayo", "19.496895", "-99.089974", "19.49715", "-99.09043", "0.928", "0.372"},
            {"314 Memorial New's Divine", "19.500525", "-99.088441", "19.50052", "-99.08906", "0.928", "0.372"},
    };

    private static final Map<String, double[]> MAPA = new HashMap<>();
    static {
        for (String[] f : L5) {
            double[] v = new double[6];
            for (int i = 0; i < 6; i++) v[i] = Double.parseDouble(f[i + 1]);
            MAPA.put(5 + "|" + Planificador.norm(f[0]), v);
        }
    }

    /** ¿Esta estación tiene un andén por sentido registrado? */
    static boolean tiene(int linea, String nombre) {
        return nombre != null && MAPA.containsKey(linea + "|" + Planificador.norm(nombre));
    }

    /**
     * Andén del sentido de viaje. {@code desde}/{@code hacia}: estación anterior y siguiente de la
     * MISMA línea en el recorrido (cualquiera puede ser null). Sin sentido conocido devuelve
     * {@code pos} sin cambio.
     */
    static LatLng anden(int linea, String nombre, LatLng pos, LatLng desde, LatLng hacia) {
        if (nombre == null || pos == null) return pos;
        double[] v = MAPA.get(linea + "|" + Planificador.norm(nombre));
        if (v == null) return pos;
        double dy, dx;
        if (hacia != null) { dy = hacia.latitude - pos.latitude; dx = hacia.longitude - pos.longitude; }
        else if (desde != null) { dy = pos.latitude - desde.latitude; dx = pos.longitude - desde.longitude; }
        else return pos;
        dx *= Math.cos(Math.toRadians(pos.latitude));
        double prod = dy * v[4] + dx * v[5];
        if (prod == 0) return pos;
        return prod > 0 ? new LatLng(v[0], v[1]) : new LatLng(v[2], v[3]);
    }
}
