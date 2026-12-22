package com.memegrados.GeoMB;

import android.content.Context;

import com.google.android.gms.maps.model.LatLng;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;

/**
 * Lógica ÚNICA de los textos de voz de estación: nombre hablado, correspondencias, terminal y
 * etiquetas de línea. La usan {@link RecorridoService} (en vivo) y {@link DescargaVoz}
 * (predescarga), así el texto -- y por tanto el hash de su audio -- siempre coincide.
 */
// ============================================================
// CLASE    : Locuciones
// PROYECTO : GeoMB
// ============================================================
//
// DESCRIPCIÓN:
//
// Lógica ÚNICA de los textos de voz de estación (nombre hablado,
// correspondencias, terminal, etiquetas de línea). La comparten
// RecorridoService (en vivo) y DescargaVoz (predescarga): un cambio aquí
// aplica a ambos. Clase de UTILIDAD (final + static).
// ============================================================
public final class Locuciones {

    private Locuciones() {}

    /** nom(): sin 'MXB ' y cortando en '('. */
    public static String nom(String nombre) {
        if (nombre == null) return null;
        String s = Planificador.sinMxb(nombre);
        int par = s.indexOf('(');
        return respellVoz(par >= 0 ? s.substring(0, par).trim() : s);
    }

    /** Corrige la ortografía SOLO para la voz de siglas/palabras que el TTS lee mal (acrónimos sin vocales
     *  que pronunciar, o palabras en inglés leídas con reglas fonéticas del español). Única copia: la usan
     *  RecorridoService (en vivo) y DescargaVoz (predescarga). */
    private static String respellVoz(String nombre) {
        if (nombre == null) return null;
        return nombre
                // Terminal norte de Mexibús L4: se anuncia como en el sistema ("UMB Tecámac"), no con el
                // nombre largo (que Ximena llegaba a cortar al final) ni con la sigla leída "umb".
                .replace("Universidad Mexiquense del Bicentenario", "U eme be Tecámac")
                .replace("Mexiquense", "Mejiquense")   // la "x" suena "j" (como en México), no "ks"
                .replace("ISSEMYM", "I-semim")        // "Isemim" (sin guión) sonaba "esemim": se perdía la I inicial
                .replace("CCH", "Cecehache")
                .replace("SCOP", "Escop")
                .replace("New's Divine", "Niuz Diváin")
                .replace("1ro de Mayo", "Primero de Mayo")   // "uno Ro" leído literal -- L1/L1 Exprés
                .replace("1° de Mayo", "Primero de Mayo")    // mismo caso, L2
                .replace("1a de Villa", "Primera de Villa")  // "una de Villa" leído literal (voz Ximena) -- Mexibús
                .replace(" - ", ", ");   // "Bandera - Tultitlán", "Héroes - Canosas", "Lindavista - Vallejo"
    }

    /** Inverso de {@link #respellVoz} y de las palabras escritas "como suenan" en los textos de voz
     *  (Meksibús, Meksicable): el aviso hablado convertido a texto para LEER (subtítulos del recorrido). */
    static String paraMostrar(String hablado) {
        if (hablado == null) return null;
        return hablado
                .replace("Meksibús", "Mexibús")
                .replace("Meksicable", "Mexicable")
                .replace("U eme be Tecámac", "UMB Tecámac")
                .replace("Mejiquense", "Mexiquense")
                .replace("I-semim", "ISSEMYM")
                .replace("Cecehache", "CCH")
                .replace("Escop", "SCOP")
                .replace("Niuz Diváin", "New's Divine");
    }

    /** Familia de la línea (101/111/121 → 101), ver {@link LineaId#base()}. */
    static int baseLinea(int n) {
        return LineaId.desde(n).base().codigo();
    }
    /** Número de línea para la voz en listas de correspondencia ("Mexibús Líneas 2 y 2A"). Ramales
     *  Mexibús 111/112/113 = "1A/2A/3A" (antes salían "11/12/13": "correspondencia con Línea 12"). */
    static String numLinea(int base) {
        if (base >= 111 && base <= 113) return (base - 110) + "A";
        return String.valueOf(base >= 200 ? base - 200 : (base >= 100 ? base - 100 : base));
    }
    /** Número de línea DICHO con palabras para la voz ("4" → "cuatro", "1A" → "uno A"). Con dígitos,
     *  Fish Audio (Ximena) se comía el número cuando quedaba al final de la frase ("…correspondencia
     *  con… Línea" y nada más). {@code palabras}: R.array.voz_numeros (0..9) del idioma. */
    static String numHablado(String num, String[] palabras) {
        if (num == null || num.isEmpty() || palabras == null) return num;
        int i = 0;
        while (i < num.length() && Character.isDigit(num.charAt(i))) i++;
        if (i == 0) return num;
        int n;
        try { n = Integer.parseInt(num.substring(0, i)); } catch (NumberFormatException e) { return num; }
        if (n < 0 || n >= palabras.length) return num;
        String resto = num.substring(i);
        return palabras[n] + (resto.isEmpty() ? "" : " " + resto);
    }
    static String numHablado(Context ctx, String num) {
        return numHablado(num, ctx.getResources().getStringArray(R.array.voz_numeros));
    }
    /** Texto de transferencia como fragmento SUELTO (voz Mia): sin la ", " o ". " inicial y con
     *  mayúscula (", correspondencia con Línea cuatro" → "Correspondencia con Línea cuatro"). Se
     *  comparte entre todas las estaciones con las mismas líneas: un solo audio en vez de uno por estación. */
    static String tfFragmento(String tf) {
        if (tf == null) return "";
        String t = tf.trim();
        while (!t.isEmpty() && (t.charAt(0) == ',' || t.charAt(0) == '.' || t.charAt(0) == '…')) t = t.substring(1).trim();
        return cap(t);
    }
    /** ¿Los avisos de terminal/correspondencia de esta línea van en fragmentos? Sí, en TODAS las
     *  líneas y con las dos voces (antes Ximena se quedaba con la frase completa por estación y
     *  variante: cientos de archivos por línea). Ximena usa sus propios conectores ("Próxima
     *  estación… terminal"), ver {@link #prefijoProxima}/{@link #prefijoLlegada}. */
    static boolean avisosEnFragmentos(Context ctx, int linea) {
        return true;
    }

    /** Conector inicial de "próxima estación" (terminal o normal) en la redacción de la voz de la línea. */
    static int prefijoProxima(Context ctx, boolean terminal, int linea) {
        return terminal ? vozTxt(ctx, R.string.voz_term_prox_prefijo, R.string.voz_term_prox_ximena_prefijo, linea)
                        : vozTxt(ctx, R.string.voz_proxima_prefijo, R.string.voz_proxima_ximena_prefijo, linea);
    }

    /** Conector inicial de "llegando a" (terminal o normal) en la redacción de la voz de la línea. */
    static int prefijoLlegada(Context ctx, boolean terminal, int linea) {
        return terminal ? vozTxt(ctx, R.string.voz_term_lleg_prefijo, R.string.voz_term_lleg_ximena_prefijo, linea)
                        : vozTxt(ctx, R.string.voz_llegando_est_prefijo, R.string.voz_llegando_est_ximena_prefijo, linea);
    }
    static String cap(String s) { return s.isEmpty() ? s : Character.toUpperCase(s.charAt(0)) + s.substring(1); }
    static String unir(List<String> ls) {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < ls.size(); i++) {
            if (i == 0) sb.append(ls.get(i));
            else if (i == ls.size() - 1) sb.append(" y ").append(ls.get(i));
            else sb.append(", ").append(ls.get(i));
        }
        return sb.toString();
    }

    static int palabraTransferencia(int a, int b) {
        boolean aM = a < 100, bM = b < 100;
        if (aM && bM) return R.string.voz_palabra_transbordo;
        if (!aM && !bM) return R.string.voz_palabra_correspondencia;
        return R.string.voz_palabra_conexion;
    }

    /** Radio para considerar correspondencia en la voz. */
    static final double CORRESP_VOZ_M = 600.0;

    private static final Set<String> STOP_NUCLEO = new HashSet<>(Arrays.asList(
            "mxb", "mxc", "mb", "conexion", "mexibus", "meksibus", "mexicable", "meksicable",
            "metrobus", "linea", "y", "e"));

    /** Núcleo del nombre: sin prefijos de sistema, "conexión", ni tokens de línea (l1, l4, l1a). */
    private static String nucleo(String nombre) {
        StringBuilder sb = new StringBuilder();
        for (String w : Planificador.norm(nombre).split(" ")) {
            if (w.isEmpty() || STOP_NUCLEO.contains(w) || w.matches("l[0-9]+a?")) continue;
            if (sb.length() > 0) sb.append(' ');
            sb.append(w);
        }
        return sb.toString();
    }

    /** ¿Coinciden los núcleos de dos nombres (igual o uno contiene al otro)? */
    static boolean nucleoCoincide(String a, String b) {
        String na = nucleo(a), nb = nucleo(b);
        if (na.isEmpty() || nb.isEmpty()) return false;
        return na.equals(nb) || na.contains(nb) || nb.contains(na);
    }

    /** Distancia Haversine en metros. */
    static double distanciaM(LatLng a, LatLng b) {
        double dLat = Math.toRadians(b.latitude - a.latitude), dLon = Math.toRadians(b.longitude - a.longitude);
        double h = Math.sin(dLat / 2) * Math.sin(dLat / 2)
                + Math.cos(Math.toRadians(a.latitude)) * Math.cos(Math.toRadians(b.latitude))
                * Math.sin(dLon / 2) * Math.sin(dLon / 2);
        return 2 * 6371000.0 * Math.asin(Math.min(1.0, Math.sqrt(h)));
    }

    /** Elige el string normal o su variante "_ximena" según la voz activa del sistema de la línea
     *  (Modos.vozActual): Mia/TTS nunca ven la variante Ximena. */
    static int vozTxt(Context ctx, int normal, int ximena, int linea) {
        return "Ximena".equals(Modos.vozActual(ctx, linea)) ? ximena : normal;
    }

    /**
     * Líneas con las que ESTA estación tiene correspondencia (Metrobús + Mexibús + Mexicable). La usan
     * el recorrido en vivo y la predescarga: una sola copia, así el texto (y su audio) siempre coincide.
     * <ul>
     *   <li>claveTerminal() (no baseLinea()): baseLinea() colapsa ordinario↔ramal y se saltaba los
     *       ramales que comparten estación con su ordinario (Ojo de Agua, Las Américas, Acuitlapilco).</li>
     *   <li>Mismo sistema: mismo nombre o mismo núcleo (Buenavista L1/L4 vs "Buenavista II/III" de L3).
     *       Entre sistemas: el núcleo debe coincidir (Santa Clara↔Santa Clara), no basta la cercanía.</li>
     *   <li>Pares bloqueados en Planificador.EXCL_CORRESP nunca cuentan (p. ej. 1° de Mayo L2 ↔ L1).</li>
     *   <li>Más las correspondencias MANUALES (Planificador.CORRESP_MANUAL, línea exacta para no
     *       perder los ramales), cuyos nombres no comparten ninguna palabra (1ro de Mayo↔Las Américas).</li>
     * </ul>
     */
    static TreeSet<Integer> lineasEnEstacion(Context ctx, int linea, String nombre, LatLng pos) {
        TreeSet<Integer> s = new TreeSet<>();
        if (pos == null) return s;
        int bp = Planificador.claveTerminal(linea), sisP = Sistemas.sistemaDe(linea);
        try {
            String pn = Planificador.norm(Planificador.sinMxb(nombre));
            List<Linea> todas = new ArrayList<>(GtfsRepository.getLineas(ctx));
            todas.addAll(GtfsRepository.getMexibus(ctx));
            for (Linea l : todas) {
                if (Planificador.claveTerminal(l.numero) == bp) continue;   // mismo servicio: no es transbordo
                boolean mismoSistema = Sistemas.sistemaDe(l.numero) == sisP;
                for (Estacion e : l.estaciones) {
                    if (e.soloMapa) continue;
                    boolean nombreOk = mismoSistema
                            ? (Planificador.norm(Planificador.sinMxb(e.nombre)).equals(pn) || nucleoCoincide(nombre, e.nombre))
                            : nucleoCoincide(nombre, e.nombre);
                    if (!nombreOk) continue;
                    if (Planificador.excluidoCorresp(Planificador.norm(nombre), Planificador.norm(e.nombre))) continue;
                    if (distanciaM(pos, e.posicion) <= CORRESP_VOZ_M) { s.add(Planificador.claveTerminal(l.numero)); break; }
                }
            }
        } catch (RuntimeException ignore) {}
        s.addAll(Planificador.corrManualLineas(linea, Planificador.norm(nombre)));
        return s;
    }

    /** Correspondencias declaradas en el propio nombre de la estación (p. ej. Pantitlán / Calle 6 de
     *  Mexibús L3 → "(conexión Metrobús L4)"). */
    private static void correspManuales(String nombre, int linea, TreeSet<Integer> bases) {
        String nn = Planificador.norm(nombre);
        // "Metrobús L1 y L7": también las líneas que siguen a la primera con "y"/"," (antes solo se
        // tomaba L1 y el Mexicable L2 de Indios Verdes no anunciaba la correspondencia con L7).
        java.util.regex.Matcher m = java.util.regex.Pattern
                .compile("(metrobus|mexibus|mexicable)\\s+(l\\s*[0-9]+(?:\\s*(?:y|,)?\\s*l\\s*[0-9]+)*)").matcher(nn);
        while (m.find()) {
            int off = m.group(1).equals("metrobus") ? 0 : (m.group(1).equals("mexibus") ? 100 : 200);
            java.util.regex.Matcher num = java.util.regex.Pattern.compile("l\\s*([0-9]+)").matcher(m.group(2));
            while (num.find()) {
                try { bases.add(off + Integer.parseInt(num.group(1))); } catch (NumberFormatException ignore) {}
            }
        }
        // claveTerminal y no baseLinea: en un RAMAL (L2A = 112) baseLinea da su troncal (102) y borraba la
        // correspondencia REAL con ella (Las Américas L2A decía solo "Línea uno", sin la 2).
        bases.remove(Planificador.claveTerminal(linea));
    }

    /** Bases de correspondencia de la parada, respetando la visibilidad de cada capa (Mexibús/Mexicable
     *  se controlan por separado: si una está apagada, no se anuncia ESE sistema). */
    static TreeSet<Integer> basesCorresp(Context ctx, int linea, String nombre, LatLng pos) {
        TreeSet<Integer> bases = lineasEnEstacion(ctx, linea, nombre, pos);
        correspManuales(nombre, linea, bases);
        boolean mxb = Modos.mostrarMexibus(ctx);
        boolean mxc = Modos.mostrarMexicable(ctx);
        java.util.Iterator<Integer> it = bases.iterator();
        while (it.hasNext()) {
            int sis = Sistemas.sistemaDe(it.next());
            if ((sis == Sistemas.MEXIBUS && !mxb) || (sis == Sistemas.MEXICABLE && !mxc)) it.remove();
        }
        return bases;
    }

    /** Lista de líneas agrupadas por sistema: "Líneas 1 y 3" (mismo sistema) o "Metrobús Líneas 1 y 3"
     *  / "Meksibús Línea 4 y Meksicable Línea 2" (otro sistema, con su nombre). */
    private static String listaLineas(Context ctx, int lineaActual, TreeSet<Integer> bases) {
        int sisAct = Sistemas.sistemaDe(lineaActual);
        LinkedHashMap<Integer, List<String>> porSis = new LinkedHashMap<>();
        for (int n : bases) porSis.computeIfAbsent(Sistemas.sistemaDe(n), k -> new ArrayList<>()).add(numHablado(ctx, numLinea(n)));
        List<String> partes = new ArrayList<>();
        for (Map.Entry<Integer, List<String>> e : porSis.entrySet()) {
            List<String> nums = e.getValue();
            boolean varias = nums.size() > 1;
            if (e.getKey() == sisAct) {
                partes.add(ctx.getString(varias ? R.string.voz_lineas_num : R.string.voz_linea_num, unir(nums)));
            } else {
                String sis = ctx.getString(e.getKey() == 0 ? R.string.voz_sis_mb
                        : e.getKey() == 1 ? R.string.voz_sis_mxb : R.string.voz_sis_mxc);
                partes.add(ctx.getString(varias ? R.string.voz_sis_lineas : R.string.voz_sis_linea, sis, unir(nums)));
            }
        }
        return unir(partes);
    }

    /**
     * Texto de transferencia de una estación: agrupa las líneas por PALABRA (transbordo Metrobús↔Metrobús,
     * correspondencia Mexibús/Mexicable entre sí, conexión entre Metrobús y Edomex) y, dentro de cada
     * palabra, por sistema. Ej. desde Mexibús: ", conexión con Metrobús Líneas 1 y 3". Quita "yo mismo"
     * con claveTerminal() (no baseLinea(): viajando en un ramal borraba la mención de su ordinario).
     */
    static String transferenciaTexto(Context ctx, int lineaActual, TreeSet<Integer> bases) {
        bases.remove(Planificador.claveTerminal(lineaActual));
        if (bases.isEmpty()) return "";
        int[] orden = {R.string.voz_palabra_transbordo, R.string.voz_palabra_correspondencia, R.string.voz_palabra_conexion};
        Map<Integer, TreeSet<Integer>> porPalabra = new HashMap<>();
        for (int r : orden) porPalabra.put(r, new TreeSet<>());
        for (int n : bases) porPalabra.get(palabraTransferencia(lineaActual, n)).add(n);
        StringBuilder v = new StringBuilder();
        boolean primero = true;
        for (int r : orden) {
            TreeSet<Integer> g = porPalabra.get(r);
            if (g.isEmpty()) continue;
            String lista = listaLineas(ctx, lineaActual, g);
            String palabra = ctx.getString(r);
            if (primero) {
                v.append(ctx.getString(vozTxt(ctx, R.string.voz_tf_primera, R.string.voz_tf_primera_ximena, lineaActual), palabra, lista));
                primero = false;
            } else {
                v.append(ctx.getString(vozTxt(ctx, R.string.voz_tf_sig, R.string.voz_tf_sig_ximena, lineaActual), cap(palabra), lista));
            }
        }
        return v.toString();
    }

    /** Etiqueta de línea para nombrar la conexión ("Meksibús Línea 2", "L4 Ruta Sur", "Meksicable Línea
     *  1", "Línea 1A", …); L4 añade su ruta (Norte/Sur) según la estación. */
    static String etiquetaLinea(Context ctx, int n, String estacion) {
        if (n >= 200) return ctx.getString(R.string.voz_linea_mxc, numHablado(ctx, String.valueOf(n - 200)));
        if (n >= 111 && n <= 113) return ctx.getString(R.string.voz_linea_mxb, numHablado(ctx, (n - 110) + "A"));
        if (n >= 100) return ctx.getString(R.string.voz_linea_mxb, numHablado(ctx, String.valueOf(n - 100)));
        if (n == 4) {
            int r = RutasMixtas.rutaL4(estacion);
            if (r == 1) return ctx.getString(R.string.voz_linea_l4, ctx.getString(R.string.voz_ruta_norte));
            if (r == 2) return ctx.getString(R.string.voz_linea_l4, ctx.getString(R.string.voz_ruta_sur));
        }
        return ctx.getString(R.string.voz_linea_n, numHablado(ctx, String.valueOf(n)));
    }


    /** "{estación} {etiqueta de línea}" para "camina hasta la conexión con …". */
    static String nombreConexion(Context ctx, int baseDestino, String nombre) {
        return nom(nombre) + " " + etiquetaLinea(ctx, baseDestino, nombre);
    }

    /** Nombre de ESTACIÓN sanitizado para usarse como carpeta (voz/<voz>/<sistema>/L<línea>/<estación>/,
     *  ver RecorridoService.archivoVoz()/DescargaVoz.archivoVoz()): quita caracteres inválidos en
     *  nombres de carpeta en Android/Windows (p. ej. si algún nombre de estación trajera "/"). Null o
     *  vacío (avisos que no son de una estación específica, p. ej. "Aborda la unidad…" o afectaciones)
     *  cae en "_general". Compartido para que RecorridoService y DescargaVoz usen EXACTAMENTE la misma
     *  carpeta para el mismo (estación, texto) y sus hashes de caché coincidan. */
    static String carpetaEstacion(String estacion) {
        if (estacion == null || estacion.trim().isEmpty()) return "_general";
        return estacion.replaceAll("[\\\\/:*?\"<>|]", "-").trim();
    }

    static boolean esTerminal(int linea, String nombre) {
        if ((linea == 104 || linea == 124) && Planificador.norm(nombre).contains("indios verdes")) return false;
        return Planificador.esTerminalDe(linea, nombre);
    }

    /** Aviso de estación TERMINAL de línea (llegada o próxima), con su texto de transferencia. Ej.
     *  Metrobús L1 Indios Verdes: "…estación terminal, Indios Verdes, transbordo con Línea 7. Conexión
     *  con Meksibús Línea 4 y Meksicable Línea 2". */
    static String vozTerminal(Context ctx, int linea, String nombre, LatLng pos, boolean llegada) {
        int base = llegada ? R.string.voz_term_lleg : R.string.voz_term_prox;
        int ximena = llegada ? R.string.voz_term_lleg_ximena : R.string.voz_term_prox_ximena;
        StringBuilder v = new StringBuilder(ctx.getString(vozTxt(ctx, base, ximena, linea), nom(nombre)));
        return v.append(transferenciaTexto(ctx, linea, basesCorresp(ctx, linea, nombre, pos))).toString();
    }
}
