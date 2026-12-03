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
 *   <li>Credencial institucional (escuela, trabajo, gobierno): "Nombre: …" en el mismo renglón o
 *       debajo; si no trae etiqueta, el renglón con forma de nombre de letra más grande.</li>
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
            "LICENCIA", "CONDUCIR", "DIRECCION", "RESTRICCIONES", "SANGRE", "EXPEDICION",
            // Credenciales institucionales (escolares, de trabajo, de gobierno).
            "UNIVERSIDAD", "AUTONOMA", "POLITECNICO", "TECNOLOGICO", "ESCUELA", "FACULTAD", "COLEGIO",
            "PREPARATORIA", "SECUNDARIA", "BACHILLERES", "ALUMNO", "ALUMNA", "ESTUDIANTE", "EMPLEADO", "EMPLEADA",
            "TRABAJADOR", "TRABAJADORA", "PUESTO", "CARGO", "AREA", "DEPARTAMENTO", "ADSCRIPCION", "CARRERA",
            "PROGRAMA", "MATRICULA", "BOLETA", "CUENTA", "NUMERO", "NO", "ID", "GOBIERNO", "SECRETARIA",
            "DIRECCION", "SUBDIRECCION", "COORDINACION", "PLANTEL", "CAMPUS", "TURNO", "GRUPO", "SEMESTRE",
            "CICLO", "ESCOLAR", "VALIDA", "VALIDO", "HASTA", "IDENTIFICACION", "CREDENCIAL", "INSTITUCIONAL",
            "TELEFONO", "EMERGENCIA", "IMSS", "ISSSTE", "NSS", "RFC", "TITULAR", "DIRECTOR", "DIRECTORA",
            "RECTOR", "RECTORA", "SECRETARIO", "PERSONAL", "DOCENTE", "PROFESOR", "PROFESORA", "ACADEMICO",
            "ADMINISTRATIVO", "INGENIERIA", "LICENCIATURA", "MAESTRIA", "DOCTORADO", "CIENCIAS", "SISTEMAS",
            "CDMX", "CIUDAD", "MEXICANA", "MEXICANOS", "UNIDOS", "ESTADOS"};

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
            if (!(n.equals("NOMBRE") || n.startsWith("NOMBRE ") || n.startsWith("NOMBRE:")
                    || n.startsWith("NOMBRE(S)") || n.startsWith("NAME"))) continue;
            List<String> partes = new ArrayList<>();
            String resto = valorTrasEtiqueta(r.texto);
            if (resto != null && esNombreCompleto(resto)) return formato(resto);   // "Nombre: Juan Pérez López"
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
            // Credencial institucional con la etiqueta sola y el nombre completo en el renglón de abajo.
            if (partes.size() == 1 && partes.get(0).trim().split("\\s+").length >= 2) return formato(partes.get(0));
            if (partes.size() == 3) return formato(partes.get(2) + " " + partes.get(0) + " " + partes.get(1));
            if (partes.size() == 2) return formato(partes.get(1) + " " + partes.get(0));
            return formato(partes.get(0));
        }
        return sinEtiqueta(rs);
    }

    /** "NOMBRE: JUAN PEREZ" / "Nombre del alumno: …" / "NOMBRE PEREZ" -> lo que sigue a la etiqueta (o null). */
    private static String valorTrasEtiqueta(String texto) {
        String t = texto.trim();
        int dos = t.indexOf(':');
        String v;
        if (dos >= 0) v = t.substring(dos + 1);
        else {
            String n = norm(t);
            if (n.startsWith("NOMBRE(S)")) v = t.substring(Math.min(t.length(), 9));
            else if (n.startsWith("NOMBRE COMPLETO")) v = t.substring(Math.min(t.length(), 15));
            else if (n.startsWith("NOMBRE")) v = t.substring(Math.min(t.length(), 6));
            else if (n.startsWith("NAME")) v = t.substring(Math.min(t.length(), 4));
            else v = "";
        }
        v = v.trim();
        String nv = norm(v);
        for (String pre : new String[]{"DEL ALUMNO", "DE LA ALUMNA", "DEL EMPLEADO", "DEL TRABAJADOR", "COMPLETO"})
            if (nv.startsWith(pre)) { v = v.substring(Math.min(v.length(), pre.length())).trim(); break; }
        return v.isEmpty() ? null : v;
    }

    /** Palabras que delatan una credencial institucional (escuela, trabajo, gobierno). */
    private static final String[] INSTITUCION = {"CREDENCIAL", "IDENTIFICACION", "UNIVERSIDAD", "INSTITUTO",
            "POLITECNICO", "TECNOLOGICO", "ESCUELA", "FACULTAD", "COLEGIO", "PREPARATORIA", "BACHILLERES",
            "ALUMNO", "ALUMNA", "ESTUDIANTE", "EMPLEADO", "EMPLEADA", "TRABAJADOR", "TRABAJADORA", "MATRICULA",
            "BOLETA", "GOBIERNO", "SECRETARIA", "DOCENTE", "PROFESOR", "PROFESORA", "PERSONAL", "PUESTO",
            "ADSCRIPCION", "PLANTEL", "CAMPUS"};

    private static boolean pareceCredencial(List<Renglon> rs) {
        for (Renglon r : rs)
            for (String w : norm(r.texto).split("[^A-ZÑ]+"))
                for (String k : INSTITUCION) if (w.equals(k)) return true;
        return false;
    }

    /** 2 a 5 palabras de puras letras, sin palabras de otros campos: un nombre completo. */
    static boolean esNombreCompleto(String s) {
        if (!esParteNombre(s)) return false;
        int palabras = s.trim().split("\\s+").length;
        return palabras >= 2 && palabras <= 5;
    }

    /** Credencial sin etiqueta "Nombre": el renglón con forma de nombre completo de letra más grande
     *  (el nombre suele ir destacado). Si el renglón de abajo, alineado y del mismo tamaño, también es
     *  parte de un nombre (p. ej. nombres arriba, apellidos abajo), se une. */
    private static String sinEtiqueta(List<Renglon> rs) {
        if (!pareceCredencial(rs)) return null;   // texto cualquiera (no una identificación): no se acepta
        int mejor = -1;
        for (int i = 0; i < rs.size(); i++) {
            Renglon r = rs.get(i);
            if (!esNombreCompleto(r.texto)) continue;
            if (mejor < 0 || r.alto() > rs.get(mejor).alto()) mejor = i;
        }
        if (mejor < 0) return null;
        Renglon m = rs.get(mejor);
        String nombre = m.texto.trim();
        for (int k = mejor + 1; k < rs.size(); k++) {
            Renglon c = rs.get(k);
            if (c.arriba < m.abajo - m.alto() / 2) continue;
            if (c.arriba - m.abajo > m.alto() * 2) break;
            boolean alineado = Math.abs(c.izq - m.izq) <= m.alto() * 2 || Math.abs(c.der - m.der) <= m.alto() * 2;
            boolean mismoTam = Math.abs(c.alto() - m.alto()) <= m.alto() / 3;
            if (alineado && mismoTam && esParteNombre(c.texto)
                    && nombre.split("\\s+").length + c.texto.trim().split("\\s+").length <= 5)
                nombre += " " + c.texto.trim();
            break;
        }
        return formato(nombre);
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
