package com.memegrados.GeoMB;

import android.content.Context;
import org.json.JSONArray;
import org.json.JSONObject;
import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.Map;

/**
 * Significado OFICIAL del nombre y del pictograma de cada estación de Metrobús L1–L7, tal como lo
 * publica Metrobús en sus mapas de línea (metrobus.cdmx.gob.mx/mapas-de-sistema). Los textos están en
 * assets/significados_estaciones.json (ver docs/significados_estaciones.md: fuente, fecha de consulta
 * y estaciones sin texto oficial). Nada se completa a mano: sin texto oficial, la carta no lo muestra.
 */
// ============================================================
// CLASE    : SignificadosEstacion
// PROYECTO : GeoMB
// ============================================================
public final class SignificadosEstacion {

    private SignificadosEstacion() {}

    /** "linea|nombre normalizado" -> significado (por el nombre de la app y por el oficial). */
    private static Map<String, String> PORLINEA;
    /** "nombre normalizado" -> significado, para estaciones compartidas vistas desde otra línea. */
    private static Map<String, String> PORNOMBRE;

    private static synchronized void cargar(Context ctx) {
        if (PORLINEA != null) return;
        Map<String, String> porLinea = new HashMap<>(), porNombre = new HashMap<>();
        try (InputStream is = ctx.getApplicationContext().getAssets().open("significados_estaciones.json")) {
            ByteArrayOutputStream buf = new ByteArrayOutputStream();
            byte[] b = new byte[8192];
            int n;
            while ((n = is.read(b)) > 0) buf.write(b, 0, n);
            JSONArray lineas = new JSONObject(new String(buf.toByteArray(), StandardCharsets.UTF_8)).getJSONArray("lineas");
            for (int i = 0; i < lineas.length(); i++) {
                JSONObject l = lineas.getJSONObject(i);
                int num = l.optInt("numero", 0);
                JSONArray ests = l.optJSONArray("estaciones");
                if (ests == null) continue;
                for (int k = 0; k < ests.length(); k++) {
                    JSONObject e = ests.getJSONObject(k);
                    String sig = e.optString("significado", "").trim();
                    if (sig.isEmpty() || "null".equals(sig)) continue;
                    // Texto cortado en la imagen oficial ("Parcial"): no se muestra incompleto.
                    if (e.optString("estado", "").startsWith("Parcial")) continue;
                    for (String nom : new String[]{e.optString("n", ""), e.optString("nombre_oficial", "")}) {
                        String key = Planificador.norm(nom);
                        if (key.isEmpty()) continue;
                        porLinea.put(num + "|" + key, sig);
                        if (!porNombre.containsKey(key)) porNombre.put(key, sig);
                    }
                }
            }
        } catch (Exception ex) {
            android.util.Log.w("GeoMB", "SignificadosEstacion: no se pudo leer el archivo", ex);
        }
        PORLINEA = porLinea;
        PORNOMBRE = porNombre;
    }

    /** Significado oficial de la estación {@code nombre} en la línea {@code linea}, o null si no hay. */
    public static String de(Context ctx, int linea, String nombre) {
        if (linea < 1 || linea > 7 || nombre == null) return null;   // solo Metrobús
        cargar(ctx);
        String key = Planificador.norm(Planificador.sinMxb(nombre));
        String s = PORLINEA.get(linea + "|" + key);
        return s != null ? s : PORNOMBRE.get(key);
    }

    /**
     * Llena un recuadro {@code view_significado.xml} ("¿Sabías que…?"): fondo tenue y barra del
     * color de la línea, ícono del color de la línea y texto completo. Sin texto, lo oculta.
     *
     * @param forzarClaro colores de modo claro aunque el sistema esté en oscuro (pantallas del
     *                    estilo CITI, que siempre son de fondo blanco).
     */
    public static void pintar(android.view.View bloque, String texto, int colorLinea, boolean forzarClaro) {
        if (bloque == null) return;
        if (texto == null || texto.isEmpty()) { bloque.setVisibility(android.view.View.GONE); return; }
        Context ctx = bloque.getContext();
        boolean oscuro = !forzarClaro && (ctx.getResources().getConfiguration().uiMode
                & android.content.res.Configuration.UI_MODE_NIGHT_MASK) == android.content.res.Configuration.UI_MODE_NIGHT_YES;
        float dp = ctx.getResources().getDisplayMetrics().density;
        int superficie = oscuro ? 0xFF1C1B1B : 0xFFFFFBFB;
        int texto1 = oscuro ? 0xFFEDE0E1 : 0xFF1C1B1B;
        // Acento: el color de la línea; en oscuro se aclara para que no se pierda (L5 azul marino).
        int acento = oscuro ? mezcla(colorLinea, 0xFFFFFFFF, 0.35f) : colorLinea;

        android.graphics.drawable.GradientDrawable fondo = new android.graphics.drawable.GradientDrawable();
        fondo.setCornerRadius(12 * dp);
        fondo.setColor(mezcla(superficie, colorLinea, oscuro ? 0.22f : 0.10f));
        bloque.setBackground(fondo);
        bloque.setClipToOutline(true);   // la barra toma las esquinas redondeadas del fondo
        bloque.findViewById(R.id.significado_barra).setBackgroundColor(acento);
        ((android.widget.ImageView) bloque.findViewById(R.id.significado_icono))
                .setColorFilter(acento, android.graphics.PorterDuff.Mode.SRC_IN);
        ((android.widget.TextView) bloque.findViewById(R.id.significado_titulo)).setTextColor(texto1);
        android.widget.TextView t = bloque.findViewById(R.id.significado_texto);
        t.setTextColor(texto1);
        t.setText(texto);
        bloque.setVisibility(android.view.View.VISIBLE);
    }

    /** Mezcla lineal de {@code a} hacia {@code b} en proporción {@code f} (0 = a, 1 = b); opaco. */
    static int mezcla(int a, int b, float f) {
        int r = Math.round(((a >> 16) & 0xFF) * (1 - f) + ((b >> 16) & 0xFF) * f);
        int g = Math.round(((a >> 8) & 0xFF) * (1 - f) + ((b >> 8) & 0xFF) * f);
        int bl = Math.round((a & 0xFF) * (1 - f) + (b & 0xFF) * f);
        return 0xFF000000 | (r << 16) | (g << 8) | bl;
    }
}
