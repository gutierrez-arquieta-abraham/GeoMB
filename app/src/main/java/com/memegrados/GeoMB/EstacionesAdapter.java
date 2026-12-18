package com.memegrados.GeoMB;

import android.graphics.drawable.GradientDrawable;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ImageView;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.recyclerview.widget.RecyclerView;

import com.google.android.gms.maps.model.LatLng;

import java.util.ArrayList;
import java.util.List;

/**
 * Lista de estaciones de una línea con encabezados de sección (por dirección en
 * L2/L6/L7, o por ruta en L4). Solo estaciones, sin unidades.
 */
// ============================================================
// CLASE    : EstacionesAdapter   (extends RecyclerView.Adapter)
// PROYECTO : GeoMB
// ============================================================
//
// DESCRIPCIÓN:
//
// ADAPTADOR de la lista de ESTACIONES de una línea, con encabezados de
// sección (por dirección en L2/L6/L7, o por ruta en L4). Solo estaciones,
// sin unidades. (Adapter = puente datos ↔ filas del RecyclerView.)
// ============================================================
public class EstacionesAdapter extends RecyclerView.Adapter<RecyclerView.ViewHolder> {

    private static final int TIPO_HEADER = 0;
    private static final int TIPO_EST = 1;

    /** Item: encabezado de sección o una estación. */
    public static final class Item {
        final boolean header;
        final String titulo;     // header o nombre de estación
        final String subtitulo;  // "Dirección X" o "" (solo estación)
        final String icono;      // solo estación
        final int color;         // estación normal: tono único; estación transbordo: tono "arriba-izq"
        final int colorB;        // 0 = ícono normal (un solo tono); !=0 = diagonal, tono "abajo-der"
        final int linea;         // solo estación: línea real de ESE punto (varía en rutas mixtas)
        final LatLng posicion;   // solo estación: para ubicarla en el mapa al tocarla

        private Item(boolean header, String titulo, String subtitulo, String icono, int color,
                     int colorB, int linea, LatLng posicion) {
            this.header = header; this.titulo = titulo; this.subtitulo = subtitulo;
            this.icono = icono; this.color = color; this.colorB = colorB;
            this.linea = linea; this.posicion = posicion;
        }
        public static Item header(String titulo, int color) {
            return new Item(true, titulo, "", "", color, 0, 0, null);
        }
        public static Item estacion(String nombre, String subtitulo, String icono, int color) {
            return new Item(false, nombre, subtitulo, icono, color, 0, 0, null);
        }
        public static Item estacion(String nombre, String subtitulo, String icono, int color,
                                     int linea, LatLng posicion) {
            return new Item(false, nombre, subtitulo, icono, color, 0, linea, posicion);
        }
        /** Estación TRANSBORDO: mismo pictograma, pero con el fondo partido en diagonal entre
         *  {@code colorArriba} (arriba-izq) y {@code colorAbajo} (abajo-der) -- ver
         *  {@link Iconos#recoloreaFondoDiagonal}. Mismo trato visual que MapFragment le da a estas
         *  estaciones en el mapa (ver MapFragment.iconoEstacionOTransbordo()), para que se vean
         *  igual en el panel de Líneas. */
        public static Item estacionTransbordo(String nombre, String subtitulo, String icono,
                                               int colorArriba, int colorAbajo, int linea, LatLng posicion) {
            return new Item(false, nombre, subtitulo, icono, colorArriba, colorAbajo, linea, posicion);
        }
    }

    /** Toca una fila de estación (no un encabezado): para ubicarla en el mapa. */
    public interface OnEstacionClick { void onClick(Item item); }
    private OnEstacionClick clickListener;
    public void setOnEstacionClick(OnEstacionClick l) { this.clickListener = l; }

    private final List<Item> datos = new ArrayList<>();

    public void set(List<Item> items) {
        datos.clear();
        if (items != null) datos.addAll(items);
        notifyDataSetChanged();
    }

    @Override
    public int getItemViewType(int position) {
        return datos.get(position).header ? TIPO_HEADER : TIPO_EST;
    }

    @NonNull
    @Override
    public RecyclerView.ViewHolder onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
        LayoutInflater inf = LayoutInflater.from(parent.getContext());
        if (viewType == TIPO_HEADER) {
            return new HeaderVH(inf.inflate(R.layout.item_estacion_header, parent, false));
        }
        return new EstVH(inf.inflate(R.layout.item_estacion_lista, parent, false));
    }

    @Override
    public void onBindViewHolder(@NonNull RecyclerView.ViewHolder h, int pos) {
        Item it = datos.get(pos);
        if (h instanceof HeaderVH) {
            HeaderVH v = (HeaderVH) h;
            v.titulo.setText(it.titulo);
            v.barra.setBackgroundColor(it.color);
        } else {
            EstVH v = (EstVH) h;
            v.nombre.setText(it.titulo);
            // Tipo Metro para Metrobús/Mexicable; Mexibús imita su señalética real según
            // línea y modo de iconografía (nueva/antigua) — ver Tipografia.fuenteEstacion().
            Tipografia.aplicarEstacion(v.nombre, it.linea);

            if (it.subtitulo != null && !it.subtitulo.isEmpty()) {
                v.sub.setText(it.subtitulo);
                v.sub.setVisibility(View.VISIBLE);
            } else {
                v.sub.setVisibility(View.GONE);
            }

            // Pictograma de la estación (misma lógica que el resto de la app: respeta nuevo/antiguo
            // vía Iconos.pictograma() y, si no hay pictograma antiguo, cae a un punto del color de
            // la línea). Antes se resolvía el drawable directo por nombre, así que nunca cambiaba
            // con el botón de iconos aunque la tipografía sí lo hiciera.
            int px = Math.round(34 * v.itemView.getResources().getDisplayMetrics().density);
            android.graphics.Bitmap bmp = Iconos.pictograma(v.itemView.getContext(), it.icono, px);
            if (bmp != null) {
                if (it.colorB != 0) bmp = Iconos.recoloreaFondoDiagonal(bmp, it.color, it.colorB);
                v.ic.setImageBitmap(bmp);
            } else {
                GradientDrawable dot = new GradientDrawable();
                dot.setShape(GradientDrawable.OVAL);
                dot.setColor(it.color);
                dot.setSize(px, px);
                v.ic.setImageDrawable(dot);
            }

            // Acento vertical del color de la línea (sustituye al punto lateral).
            v.barra.setBackgroundTintList(android.content.res.ColorStateList.valueOf(it.color));
            v.dot.setVisibility(View.GONE);

            v.itemView.setOnClickListener(vw -> {
                if (clickListener != null && it.posicion != null) clickListener.onClick(it);
            });

            // Botón del significado oficial (Metrobús L1-L7): ícono del color de la línea.
            String sig = SignificadosEstacion.de(v.itemView.getContext(), it.linea, it.titulo);
            if (sig != null) {
                v.sig.setVisibility(View.VISIBLE);
                v.sig.setColorFilter(it.color, android.graphics.PorterDuff.Mode.SRC_IN);
                v.sig.setContentDescription(v.itemView.getContext()
                        .getString(R.string.estacion_ver_significado_de, it.titulo));
                v.sig.setOnClickListener(b -> mostrarSignificado(b.getContext(), it, sig));
            } else {
                v.sig.setVisibility(View.GONE);
                v.sig.setOnClickListener(null);
            }
        }
    }

    /** Diálogo con el nombre de la estación y el recuadro "¿Sabías que…?". */
    private static void mostrarSignificado(android.content.Context ctx, Item it, String sig) {
        View bloque = LayoutInflater.from(ctx).inflate(R.layout.view_significado, null, false);
        SignificadosEstacion.pintar(bloque, sig, it.color, false);
        android.widget.FrameLayout marco = new android.widget.FrameLayout(ctx);
        int pad = Math.round(20 * ctx.getResources().getDisplayMetrics().density);
        marco.setPadding(pad, pad / 2, pad, 0);
        marco.addView(bloque);
        new com.google.android.material.dialog.MaterialAlertDialogBuilder(ctx)
                .setTitle(it.titulo)
                .setView(marco)
                .setPositiveButton(android.R.string.ok, null)
                .show();
    }

    @Override
    public int getItemCount() { return datos.size(); }

    static final class HeaderVH extends RecyclerView.ViewHolder {
        final TextView titulo;
        final View barra;
        HeaderVH(@NonNull View v) {
            super(v);
            titulo = v.findViewById(R.id.eh_titulo);
            barra = v.findViewById(R.id.eh_barra);
        }
    }

    static final class EstVH extends RecyclerView.ViewHolder {
        final ImageView ic;
        final TextView nombre, sub;
        final View dot, barra;
        final ImageView sig;
        EstVH(@NonNull View v) {
            super(v);
            ic = v.findViewById(R.id.est_ic);
            nombre = v.findViewById(R.id.est_nombre);
            sub = v.findViewById(R.id.est_sub);
            dot = v.findViewById(R.id.est_correspondencia);
            barra = v.findViewById(R.id.est_barra);
            sig = v.findViewById(R.id.est_significado);
        }
    }
}
