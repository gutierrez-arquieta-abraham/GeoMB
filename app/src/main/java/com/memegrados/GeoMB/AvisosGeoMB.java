package com.memegrados.GeoMB;

import android.app.Activity;
import android.content.Context;
import android.content.SharedPreferences;
import android.os.Handler;
import android.os.Looper;
import android.util.TypedValue;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.HashSet;
import java.util.Map;
import java.util.Set;

/**
 * Avisos de GeoMB publicados en Instagram con el hashtag del aviso (ver avisos_instagram.py en
 * metrobus_app): llegan por push (tipo "aviso_geomb", notificación con imagen) y, al abrir la app,
 * se muestran UNA vez como ventana emergente con la imagen y el texto. Si el push no llegó, la
 * ventana sale igual: al abrir se consulta {@code /data/avisos_geomb.json} (solo los vigentes).
 * La imagen viene de NUESTRO servidor (/data/imagen_aviso/...), nunca de Instagram.
 */
final class AvisosGeoMB {
    private AvisosGeoMB() {}

    private static final String PREFS = "geomb_avisos";
    private static final String K_PENDIENTE = "pendiente";   // JSON del último aviso recibido por push
    private static final String K_VISTOS = "vistos";
    private static final Handler MAIN = new Handler(Looper.getMainLooper());
    private static volatile boolean mostrando = false;

    /** Aviso recibido por push: queda pendiente para la ventana emergente. */
    static void guardarPendiente(Context c, Map<String, String> d) {
        try {
            JSONObject o = new JSONObject();
            o.put("id", valor(d.get("id")));
            o.put("titulo", valor(d.get("titulo")));
            o.put("texto", valor(d.get("texto")));
            o.put("imagen", valor(d.get("imagen")));
            o.put("vence", System.currentTimeMillis() / 1000 + 72 * 3600);
            if (o.getString("id").isEmpty()) return;
            p(c).edit().putString(K_PENDIENTE, o.toString()).apply();
        } catch (Exception ignore) {}
    }

    static boolean visto(Context c, String id) {
        return p(c).getStringSet(K_VISTOS, new HashSet<>()).contains(id);
    }

    private static void marcarVisto(Context c, String id) {
        Set<String> s = new HashSet<>(p(c).getStringSet(K_VISTOS, new HashSet<>()));
        if (s.size() > 200) s.clear();
        s.add(id);
        p(c).edit().putStringSet(K_VISTOS, s).remove(K_PENDIENTE).apply();
    }

    /** Al volver a la app: muestra el aviso más reciente que aún no se haya visto. */
    static void revisar(Activity a) {
        if (mostrando || a == null || a.isFinishing()) return;
        final Context app = a.getApplicationContext();
        JSONObject pendiente = leerPendiente(app);
        if (pendiente != null) { mostrar(a, pendiente); return; }
        new Thread(() -> {
            JSONObject elegido = null;
            try {
                JSONArray avisos = new JSONObject(Backend.descargar("/data/avisos_geomb.json")).optJSONArray("avisos");
                long ahora = System.currentTimeMillis() / 1000;
                for (int i = 0; avisos != null && i < avisos.length(); i++) {
                    JSONObject o = avisos.getJSONObject(i);
                    String id = o.optString("id");
                    if (id.isEmpty() || visto(app, id) || o.optLong("vence") <= ahora) continue;
                    if (elegido == null || o.optLong("publicado") > elegido.optLong("publicado")) elegido = o;
                }
            } catch (Exception ignore) {}
            final JSONObject fin = elegido;
            if (fin != null) MAIN.post(() -> mostrar(a, fin));
        }, "avisos-geomb").start();
    }

    private static JSONObject leerPendiente(Context c) {
        try {
            String s = p(c).getString(K_PENDIENTE, null);
            if (s == null) return null;
            JSONObject o = new JSONObject(s);
            if (visto(c, o.optString("id")) || o.optLong("vence") <= System.currentTimeMillis() / 1000) {
                p(c).edit().remove(K_PENDIENTE).apply();
                return null;
            }
            return o;
        } catch (Exception e) {
            return null;
        }
    }

    private static void mostrar(Activity a, JSONObject o) {
        if (mostrando || a.isFinishing() || a.isDestroyed()) return;
        final String id = o.optString("id");
        final String imagen = Manifestaciones.Afectacion.imagenSegura(o.optString("imagen"));
        final Context app = a.getApplicationContext();
        mostrando = true;
        Traductor.traducirTexto(app, o.optString("titulo"), titulo ->
                Traductor.traducirTexto(app, o.optString("texto"), texto -> MAIN.post(() -> {
                    if (a.isFinishing() || a.isDestroyed()) { mostrando = false; return; }
                    int pad = (int) TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, 20,
                            a.getResources().getDisplayMetrics());
                    LinearLayout caja = new LinearLayout(a);
                    caja.setOrientation(LinearLayout.VERTICAL);
                    caja.setPadding(pad, pad / 2, pad, 0);
                    if (!imagen.isEmpty()) {
                        ImageView iv = new ImageView(a);
                        iv.setAdjustViewBounds(true);
                        iv.setScaleType(ImageView.ScaleType.FIT_CENTER);
                        iv.setContentDescription(a.getString(R.string.afect_imagen_desc));
                        iv.setOnClickListener(v -> ImagenAviso.verCompleta(a, imagen));
                        caja.addView(iv, new LinearLayout.LayoutParams(
                                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT));
                        ImagenAviso.cargar(imagen, a.getResources().getDisplayMetrics().widthPixels,
                                b -> { if (b != null) iv.setImageBitmap(b); });
                    }
                    if (texto != null && !texto.trim().isEmpty()) {
                        TextView tv = new TextView(a);
                        tv.setText(texto);
                        tv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15);
                        tv.setPadding(0, pad / 2, 0, 0);
                        caja.addView(tv);
                    }
                    android.widget.ScrollView sv = new android.widget.ScrollView(a);
                    sv.addView(caja);
                    try {
                        new com.google.android.material.dialog.MaterialAlertDialogBuilder(a)
                                .setTitle(titulo)
                                .setView(sv)
                                .setPositiveButton(R.string.aviso_geomb_ok, null)
                                .setOnDismissListener(x -> { mostrando = false; marcarVisto(app, id); })
                                .show();
                    } catch (RuntimeException e) {   // la Activity se fue mientras se traducía
                        mostrando = false;
                    }
                })));
    }

    private static SharedPreferences p(Context c) {
        return c.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }

    private static String valor(String s) {
        return s == null ? "" : s.trim();
    }
}
