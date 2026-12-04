package com.memegrados.GeoMB;

import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.os.Bundle;

/**
 * A dónde lleva el toque de una notificación. Cada notificación arma su PendingIntent aquí y
 * MainActivity / CitiActivity leen el destino con {@link #destino(Intent)} y abren el módulo:
 * <ul>
 *   <li>{@link #SERVICIO}: Servicio → Llegadas, con la tarjeta de afectación de la línea desplegada,
 *       el panel de elevadores/otras afectaciones a la vista, o la estación de "avisarme" ya elegida.</li>
 *   <li>{@link #MIS_UNIDADES}: lista de unidades guardadas/seguidas.</li>
 *   <li>{@link #CONFIGURACION}: Configuración (p. ej. la descarga de audios).</li>
 *   <li>{@link #MAPA}: el mapa (con {@link MainActivity#EXTRA_ECONOMICO_FOCO} sigue una unidad).</li>
 * </ul>
 * El requestCode de cada PendingIntent sale del destino y sus datos: antes TODAS usaban 0 hacia
 * MainActivity y, con FLAG_UPDATE_CURRENT, Android las trataba como el MISMO PendingIntent: los
 * extras de la última notificación pisaban los de las demás.
 */
final class DestinoNotif {

    private DestinoNotif() {}

    static final String EXTRA = "destino_notif";
    static final String EXTRA_LINEA_AFECT = "destino_linea_afect";
    static final String EXTRA_OTRAS = "destino_otras_afect";
    static final String EXTRA_LINEA = "destino_linea";
    static final String EXTRA_ESTACION = "destino_estacion";

    static final String SERVICIO = "servicio";
    static final String MIS_UNIDADES = "mis_unidades";
    static final String CONFIGURACION = "configuracion";
    static final String MAPA = "mapa";

    /** Afectación de una línea (lineaNum ≤ 0: solo abre el estado del servicio). */
    static PendingIntent afectacion(Context c, int lineaNum) {
        Intent i = base(c, SERVICIO).putExtra(EXTRA_LINEA_AFECT, lineaNum);
        return pi(c, i, SERVICIO + "|afect|" + lineaNum);
    }

    /** Elevadores, mantenimiento y otras afectaciones (panel inferior de Llegadas). */
    static PendingIntent otrasAfectaciones(Context c) {
        return pi(c, base(c, SERVICIO).putExtra(EXTRA_OTRAS, true), SERVICIO + "|otras");
    }

    /** Aviso de llegada a una estación: Llegadas con esa línea y estación elegidas. */
    static PendingIntent llegada(Context c, int linea, String estacion) {
        Intent i = base(c, SERVICIO).putExtra(EXTRA_LINEA, linea).putExtra(EXTRA_ESTACION, estacion);
        return pi(c, i, SERVICIO + "|llegada|" + linea + "|" + estacion);
    }

    static PendingIntent misUnidades(Context c) {
        return pi(c, base(c, MIS_UNIDADES), MIS_UNIDADES);
    }

    static PendingIntent configuracion(Context c) {
        return pi(c, base(c, CONFIGURACION), CONFIGURACION);
    }

    static PendingIntent mapa(Context c) {
        return pi(c, base(c, MAPA), MAPA);
    }

    /** El mapa siguiendo la unidad {@code eco}. */
    static PendingIntent unidad(Context c, String eco) {
        Intent i = base(c, MAPA).putExtra(MainActivity.EXTRA_ECONOMICO_FOCO, eco);
        return pi(c, i, MAPA + "|" + eco);
    }

    private static Intent base(Context c, String destino) {
        return new Intent(c, MainActivity.class)
                .setFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP)
                .putExtra(EXTRA, destino);
    }

    private static PendingIntent pi(Context c, Intent i, String clave) {
        // 0x40000000: lejos de los requestCode fijos que ya usa la app (0, 1, 2, ids de unidad).
        int req = (clave.hashCode() & 0x3fffffff) | 0x40000000;
        return PendingIntent.getActivity(c, req, i,
                PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
    }

    /** Destino pedido por el Intent y lo CONSUME (para que una rotación o un regreso no lo repita).
     *  Null si el Intent no viene de una notificación con destino. */
    static Pedido destino(Intent intent) {
        if (intent == null) return null;
        String d = intent.getStringExtra(EXTRA);
        if (d == null || d.isEmpty()) return null;
        Pedido p = new Pedido(d, intent.getIntExtra(EXTRA_LINEA_AFECT, 0),
                intent.getBooleanExtra(EXTRA_OTRAS, false),
                intent.getIntExtra(EXTRA_LINEA, 0), intent.getStringExtra(EXTRA_ESTACION));
        intent.removeExtra(EXTRA);
        intent.removeExtra(EXTRA_LINEA_AFECT);
        intent.removeExtra(EXTRA_OTRAS);
        intent.removeExtra(EXTRA_LINEA);
        intent.removeExtra(EXTRA_ESTACION);
        return p;
    }

    static final class Pedido {
        final String destino;
        final int lineaAfect;
        final boolean otras;
        final int linea;
        final String estacion;

        Pedido(String destino, int lineaAfect, boolean otras, int linea, String estacion) {
            this.destino = destino;
            this.lineaAfect = lineaAfect;
            this.otras = otras;
            this.linea = linea;
            this.estacion = estacion;
        }

        /** Argumentos para LlegadasFragment (vía ServicioFragment). */
        Bundle argsLlegadas() {
            Bundle b = new Bundle();
            b.putInt(LlegadasFragment.ARG_LINEA_AFECT, lineaAfect);
            b.putBoolean(LlegadasFragment.ARG_OTRAS, otras);
            b.putInt(LlegadasFragment.ARG_LINEA, linea);
            b.putString(LlegadasFragment.ARG_ESTACION, estacion);
            return b;
        }
    }
}
