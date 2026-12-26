package com.memegrados.GeoMB;

import android.content.Context;
import android.content.Intent;
import android.os.Bundle;
import android.view.Gravity;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.fragment.app.Fragment;

import com.google.android.material.button.MaterialButton;
import com.google.android.material.card.MaterialCardView;

import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.List;
import java.util.Locale;

/**
 * Pestaña "Mis reportes" de Servicio: los reportes de exceso de velocidad guardados en
 * Documentos/reportesGeoMB (ver {@link ReportesGeoMB}), cada uno con Enviar (correo a Atención a
 * Usuarios con el PDF adjunto), Ver y Borrar.
 */
public class ReportesGuardadosFragment extends Fragment {

    private LinearLayout lista;

    @Nullable
    @Override
    public View onCreateView(@NonNull LayoutInflater inflater, @Nullable ViewGroup container,
                             @Nullable Bundle savedInstanceState) {
        Context ctx = requireContext();
        float d = getResources().getDisplayMetrics().density;
        ScrollView sv = new ScrollView(ctx);
        LinearLayout col = new LinearLayout(ctx);
        col.setOrientation(LinearLayout.VERTICAL);
        int pad = Math.round(16 * d);
        col.setPadding(pad, pad, pad, pad);
        TextView titulo = new TextView(ctx);
        titulo.setText(R.string.reportes_guardados_titulo);
        titulo.setTextSize(20f);
        titulo.setTextColor(color(androidx.appcompat.R.attr.colorPrimary, sv));
        Tipografia.aplicar(titulo);
        col.addView(titulo);
        TextView sub = new TextView(ctx);
        sub.setText(R.string.reportes_guardados_sub);
        sub.setTextSize(13f);
        sub.setTextColor(color(com.google.android.material.R.attr.colorOnSurfaceVariant, sv));
        sub.setPadding(0, Math.round(4 * d), 0, Math.round(12 * d));
        col.addView(sub);
        lista = new LinearLayout(ctx);
        lista.setOrientation(LinearLayout.VERTICAL);
        col.addView(lista);
        sv.addView(col);
        return sv;
    }

    @Override
    public void onResume() {
        super.onResume();
        cargar();
    }

    private void cargar() {
        final Context app = requireContext().getApplicationContext();
        new Thread(() -> {
            List<ReportesGeoMB.Guardado> rs = ReportesGeoMB.listar(app);
            if (getActivity() != null) getActivity().runOnUiThread(() -> pintar(rs));
        }, "reportes-listar").start();
    }

    private void pintar(List<ReportesGeoMB.Guardado> rs) {
        if (!isAdded() || lista == null) return;
        lista.removeAllViews();
        Context ctx = requireContext();
        float d = getResources().getDisplayMetrics().density;
        if (rs.isEmpty()) {
            TextView v = new TextView(ctx);
            v.setText(R.string.reportes_guardados_vacio);
            v.setTextColor(color(com.google.android.material.R.attr.colorOnSurfaceVariant, lista));
            lista.addView(v);
            return;
        }
        SimpleDateFormat f = new SimpleDateFormat("dd/MM/yyyy HH:mm", Locale.getDefault());
        for (ReportesGeoMB.Guardado g : rs) {
            MaterialCardView card = new MaterialCardView(ctx);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT);
            lp.bottomMargin = Math.round(10 * d);
            card.setLayoutParams(lp);
            card.setRadius(14 * d);
            LinearLayout in = new LinearLayout(ctx);
            in.setOrientation(LinearLayout.VERTICAL);
            int p = Math.round(14 * d);
            in.setPadding(p, p, p, Math.round(6 * d));
            TextView t = new TextView(ctx);
            t.setText(getString(R.string.reporte_velocidad_item, f.format(new Date(g.fechaMs))));
            t.setTextSize(15f);
            t.setTextColor(color(com.google.android.material.R.attr.colorOnSurface, in));
            t.setTypeface(t.getTypeface(), android.graphics.Typeface.BOLD);
            in.addView(t);
            TextView n = new TextView(ctx);
            n.setText(g.nombre);
            n.setTextSize(12f);
            n.setTextColor(color(com.google.android.material.R.attr.colorOnSurfaceVariant, in));
            in.addView(n);
            LinearLayout botones = new LinearLayout(ctx);
            botones.setGravity(Gravity.END);
            botones.addView(boton(ctx, R.string.mis_reportes_enviar, v -> enviar(g)));
            botones.addView(boton(ctx, R.string.reporte_ver, v -> ver(g)));
            botones.addView(boton(ctx, R.string.reporte_borrar, v -> borrar(g)));
            in.addView(botones);
            card.addView(in);
            lista.addView(card);
        }
    }

    private MaterialButton boton(Context ctx, int texto, View.OnClickListener l) {
        MaterialButton b = new MaterialButton(ctx, null, androidx.appcompat.R.attr.borderlessButtonStyle);
        b.setText(texto);
        b.setOnClickListener(l);
        return b;
    }

    /** Correo a Atención a Usuarios con el PDF adjunto (el usuario revisa y envía, como los demás reportes). */
    private void enviar(ReportesGeoMB.Guardado g) {
        int linea = ReportesGeoMB.lineaDe(g.nombre);
        if (linea >= 100 && getActivity() != null) {   // Mexibús/Mexicable: primero el económico
            ReporteIrregularidad.pedirEconomico(requireActivity(), eco -> enviarCon(g, linea, eco));
            return;
        }
        enviarCon(g, linea, null);
    }

    private void enviarCon(ReportesGeoMB.Guardado g, int linea, String eco) {
        if (!isAdded()) return;
        String[][] dst = ReporteIrregularidad.destinos(linea);   // Metrobús, o SITRAMYTEM + operadora
        android.content.res.Resources es = Idiomas.espanol(requireContext());   // el correo va en español
        Intent i = new Intent(Intent.ACTION_SEND)
                .setType("message/rfc822")
                .putExtra(Intent.EXTRA_EMAIL, dst[0])
                .putExtra(Intent.EXTRA_CC, dst[1])
                .putExtra(Intent.EXTRA_SUBJECT, es.getString(R.string.reporte_velocidad_asunto,
                        new SimpleDateFormat("dd/MM/yyyy HH:mm", Locale.getDefault()).format(new Date(g.fechaMs))))
                .putExtra(Intent.EXTRA_TEXT, (linea >= 100 ? es.getString(R.string.reporte_velocidad_cuerpo_mxb)
                        : es.getString(R.string.reporte_velocidad_cuerpo))
                        + (linea >= 100 ? "\n\n" + es.getString(R.string.reporte_eco_linea, eco != null ? eco : "N/D") : ""))
                .putExtra(Intent.EXTRA_STREAM, g.uri)
                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
        try {
            startActivity(Intent.createChooser(i, getString(R.string.mis_reportes_enviar)));
        } catch (android.content.ActivityNotFoundException ignore) {}
    }

    private void ver(ReportesGeoMB.Guardado g) {
        Intent i = new Intent(Intent.ACTION_VIEW).setDataAndType(g.uri, "application/pdf")
                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
        try { startActivity(i); } catch (android.content.ActivityNotFoundException e) {
            android.widget.Toast.makeText(requireContext(), R.string.reporte_sin_visor, android.widget.Toast.LENGTH_SHORT).show();
        }
    }

    private void borrar(ReportesGeoMB.Guardado g) {
        new androidx.appcompat.app.AlertDialog.Builder(requireContext())
                .setMessage(R.string.reporte_borrar_confirmar)
                .setPositiveButton(R.string.reporte_borrar, (dd, w) -> {
                    ReportesGeoMB.borrar(requireContext(), g);
                    cargar();
                })
                .setNegativeButton(android.R.string.cancel, null)
                .show();
    }

    private static int color(int attr, View v) {
        return com.google.android.material.color.MaterialColors.getColor(v, attr, 0xFF9E9E9E);
    }
}
