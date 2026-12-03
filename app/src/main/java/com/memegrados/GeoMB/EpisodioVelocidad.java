package com.memegrados.GeoMB;

import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Locale;

/**
 * Un episodio de exceso de velocidad durante el recorrido: desde que el GPS pasa el umbral hasta que
 * baja del umbral de reinicio. Guarda cada lectura para el reporte: dónde y cuándo empezó y terminó,
 * la velocidad máxima (hora y lugar), cuánto tiempo estuvo arriba del umbral y cerca de la máxima, y
 * la distancia recorrida. Pura (sin Android) para poder probarla.
 */
final class EpisodioVelocidad {

    /** Margen bajo la máxima para contar "tiempo en velocidad máxima" (km/h). */
    static final float MARGEN_MAX_KMH = 5f;
    /** Tolerancia sobre la velocidad máxima permitida (6 %, dentro del 5–7 % pedido): pasarla un poco no cuenta como exceso... */
    static final float TOLERANCIA = 0.06f;
    /** ...salvo que se sostenga arriba del límite más de este tiempo. */
    static final long SOSTENIDO_MAX_MS = 60_000L;

    private final float umbralKmh;
    private final List<long[]> tiempos = new ArrayList<>();      // ms
    private final List<double[]> puntos = new ArrayList<>();     // lat, lon, kmh
    private boolean terminado = false;

    EpisodioVelocidad(float umbralKmh, long ms, double lat, double lon, float kmh) {
        this.umbralKmh = umbralKmh;
        agregar(ms, lat, lon, kmh);
    }

    void agregar(long ms, double lat, double lon, float kmh) {
        if (terminado) return;
        tiempos.add(new long[]{ms});
        puntos.add(new double[]{lat, lon, kmh});
    }

    /** Cierra el episodio en esta lectura (la primera ya por debajo del umbral de reinicio). */
    void terminar(long ms, double lat, double lon, float kmh) {
        agregar(ms, lat, lon, kmh);
        terminado = true;
    }

    long inicioMs() { return tiempos.get(0)[0]; }
    long finMs() { return tiempos.get(tiempos.size() - 1)[0]; }
    double[] inicio() { return puntos.get(0); }
    double[] fin() { return puntos.get(puntos.size() - 1); }

    int idxMax() {
        int m = 0;
        for (int i = 1; i < puntos.size(); i++) if (puntos.get(i)[2] > puntos.get(m)[2]) m = i;
        return m;
    }

    float maxKmh() { return (float) puntos.get(idxMax())[2]; }
    long maxMs() { return tiempos.get(idxMax())[0]; }
    double[] maxPos() { return puntos.get(idxMax()); }

    /** Tiempo (ms) en lecturas que cumplen {@code kmh >= minimo}: cada lectura cuenta hasta la siguiente. */
    private long tiempoDesde(float minimo) {
        long t = 0;
        for (int i = 0; i + 1 < puntos.size(); i++)
            if (puntos.get(i)[2] >= minimo) t += tiempos.get(i + 1)[0] - tiempos.get(i)[0];
        return t;
    }

    long msArribaDelUmbral() { return tiempoDesde(umbralKmh); }

    /** Velocidad desde la que ya es exceso aunque dure poco (límite + TOLERANCIA). */
    float limiteConTolerancia() { return umbralKmh * (1f + TOLERANCIA); }

    /** ¿Es un exceso reportable? Rebasó el límite más la tolerancia ({@link #TOLERANCIA}), o estuvo arriba del
     *  límite (dentro de la tolerancia) por más de un minuto. Si no, se descarta sin reporte. */
    boolean esExceso() {
        return maxKmh() > limiteConTolerancia() || msArribaDelUmbral() > SOSTENIDO_MAX_MS;
    }
    long msCercaDeMax() { return tiempoDesde(maxKmh() - MARGEN_MAX_KMH); }

    /** Distancia (m) recorrida durante el episodio. */
    double metros() {
        double m = 0;
        for (int i = 0; i + 1 < puntos.size(); i++) {
            double[] a = puntos.get(i), b = puntos.get(i + 1);
            m += haversine(a[0], a[1], b[0], b[1]);
        }
        return m;
    }

    /** Texto del reporte (va en la descripción del correo y del PDF). */
    String descripcion() {
        SimpleDateFormat h = new SimpleDateFormat("HH:mm:ss", Locale.getDefault());
        double[] ini = inicio(), fin = fin(), mx = maxPos();
        StringBuilder b = new StringBuilder();
        b.append("Exceso de velocidad detectado por GPS durante el recorrido.\n");
        b.append(String.format(Locale.US, "- Límite: %d km/h (tolerancia del %d %%: hasta %.1f km/h, no sostenida más de 1 min).\n",
                Math.round(umbralKmh), Math.round(TOLERANCIA * 100), limiteConTolerancia()));
        b.append(String.format(Locale.US, "- Velocidad máxima: %d km/h a las %s en %.5f, %.5f.\n",
                Math.round(maxKmh()), h.format(new Date(maxMs())), mx[0], mx[1]));
        b.append(String.format(Locale.US, "- Tiempo en velocidad máxima (%d km/h o más): %s.\n",
                Math.round(maxKmh() - MARGEN_MAX_KMH), duracion(msCercaDeMax())));
        b.append(String.format(Locale.US, "- Tiempo arriba de %d km/h: %s.\n",
                Math.round(umbralKmh), duracion(msArribaDelUmbral())));
        b.append(String.format(Locale.US, "- Desde: %.5f, %.5f a las %s.\n", ini[0], ini[1], h.format(new Date(inicioMs()))));
        b.append(String.format(Locale.US, "- Hasta: %.5f, %.5f a las %s.\n", fin[0], fin[1], h.format(new Date(finMs()))));
        b.append(String.format(Locale.US, "- Duración total del episodio: %s; distancia recorrida: %.2f km.",
                duracion(finMs() - inicioMs()), metros() / 1000.0));
        return b.toString();
    }

    static String duracion(long ms) {
        long s = Math.max(0, Math.round(ms / 1000.0));
        if (s < 60) return s + " s";
        return (s / 60) + " min " + (s % 60) + " s";
    }

    private static double haversine(double la1, double lo1, double la2, double lo2) {
        double dLa = Math.toRadians(la2 - la1), dLo = Math.toRadians(lo2 - lo1);
        double a = Math.sin(dLa / 2) * Math.sin(dLa / 2)
                + Math.cos(Math.toRadians(la1)) * Math.cos(Math.toRadians(la2)) * Math.sin(dLo / 2) * Math.sin(dLo / 2);
        return 2 * 6371000.0 * Math.asin(Math.min(1.0, Math.sqrt(a)));
    }
}
