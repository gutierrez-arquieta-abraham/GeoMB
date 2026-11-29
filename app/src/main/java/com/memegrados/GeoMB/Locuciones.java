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
 * Réplica EXACTA (aislada) de la generación de textos de correspondencia/terminal de
 * {@link RecorridoService}, para pre-descargar sus audios (Fase 2) con los mismos strings.
 * Debe mantenerse en sincronía con RecorridoService; si algún string divergiera, solo se
 * pierde el acierto de caché (se baja online), nunca truena.
 */
// ============================================================
// CLASE    : Locuciones
// PROYECTO : GeoMB
// ============================================================
//
// DESCRIPCIÓN:
//
// Réplica EXACTA (aislada) de cómo RecorridoService genera los textos de
// correspondencia/terminal, para pre-descargar sus audios (Fase 2) con los
// MISMOS strings.
//
// IMPORTANTE: debe mantenerse EN SINCRONÍA con RecorridoService. Si algún
// texto divergiera, solo se pierde el acierto de caché (se baja online),
// nunca truena. Clase de UTILIDAD (final + static).
// ============================================================
public final class Locuciones {

    private static final double CORRESP_VOZ_M = 600.0;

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
                .replace("ISSEMYM", "I-semim")        // "Isemim" (sin guión) sonaba "esemim": se perdía la I inicial
                .replace("CCH", "Cecehache")
                .replace("SCOP", "Escop")
                .replace("New's Divine", "Niuz Diváin")
                .replace("1ro de Mayo", "Primero de Mayo")   // "uno Ro" leído literal -- L1/L1 Exprés
                .replace("1° de Mayo", "Primero de Mayo")    // mismo caso, L2
                .replace("1a de Villa", "Primera de Villa")  // "una de Villa" leído literal (voz Ximena) -- Mexibús
                .replace(" - ", ", ");   // "Bandera - Tultitlán", "Héroes - Canosas", "Lindavista - Vallejo"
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

    private static final Set<String> STOP_NUCLEO = new HashSet<>(Arrays.asList(
            "mxb", "mxc", "mb", "conexion", "mexibus", "meksibus", "mexicable", "meksicable",
            "metrobus", "linea", "y", "e"));
    private static String nucleo(String nombre) {
        StringBuilder sb = new StringBuilder();
        for (String w : Planificador.norm(nombre).split(" ")) {
            if (w.isEmpty() || STOP_NUCLEO.contains(w) || w.matches("l[0-9]+a?")) continue;
            if (sb.length() > 0) sb.append(' ');
            sb.append(w);
        }
        return sb.toString();
    }
    private static boolean nucleoCoincide(String a, String b) {
        String na = nucleo(a), nb = nucleo(b);
        if (na.isEmpty() || nb.isEmpty()) return false;
        return na.equals(nb) || na.contains(nb) || nb.contains(na);
    }

    /** Líneas con las que la estación tiene correspondencia (mismo criterio que el recorrido). */
    static TreeSet<Integer> lineasEnEstacion(Context ctx, int linea, String nombre, LatLng pos) {
        TreeSet<Integer> s = new TreeSet<>();
        if (pos == null) return s;
        // claveTerminal() (NO baseLinea()) -- debe mantenerse en sincronía con
        // RecorridoService.lineasEnEstacion(), ver su comentario: baseLinea() colapsa
        // ordinario↔ramal además de ordinario↔exprés, así que se saltaba por error cualquier
        // ramal que comparte estación física con su ordinario (Ojo de Agua, Las Américas,
        // Acuitlapilco).
        int bp = Planificador.claveTerminal(linea), sisP = Sistemas.sistemaDe(linea);
        String pn = Planificador.norm(Planificador.sinMxb(nombre));
        List<Linea> todas = new ArrayList<>(GtfsRepository.getLineas(ctx));
        todas.addAll(GtfsRepository.getMexibus(ctx));
        for (Linea l : todas) {
            if (Planificador.claveTerminal(l.numero) == bp) continue;
            boolean mismoSistema = Sistemas.sistemaDe(l.numero) == sisP;
            for (Estacion e : l.estaciones) {
                if (e.soloMapa) continue;
                // Mismo sistema: mismo nombre, o mismo núcleo como respaldo (p. ej. Buenavista L1/L4 vs
                // "Buenavista II"/"Buenavista III" de L3): debe mantenerse en sincronía con
                // RecorridoService.lineasEnEstacion(), si no las frases pre-descargadas no calzan con
                // las que se generan en vivo y siempre se cae al respaldo en línea/TTS.
                boolean nombreOk = mismoSistema
                        ? (Planificador.norm(Planificador.sinMxb(e.nombre)).equals(pn) || nucleoCoincide(nombre, e.nombre))
                        : nucleoCoincide(nombre, e.nombre);
                if (!nombreOk) continue;
                if (Planificador.excluidoCorresp(Planificador.norm(nombre), Planificador.norm(e.nombre))) continue;   // ver Planificador.EXCL_CORRESP
                if (Linea.distancia(pos, e.posicion) <= CORRESP_VOZ_M) { s.add(Planificador.claveTerminal(l.numero)); break; }
            }
        }
        return s;
    }

    private static void correspManuales(String nombre, int linea, TreeSet<Integer> bases) {
        String nn = Planificador.norm(nombre);
        java.util.regex.Matcher m = java.util.regex.Pattern
                .compile("(metrobus|mexibus|mexicable)\\s+l\\s*([0-9]+)").matcher(nn);
        while (m.find()) {
            int off = m.group(1).equals("metrobus") ? 0 : (m.group(1).equals("mexibus") ? 100 : 200);
            try { bases.add(off + Integer.parseInt(m.group(2))); } catch (NumberFormatException ignore) {}
        }
        bases.remove(baseLinea(linea));
    }

    static TreeSet<Integer> basesCorresp(Context ctx, int linea, String nombre, LatLng pos) {
        TreeSet<Integer> bases = lineasEnEstacion(ctx, linea, nombre, pos);
        correspManuales(nombre, linea, bases);
        // Defecto real confirmado (descargas de audio): esta réplica se había quedado desincronizada
        // de RecorridoService.lineasEnEstacion(), que SÍ consulta Planificador.CORRESP_MANUAL (pares
        // con nombres que no comparten ninguna palabra, p. ej. "1ro de Mayo"↔"Las Américas", 288 m) --
        // sin esto, el audio PRE-DESCARGADO para esas estaciones nunca mencionaba la correspondencia,
        // aunque la ruta sí transborde ahí. Mismo criterio que RecorridoService: línea EXACTA (no
        // baseLinea), para preservar ramales (112 = "2A") distintos de su ordinario (102 = "2").
        bases.addAll(Planificador.corrManualLineas(linea, Planificador.norm(nombre)));
        boolean mxb = Modos.mostrarMexibus(ctx);
        boolean mxc = Modos.mostrarMexicable(ctx);
        java.util.Iterator<Integer> it = bases.iterator();
        while (it.hasNext()) {
            int sis = Sistemas.sistemaDe(it.next());
            if ((sis == Sistemas.MEXIBUS && !mxb) || (sis == Sistemas.MEXICABLE && !mxc)) it.remove();
        }
        return bases;
    }

    private static String listaLineas(Context ctx, int lineaActual, TreeSet<Integer> bases) {
        int sisAct = Sistemas.sistemaDe(lineaActual);
        LinkedHashMap<Integer, List<String>> porSis = new LinkedHashMap<>();
        for (int n : bases) porSis.computeIfAbsent(Sistemas.sistemaDe(n), k -> new ArrayList<>()).add(numLinea(n));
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

    static String transferenciaTexto(Context ctx, int lineaActual, TreeSet<Integer> bases) {
        // claveTerminal() (NO baseLinea()) -- ver el mismo comentario en RecorridoService: viajando
        // en un RAMAL esto borraba por error la mención real de su ordinario (misma baseLinea).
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
            if (primero) { v.append(ctx.getString(R.string.voz_tf_primera, palabra, lista)); primero = false; }
            else { v.append(ctx.getString(R.string.voz_tf_sig, cap(palabra), lista)); }
        }
        return v.toString();
    }

    /** Etiqueta de línea para nombrar la conexión ("Meksibús Línea 2", "L4 Ruta Sur", "Meksicable Línea
     *  1", "Línea 1", …). Réplica EXACTA de RecorridoService.etiquetaLinea(): debe mantenerse en
     *  sincronía (si no, el audio de "camina hasta la conexión con …" nunca calza con el pre-descargado
     *  y se cae siempre al TTS en vivo). */
    static String etiquetaLinea(Context ctx, int n, String estacion) {
        if (n >= 200) return ctx.getString(R.string.voz_linea_mxc, n - 200);
        if (n >= 111 && n <= 113) return ctx.getString(R.string.voz_linea_mxb, n - 110) + "A";
        if (n >= 100) return ctx.getString(R.string.voz_linea_mxb, n - 100);
        if (n == 4) {
            int r = RutasMixtas.rutaL4(estacion);
            if (r == 1) return ctx.getString(R.string.voz_linea_l4, ctx.getString(R.string.voz_ruta_norte));
            if (r == 2) return ctx.getString(R.string.voz_linea_l4, ctx.getString(R.string.voz_ruta_sur));
        }
        return ctx.getString(R.string.voz_linea_n, n);
    }

    /** "{estación} {etiqueta de línea}" para "camina hasta la conexión con …". Réplica EXACTA de
     *  RecorridoService.nombreConexion(): debe mantenerse en sincronía. */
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

    static String vozTerminal(Context ctx, int linea, String nombre, LatLng pos, boolean llegada) {
        StringBuilder v = new StringBuilder(ctx.getString(
                llegada ? R.string.voz_term_lleg : R.string.voz_term_prox, nom(nombre)));
        return v.append(transferenciaTexto(ctx, linea, basesCorresp(ctx, linea, nombre, pos))).toString();
    }
}
