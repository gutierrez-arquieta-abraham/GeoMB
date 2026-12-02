package com.memegrados.GeoMB;

import java.text.Normalizer;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.regex.Pattern;

/**
 * Saca el NOMBRE de una identificación oficial a partir del texto que el OCR (en el teléfono) leyó de
 * su foto. Pura (sin Android) para poder probarla.
 * <ul>
 *   <li>INE/IFE: debajo de la etiqueta "NOMBRE" vienen apellido paterno, materno y nombre(s), uno por
 *       renglón y alineados a la izquierda con la etiqueta. Se devuelve "Nombre(s) Paterno Materno".</li>
 *   <li>Pasaporte / otras: renglón siguiente a "APELLIDOS" y a "NOMBRE(S)".</li>
 * </ul>
 * null si no se reconoce (la foto salió borrosa, con reflejo o no es una identificación).
 */
final class NombreIdentificacion {

    /** Un renglón leído por el OCR con su caja (en píxeles de la foto). */
    static final class Renglon {
        final String texto;
        final int izq, arriba, der, abajo;

        Renglon(String texto, int izq, int arriba, int der, int abajo) {
            this.texto = texto != null ? texto.trim() : "";
            this.izq = izq; this.arriba = arriba; this.der = der; this.abajo = abajo;
        }

        int alto() { return Math.max(1, abajo - arriba); }
    }

    private NombreIdentificacion() {}

    /** Palabras que ya NO son parte del nombre (siguiente campo de la credencial). */
    private static final String[] CORTE = {"DOMICILIO", "SEXO", "CLAVE", "CURP", "FECHA", "NACIMIENTO",
            "SECCION", "VIGENCIA", "ANO", "REGISTRO", "ESTADO", "MUNICIPIO", "LOCALIDAD", "EMISION",
            "ELECTOR", "INSTITUTO", "NACIONAL", "ELECTORAL", "MEXICO", "CREDENCIAL", "VOTAR", "FIRMA",
            "NACIONALIDAD", "PASAPORTE", "PASSPORT", "TIPO", "CODIGO", "LUGAR", "AUTORIDAD", "OBSERVACIONES",
            "LICENCIA", "CONDUCIR", "DIRECCION", "RESTRICCIONES", "SANGRE", "EXPEDICION"};

    private static final Pattern SOLO_LETRAS = Pattern.compile("[A-ZÑ' .-]+");

    static String extraer(List<Renglon> renglones) {
        if (renglones == null || renglones.isEmpty()) return null;
        List<Renglon> rs = new ArrayList<>(renglones);
        Collections.sort(rs, (a, b) -> a.arriba != b.arriba ? a.arriba - b.arriba : a.izq - b.izq);

        String pasaporte = pasaporte(rs);
        if (pasaporte != null) return pasaporte;

        for (int i = 0; i < rs.size(); i++) {
            Renglon r = rs.get(i);
            String n = norm(r.texto);
            if (!(n.equals("NOMBRE") || n.startsWith("NOMBRE "))) continue;
            List<String> partes = new ArrayList<>();
            String resto = n.length() > 6 ? r.texto.substring(Math.min(r.texto.length(), 6)).trim() : "";
            if (esParteNombre(resto)) partes.add(resto);
            // Renglones debajo de la etiqueta, alineados con ella (columna izquierda de la credencial).
            int tol = Math.max(r.alto() * 2, (r.der - r.izq));
            int ultimoAbajo = r.abajo;
            for (int k = i + 1; k < rs.size() && partes.size() < 3; k++) {
                Renglon c = rs.get(k);
                if (c.arriba < r.arriba) continue;
                if (Math.abs(c.izq - r.izq) > tol) continue;          // otra columna (SEXO, fotos…)
                if (c.arriba - ultimoAbajo > c.alto() * 3) break;    // hueco grande: ya es otro bloque
                if (!esParteNombre(c.texto)) break;                  // DOMICILIO, etc.
                partes.add(c.texto.trim());
                ultimoAbajo = c.abajo;
            }
            if (partes.isEmpty()) continue;
            if (partes.size() == 3) return formato(partes.get(2) + " " + partes.get(0) + " " + partes.get(1));
            if (partes.size() == 2) return formato(partes.get(1) + " " + partes.get(0));
            return formato(partes.get(0));
        }
        return null;
    }

    /** Pasaporte mexicano y similares: "APELLIDOS / SURNAME" y "NOMBRES / GIVEN NAMES". */
    private static String pasaporte(List<Renglon> rs) {
        String apellidos = null, nombres = null;
        for (int i = 0; i + 1 < rs.size(); i++) {
            String n = norm(rs.get(i).texto);
            if (apellidos == null && (n.startsWith("APELLIDOS") || n.startsWith("SURNAME"))) {
                String v = siguienteValor(rs, i);
                if (v != null) apellidos = v;
            } else if (nombres == null && (n.startsWith("NOMBRES") || n.startsWith("GIVEN NAME"))) {
                String v = siguienteValor(rs, i);
                if (v != null) nombres = v;
            }
        }
        if (apellidos != null && nombres != null) return formato(nombres + " " + apellidos);
        return null;
    }

    private static String siguienteValor(List<Renglon> rs, int i) {
        Renglon r = rs.get(i);
        for (int k = i + 1; k < rs.size() && k <= i + 3; k++) {
            Renglon c = rs.get(k);
            if (Math.abs(c.izq - r.izq) > r.alto() * 3) continue;
            return esParteNombre(c.texto) ? c.texto.trim() : null;
        }
        return null;
    }

    static boolean esParteNombre(String s) {
        if (s == null) return false;
        String n = norm(s);
        if (n.length() < 2 || n.length() > 40 || !SOLO_LETRAS.matcher(n).matches()) return false;
        for (String w : n.split("[ .-]+")) for (String c : CORTE) if (w.equals(c)) return false;
        int letras = 0;
        for (int i = 0; i < n.length(); i++) if (Character.isLetter(n.charAt(i))) letras++;
        return letras >= 2;
    }

    /** "JUAN  GARCIA" -> "Juan Garcia" (conserva Ñ y acentos que traiga el texto). */
    static String formato(String s) {
        StringBuilder b = new StringBuilder();
        for (String w : s.trim().split("\\s+")) {
            if (w.isEmpty()) continue;
            if (b.length() > 0) b.append(' ');
            String low = w.toLowerCase(new Locale("es", "MX"));
            boolean conector = low.equals("de") || low.equals("del") || low.equals("la") || low.equals("los")
                    || low.equals("las") || low.equals("y");
            b.append(conector && b.length() > 0 ? low : Character.toUpperCase(low.charAt(0)) + low.substring(1));
        }
        return b.toString();
    }

    /** Mayúsculas sin acentos (salvo Ñ), espacios simples. */
    static String norm(String s) {
        if (s == null) return "";
        String u = s.toUpperCase(Locale.ROOT).replace('Ñ', '\u0001');
        u = Normalizer.normalize(u, Normalizer.Form.NFD).replaceAll("\\p{M}", "");
        return u.replace('\u0001', 'Ñ').replaceAll("\\s+", " ").trim();
    }
}
