package com.memegrados.GeoMB;

import android.os.Bundle;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.fragment.app.Fragment;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import com.google.android.gms.maps.model.LatLng;

import java.util.ArrayList;
import java.util.List;

/**
 * Estaciones de una línea (pestaña Líneas). L4 se muestra por rutas (orden real);
 * L2/L6/L7 se muestran por dirección (encabezado "Dirección &lt;terminal&gt;").
 */
// ============================================================
// CLASE    : EstacionesLineaFragment   (extends Fragment)
// PROYECTO : GeoMB
// ============================================================
//
// DESCRIPCIÓN:
//
// Muestra las ESTACIONES de una línea (pestaña Líneas). L4 se ordena por
// rutas (orden real); L2/L6/L7 se muestran por dirección (encabezado
// "Dirección <terminal>") por ser couplets (ida/vuelta en calles distintas).
// ============================================================
public class EstacionesLineaFragment extends Fragment {

    private static final String ARG_LINEA = "linea";
    private static final String ARG_SERVICIO = "servicio";
    private static final String ARG_TITULO = "titulo";

    /** Solo las estaciones de un servicio (RutasLinea.Item#clave), en orden origen → destino. */
    public static EstacionesLineaFragment nuevaServicio(int linea, String clave, String titulo) {
        EstacionesLineaFragment f = nueva(linea);
        f.requireArguments().putString(ARG_SERVICIO, clave);
        f.requireArguments().putString(ARG_TITULO, titulo);
        return f;
    }

    public static EstacionesLineaFragment nueva(int linea) {
        EstacionesLineaFragment f = new EstacionesLineaFragment();
        Bundle b = new Bundle();
        b.putInt(ARG_LINEA, linea);
        f.setArguments(b);
        return f;
    }

    @Nullable
    @Override
    public View onCreateView(@NonNull LayoutInflater inflater, @Nullable ViewGroup c, @Nullable Bundle s) {
        return inflater.inflate(R.layout.fragment_estaciones, c, false);
    }

    @Override
    public void onViewCreated(@NonNull View view, @Nullable Bundle savedInstanceState) {
        super.onViewCreated(view, savedInstanceState);
        int num = getArguments() != null ? getArguments().getInt(ARG_LINEA, 1) : 1;
        Linea l = GtfsRepository.porNumero(requireContext(), num);

        TextView titulo = view.findViewById(R.id.txt_titulo);
        RecyclerView rv = view.findViewById(R.id.recycler_estaciones);
        rv.setLayoutManager(new LinearLayoutManager(requireContext()));
        EstacionesAdapter adapter = new EstacionesAdapter();
        adapter.setOnEstacionClick(this::ubicarEnMapa);
        rv.setAdapter(adapter);

        if (l == null) return;
        // Metrobús: "Línea N · nombre-de-la-ruta". Mexibús/Mexicable: su nombre ya es autodescriptivo
        // ("Mexibús L1", "Mexicable L2"), así que no se antepone "Línea 101"/"Línea 201".
        titulo.setText(num < 100 ? getString(R.string.linea_formato, l.numero) + " · " + l.nombre : l.nombre);
        Tipografia.aplicarEstacion(titulo, l.numero);   // sigue el modo de iconografía, igual que cada fila

        List<EstacionesAdapter.Item> items = new ArrayList<>();
        String clave = getArguments() != null ? getArguments().getString(ARG_SERVICIO) : null;
        if (clave != null) {
            String t = requireArguments().getString(ARG_TITULO);
            if (t != null) titulo.setText(t);
            RutasLinea.Item it = RutasLinea.buscar(requireContext(), num, clave);
            if (it != null)
                for (RutasLinea.Parada p : RutasLinea.paradas(requireContext(), num, it.ruta, it.tipo))
                    items.add(itemEstacion(sinPrefijo(p.nombre), p.icono, colorDe(p.linea), p.linea, p.posicion, false));
            adapter.set(items);
            return;
        }
        if (num == 4) construirPorRutas(items, "L4", 0);
        else if (num == 7) construirPorRutas(items, "L7", 7);   // incluye H72 y demás que tocan L7
        else if (num == 2 || num == 6) construirDireccional(items, l);
        else construirPlano(items, l);
        adapter.set(items);
    }

    /** Toca una estación del listado: cambia a la pestaña Mapa, centra ahí y la destella. */
    private void ubicarEnMapa(EstacionesAdapter.Item it) {
        RealtimeRepository.estacionSeleccionadaPos = it.posicion;
        RealtimeRepository.estacionSeleccionadaLinea = it.linea;
        ((MainActivity) requireActivity()).navegarA(R.id.nav_mapa);
    }

    /** Arma el item de una fila de estación, con el ícono diagonal de transbordo si corresponde
     *  (ver {@link Iconos#ESTACIONES_TRANSBORDO_H72_L2}); si no, el ícono normal de siempre.
     *  {@code contextoH72}: true cuando la fila se arma DENTRO de la sección propia de H72 (la
     *  pestaña L7, ver {@link #construirPorRutas}) -- ahí la diagonal va INVERTIDA (línea 2
     *  arriba-izq / línea 7 abajo-der, igual que los 3 puntos propios de H72 en el mapa) respecto
     *  de cómo se ve en la pestaña L2 directa (línea 7 arriba-izq / línea 2 abajo-der, la troncal). */
    private EstacionesAdapter.Item itemEstacion(String nombre, String icono, int color, int linea, LatLng pos,
                                                 boolean contextoH72) {
        if (linea == 2 && Iconos.ESTACIONES_TRANSBORDO_H72_L2.contains(Planificador.norm(nombre))) {
            int arriba = contextoH72 ? colorDe(2) : colorDe(7);
            int abajo = contextoH72 ? colorDe(7) : colorDe(2);
            return EstacionesAdapter.Item.estacionTransbordo(nombre, "", icono, arriba, abajo, linea, pos);
        }
        return EstacionesAdapter.Item.estacion(nombre, "", icono, color, linea, pos);
    }

    /** Línea normal (L1/L3/L5, y Mexibús/Mexicable): lista simple de estaciones. */
    private void construirPlano(List<EstacionesAdapter.Item> items, Linea l) {
        // Una sola entrada por estación: en los datos algunas traen sus 2 andenes (p. ej. Indios
        // Verdes, Deportivo 18 de Marzo) y no deben aparecer duplicadas en el listado.
        java.util.Set<String> vistas = new java.util.HashSet<>();
        for (Estacion e : l.estaciones) {
            if (!vistas.add(Planificador.norm(e.nombre))) continue;
            // Mexibús/Mexicable: nombreMostrar() quita el prefijo "MXB "/"MXC " (no se muestra al
            // usuario, ver CLAUDE.md) y agrega el número de línea si el nombre es ambiguo. Para
            // Metrobús es un no-op (sin prefijo que quitar).
            String nombre = Planificador.nombreMostrar(requireContext(), e.nombre, l.numero);
            items.add(itemEstacion(nombre, e.icono, l.color, l.numero, e.posicion, false));
        }
    }

    /** L2/L6/L7: dos secciones por dirección, con encabezado "Dirección &lt;terminal&gt;". */
    private void construirDireccional(List<EstacionesAdapter.Item> items, Linea l) {
        List<Estacion> est = l.estaciones;
        if (est.size() < 2) { construirPlano(items, l); return; }
        // Terminales reales (p. ej. L2 = Tacubaya/Tepalcates, no "Parque Lira").
        String[] term = Planificador.terminales(l.numero);
        String termIni = term != null ? term[0] : est.get(0).nombre;             // terminal al inicio (vuelta)
        String termFin = term != null ? term[1] : est.get(est.size() - 1).nombre; // terminal al final (ida)

        // Cada sentido oculta las estaciones que solo se sirven en el sentido contrario (couplet).
        java.util.Set<String> exFin = Planificador.excluidasSentido(l.numero, true);   // hacia final
        java.util.Set<String> exIni = Planificador.excluidasSentido(l.numero, false);  // hacia inicio

        items.add(EstacionesAdapter.Item.header(getString(R.string.direccion_fmt, termFin), l.color));
        for (int k = 0; k < est.size(); k++)
            if (!exFin.contains(Planificador.norm(est.get(k).nombre)))
                items.add(itemEstacion(est.get(k).nombre, est.get(k).icono, l.color, l.numero, est.get(k).posicion, false));

        items.add(EstacionesAdapter.Item.header(getString(R.string.direccion_fmt, termIni), l.color));
        for (int k = est.size() - 1; k >= 0; k--)
            if (!exIni.contains(Planificador.norm(est.get(k).nombre)))
                items.add(itemEstacion(est.get(k).nombre, est.get(k).icono, l.color, l.numero, est.get(k).posicion, false));
    }

    /**
     * L4/L7: por rutas (RutasMixtas), en el orden real de cada servicio. Incluye las
     * secuencias con ese prefijo y, si {@code lineaTocada} &gt; 0, también las que pasan
     * por esa línea (p. ej. H72 en L7).
     */
    private void construirPorRutas(List<EstacionesAdapter.Item> items, String prefijo, int lineaTocada) {
        for (RutasMixtas.SeqMixta sm : RutasMixtas.SECUENCIAS) {
            boolean incluir = sm.nombre.startsWith(prefijo) || (lineaTocada > 0 && toca(sm, lineaTocada));
            if (!incluir || sm.estaciones.length == 0) continue;
            // Sin nombre visible (A31, C2, C3…): NO se muestra la clave, sino las líneas que conecta
            // en formato "L# ↔ L#" (flecha bidireccional).
            String visible = sm.nombreVisible != null ? sm.nombreVisible : lineasLabel(sm);
            String cabecera = visible + " · " + sinPrefijo(sm.estaciones[0]) + " → "
                    + sinPrefijo(sm.estaciones[sm.estaciones.length - 1]);
            int color = colorDe(sm.lineas.length > 0 ? sm.lineas[0] : 4);
            items.add(EstacionesAdapter.Item.header(cabecera, color));
            for (int k = 0; k < sm.estaciones.length; k++) {
                // Parada con posición/ícono PROPIOS (ver RutasMixtas.Seq#punto, p. ej. "Alameda
                // Tacubaya" de H72): no está en ningún catálogo real, así que buscar() nunca la
                // encontraría -- usa directo lo que ya trae sm en vez de dejarla sin ícono/posición.
                String icono; LatLng pos;
                if (sm.posiciones[k] != null) {
                    icono = sm.iconos[k]; pos = sm.posiciones[k];
                } else {
                    Estacion e = buscar(sm.lineas[k], sm.estaciones[k]);
                    icono = e != null ? e.icono : ""; pos = e != null ? e.posicion : null;
                }
                items.add(itemEstacion(sinPrefijo(sm.estaciones[k]), icono, colorDe(sm.lineas[k]),
                        sm.lineas[k], pos, lineaTocada == 7));
            }
        }
    }

    /**
     * Etiqueta de un recorrido mixto por las líneas que conecta, sin su clave: "L1 ↔ L3".
     * Toma las líneas distintas en el orden en que aparecen (consecutivas iguales se colapsan).
     */
    private static String lineasLabel(RutasMixtas.SeqMixta sm) {
        StringBuilder b = new StringBuilder();
        int prev = -1;
        for (int ln : sm.lineas) {
            if (ln != prev) {
                if (b.length() > 0) b.append(" ↔ ");
                b.append("L").append(ln);
                prev = ln;
            }
        }
        return b.length() > 0 ? b.toString() : sm.nombre;
    }

    /** Quita el prefijo interno "MXB "/"MXC " (no se muestra al usuario); deja el resto igual. */
    static String sinPrefijo(String n) {
        return n != null && (n.startsWith("MXB ") || n.startsWith("MXC ")) ? n.substring(4) : n;
    }

    /** ¿La secuencia pasa por la línea indicada? */
    private static boolean toca(RutasMixtas.SeqMixta sm, int lineaNum) {
        for (int x : sm.lineas) if (x == lineaNum) return true;
        return false;
    }

    private int colorDe(int lineaNum) {
        Linea l = GtfsRepository.porNumero(requireContext(), lineaNum);
        return l != null ? l.color : 0xFFFF9A03;
    }

    /** Busca la estación (por nombre) dentro de una línea, para tomar su pictograma.
     *  1º match EXACTO (normalizado): evita que "Misterios" tome el ícono de "De Los Misterios"
     *  —o viceversa— por contención de nombres. Solo si no hay exacto se recurre a la contención. */
    private Estacion buscar(int lineaNum, String nombre) {
        Linea l = GtfsRepository.porNumero(requireContext(), lineaNum);
        if (l == null) return null;
        String q = Planificador.norm(nombre);
        for (Estacion e : l.estaciones)
            if (Planificador.norm(e.nombre).equals(q)) return e;   // exacto primero
        for (Estacion e : l.estaciones) {                          // respaldo: contención
            String nn = Planificador.norm(e.nombre);
            if (nn.contains(q) || q.contains(nn)) return e;
        }
        return null;
    }
}
