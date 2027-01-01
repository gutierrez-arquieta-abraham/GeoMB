package com.memegrados.GeoMB;

import android.app.Dialog;
import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Color;
import android.graphics.drawable.ColorDrawable;
import android.os.Handler;
import android.os.Looper;
import android.util.LruCache;
import android.view.ViewGroup;
import android.view.Window;
import android.widget.ImageView;

import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Imagen adjunta de un aviso (p. ej. la tabla de horarios de fin de año que Mexibús/Mexicable
 * publican SOLO en la foto del tuit).
 *
 * La foto NO se pide a X ni a Facebook: el servidor la descarga una vez al detectar el aviso
 * (las ligas de Facebook caducan) y la sirve en {@code /data/imagen_aviso/<sha1>.jpg}. Así el
 * teléfono del usuario nunca se conecta a un tercero (su IP no les llega).
 */
final class ImagenAviso {
    private ImagenAviso() {}

    private static final ExecutorService EXEC = Executors.newFixedThreadPool(2);
    private static final Handler MAIN = new Handler(Looper.getMainLooper());
    /** Caché en memoria por URL (tope ~8 MB). */
    private static final LruCache<String, Bitmap> CACHE = new LruCache<String, Bitmap>(8 * 1024 * 1024) {
        @Override protected int sizeOf(String k, Bitmap b) { return b.getByteCount(); }
    };
    private static final int TOPE_BYTES = 4 * 1024 * 1024;

    /** URL completa en nuestro servidor (o null si la ruta no es una imagen de aviso). */
    static String urlProxy(String ruta) {
        String u = Manifestaciones.Afectacion.imagenSegura(ruta);
        return u.isEmpty() ? null : Config.BASE_URL + u;
    }

    interface Listo { void en(Bitmap b); }

    /** Descarga (o toma de caché) la imagen, reducida a ~{@code anchoPx} de ancho; null si falla. */
    static void cargar(String imagenTwimg, int anchoPx, Listo cb) {
        String url = urlProxy(imagenTwimg);
        if (url == null) { cb.en(null); return; }
        String clave = url + "#" + anchoPx;
        Bitmap c = CACHE.get(clave);
        if (c != null) { cb.en(c); return; }
        EXEC.execute(() -> {
            Bitmap b = null;
            try {
                byte[] datos = Backend.descargarBinario(url);
                if (datos.length <= TOPE_BYTES) b = decodificar(datos, anchoPx);
            } catch (Exception ignore) {}
            if (b != null) CACHE.put(clave, b);
            final Bitmap fin = b;
            MAIN.post(() -> cb.en(fin));
        });
    }

    /** Versión síncrona (hilo de fondo): para la notificación con imagen grande. */
    static Bitmap cargarYa(String imagenTwimg, int anchoPx) {
        String url = urlProxy(imagenTwimg);
        if (url == null) return null;
        try {
            byte[] datos = Backend.descargarBinario(url);
            return datos.length <= TOPE_BYTES ? decodificar(datos, anchoPx) : null;
        } catch (Exception e) {
            return null;
        }
    }

    private static Bitmap decodificar(byte[] datos, int anchoPx) {
        BitmapFactory.Options o = new BitmapFactory.Options();
        o.inJustDecodeBounds = true;
        BitmapFactory.decodeByteArray(datos, 0, datos.length, o);
        if (o.outWidth <= 0) return null;
        int muestra = 1;
        while (o.outWidth / (muestra * 2) >= anchoPx) muestra *= 2;
        BitmapFactory.Options o2 = new BitmapFactory.Options();
        o2.inSampleSize = muestra;
        return BitmapFactory.decodeByteArray(datos, 0, datos.length, o2);
    }

    /** Muestra la imagen completa en pantalla; se cierra al tocarla. */
    static void verCompleta(Context ctx, String imagenTwimg) {
        int ancho = ctx.getResources().getDisplayMetrics().widthPixels;
        Dialog d = new Dialog(ctx, android.R.style.Theme_Black_NoTitleBar_Fullscreen);
        d.requestWindowFeature(Window.FEATURE_NO_TITLE);
        ImageView iv = new ImageView(ctx);
        iv.setScaleType(ImageView.ScaleType.FIT_CENTER);
        iv.setAdjustViewBounds(true);
        iv.setBackgroundColor(Color.BLACK);
        iv.setContentDescription(ctx.getString(R.string.afect_imagen_desc));
        iv.setOnClickListener(v -> d.dismiss());
        d.setContentView(iv, new ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT));
        if (d.getWindow() != null) d.getWindow().setBackgroundDrawable(new ColorDrawable(Color.BLACK));
        d.show();
        cargar(imagenTwimg, ancho, b -> {
            if (b != null) iv.setImageBitmap(b);
            else d.dismiss();
        });
    }
}
