package com.memegrados.GeoMB;

import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.net.Uri;
import android.os.Build;
import android.os.PowerManager;
import android.provider.Settings;

import androidx.appcompat.app.AlertDialog;

/**
 * Restricción de batería: si Android (o la capa del fabricante) limita la batería de GeoMB, puede
 * matar el servicio del recorrido a media ruta y los avisos de estación dejan de sonar. Antes de
 * iniciar un recorrido se pide al usuario quitar esa restricción. No se usa el permiso
 * REQUEST_IGNORE_BATTERY_OPTIMIZATIONS (Google Play lo limita): se abre la ficha de la app en Ajustes,
 * donde el usuario elige "Batería → Sin restricciones".
 */
final class Bateria {
    private Bateria() {}

    /** ¿Android está optimizando (restringiendo) la batería de la app? */
    static boolean restringida(Context c) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.M) return false;
        PowerManager pm = (PowerManager) c.getSystemService(Context.POWER_SERVICE);
        return pm != null && !pm.isIgnoringBatteryOptimizations(c.getPackageName());
    }

    /** Si hay restricción, explica y ofrece abrir Ajustes; en cualquier caso sigue con {@code continuar}. */
    static void revisarAntesDeRecorrido(Activity a, Runnable continuar) {
        if (a == null || !restringida(a)) { continuar.run(); return; }
        try {
            new AlertDialog.Builder(a)
                    .setTitle(R.string.bateria_titulo)
                    .setMessage(R.string.bateria_mensaje)
                    .setPositiveButton(R.string.bateria_abrir_ajustes, (d, w) -> {
                        continuar.run();
                        abrirAjustes(a);
                    })
                    .setNegativeButton(R.string.bateria_ahora_no, (d, w) -> continuar.run())
                    .setCancelable(false)
                    .show();
        } catch (RuntimeException e) {
            continuar.run();   // nunca bloquear el recorrido por el aviso
        }
    }

    static void abrirAjustes(Context c) {
        Intent i = new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:" + c.getPackageName()));
        i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        try { c.startActivity(i); return; } catch (RuntimeException ignore) {}
        try {
            Intent j = new Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS);
            j.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            c.startActivity(j);
        } catch (RuntimeException ignore) {}
    }
}
