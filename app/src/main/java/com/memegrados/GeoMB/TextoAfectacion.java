package com.memegrados.GeoMB;

/** Limpieza de los textos de avisos de Mexibús que llegan del panel (pura: sin Android). */
final class TextoAfectacion {

    private TextoAfectacion() {}

    /** "la estación Nuevo Laredo" → "Nuevo Laredo" (si no, el lugar no casa con ninguna estación). */
    static String limpiarLugar(String lugar) {
        return lugar == null ? "" : lugar.replaceFirst("(?i)^\\s*(?:la|las)?\\s*estaci[oó]n(?:es)?\\s+(?:de\\s+)?", "").trim();
    }

    /** Quita la hora con la que abre el post ("2:32 p.m.  , debido…" → "debido…"). */
    static String limpiarInfo(String info) {
        return info == null ? "" : info.replaceFirst(
                "(?i)^\\s*\\d{1,2}:\\d{2}\\s*(?:[ap]\\.?\\s*m\\.?|hrs?\\.?)?\\s*[,.\\-]?\\s*", "").trim();
    }
}
