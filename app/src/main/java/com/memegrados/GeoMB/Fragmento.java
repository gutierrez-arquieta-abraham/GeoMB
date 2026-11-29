package com.memegrados.GeoMB;

/**
 * Un pedazo de audio de un aviso de voz del recorrido. Antes, un aviso completo ("Aborda una unidad
 * con destino a Indios Verdes. 5 estaciones.") se sintetizaba/cacheaba como UN SOLO texto; cada
 * combinación de terminal/servicio/número de estaciones generaba una entrada de caché nueva, sin
 * tope real. Ahora un aviso puede ser una SECUENCIA de Fragmento, cada uno cacheado por separado,
 * para que el nombre de una estación o el número de paradas se reusen sin importar en qué aviso o
 * línea vuelvan a aparecer.
 *
 * <p>Tipos:
 * <ul>
 *   <li>{@link #ESTACION}: el nombre de una estación/terminal, YA listo para hablar (ver
 *       {@link Locuciones#nom}). Se cachea en una carpeta GLOBAL (no por línea): el mismo nombre
 *       vale para cualquier línea/sistema donde aparezca.</li>
 *   <li>{@link #COMUN}: un conector fijo o con pocas variantes acotadas (p. ej. "Próxima estación:",
 *       un tip de seguridad, o "5 estaciones" del catálogo 1..N) -- también en carpeta global.</li>
 *   <li>{@link #LEGACY}: el esquema de SIEMPRE (texto completo cacheado por línea+estación) -- lo
 *       siguen usando los avisos que todavía no se migraron a fragmentos finos, sin cambiar su
 *       comportamiento ni su caché en absoluto.</li>
 * </ul>
 */
final class Fragmento {

    static final int LEGACY = 0, ESTACION = 1, COMUN = 2;

    final int tipo;
    final String texto;
    /** Solo relevante para LEGACY (carpeta voz/<voz>/<sistema>/L<línea>/<estación>/, igual que
     *  siempre); ESTACION/COMUN ignoran estos dos campos -- su carpeta no depende de la línea. */
    final int linea;
    final String estacion;

    private Fragmento(int tipo, String texto, int linea, String estacion) {
        this.tipo = tipo;
        this.texto = texto;
        this.linea = linea;
        this.estacion = estacion;
    }

    static Fragmento legacy(String texto, int linea, String estacion) {
        return new Fragmento(LEGACY, texto, linea, estacion);
    }

    /** nombreHablado ya debe venir de {@link Locuciones#nom} (sin 'MXB ', sin paréntesis, respelled). */
    static Fragmento estacion(String nombreHablado) {
        return new Fragmento(ESTACION, nombreHablado, 0, null);
    }

    static Fragmento comun(String texto) {
        return new Fragmento(COMUN, texto, 0, null);
    }

    /** ¿Aviso general (no ligado a una estación)? Conectores, tips, "N estaciones" y los avisos
     *  completos sin estación (abordaje, afectaciones): se guardan UNA vez para todas las líneas. */
    boolean esGeneral() {
        return tipo == COMUN || (tipo == LEGACY && (estacion == null || estacion.trim().isEmpty()));
    }

    /** Nombre del archivo: hash del texto (igual en todos los teléfonos y en el servidor). */
    String nombreArchivo() {
        return Integer.toHexString(texto.hashCode()) + ".mp3";
    }

    /** Subruta bajo voz/<voz>/ -- ÚNICA fuente de verdad (RecorridoService en vivo, DescargaVoz y
     *  VozZip deben dar lo mismo, o lo descargado nunca se encuentra). Dos carpetas:
     *  <ul>
     *    <li>{@code _generales/<hash>.mp3}: avisos generales ({@link #esGeneral()}), compartidos.</li>
     *    <li>{@code <sistema>/<línea>/<estación>/<hash>.mp3}: lo de cada estación, por sistema y línea
     *        ({@code Metrobus/L1/Indios Verdes/}, {@code Mexibus/L1A/...}; el exprés comparte carpeta
     *        con su troncal). El nombre de estación (ESTACION) va en la carpeta de su propia estación.</li>
     *  </ul>
     *  Si la misma estación ya está en otra línea, {@link CacheVoz#existente} la copia de ahí en vez de
     *  descargarla otra vez. */
    String rutaRelativa(int linea) {
        if (esGeneral()) return CARPETA_GENERALES + "/" + nombreArchivo();
        return carpetaLinea(linea) + "/" + Locuciones.carpetaEstacion(tipo == ESTACION ? texto : estacion)
                + "/" + nombreArchivo();
    }

    static final String CARPETA_GENERALES = "_generales";

    /** {@code <sistema>/<línea>} (p. ej. "Metrobus/L7", "Mexibus/L2A"). */
    static String carpetaLinea(int linea) {
        return Sistemas.carpeta(Sistemas.sistemaDe(linea)) + "/" + LineaId.desde(linea).etiqueta();
    }
}
