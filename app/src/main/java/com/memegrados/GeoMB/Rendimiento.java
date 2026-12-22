package com.memegrados.GeoMB;

import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;

/**
 * Medidor de tiempos LOCAL (no manda nada a internet): hitos del arranque (ms desde que se creó la app,
 * solo la primera vez) y duración de las funciones que más pesan (última, peor y promedio). Se ve en
 * Configuración → "Diagnóstico de rendimiento" y se puede copiar para mandarlo, así se sabe qué se traba
 * en los teléfonos donde la app va lenta.
 */
final class Rendimiento {
    private Rendimiento() {}

    private static long inicioNs = System.nanoTime();
    private static final Map<String, Long> HITOS = new LinkedHashMap<>();
    private static final Map<String, long[]> MEDIDAS = new LinkedHashMap<>();   // {n, últimaNs, peorNs, sumaNs}

    /** Lo llama GeoMBApplication.onCreate: punto cero de los hitos. */
    static synchronized void marcarInicio() {
        inicioNs = System.nanoTime();
        HITOS.clear();
    }

    /** Registra un hito del arranque (solo la PRIMERA vez que ocurre). */
    static synchronized void hito(String nombre) {
        if (!HITOS.containsKey(nombre)) HITOS.put(nombre, (System.nanoTime() - inicioNs) / 1_000_000L);
    }

    /** Marca de inicio para {@link #fin}. */
    static long ini() { return System.nanoTime(); }

    /** Registra la duración de {@code nombre} desde {@code t0} (de {@link #ini}). Devuelve los ms. */
    static synchronized double fin(String nombre, long t0) {
        long d = System.nanoTime() - t0;
        long[] m = MEDIDAS.get(nombre);
        if (m == null) { m = new long[4]; MEDIDAS.put(nombre, m); }
        m[0]++; m[1] = d; m[2] = Math.max(m[2], d); m[3] += d;
        return d / 1e6;
    }

    static synchronized Long hitoMs(String nombre) { return HITOS.get(nombre); }

    static synchronized double peorMs(String nombre) {
        long[] m = MEDIDAS.get(nombre);
        return m == null ? -1 : m[2] / 1e6;
    }

    /** Texto del reporte (para el diálogo y para copiar). */
    static synchronized String reporte(String encabezado) {
        StringBuilder sb = new StringBuilder(encabezado).append('\n');
        sb.append("\n— Arranque (ms desde que abrió la app) —\n");
        if (HITOS.isEmpty()) sb.append("(sin datos todavía)\n");
        for (Map.Entry<String, Long> e : HITOS.entrySet())
            sb.append(String.format(Locale.US, "%-28s %7d%n", e.getKey(), e.getValue()));
        sb.append("\n— Funciones (ms: última / peor / promedio · veces) —\n");
        if (MEDIDAS.isEmpty()) sb.append("(sin datos todavía)\n");
        for (Map.Entry<String, long[]> e : MEDIDAS.entrySet()) {
            long[] m = e.getValue();
            sb.append(String.format(Locale.US, "%-28s %6.1f / %6.1f / %6.1f · %d%n", e.getKey(),
                    m[1] / 1e6, m[2] / 1e6, m[3] / 1e6 / Math.max(1, m[0]), m[0]));
        }
        return sb.toString();
    }
}
