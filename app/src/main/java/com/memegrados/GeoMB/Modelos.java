package com.memegrados.GeoMB;

import android.content.Context;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.Map;

/**
 * Catálogo de MARCA y MODELO por número económico.
 *
 * Los datos NO viven en el código. Se cargan en dos pasos:
 *   1) del CSV empaquetado (assets/modelos.csv) — disponible de inmediato,
 *   2) del CSV remoto en el backend (Config.MODELOS_URL) — colaborativo y en
 *      vivo; cuando llega, reemplaza al empaquetado.
 *
 * Formato del CSV: una línea por unidad  ->  economico,marca,modelo
 * Se ignoran líneas vacías, comentarios (#) y el encabezado. Lo no listado
 * queda "Desconocido".
 */
// ============================================================
// CLASE    : Modelos   (contiene la subclase Ficha)
// PROYECTO : GeoMB
// ============================================================
//
// DESCRIPCIÓN:
//
// Catálogo de MARCA y MODELO (y empresa/foto) por número económico
// del autobús. Los datos NO están en el código; se cargan del CSV:
//   1) empaquetado (assets/modelos.csv) → disponible de inmediato;
//   2) remoto (Config.MODELOS_URL) → colaborativo y en vivo, reemplaza
//      al empaquetado cuando llega.
//
// Formato CSV:  economico,marca,modelo  (ignora vacías, # y encabezado).
// Lo no listado queda "Desconocido".
//
// SUBCLASE Ficha: empresa + marca + modelo (+ imagen y créditos) de una
// unidad; su método etiqueta() arma el texto "Marca Modelo".
// Clase de UTILIDAD (final + constructor privado + tabla static).
// ============================================================
public final class Modelos {

    public static final String DESCONOCIDO = "Desconocido";
    public static final String SIN_ASIGNAR = "Sin asignar";

    /** económico -> ficha. Se reemplaza al cargar (empaquetado y luego remoto). */
    private static volatile Map<Integer, Ficha> tabla = new HashMap<>();

    private Modelos() {}

    /** Empresa + marca + modelo (+ imagen y créditos) de una unidad, desde el CSV. */
    public static final class Ficha {
        public final String empresa;
        public final String marca;
        public final String modelo;
        public final String imagen;    // URL directa de una foto de la unidad (opcional)
        public final String credito;   // créditos/atribución de la imagen (opcional)

        Ficha(String empresa, String marca, String modelo) {
            this(empresa, marca, modelo, "", "");
        }
        Ficha(String empresa, String marca, String modelo, String imagen, String credito) {
            this.empresa = empresa; this.marca = marca; this.modelo = modelo;
            this.imagen = imagen; this.credito = credito;
        }

        public boolean esDesconocida() {
            return DESCONOCIDO.equals(marca) && DESCONOCIDO.equals(modelo);
        }

        /** "Marca Modelo" listo para mostrar, o "Desconocido" si no hay datos. */
        public String etiqueta() {
            if (esDesconocida()) return DESCONOCIDO;
            if (DESCONOCIDO.equals(modelo)) return marca;
            if (DESCONOCIDO.equals(marca)) return modelo;
            return marca + " " + modelo;
        }
    }

    /** Carga el catálogo. Llamar una sola vez al iniciar la app. */
    public static void init(Context context) {
        Context app = context.getApplicationContext();

        // 1) Empaquetado (sincrónico): queda disponible de inmediato.
        final Map<Integer, Ficha> base = new HashMap<>();
        try (BufferedReader r = new BufferedReader(new InputStreamReader(
                app.getAssets().open("modelos.csv"), StandardCharsets.UTF_8))) {
            parse(r, base);
        } catch (Exception ignore) {
            // si falta el archivo, seguimos con lo que traiga el remoto
        }
        if (!base.isEmpty()) tabla = base;

        // 2) Remoto (segundo plano): reemplaza cuando llega.
        new Thread(() -> {
            try {
                Map<Integer, Ficha> remoto = descargarRemoto();
                if (remoto != null && !remoto.isEmpty()) {
                    Map<Integer, Ficha> combinado = new HashMap<>(base);
                    combinado.putAll(remoto);   // el remoto manda
                    tabla = combinado;
                }
            } catch (RuntimeException t) {
                // descargarRemoto() ya atajaba sus propios errores de red; esto cubre el combinado.
                // Una falla aquí no debe tumbar la app, solo dejar la tabla en su versión empaquetada.
                Telemetria.registrarError(app, Telemetria.ERR_EXCEPCION, "Modelos.init", String.valueOf(t));
            }
        }, "modelos-fetch").start();
    }

    private static Map<Integer, Ficha> descargarRemoto() {
        HttpURLConnection conn = null;
        try {
            conn = (HttpURLConnection) new URL(Config.MODELOS_URL).openConnection();
            conn.setConnectTimeout(10000);
            conn.setReadTimeout(15000);
            conn.setRequestProperty("Accept", "text/csv");
            if (conn.getResponseCode() / 100 != 2) return null;
            Map<Integer, Ficha> m = new HashMap<>();
            try (BufferedReader r = new BufferedReader(new InputStreamReader(
                    conn.getInputStream(), StandardCharsets.UTF_8))) {
                parse(r, m);
            }
            return m;
        } catch (Exception e) {
            return null;   // sin conexión: nos quedamos con el empaquetado
        } finally {
            if (conn != null) conn.disconnect();
        }
    }

    // Se usa el ENCABEZADO para ubicar las columnas, así el orden puede variar y
    // se pueden añadir columnas nuevas (imagen, credito) sin romper nada. Nombres
    // reconocidos: economico, empresa, marca, modelo, imagen/foto/url, credito(s).
    // Si no hay encabezado, se asume: economico,marca,modelo,empresa,imagen,credito.
    private static void parse(BufferedReader r, Map<Integer, Ficha> out) throws java.io.IOException {
        String linea;
        int iEco = 0, iEmp = 3, iMar = 1, iMod = 2, iImg = 4, iCred = 5;  // posicional por defecto
        boolean headerListo = false;
        while ((linea = r.readLine()) != null) {
            String s = linea.trim();
            if (s.isEmpty() || s.startsWith("#")) continue;
            String[] p = splitCsv(s);
            if (p.length < 2) continue;

            if (!headerListo && soloDigitos(p[0]) == null) {   // fila de encabezado
                iEco = iEmp = iMar = iMod = iImg = iCred = -1;
                for (int i = 0; i < p.length; i++) {
                    String h = normHeader(p[i]);
                    if (h.startsWith("eco")) iEco = i;
                    else if (h.startsWith("empres")) iEmp = i;
                    else if (h.startsWith("marca")) iMar = i;
                    else if (h.startsWith("modelo")) iMod = i;
                    else if (h.startsWith("imag") || h.startsWith("foto") || h.equals("url")) iImg = i;
                    else if (h.startsWith("cred")) iCred = i;
                }
                if (iEco < 0) iEco = 0;
                if (iMar < 0 && iMod < 0) {   // encabezado no reconocido: usa orden posicional
                    iMar = 1; iMod = 2; iEmp = 3; iImg = 4; iCred = 5;
                }
                headerListo = true;
                continue;
            }
            headerListo = true;

            Integer eco = soloDigitos(get(p, iEco));
            if (eco == null) continue;

            String empresa = limpia(get(p, iEmp));
            String marca   = limpia(get(p, iMar));
            String modelo  = limpia(get(p, iMod));
            String imagen  = limpia(get(p, iImg));
            String credito = limpia(get(p, iCred));
            if (empresa.isEmpty()) empresa = SIN_ASIGNAR;
            if (marca.isEmpty()) marca = DESCONOCIDO;
            if (modelo.isEmpty()) modelo = DESCONOCIDO;
            out.put(eco, new Ficha(empresa, marca, modelo, imagen, credito));
        }
    }

    private static String get(String[] p, int i) {
        return (i >= 0 && i < p.length) ? p[i] : "";
    }

    private static String normHeader(String s) {
        return java.text.Normalizer.normalize(s == null ? "" : s, java.text.Normalizer.Form.NFD)
                .replaceAll("\\p{M}+", "").toLowerCase().replaceAll("[^a-z0-9]", "").trim();
    }

    /** Divide una línea CSV respetando comillas dobles (por URLs con comas). */
    private static String[] splitCsv(String s) {
        java.util.List<String> campos = new java.util.ArrayList<>();
        StringBuilder cur = new StringBuilder();
        boolean enComillas = false;
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (c == '"') {
                if (enComillas && i + 1 < s.length() && s.charAt(i + 1) == '"') { cur.append('"'); i++; }
                else enComillas = !enComillas;
            } else if (c == ',' && !enComillas) {
                campos.add(cur.toString()); cur.setLength(0);
            } else {
                cur.append(c);
            }
        }
        campos.add(cur.toString());
        return campos.toArray(new String[0]);
    }

    /** Quita espacios y comillas de envoltura (CSV de Google Sheets). */
    private static String limpia(String s) {
        s = s.trim();
        if (s.length() >= 2 && s.startsWith("\"") && s.endsWith("\"")) {
            s = s.substring(1, s.length() - 1).trim();
        }
        return s;
    }

    /** Mayor económico presente en el catálogo (0 si aún no carga). */
    public static int maxEconomico() {
        int max = 0;
        for (Integer k : tabla.keySet()) if (k != null && k > max) max = k;
        return max;
    }

    /** Devuelve la ficha (marca, modelo) del económico, o "Desconocido". */
    public static Ficha paraEconomico(String economico) {
        Integer n = soloDigitos(economico);
        Ficha f = (n != null) ? tabla.get(n) : null;
        if (f == null) f = new Ficha(SIN_ASIGNAR, DESCONOCIDO, DESCONOCIDO);
        String porSerie = (n != null) ? empresaPorSerie(n, f.empresa) : null;
        String[] mod = (n != null) ? modeloPorSerie(n) : null;
        if ((porSerie == null || porSerie.equals(f.empresa)) && mod == null) return f;
        return new Ficha(porSerie != null ? porSerie : f.empresa,
                mod != null ? mod[0] : f.marca, mod != null ? mod[1] : f.modelo, f.imagen, f.credito);
    }

    /**
     * Modelo PROVISIONAL de la serie 3xx (autor, dic-2026; sin confirmar del todo): cada rango de
     * empresa se parte a la mitad, la primera mitad Volvo 7300 y la segunda Marcopolo Gran Viale
     * (301–320 / 321–340, 341–350 / 351–360, 361–370 / 371–380, 381–390 / 391–399). Manda sobre el
     * catálogo, que en esa serie también trae datos provisionales (Dina Brighter). null fuera de 3xx.
     */
    static String[] modeloPorSerie(int n) {
        if (n / 100 != 3 || n % 100 == 0) return null;
        int k = n % 100;
        int ini = k <= 40 ? 1 : k <= 60 ? 41 : k <= 80 ? 61 : 81, fin = k <= 40 ? 40 : k <= 60 ? 60 : k <= 80 ? 80 : 100;
        boolean primera = k <= ini + (fin - ini + 1) / 2 - 1;
        return primera ? new String[]{"Volvo", "7300 G1 Articulado"} : new String[]{"Marcopolo", "Gran Viale Articulado"};
    }

    /** Unidades de CE4-17M en servicio (en patio y funcionales), confirmadas por el autor (dic-2026). */
    private static final java.util.Set<Integer> CE4_CONFIRMADAS = new java.util.HashSet<>();
    static {
        int[][] rangos = {{305, 308}, {314, 314}, {320, 321}, {2302, 2303}, {2317, 2325}, {2335, 2337},
                {3301, 3309}, {1301, 1310}, {1314, 1314}};
        for (int[] r : rangos) for (int i = r[0]; i <= r[1]; i++) CE4_CONFIRMADAS.add(i);
    }

    /**
     * Empresa por número de económico (confirmado por el autor). Las unidades de CE4_CONFIRMADAS son
     * CE4-17M. En las series 3xx, 13xx (biarticulados), 23xx, 33xx y 93xx manda la regla de rangos:
     * x301–x340 CE4-17M, x341–x360 TSAJJ, x361–x380 CTT, x381 en adelante COPSA.
     * En 3xx, 13xx, 23xx y 33xx la regla manda sobre el catálogo (el Drive tenía cortes equivocados);
     * en 93xx solo llena huecos: las unidades ya confirmadas con foto (assets/modelos.csv) se respetan.
     * Devuelve null si el número no es de esas series.
     */
    static String empresaPorSerie(int n, String empresaCatalogo) {
        if (CE4_CONFIRMADAS.contains(n)) return "CE4-17M";
        int serie = n / 100, k = n % 100;
        if ((serie != 3 && serie != 13 && serie != 23 && serie != 33 && serie != 93) || k == 0) return null;
        if (serie == 93 && empresaCatalogo != null && !SIN_ASIGNAR.equals(empresaCatalogo)) return null;
        return k <= 40 ? "CE4-17M" : k <= 60 ? "TSAJJ" : k <= 80 ? "CTT" : "COPSA";
    }

    private static Integer soloDigitos(String s) {
        if (s == null) return null;
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (c >= '0' && c <= '9') sb.append(c);
        }
        if (sb.length() == 0) return null;
        try {
            return Integer.parseInt(sb.toString());
        } catch (NumberFormatException e) {
            return null;
        }
    }
}
