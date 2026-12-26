package com.memegrados.GeoMB;

import android.content.ContentResolver;
import android.content.ContentValues;
import android.content.Context;
import android.net.Uri;
import android.os.Build;
import android.os.Environment;
import android.provider.MediaStore;

import java.io.File;
import java.io.FileInputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;

/**
 * Guarda los reportes de exceso de velocidad en la carpeta pública Documentos/reportesGeoMB/, donde
 * el usuario los encuentra con cualquier explorador de archivos para mandarlos después.
 * Android 10+: MediaStore (sin permisos). Android 7-9: la carpeta Documents propia de la app
 * (Android/data/&lt;paquete&gt;/files/Documents/reportesGeoMB), porque la pública pediría permiso.
 */
final class ReportesGeoMB {

    static final String CARPETA = "reportesGeoMB";

    private ReportesGeoMB() {}

    /** Genera el PDF del episodio y lo guarda en Documentos/reportesGeoMB. Devuelve dónde quedó, o null. */
    static Uri guardarExcesoVelocidad(Context ctx, EpisodioVelocidad ep, int linea, String sentido) {
        try {
            String nomLinea = linea > 0 ? ReporteIrregularidad.nombreLinea(ctx, linea) : null;
            double[] ini = ep.inicio();
            File pdf = ReportePdf.generarArchivo(ctx, ep.inicioMs(), linea, nomLinea, sentido,
                    ReporteIrregularidad.tramoEntre(ctx, linea, new com.google.android.gms.maps.model.LatLng(ini[0], ini[1])),
                    null, new com.google.android.gms.maps.model.LatLng(ini[0], ini[1]), null,
                    Idiomas.espanol(ctx).getString(R.string.velocidad_tipo_reporte), ep.descripcion(),   // PDF para Metrobús: en español
                    null, null, Verificacion.verificado(ctx) ? Verificacion.nombre(ctx) : null, null, null,
                    new com.google.android.gms.maps.model.LatLng(ep.fin()[0], ep.fin()[1]));
            if (pdf == null) return null;
            // La línea va en el nombre ("..._L104_...") para mandarlo después al destinatario correcto.
            String nombre = "GeoMB_exceso_velocidad_L" + linea + "_"
                    + new SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(new Date(ep.inicioMs())) + ".pdf";
            return copiarADocumentos(ctx, pdf, nombre);
        } catch (Exception e) {
            Telemetria.registrarError(ctx, Telemetria.ERR_EXCEPCION, "ReportesGeoMB.guardar", String.valueOf(e));
            return null;
        }
    }

    static Uri copiarADocumentos(Context ctx, File origen, String nombre) throws java.io.IOException {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            ContentResolver cr = ctx.getContentResolver();
            ContentValues v = new ContentValues();
            v.put(MediaStore.MediaColumns.DISPLAY_NAME, nombre);
            v.put(MediaStore.MediaColumns.MIME_TYPE, "application/pdf");
            v.put(MediaStore.MediaColumns.RELATIVE_PATH, Environment.DIRECTORY_DOCUMENTS + "/" + CARPETA + "/");
            Uri uri = cr.insert(MediaStore.Files.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY), v);
            if (uri == null) throw new java.io.IOException("MediaStore no creó el archivo");
            try (InputStream in = new FileInputStream(origen); OutputStream out = cr.openOutputStream(uri)) {
                if (out == null) throw new java.io.IOException("sin flujo de salida");
                copiar(in, out);
            }
            return uri;
        }
        File base = ctx.getExternalFilesDir(Environment.DIRECTORY_DOCUMENTS);
        if (base == null) base = new File(ctx.getFilesDir(), "Documents");
        File dir = new File(base, CARPETA);
        if (!dir.exists() && !dir.mkdirs()) throw new java.io.IOException("no se pudo crear " + dir);
        File destino = new File(dir, nombre);
        try (InputStream in = new FileInputStream(origen);
             OutputStream out = new java.io.FileOutputStream(destino)) {
            copiar(in, out);
        }
        return Uri.fromFile(destino);
    }

    /** Un reporte guardado: dónde está (Uri compartible), su nombre y fecha. */
    static final class Guardado {
        final Uri uri; final String nombre; final long fechaMs;
        Guardado(Uri uri, String nombre, long fechaMs) { this.uri = uri; this.nombre = nombre; this.fechaMs = fechaMs; }
    }

    /** Reportes de Documentos/reportesGeoMB (los más nuevos primero). */
    static java.util.List<Guardado> listar(Context ctx) {
        java.util.List<Guardado> res = new java.util.ArrayList<>();
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                Uri col = MediaStore.Files.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY);
                String[] cols = {MediaStore.MediaColumns._ID, MediaStore.MediaColumns.DISPLAY_NAME,
                        MediaStore.MediaColumns.DATE_ADDED};
                try (android.database.Cursor c = ctx.getContentResolver().query(col, cols,
                        MediaStore.MediaColumns.RELATIVE_PATH + "=?",
                        new String[]{Environment.DIRECTORY_DOCUMENTS + "/" + CARPETA + "/"},
                        MediaStore.MediaColumns.DATE_ADDED + " DESC")) {
                    while (c != null && c.moveToNext()) {
                        res.add(new Guardado(android.content.ContentUris.withAppendedId(col, c.getLong(0)),
                                c.getString(1), c.getLong(2) * 1000L));
                    }
                }
            } else {
                File base = ctx.getExternalFilesDir(Environment.DIRECTORY_DOCUMENTS);
                File[] fs = base == null ? null : new File(base, CARPETA).listFiles();
                if (fs != null) {
                    java.util.Arrays.sort(fs, (a, b) -> Long.compare(b.lastModified(), a.lastModified()));
                    for (File f : fs) {
                        if (!f.getName().endsWith(".pdf")) continue;
                        res.add(new Guardado(androidx.core.content.FileProvider.getUriForFile(ctx,
                                ctx.getPackageName() + ".fileprovider", f), f.getName(), f.lastModified()));
                    }
                }
            }
        } catch (Exception e) {
            Telemetria.registrarError(ctx, Telemetria.ERR_EXCEPCION, "ReportesGeoMB.listar", String.valueOf(e));
        }
        return res;
    }

    /** Línea guardada en el nombre del archivo ("..._L104_..."); 0 si no trae (reportes viejos). */
    static int lineaDe(String nombre) {
        java.util.regex.Matcher m = java.util.regex.Pattern.compile("_L(\\d+)_").matcher(nombre == null ? "" : nombre);
        try { return m.find() ? Integer.parseInt(m.group(1)) : 0; }
        catch (NumberFormatException e) { return 0; }
    }

    static boolean borrar(Context ctx, Guardado g) {
        try {
            return ctx.getContentResolver().delete(g.uri, null, null) > 0;
        } catch (Exception e) {
            return false;
        }
    }

    private static void copiar(InputStream in, OutputStream out) throws java.io.IOException {
        byte[] buf = new byte[16 * 1024];
        int n;
        while ((n = in.read(buf)) > 0) out.write(buf, 0, n);
    }
}
