package com.memegrados.GeoMB;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.drawable.GradientDrawable;
import android.view.View;
import android.widget.ImageView;
import android.widget.TextView;

import com.google.android.material.card.MaterialCardView;

/**
 * Tarjeta de resultado de una ESTACIÓN (view_carta_estacion.xml): pictograma + nombre + línea.
 * La usa MapFragment al tocar un marcador de estación en el mapa, dándole a las estaciones el
 * mismo trato de "carta" que ya tenían las unidades ({@link CartaUnidad}) -- antes solo se veía
 * el tooltip genérico de 2 líneas (título + snippet) de Google Maps.
 */
// ============================================================
// CLASE    : CartaEstacion   (subclase Vistas)
// PROYECTO : GeoMB
// ============================================================
public final class CartaEstacion {

    private CartaEstacion() {}

    /** Referencias a las vistas de view_carta_estacion.xml, resueltas una sola vez al inflar. */
    public static final class Vistas {
        public final MaterialCardView card;
        public final ImageView imgEstacion;
        public final TextView txtNombre, txtLinea, txtAfectacion, txtRutas, txtCorrespTitulo, txtSignificadoTitulo, txtSignificado;
        public final com.google.android.material.chip.ChipGroup chipsServicios, chipsCorresp;

        public Vistas(View raiz) {
            card = raiz.findViewById(R.id.card_estacion);
            imgEstacion = raiz.findViewById(R.id.img_estacion);
            txtNombre = raiz.findViewById(R.id.txt_estacion_nombre);
            txtLinea = raiz.findViewById(R.id.txt_estacion_linea);
            txtAfectacion = raiz.findViewById(R.id.txt_estacion_afectacion);
            txtRutas = raiz.findViewById(R.id.txt_estacion_rutas);
            txtCorrespTitulo = raiz.findViewById(R.id.txt_estacion_corresp_titulo);
            chipsServicios = raiz.findViewById(R.id.chips_estacion_servicios);
            chipsCorresp = raiz.findViewById(R.id.chips_estacion_corresp);
            txtSignificadoTitulo = raiz.findViewById(R.id.txt_estacion_significado_titulo);
            txtSignificado = raiz.findViewById(R.id.txt_estacion_significado);
            // Tocar el texto lo expande completo; otro toque lo vuelve a 3 renglones.
        }
    }

    /** Rellena la tarjeta para la estación {@code e}, de la línea {@code linea} (color {@code color}). */
    public static void bind(Context ctx, Vistas v, Estacion e, int linea, int color) {
        bind(ctx, v, e, linea, color, false);
    }

    /** Igual que {@link #bind(Context, Vistas, Estacion, int, int)}, pero con {@code transbordo}:
     *  true = punto real de una ruta mixta (MapFragment.EstMapa.transbordo) -- el pictograma se pinta
     *  en diagonal entre L2/L7, mismo criterio que MapFragment.iconoEstacionOTransbordo(), para que la
     *  tarjeta no muestre un ícono sólido distinto al que ya se ve en el marcador del mapa (antes esta
     *  tarjeta tenía su propia ruta de dibujo, nunca enterada de la diagonal). */
    public static void bind(Context ctx, Vistas v, Estacion e, int linea, int color, boolean transbordo) {
        v.txtNombre.setText(Planificador.sinMxb(e.nombre));
        Linea l = GtfsRepository.porNumero(ctx, linea);
        String nombreLinea = l != null ? l.nombre : "";
        String texto;
        if (linea < 100) {
            // Metrobús: "Línea N · nombre-de-la-ruta". Número PÚBLICO (no el interno crudo).
            texto = ctx.getString(R.string.linea_formato_txt, Planificador.etiquetaLineaCortaPub(linea))
                    + (nombreLinea.isEmpty() ? "" : " · " + nombreLinea);
        } else {
            // Mexibús/Mexicable: su nombre ya es autodescriptivo ("Mexibús L4"), no se antepone
            // "Línea 104" (mismo criterio que LinesAdapter); además muestra el par de terminales
            // oficial ("UMB Tecámac – La Raza") en vez de solo repetir "Mexibús L4".
            String par = Planificador.terminalesMexibusPar(linea);
            texto = nombreLinea + (par != null ? " · " + par : "");
        }
        v.txtLinea.setText(texto);
        v.txtLinea.setSelected(true);   // arranca el marquee (panel LED) cuando el texto no cabe

        Bitmap pic = (e.icono != null && !e.icono.isEmpty())
                ? Iconos.pictograma(ctx, e.icono, Math.round(44 * ctx.getResources().getDisplayMetrics().density))
                : null;
        if (pic != null && transbordo) {
            // Troncal L2 (Tacubaya/De la Salle): L7 arriba-izq / L2 abajo-der; los 3 puntos propios de
            // H72 (su nombre NO está en ese set, p. ej. "Alameda Tacubaya"): orden invertido -- igual
            // que en el mapa general (MapFragment.iconoEstacionOTransbordo()).
            boolean esTroncalL2 = Iconos.ESTACIONES_TRANSBORDO_H72_L2.contains(Planificador.norm(e.nombre));
            int arriba = colorLinea(ctx, esTroncalL2 ? 7 : 2);
            int abajo = colorLinea(ctx, esTroncalL2 ? 2 : 7);
            pic = Iconos.recoloreaFondoDiagonal(pic, arriba, abajo);
        }
        if (pic != null) {
            // Con pictograma: sin círculo de fondo, el icono se ve grande y a tamaño completo.
            v.imgEstacion.setBackground(null);
        } else {
            // Sin pictograma: círculo del color de la línea como respaldo (no queda en blanco).
            GradientDrawable fondo = new GradientDrawable();
            fondo.setShape(GradientDrawable.OVAL);
            fondo.setColor(color);
            v.imgEstacion.setBackground(fondo);
        }
        v.imgEstacion.setImageBitmap(pic);

        // Aviso de afectación (manifestación, circuito de emergencia, mantenimiento…), si esta
        // estación tiene una activa en ESTA línea (ver Manifestaciones.afectacionEstacion()).
        Manifestaciones.Afectacion af = Manifestaciones.afectacionEstacion(linea, Planificador.norm(e.nombre));
        if (af != null && !af.estado.isEmpty()) {
            String textoAfect = "⚠ " + af.estado;
            // Detalle adicional (p. ej. "Sin servicio en ambos sentidos"): antes se perdía -- la
            // tarjeta solo mostraba el encabezado (af.estado), aunque el push de esa misma
            // afectación (MensajesService) SÍ incluye este detalle. txt_estacion_afectacion ya
            // admite 2 líneas (maxLines="2").
            if (af.info != null && !af.info.isEmpty()
                    && !Planificador.norm(af.estado).contains(Planificador.norm(af.info))) {
                textoAfect += "\n" + af.info;
            }
            v.txtAfectacion.setText(textoAfect);
            v.txtAfectacion.setVisibility(View.VISIBLE);
        } else {
            v.txtAfectacion.setVisibility(View.GONE);
        }

        llenarServicios(ctx, v, e, linea, color);

        // Significado oficial del nombre/pictograma (Metrobús L1-L7; sin texto oficial, oculto).
        String sig = SignificadosEstacion.de(ctx, linea, e.nombre);
        int visSig = sig != null ? View.VISIBLE : View.GONE;
        v.txtSignificadoTitulo.setVisibility(visSig);
        v.txtSignificado.setVisibility(visSig);
        v.txtSignificado.setText(sig != null ? sig : "");
        v.card.setVisibility(View.VISIBLE);
    }

    /** Servicios que paran aquí (ver {@link ServiciosEstacion}) y correspondencias con otras líneas
     *  (las mismas que anuncia la voz, ver {@link Locuciones#basesCorresp}). */
    private static void llenarServicios(Context ctx, Vistas v, Estacion e, int linea, int color) {
        if (v.chipsServicios == null) return;
        ServiciosEstacion s = ServiciosEstacion.de(ctx, linea, e.nombre);
        v.chipsServicios.removeAllViews();
        java.util.List<String> rutas = new java.util.ArrayList<>(s.rutas);
        if (linea < 100) {
            // Metrobús: una etiqueta por ruta con sus terminales ("Villa de Aragón – El Rosario",
            // "Villa de Aragón – IPN"...), en el color de la línea; sin "Troncal" ni lista aparte.
            if (rutas.isEmpty()) {
                Linea ln = GtfsRepository.porNumero(ctx, linea);
                rutas.add(ln != null ? ln.nombre : ctx.getString(R.string.estacion_svc_troncal));
            }
            for (String r : rutas) v.chipsServicios.addView(chip(ctx, r, color));
            v.txtRutas.setVisibility(View.GONE);
            llenarCorrespondencias(ctx, v, e, linea);
            return;
        }
        for (ServiciosEstacion.Marca m : s.marcas) {
            String txt;
            if (m.tipo == ServiciosEstacion.ROSA && m.nombre != null) {   // L2/L4: rosa ordinario y exprés
                txt = ctx.getString(ServiciosEstacion.ROSA_EXPRES.equals(m.nombre)
                        ? R.string.estacion_svc_rosa_expres : R.string.estacion_svc_rosa_ordinario);
            } else if (m.nombre != null) {   // servicio con nombre propio (L3 "Express 1"…): ya va en la etiqueta
                String exp = ctx.getString(R.string.estacion_svc_expres);
                txt = m.nombre.contains("Express") ? m.nombre.replace("Express", exp)
                        : m.tipo == ServiciosEstacion.EXPRES ? exp + " " + m.nombre          // "Exprés TR3"
                        : m.tipo == ServiciosEstacion.ORDINARIO
                                ? ctx.getString(R.string.estacion_svc_ordinario) + " " + m.nombre   // "Ordinario TR1"
                                : m.nombre;
                rutas.remove(m.nombre);
            } else {
                txt = ctx.getString(m.tipo == ServiciosEstacion.EXPRES ? R.string.estacion_svc_expres
                        : m.tipo == ServiciosEstacion.ROSA ? R.string.estacion_svc_rosa
                        : linea < 100 ? R.string.estacion_svc_troncal      // Metrobús: no hay "ordinario"
                        : R.string.estacion_svc_ordinario);
            }
            v.chipsServicios.addView(chip(ctx, txt, m.color));
        }
        // El rosa ya va en su etiqueta: no repetir "Express Rosa" en la lista.
        if (s.rosa) for (java.util.Iterator<String> it = rutas.iterator(); it.hasNext(); )
            if (it.next().toLowerCase(java.util.Locale.ROOT).contains("rosa")) it.remove();
        if (rutas.isEmpty()) {
            v.txtRutas.setVisibility(View.GONE);
        } else {
            v.txtRutas.setText("• " + android.text.TextUtils.join("\n• ", rutas));
            v.txtRutas.setVisibility(View.VISIBLE);
        }

        llenarCorrespondencias(ctx, v, e, linea);
    }

    private static void llenarCorrespondencias(Context ctx, Vistas v, Estacion e, int linea) {
        java.util.TreeSet<Integer> bases;
        try {
            bases = Locuciones.basesCorresp(ctx, linea, e.nombre, e.posicion);
        } catch (RuntimeException ex) {
            bases = new java.util.TreeSet<>();
        }
        bases.remove(Planificador.claveTerminal(linea));
        v.chipsCorresp.removeAllViews();
        for (int n : bases) {
            String sis = n >= 200 ? "Mexicable" : n >= 100 ? "Mexibús" : "Metrobús";
            com.google.android.material.chip.Chip c = chip(ctx, sis + " L" + Planificador.etiquetaLineaCortaPub(n), colorLinea(ctx, n));
            // Ícono de la línea (logo de Metrobús/Mexibús, o círculo con su número) junto al texto.
            android.graphics.Bitmap logo = CartaDesambiguacion.bmpLinea(ctx, n);
            if (logo != null) {
                c.setChipIcon(new android.graphics.drawable.BitmapDrawable(ctx.getResources(), logo));
                c.setChipIconSize(20 * ctx.getResources().getDisplayMetrics().density);
                c.setChipIconVisible(true);
            }
            if (CartaDesambiguacion.tieneLogoLinea(ctx, n)) {
                // Con logo: sin fondo de color (el logo ya lo identifica); texto normal y borde delgado
                // del color de la línea.
                float dens = ctx.getResources().getDisplayMetrics().density;
                c.setChipBackgroundColor(android.content.res.ColorStateList.valueOf(android.graphics.Color.TRANSPARENT));
                c.setChipStrokeColor(android.content.res.ColorStateList.valueOf(colorLinea(ctx, n)));
                c.setChipStrokeWidth(1.5f * dens);
                c.setTextColor(v.txtNombre.getCurrentTextColor());
            }
            v.chipsCorresp.addView(c);
        }
        int vis = bases.isEmpty() ? View.GONE : View.VISIBLE;
        v.txtCorrespTitulo.setVisibility(vis);
        v.chipsCorresp.setVisibility(vis);
    }

    /**
     * Blanco o casi negro, el que más contraste dé sobre {@code fondo} (luminancia relativa WCAG).
     * Con blanco fijo, los fondos claros (amarillos, verdes limón, rosa) quedaban ilegibles.
     */
    static int textoSobre(int fondo) {
        double l = luminancia(fondo);
        double conBlanco = 1.05 / (l + 0.05), conNegro = (l + 0.05) / (luminancia(0xFF1C1B1B) + 0.05);
        return conBlanco >= conNegro ? 0xFFFFFFFF : 0xFF1C1B1B;
    }

    private static double luminancia(int c) {
        return 0.2126 * canal((c >> 16) & 0xFF) + 0.7152 * canal((c >> 8) & 0xFF) + 0.0722 * canal(c & 0xFF);
    }

    private static double canal(int v) {
        double x = v / 255.0;
        return x <= 0.04045 ? x / 12.92 : Math.pow((x + 0.055) / 1.055, 2.4);
    }

    /** Etiqueta (no tocable) con fondo del color dado y texto blanco o oscuro según contraste. */
    private static com.google.android.material.chip.Chip chip(Context ctx, String texto, int fondo) {
        com.google.android.material.chip.Chip c = new com.google.android.material.chip.Chip(ctx);
        c.setText(texto);
        c.setTextColor(textoSobre(fondo));
        c.setTextSize(12f);
        c.setChipBackgroundColor(android.content.res.ColorStateList.valueOf(fondo));
        c.setChipStrokeWidth(0f);
        c.setClickable(false);
        c.setCheckable(false);
        c.setFocusable(false);
        c.setEnsureMinTouchTargetSize(false);
        c.setChipMinHeight(26 * ctx.getResources().getDisplayMetrics().density);
        return c;
    }

    /** Color de una línea por su número (gris si no se encuentra). */
    private static int colorLinea(Context ctx, int linea) {
        Linea l = GtfsRepository.porNumero(ctx, linea);
        return l != null ? l.color : 0xFF757575;
    }
}
