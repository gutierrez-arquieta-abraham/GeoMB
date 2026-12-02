package com.memegrados.GeoMB;

import android.content.Context;
import android.os.Bundle;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.appcompat.app.AlertDialog;
import androidx.fragment.app.Fragment;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import java.util.ArrayList;
import java.util.List;

/**
 * Rutas de cada línea tal como vienen en horarios.json (no las del GTFS): primero la que va de
 * terminal a terminal y después las demás de más a menos estaciones. Los servicios rosas (ordinario y
 * exprés) solo aparecen si el perfil es de mujer. Al elegir una ruta de Metrobús se pregunta si se
 * quieren ver sus unidades o sus estaciones (Mexibús/Mexicable aún no tienen GTFS en vivo: estaciones).
 */
// ============================================================
// CLASE    : RutasFragment   (extends Fragment)
// PROYECTO : GeoMB
// ============================================================
public class RutasFragment extends Fragment {

    private static final String ARG_LINEA = "linea";

    private RecyclerView recycler;
    private TextView estado;
    private int linea = -1;   // >0: solo las rutas de esa línea

    public static RutasFragment nueva(int linea) {
        RutasFragment f = new RutasFragment();
        Bundle b = new Bundle();
        b.putInt(ARG_LINEA, linea);
        f.setArguments(b);
        return f;
    }

    @Nullable
    @Override
    public View onCreateView(@NonNull LayoutInflater inflater,
                             @Nullable ViewGroup container,
                             @Nullable Bundle savedInstanceState) {
        return inflater.inflate(R.layout.fragment_rutas, container, false);
    }

    @Override
    public void onViewCreated(@NonNull View view, @Nullable Bundle savedInstanceState) {
        super.onViewCreated(view, savedInstanceState);
        linea = getArguments() != null ? getArguments().getInt(ARG_LINEA, -1) : -1;
        TextView titulo = view.findViewById(R.id.txt_rutas_titulo);
        Linea sola = linea > 0 ? GtfsRepository.porNumero(requireContext(), linea) : null;
        if (sola != null) titulo.setText(linea < 100
                ? getString(R.string.linea_formato, linea) + " · " + getString(R.string.rutas_titulo)
                : sola.nombre + " · " + getString(R.string.rutas_titulo));
        Tipografia.aplicar(titulo);
        recycler = view.findViewById(R.id.recycler_rutas);
        estado = view.findViewById(R.id.txt_rutas_estado);
        recycler.setLayoutManager(new LinearLayoutManager(requireContext()));
        construir();
        // Trae el feed para contar unidades por ruta (Metrobús) y vuelve a armar la lista.
        RealtimeRepository.get().fetch(new RealtimeRepository.Callback() {
            @Override public void onData(List<UnidadReal> u) { if (isAdded()) construir(); }
            @Override public void onError(String m) { }
        });
    }

    private void construir() {
        Context ctx = requireContext();
        boolean mujer = Perfil.genero(ctx) == Perfil.MUJER;
        List<UnidadReal> vivas = new ArrayList<>();
        for (UnidadReal u : RealtimeRepository.get().getUltimo())
            if (RealtimeRepository.visibleParaUsuario(u)) vivas.add(u);   // sin las guardadas en patio

        List<RutasAdapter.Fila> filas = new ArrayList<>();
        for (Linea l : lineasAMostrar(ctx)) {
            if (linea > 0 && l.numero != linea) continue;
            List<RutasLinea.Item> servicios = RutasLinea.de(ctx, l.numero, mujer);
            if (servicios.isEmpty()) continue;
            boolean metrobus = l.numero < 100;
            filas.add(RutasAdapter.Fila.header(l.color, metrobus
                    ? getString(R.string.linea_formato, l.numero) + (l.nombre.isEmpty() ? "" : " · " + l.nombre)
                    : l.nombre));
            String etiqueta = metrobus ? String.valueOf(l.numero) : CitiDatos.etiqueta(l.numero);
            for (RutasLinea.Item it : servicios) {
                StringBuilder det = new StringBuilder();
                if (it.estaciones > 0) det.append(getString(R.string.rutas_estaciones, it.estaciones));
                String tipo = it.etiqueta();
                if (tipo != null) det.append(det.length() > 0 ? " · " : "").append(tipo);
                if (metrobus) {
                    int n = 0;
                    for (UnidadReal u : vivas)
                        if (u.linea != null && it.ruta.tocaLinea(u.linea)
                                && Horarios.unidadEsDeRuta(it.ruta, u.origen, u.destino)) n++;
                    det.append(det.length() > 0 ? " · " : "").append(getString(R.string.ruta_unidades_formato, n));
                }
                filas.add(RutasAdapter.Fila.ruta(RutasLinea.color(ctx, it, l.color), l.color, etiqueta,
                        it.ruta.origen + " → " + it.ruta.destino, det.toString(), it));
            }
        }

        if (filas.isEmpty()) {
            estado.setText(R.string.rutas_vacio);
            estado.setVisibility(View.VISIBLE);
        } else {
            estado.setVisibility(View.GONE);
            recycler.setAdapter(new RutasAdapter(filas, this::elegir));
        }
    }

    /** Metrobús: ¿unidades o estaciones? Mexibús/Mexicable: directo a estaciones (sin GTFS en vivo). */
    private void elegir(RutasLinea.Item it) {
        MainActivity a = (MainActivity) requireActivity();
        String titulo = it.ruta.origen + " → " + it.ruta.destino
                + (it.etiqueta() != null ? " (" + it.etiqueta() + ")" : "");
        if (it.lineaBase >= 100) {
            a.mostrarEstacionesServicio(it.lineaBase, it.clave(), titulo);
            return;
        }
        new AlertDialog.Builder(requireContext())
                .setTitle(titulo)
                .setMessage(R.string.rutas_que_ver)
                .setPositiveButton(R.string.rutas_ver_unidades,
                        (d, w) -> a.mostrarUnidadesServicio(it.lineaBase, it.clave(), titulo))
                .setNegativeButton(R.string.rutas_ver_estaciones,
                        (d, w) -> a.mostrarEstacionesServicio(it.lineaBase, it.clave(), titulo))
                .show();
    }

    /** Las mismas líneas que el módulo Líneas: Metrobús siempre; Mexibús y Mexicable según ajustes. */
    private static List<Linea> lineasAMostrar(Context ctx) {
        List<Linea> res = new ArrayList<>(GtfsRepository.getLineas(ctx));
        boolean mxb = Modos.mostrarMexibus(ctx), mxc = Modos.mostrarMexicable(ctx);
        for (Linea l : GtfsRepository.getMexibus(ctx)) {
            boolean mexibus = (l.numero >= 101 && l.numero <= 104) || (l.numero >= 111 && l.numero <= 113);
            boolean cable = l.numero >= 201 && l.numero <= 202;
            if ((mexibus && mxb) || (cable && mxc)) res.add(l);
        }
        return res;
    }
}
