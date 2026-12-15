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
 * <p>También L1 (Dep. 18 Mzo, Potrero, Insurgentes, El Caminero), L2 (De la Salle),
 * L5 sur (Preparatoria 1, Ganaderos a Oriente 116) y L7 (Campo Marte). En terminales con un solo
 * techo (El Caminero, Preparatoria 1) los dos andenes son el mismo punto: corrige el punto del
 * catálogo, que quedaba fuera del techo.
 *
 * <p>Cada fila: línea, estación, andén de IDA (lat, lon), andén de VUELTA (lat, lon) y dirección de la ida
 * en la estación (dLat, dLon normalizados, con dLon ya escalado por cos(lat)).
 */
final class AndenesMb {

    private AndenesMb() {}

    private static final String[][] FILAS = {
            {"5", "Río Consulado", "19.453630", "-99.108300", "19.453610", "-99.108600", "0.926", "0.377"},
            {"5", "Río Santa Coleta", "19.456026", "-99.107371", "19.456100", "-99.107580", "0.923", "0.384"},
            {"5", "Oriente 101", "19.460908", "-99.105336", "19.460892", "-99.105698", "0.931", "0.364"},
            {"5", "Victoria", "19.467305", "-99.102646", "19.467446", "-99.102922", "0.928", "0.373"},
            {"5", "Talismán", "19.470901", "-99.101122", "19.471034", "-99.101416", "0.928", "0.373"},
            {"5", "Río de Guadalupe", "19.475925", "-99.098936", "19.476080", "-99.099320", "0.928", "0.374"},
            {"5", "San Juan de Aragón", "19.479431", "-99.097427", "19.480001", "-99.097717", "0.927", "0.374"},
            {"5", "Preparatoria 3", "19.483171", "-99.095842", "19.483389", "-99.096280", "0.927", "0.374"},
            {"5", "El Coyol", "19.487499", "-99.093948", "19.487636", "-99.094375", "0.928", "0.372"},
            {"5", "Vasco de Quiroga", "19.493237", "-99.091523", "19.493372", "-99.092033", "0.927", "0.374"},
            {"5", "5 de Mayo", "19.496895", "-99.089974", "19.497163", "-99.090466", "0.927", "0.374"},
            {"5", "314 Memorial New's Divine", "19.500525", "-99.088441", "19.500524", "-99.089070", "0.929", "0.371"},
            {"1", "Dep. 18 Mzo", "19.486369", "-99.124590", "19.486224", "-99.124446", "-0.784", "-0.620"},
            {"1", "Potrero", "19.476700", "-99.132581", "19.476772", "-99.132173", "-0.798", "-0.602"},
            {"1", "Insurgentes", "19.424143", "-99.163273", "19.423370", "-99.162480", "-0.481", "-0.877"},
            {"1", "El Caminero", "19.279372", "-99.168993", "19.279372", "-99.168993", "-0.433", "0.902"},
            {"2", "De la Salle", "19.407518", "-99.183423", "19.407598", "-99.183450", "-0.300", "0.954"},
            {"5", "Preparatoria 1", "19.273540", "-99.120460", "19.273540", "-99.120460", "0.745", "0.667"},
            {"5", "Ganaderos", "19.350636", "-99.110773", "19.350592", "-99.111073", "0.993", "0.114"},
            {"5", "Churubusco Oriente", "19.371780", "-99.107680", "19.371821", "-99.107967", "0.981", "0.196"},
            {"5", "Aculco", "19.374914", "-99.107918", "19.374870", "-99.108160", "0.964", "-0.266"},
            {"5", "Apatlaco", "19.378019", "-99.108937", "19.378009", "-99.109226", "0.940", "-0.341"},
            {"5", "Oriente 116", "19.390161", "-99.112517", "19.390160", "-99.112750", "0.925", "-0.380"},
            {"7", "Campo Marte", "19.426710", "-99.199360", "19.427067", "-99.199429", "0.025", "-1.000"},
    };

    private static final Map<String, double[]> MAPA = new HashMap<>();
    static {
        for (String[] f : FILAS) {
            double[] v = new double[6];
            for (int i = 0; i < 6; i++) v[i] = Double.parseDouble(f[i + 2]);
            MAPA.put(f[0] + "|" + Planificador.norm(f[1]), v);
        }
    }

    /** {latIda, lonIda, latVuelta, lonVuelta, dLatIda, dLonIda} o null si la estación no tiene
     *  andenes por sentido registrados. */
    static double[] datos(int linea, String nombre) {
        return nombre == null ? null : MAPA.get(linea + "|" + Planificador.norm(nombre));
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
