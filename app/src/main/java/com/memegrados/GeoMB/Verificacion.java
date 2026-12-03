package com.memegrados.GeoMB;

import android.content.Context;
import android.content.Intent;

import androidx.appcompat.app.AlertDialog;
import androidx.fragment.app.Fragment;

import java.io.File;

/**
 * Verificación de identidad LOCAL para habilitar los reportes y firmarlos con el nombre real.
 *
 * Política de datos: la foto de la identificación se escanea y se lee EN EL TELÉFONO
 * ({@link IdentificacionActivity}, ML Kit sin red) y se guarda solo en el almacenamiento privado de
 * la app ({@link #archivoIdentificacion}); no se manda a ningún servidor ni proveedor externo. Lo que
 * usa el resto de la app es únicamente el NOMBRE y la marca "verificado" (SharedPreferences).
 *
 * Confirmación facial OBLIGATORIA ({@link RostroActivity}): prueba de vida + comparación del rostro en
 * vivo con la foto de la identificación, en el teléfono. La imagen del rostro solo vive en memoria y
 * se descarta al terminar; se guarda únicamente la marca de que coincidió ({@link #K_ROSTRO}).
 */
// ============================================================
// CLASE    : Verificacion
// PROYECTO : GeoMB
// ============================================================
public final class Verificacion {

    private static final String PREFS = "geomb";
    private static final String K_VERIF = "kyc_verificado";
    private static final String K_NOMBRE = "kyc_nombre";
    /** Marca de que la confirmación facial coincidió. Sin ella (verificaciones anteriores a la
     *  confirmación facial) el dispositivo vuelve a pedir la verificación completa. */
    private static final String K_ROSTRO = "kyc_rostro";
    private static final String CARPETA = "identificacion";

    private Verificacion() {}

    /** ¿El dispositivo ya pasó la verificación de identidad? */
    public static boolean verificado(Context c) {
        android.content.SharedPreferences p = c.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
        return p.getBoolean(K_VERIF, false) && p.getBoolean(K_ROSTRO, false) && !nombre(c).isEmpty();
    }

    /** Nombre leído de la identificación (único dato personal que usa la app). */
    public static String nombre(Context c) {
        return c.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(K_NOMBRE, "");
    }

    /** Carpeta privada de la app donde vive la identificación escaneada. */
    static File carpeta(Context c) {
        File d = new File(c.getFilesDir(), CARPETA);
        //noinspection ResultOfMethodCallIgnored
        d.mkdirs();
        return d;
    }

    /** Foto de la identificación confirmada (puede no existir). */
    static File archivoIdentificacion(Context c) {
        return new File(carpeta(c), "identificacion.jpg");
    }

    /** Confirma la verificación (SOLO tras la confirmación facial exitosa): guarda el nombre, la marca
     *  de rostro confirmado y deja la foto como la identificación del dispositivo. */
    static void guardar(Context c, String nombre, File captura) {
        File destino = archivoIdentificacion(c);
        if (captura != null && captura.exists() && !captura.equals(destino)) {
            //noinspection ResultOfMethodCallIgnored
            destino.delete();
            //noinspection ResultOfMethodCallIgnored
            captura.renameTo(destino);
        }
        c.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
                .putBoolean(K_VERIF, true)
                .putBoolean(K_ROSTRO, true)
                .putString(K_NOMBRE, nombre != null ? nombre.trim() : "")
                .apply();
    }

    /** Borra la verificación (nombre + foto). Al eliminar la cuenta o al repetir la verificación. */
    public static void borrar(Context c) {
        c.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
                .remove(K_VERIF).remove(K_NOMBRE).remove(K_ROSTRO).apply();
        File[] fs = carpeta(c).listFiles();
        if (fs != null) for (File f : fs) //noinspection ResultOfMethodCallIgnored
            f.delete();
    }

    /** Pide consentimiento y abre el escaneo local de la identificación. */
    public static void iniciar(Fragment f) {
        Context c = f.getContext();
        if (c == null) return;
        final android.widget.CheckBox cb = new android.widget.CheckBox(c);
        cb.setText(R.string.verif_consent_check);
        int pad = Math.round(20 * c.getResources().getDisplayMetrics().density);
        cb.setPadding(pad, pad / 2, pad, 0);
        AlertDialog dlg = new AlertDialog.Builder(c)
                .setTitle(R.string.verif_titulo)
                .setMessage(R.string.verif_consent_texto)
                .setView(cb)
                .setPositiveButton(R.string.verif_continuar, null)   // se controla abajo
                .setNegativeButton(android.R.string.cancel, null)
                .create();
        dlg.show();
        final android.widget.Button ok = dlg.getButton(AlertDialog.BUTTON_POSITIVE);
        ok.setEnabled(false);
        cb.setOnCheckedChangeListener((b, marcado) -> ok.setEnabled(marcado));
        ok.setOnClickListener(v -> {
            dlg.dismiss();
            try { c.startActivity(new Intent(c, IdentificacionActivity.class)); }
            catch (Exception e) {
                android.widget.Toast.makeText(c, R.string.verif_error, android.widget.Toast.LENGTH_LONG).show();
            }
        });
    }
}
