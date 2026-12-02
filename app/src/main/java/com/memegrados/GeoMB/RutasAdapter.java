package com.memegrados.GeoMB;

import android.content.res.ColorStateList;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.recyclerview.widget.RecyclerView;

import java.util.List;

/** Lista de rutas por línea: encabezado de línea + filas de servicio (recorrido, estaciones). */
// ============================================================
// CLASE    : RutasAdapter   (extends RecyclerView.Adapter)
// PROYECTO : GeoMB
// ============================================================
//
// DESCRIPCIÓN:
//
// ADAPTADOR de "Rutas": arma la lista con encabezado de línea + filas de
// servicio (horarios.json: recorrido origen→destino, estaciones) para RutasFragment.
// (Un Adapter es el puente entre los datos y las filas del RecyclerView.)
// ============================================================
public class RutasAdapter extends RecyclerView.Adapter<RecyclerView.ViewHolder> {

    private static final int TIPO_HEADER = 0;
    private static final int TIPO_RUTA = 1;

    /** Clic en una ruta. */
    public interface OnRuta {
        void abrir(RutasLinea.Item servicio);
    }

    /** Fila: encabezado de línea o un servicio. */
    public static class Fila {
        final boolean header;
        final int color;          // header: color de la línea; servicio: color del servicio
        final int colorLinea;     // color de la línea (respaldo del ícono)
        final String titulo;      // header: "Línea N · nombre"; servicio: "Origen → Destino"
        final String etiqueta;    // círculo: "1", "L3"…
        final String detalle;     // "24 estaciones · Exprés · 5 en servicio"
        final RutasLinea.Item servicio;

        private Fila(boolean header, int color, int colorLinea, String titulo, String etiqueta, String detalle,
                     RutasLinea.Item servicio) {
            this.header = header;
            this.color = color;
            this.colorLinea = colorLinea;
            this.titulo = titulo;
            this.etiqueta = etiqueta;
            this.detalle = detalle;
            this.servicio = servicio;
        }

        public static Fila header(int color, String titulo) {
            return new Fila(true, color, color, titulo, null, null, null);
        }

        public static Fila ruta(int color, int colorLinea, String etiqueta, String recorrido, String detalle,
                                RutasLinea.Item servicio) {
            return new Fila(false, color, colorLinea, recorrido, etiqueta, detalle, servicio);
        }
    }

    private final List<Fila> filas;
    private final android.util.SparseArray<android.graphics.Bitmap> logos = new android.util.SparseArray<>();
    private final OnRuta onRuta;

    public RutasAdapter(List<Fila> filas) {
        this(filas, null);
    }

    public RutasAdapter(List<Fila> filas, OnRuta onRuta) {
        this.filas = filas;
        this.onRuta = onRuta;
    }

    @Override
    public int getItemViewType(int position) {
        return filas.get(position).header ? TIPO_HEADER : TIPO_RUTA;
    }

    @NonNull
    @Override
    public RecyclerView.ViewHolder onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
        LayoutInflater inf = LayoutInflater.from(parent.getContext());
        if (viewType == TIPO_HEADER) {
            return new HeaderVH(inf.inflate(R.layout.item_ruta_header, parent, false));
        }
        return new RutaVH(inf.inflate(R.layout.item_ruta, parent, false));
    }

    @Override
    public void onBindViewHolder(@NonNull RecyclerView.ViewHolder holder, int position) {
        Fila f = filas.get(position);
        if (holder instanceof HeaderVH) {
            HeaderVH h = (HeaderVH) holder;
            h.txt.setText(f.titulo);
            h.barra.setBackgroundColor(f.color);
            Tipografia.aplicar(h.txt);
        } else {
            RutaVH r = (RutaVH) holder;
            // Ícono propio de la línea (Metrobús linea_N, Mexibús/Mexicable su logo), en caché por línea.
            int ln = f.servicio != null ? f.servicio.lineaBase : 0;
            android.graphics.Bitmap logo = logos.get(ln);
            if (logo == null) {
                logo = Tipografia.bitmapLineaLogo(r.itemView.getContext(), ln, f.colorLinea);
                logos.put(ln, logo);
            }
            r.icono.setImageBitmap(logo);
            r.icono.setContentDescription(f.etiqueta);
            r.accent.setBackgroundColor(f.color);   // barra de acento del color de la línea
            r.recorrido.setText(f.titulo);
            r.unidades.setText(f.detalle);
            // Pill de conteo: relleno tenue del color de la línea, texto en el color de la línea.
            r.unidades.setBackgroundTintList(ColorStateList.valueOf((f.color & 0x00FFFFFF) | 0x22000000));
            r.unidades.setTextColor(f.color);
            Tipografia.aplicar(r.recorrido, r.unidades);
            r.itemView.setOnClickListener(v -> {
                if (onRuta != null && f.servicio != null) onRuta.abrir(f.servicio);
            });
        }
    }

    @Override
    public int getItemCount() {
        return filas.size();
    }

    static class HeaderVH extends RecyclerView.ViewHolder {
        final TextView txt;
        final View barra;
        HeaderVH(@NonNull View v) {
            super(v);
            txt = v.findViewById(R.id.txt_header_linea);
            barra = v.findViewById(R.id.barra_linea);
        }
    }

    static class RutaVH extends RecyclerView.ViewHolder {
        final android.widget.ImageView icono;
        final TextView recorrido, unidades;
        final View accent;
        RutaVH(@NonNull View v) {
            super(v);
            icono = v.findViewById(R.id.img_linea);
            recorrido = v.findViewById(R.id.txt_recorrido);
            unidades = v.findViewById(R.id.txt_ruta_unidades);
            accent = v.findViewById(R.id.ruta_accent);
        }
    }
}
