package com.memegrados.GeoMB;

import android.content.Context;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.util.ArrayList;
import java.util.Calendar;
import java.util.List;

/**
 * Tarjeta "Servicios y horarios" de una línea para la tabla de Estado del servicio: mismo marco que
 * la tarjeta de afectación (banner con el color de la línea), y abajo cada servicio/ruta de
 * Horarios con su color y sus salidas de HOY por terminal. En Mexibús incluye el exprés (12X).
 */
final class TarjetaServiciosLinea {

    private TarjetaServiciosLinea() {}

    static View crear(ViewGroup parent, int linea, int ancho) {
        Context ctx = parent.getContext();
        float d = ctx.getResources().getDisplayMetrics().density;
        Linea l = GtfsRepository.porNumero(ctx, linea);
        int colorLinea = l != null ? l.color : 0xFF757575;

        LinearLayout card = new LinearLayout(ctx);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setBackgroundResource(R.drawable.bg_afect_card);
        ViewGroup.MarginLayoutParams lp = new ViewGroup.MarginLayoutParams(ancho, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.setMargins(0, Math.round(4 * d), Math.round(10 * d), Math.round(6 * d));
        card.setLayoutParams(lp);

        // Banner (igual que item_afectacion): número + "Servicios y horarios".
        LinearLayout banner = new LinearLayout(ctx);
        banner.setGravity(Gravity.CENTER_VERTICAL);
        banner.setPadding(Math.round(14 * d), Math.round(8 * d), Math.round(14 * d), Math.round(8 * d));
        GradientDrawable fondo = new GradientDrawable();
        float r = 14 * d;
        fondo.setCornerRadii(new float[]{r, r, r, r, 0, 0, 0, 0});
        fondo.setColor(colorLinea);
        banner.setBackground(fondo);
        TextView num = texto(ctx, Planificador.etiquetaLineaCortaPub(linea), 16, 0xFFFFFFFF, true);
        num.setPadding(0, 0, Math.round(8 * d), 0);
        TextView tit = texto(ctx, ctx.getString(R.string.servicios_y_horarios), 15, 0xFFFFFFFF, true);
        banner.addView(num);
        banner.addView(tit);
        Tipografia.aplicar(num, tit);
        card.addView(banner);

        LinearLayout cuerpo = new LinearLayout(ctx);
        cuerpo.setOrientation(LinearLayout.VERTICAL);
        cuerpo.setPadding(Math.round(14 * d), Math.round(10 * d), Math.round(14 * d), Math.round(12 * d));
        card.addView(cuerpo);

        int colTxt = com.google.android.material.color.MaterialColors.getColor(card,
                com.google.android.material.R.attr.colorOnSurface, 0xFFFFFFFF);
        int colSec = com.google.android.material.color.MaterialColors.getColor(card,
                com.google.android.material.R.attr.colorOnSurfaceVariant, 0xFF9E9E9E);

        List<Horarios.Ruta> rutas = new ArrayList<>(Horarios.deLinea(ctx, linea));
        boolean mxbTroncal = linea >= 101 && linea <= 104;
        if (mxbTroncal) rutas.addAll(Horarios.deLinea(ctx, linea + 20));
        Calendar hoy = Calendar.getInstance();
        boolean alguna = false;
        for (Horarios.Ruta ru : rutas) {
            alguna = true;
            LinearLayout fila = new LinearLayout(ctx);
            fila.setGravity(Gravity.CENTER_VERTICAL);
            fila.setPadding(0, Math.round(6 * d), 0, Math.round(2 * d));
            View cuadro = new View(ctx);
            int lado = Math.round(12 * d);
            LinearLayout.LayoutParams cl = new LinearLayout.LayoutParams(lado, lado);
            cl.setMarginEnd(Math.round(8 * d));
            cuadro.setLayoutParams(cl);
            GradientDrawable g = new GradientDrawable();
            g.setCornerRadius(3 * d);
            g.setColor(colorRuta(ctx, linea, ru, colorLinea));
            cuadro.setBackground(g);
            fila.addView(cuadro);
            String nombre = ru.origen + " – " + ru.destino;
            String tipo = tipoRuta(ctx, linea, ru);
            TextView tn = texto(ctx, tipo != null ? tipo + " · " + nombre : nombre, 13, colTxt, true);
            tn.setLayoutParams(new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
            fila.addView(tn);
            cuerpo.addView(fila);

            List<String[]> sal = Horarios.salidasHoy(ru, hoy);
            if (sal.isEmpty()) {
                cuerpo.addView(sangria(ctx, texto(ctx, ctx.getString(R.string.servicio_no_circula_hoy), 12, colSec, false), d));
            } else {
                for (String[] s : sal)
                    cuerpo.addView(sangria(ctx, texto(ctx, ctx.getString(R.string.servicio_desde_hoy, s[0], s[1]), 12, colSec, false), d));
            }
        }
        // L2 y L4: rosa ORDINARIO (no viene en horarios.json): mismo recorrido que el ordinario.
        int colorRosaOrd = 0;
        if (mxbTroncal) for (ServiciosMexibus.Svc sv : ServiciosMexibus.deLinea(ctx, linea))
            if ("ordinario".equals(sv.tipo) && sv.prefijoRosa && sv.colorRosa != 0) colorRosaOrd = sv.colorRosa;
        if (colorRosaOrd != 0) {
            Horarios.Ruta ord = null;
            for (Horarios.Ruta ru : rutas) if (ru.linea == linea && (ru.variante == null || ru.variante.isEmpty())) { ord = ru; break; }
            alguna = true;
            LinearLayout fila = new LinearLayout(ctx);
            fila.setGravity(Gravity.CENTER_VERTICAL);
            fila.setPadding(0, Math.round(6 * d), 0, Math.round(2 * d));
            View cuadro = new View(ctx);
            int lado = Math.round(12 * d);
            LinearLayout.LayoutParams cl = new LinearLayout.LayoutParams(lado, lado);
            cl.setMarginEnd(Math.round(8 * d));
            cuadro.setLayoutParams(cl);
            GradientDrawable g = new GradientDrawable();
            g.setCornerRadius(3 * d);
            g.setColor(colorRosaOrd);
            cuadro.setBackground(g);
            fila.addView(cuadro);
            String nombre = ctx.getString(R.string.estacion_svc_rosa_ordinario)
                    + (ord != null ? " · " + ord.origen + " – " + ord.destino : "");
            TextView tn = texto(ctx, nombre, 13, colTxt, true);
            tn.setLayoutParams(new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
            fila.addView(tn);
            cuerpo.addView(fila);
            cuerpo.addView(sangria(ctx, texto(ctx, ctx.getString(R.string.servicio_rosa_ordinario_nota), 12, colSec, false), d));
        }
        if (!alguna) cuerpo.addView(texto(ctx, ctx.getString(R.string.servicio_sin_horario), 12, colSec, false));
        return card;
    }

    /** "Exprés", "Exprés Rosa", "TR4"... o null para el ordinario/troncal. */
    private static String tipoRuta(Context ctx, int linea, Horarios.Ruta r) {
        String v = r.variante;
        if (linea < 100) return v != null && !v.isEmpty() ? v : null;
        if (v == null || v.isEmpty()) return ctx.getString(R.string.estacion_svc_ordinario);
        return v;
    }

    /** Color del servicio de la ruta: el de servicios_mexibus.json (ordinario, exprés por
     *  terminales, rosa) o el de la línea. */
    private static int colorRuta(Context ctx, int linea, Horarios.Ruta r, int colorLinea) {
        if (linea < 101 || linea > 104) return colorLinea;
        String v = r.variante == null ? "" : r.variante.toLowerCase(java.util.Locale.ROOT);
        boolean rosa = v.contains("rosa"), expres = v.contains("expr");
        if (rosa) {   // las rutas rosas de horarios.json son exprés; en L2/L4 (con rosa ordinario) van en tono oscuro
            for (ServiciosMexibus.Svc s : ServiciosMexibus.deLinea(ctx, linea))
                if ("ordinario".equals(s.tipo) && s.prefijoRosa && s.colorRosa != 0)
                    return ServiciosEstacion.oscurecer(s.colorRosa);
        }
        int primeroExp = 0;
        for (ServiciosMexibus.Svc s : ServiciosMexibus.deLinea(ctx, linea)) {
            boolean exp = "express".equals(s.tipo);
            if (rosa) {
                if (exp && s.rosa && s.color != 0) return s.color;
                if (exp && s.prefijoRosa && s.colorRosa != 0) return s.colorRosa;
                continue;
            }
            if (exp != expres || s.rosa || s.color == 0) continue;
            if (!exp) return s.color;
            if (primeroExp == 0) primeroExp = s.color;
            if (s.origen != null && (mismo(s.origen, r.origen) || mismo(s.origen, r.destino))
                    && s.destino != null && (mismo(s.destino, r.origen) || mismo(s.destino, r.destino))) return s.color;
        }
        if (rosa) { int c = ServiciosMexibus.colorRosa(ctx, linea, true); return c != 0 ? c : ServiciosEstacion.COLOR_ROSA; }
        if (expres) return primeroExp != 0 ? primeroExp : ServiciosEstacion.COLOR_EXPRES;
        return colorLinea;
    }

    private static boolean mismo(String a, String b) {
        return ServiciosMexibus.mismoNombre(ServiciosEstacion.clave(a), ServiciosEstacion.clave(b));
    }

    private static TextView texto(Context ctx, String s, float sp, int color, boolean negrita) {
        TextView t = new TextView(ctx);
        t.setText(s);
        t.setTextSize(sp);
        t.setTextColor(color);
        if (negrita) t.setTypeface(t.getTypeface(), Typeface.BOLD);
        return t;
    }

    private static View sangria(Context ctx, TextView t, float d) {
        t.setPadding(Math.round(20 * d), 0, 0, 0);
        return t;
    }
}
