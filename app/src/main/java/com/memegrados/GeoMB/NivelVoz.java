package com.memegrados.GeoMB;

/**
 * Volumen de los avisos de voz (puro, sin Android).
 *
 * <p>Dos pasos, multiplicados en {@code MediaPlayer.setVolume}:
 * <ol>
 *   <li><b>Nivelación</b> ({@link #atenuacion}): Ximena, Mia y el jingle llegan a niveles distintos;
 *       se llevan todos a {@link #NIVEL_LUFS} (EBU R128).</li>
 *   <li><b>Curva de volumen</b> ({@link #factorVolumen}): el aviso SIGUE al volumen de multimedia del
 *       teléfono (Android ya lo aplica al reproducir), pero la parte alta de la perilla se suaviza como
 *       un compresor 2:1. La curva de Android para medios sube ~14 dB entre 50 % y 80 %; un aviso corto
 *       que llega de golpe a 80 % lastima. Por debajo de {@link #RODILLA} no se toca nada (a 50 %
 *       suena prácticamente igual que antes); por encima, cada dB que sube el sistema el aviso sube
 *       solo {@code 1 − PROPORCION}. Resultado aprox. (sistema + app): 50 % → −24 dB, 80 % → −17 dB,
 *       100 % → −13 dB, en vez de −23 / −9 / 0 dB.</li>
 * </ol>
 * Se calcula a partir de la POSICIÓN de la perilla (no de los dB que reporte el dispositivo), porque
 * con audífonos Bluetooth de volumen absoluto Android reporta 0 dB en todas las posiciones.
 */
final class NivelVoz {

    private NivelVoz() {}

    /** Subida general pedida (+6 %, dentro del 5–7 %): factor de amplitud sobre todos los avisos. */
    static final float SUBIDA = 1.06f;
    /** Nivel objetivo: −20 LUFS + la subida (20·log10(1.06) ≈ +0.5 dB) → ≈ −19.5 LUFS. */
    static final float NIVEL_LUFS = -20f + (float) (20 * Math.log10(SUBIDA));
    static final float LUFS_XIMENA = -12.8f, LUFS_JINGLE = -13.4f, LUFS_MIA = -22.3f;
    /** Realce de Mia (LoudnessEnhancer, en mB): ≈ +2.8 dB. */
    static final int MIA_REALCE_MB = Math.round((NIVEL_LUFS - LUFS_MIA) * 100);

    /** Posición de la perilla (0..1) a partir de la cual se suaviza. */
    static final float RODILLA = 0.45f;
    /** Fracción de cada dB del sistema (sobre la rodilla) que la app compensa: 0.5 = compresor 2:1. */
    static final float PROPORCION = 0.5f;

    /** Curva por defecto de AOSP para medios en el altavoz (posición 0..1 → dB). */
    private static final float[] CURVA_X = {0.01f, 0.20f, 0.60f, 1.00f};
    private static final float[] CURVA_DB = {-58f, -40f, -17f, 0f};

    /** Factor lineal (0..1) que lleva un audio de {@code lufsFuente} a {@link #NIVEL_LUFS}. */
    static float atenuacion(float lufsFuente) {
        float db = NIVEL_LUFS - lufsFuente;
        return db >= 0 ? 1f : dbALineal(db);
    }

    /** dB aproximados que aplica Android en esa posición de la perilla. */
    static float dbSistema(float fraccion) {
        if (fraccion <= CURVA_X[0]) return CURVA_DB[0];
        for (int i = 1; i < CURVA_X.length; i++) {
            if (fraccion <= CURVA_X[i]) {
                float t = (fraccion - CURVA_X[i - 1]) / (CURVA_X[i] - CURVA_X[i - 1]);
                return CURVA_DB[i - 1] + t * (CURVA_DB[i] - CURVA_DB[i - 1]);
            }
        }
        return 0f;
    }

    /** dB extra (≤ 0) que resta la app para esa posición de la perilla. */
    static float dbExtra(float fraccion) {
        if (Float.isNaN(fraccion) || fraccion <= RODILLA) return 0f;
        float f = Math.min(1f, fraccion);
        return -PROPORCION * (dbSistema(f) - dbSistema(RODILLA));
    }

    /** Factor lineal (0..1) de la curva de volumen para esa posición de la perilla. */
    static float factorVolumen(float fraccion) {
        return dbALineal(dbExtra(fraccion));
    }

    /** Volumen final para MediaPlayer.setVolume: nivelación × curva. */
    static float volumen(float lufsFuente, float fraccion) {
        return Math.max(0f, Math.min(1f, atenuacion(lufsFuente) * factorVolumen(fraccion)));
    }

    private static float dbALineal(float db) {
        return (float) Math.pow(10, db / 20.0);
    }
}
