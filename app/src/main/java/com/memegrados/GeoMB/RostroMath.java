package com.memegrados.GeoMB;

/**
 * Cálculos puros (sin Android) de la confirmación facial: alineación del rostro a la plantilla de
 * 112×112 que espera MobileFaceNet, similitud entre huellas y retos de prueba de vida.
 */
final class RostroMath {

    private RostroMath() {}

    /** Ojos en la plantilla ArcFace de 112×112 (izquierdo y derecho de la IMAGEN). */
    static final float[] OJO_IZQ = {38.2946f, 51.6963f};
    static final float[] OJO_DER = {73.5318f, 51.5014f};

    /** Similitud coseno mínima para aceptar que credencial y selfie son la misma persona. Calibrada
     *  sobre MobileFaceNet (LFW ≈ 0.29) con margen: misma persona con foto degradada tipo credencial
     *  ≈ 0.6, personas distintas ≈ 0.0–0.1. */
    static final float UMBRAL = 0.35f;

    /**
     * Transformación de similitud (escala + giro + traslación) que lleva los ojos (ax,ay) y (bx,by)
     * de la foto a los de la plantilla. Devuelve {a, b, tx, ty} de la matriz
     * <pre>  x' = a·x − b·y + tx
     *   y' = b·x + a·y + ty</pre>
     * (los ojos se ordenan por X: el de la izquierda de la imagen va a {@link #OJO_IZQ}).
     */
    static float[] similitud(float ax, float ay, float bx, float by) {
        if (bx < ax) { float t = ax; ax = bx; bx = t; t = ay; ay = by; by = t; }
        double sx = bx - ax, sy = by - ay;
        double dx = OJO_DER[0] - OJO_IZQ[0], dy = OJO_DER[1] - OJO_IZQ[1];
        double den = sx * sx + sy * sy;
        if (den < 1e-6) return null;
        // (a + ib)·(sx + i·sy) = (dx + i·dy)  ->  a + ib = (dx + i·dy)/(sx + i·sy)
        double a = (dx * sx + dy * sy) / den;
        double b = (dy * sx - dx * sy) / den;
        double tx = OJO_IZQ[0] - (a * ax - b * ay);
        double ty = OJO_IZQ[1] - (b * ax + a * ay);
        return new float[]{(float) a, (float) b, (float) tx, (float) ty};
    }

    /** Similitud coseno entre dos huellas (no hace falta que vengan normalizadas). */
    static float coseno(float[] u, float[] v) {
        if (u == null || v == null || u.length != v.length || u.length == 0) return -1f;
        double uv = 0, uu = 0, vv = 0;
        for (int i = 0; i < u.length; i++) { uv += u[i] * v[i]; uu += u[i] * u[i]; vv += v[i] * v[i]; }
        if (uu <= 0 || vv <= 0) return -1f;
        return (float) (uv / Math.sqrt(uu * vv));
    }

    // ---------------------------------------------------------------- prueba de vida

    static final int PARPADEA = 0, GIRA = 1, SONRIE = 2;

    /**
     * Sigue un reto de prueba de vida con las lecturas del detector en vivo (probabilidades 0..1 de
     * ojos abiertos y sonrisa, y giro horizontal de la cabeza en grados). Un reto se cumple con una
     * SECUENCIA (no con una sola foto): parpadear = abiertos → cerrados → abiertos; girar = hacia un
     * lado más de 25° y de vuelta al centro; sonreír = serio → sonrisa.
     */
    static final class Reto {
        final int tipo;
        private int fase = 0;

        Reto(int tipo) { this.tipo = tipo; }

        /** @return true cuando el reto quedó cumplido con esta lectura. */
        boolean lectura(float ojoIzq, float ojoDer, float sonrisa, float giroY) {
            switch (tipo) {
                case PARPADEA:
                    if (ojoIzq < 0 || ojoDer < 0) return false;   // el detector no lo pudo medir
                    boolean abiertos = ojoIzq > 0.7f && ojoDer > 0.7f;
                    boolean cerrados = ojoIzq < 0.25f && ojoDer < 0.25f;
                    if (fase == 0 && abiertos) fase = 1;
                    else if (fase == 1 && cerrados) fase = 2;
                    else if (fase == 2 && abiertos) fase = 3;
                    return fase == 3;
                case GIRA:
                    if (fase == 0 && Math.abs(giroY) < 10f) fase = 1;
                    else if (fase == 1 && Math.abs(giroY) > 25f) fase = 2;
                    else if (fase == 2 && Math.abs(giroY) < 10f) fase = 3;
                    return fase == 3;
                case SONRIE:
                    if (sonrisa < 0) return false;
                    if (fase == 0 && sonrisa < 0.3f) fase = 1;
                    else if (fase == 1 && sonrisa > 0.8f) fase = 2;
                    return fase == 2;
                default:
                    return false;
            }
        }
    }

    /** ¿Lectura apta para comparar? De frente, ojos abiertos y la cara ocupando buena parte del cuadro. */
    static boolean deFrente(float ojoIzq, float ojoDer, float giroY, float giroZ, float anchoCara, float anchoCuadro) {
        return Math.abs(giroY) < 12f && Math.abs(giroZ) < 12f
                && ojoIzq > 0.5f && ojoDer > 0.5f
                && anchoCuadro > 0 && anchoCara / anchoCuadro > 0.25f;
    }
}
