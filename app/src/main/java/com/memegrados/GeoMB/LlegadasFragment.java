package com.memegrados.GeoMB;

import android.Manifest;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.AdapterView;
import android.widget.ArrayAdapter;
import android.widget.Spinner;
import android.widget.TextView;

import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.core.content.ContextCompat;
import androidx.fragment.app.Fragment;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import com.google.android.material.button.MaterialButton;

import java.util.ArrayList;
import java.util.Calendar;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/**
 * Aviso de llegada por dirección: eliges línea, estación y sentido (destino),
 * ves las próximas llegadas estimadas en vivo y puedes activar una notificación
 * que te avisa cuando una unidad se acerque a esa parada.
 */
// ============================================================
// CLASE    : LlegadasFragment   (extends Fragment)
// PROYECTO : GeoMB
// ============================================================
//
// DESCRIPCIÓN:
//
// Aviso de LLEGADA por dirección: eliges línea, estación y sentido (destino),
// ves las próximas llegadas estimadas en vivo (Llegadas) y puedes activar una
// notificación que te avisa cuando una unidad se acerque a esa parada
// (LlegadaService).
// ============================================================
public class LlegadasFragment extends Fragment {

    // Al venir de una notificación (ver DestinoNotif): qué mostrar al abrir.
    static final String ARG_LINEA_AFECT = "linea_afect", ARG_OTRAS = "otras_afect",
            ARG_LINEA = "linea", ARG_ESTACION = "estacion";

    static LlegadasFragment nueva(Bundle args) {
        LlegadasFragment f = new LlegadasFragment();
        f.setArguments(args);
        return f;
    }

    /** Estación a elegir en cuanto se llene el spinner de la línea (aviso de llegada). */
    private String estacionPendiente;

    private Spinner spLinea, spEstacion, spSentido;
    private MaterialButton btnAvisar;
    private TextView vacio;
    private LlegadasAdapter adapter;

    private TextView afectTitulo;
    private RecyclerView rvAfect;
    private final AfectacionesAdapter afectAdapter = new AfectacionesAdapter();
    private long afectVer = -1;

    // Tabla de estado del servicio (Metrobús + Mexibús), alimentada por las afectaciones de AWS.
    private android.widget.LinearLayout llEstadoMetrobus, llEstadoMexibus, llInfoAdicional;
    private TextView txtInfoAdicionalTitulo;
    private View txtMexibusTitulo;
    private static final int VERDE_OK = 0xFF2E7D32;   // "Servicio regular"
    private static final int AMBAR_HORARIO = 0xFFFF8F00;   // "Fuera de horario" (sin afectación real)
    private static final int AZUL_INFO = 0xFF1565C0;       // solo avisos informativos (horario extendido, etc.)

    private final List<Estacion> estaciones = new ArrayList<>();
    private final List<String> sentidos = new ArrayList<>();
    private final List<Ruta> rutasLinea = new ArrayList<>();
    private int lineaSel = 0;   // 0 = sin línea (spinner en "Seleccionar")

    private final Handler handler = new Handler(Looper.getMainLooper());

    private final ActivityResultLauncher<String> permisoNotif =
            registerForActivityResult(new ActivityResultContracts.RequestPermission(), ok -> arrancarAviso());

    private final Runnable poll = new Runnable() {
        @Override public void run() {
            if (!isAdded()) return;   // requireContext() de abajo lanzaba si la pantalla ya se cerró
            try {
                RealtimeRepository.get().fetch(new RealtimeRepository.Callback() {
                    @Override public void onData(List<UnidadReal> u) { if (isAdded()) refrescar(); }
                    @Override public void onError(String m) { }
                });
                AfectacionesMexibus.refrescar(requireContext(), () -> { if (isAdded()) refrescarAfectaciones(); });   // estado Mexibús del backend
                refrescarAfectaciones();
            } finally {
                handler.postDelayed(this, Red.intervalo(getContext(), Config.LLEGADA_POLL_MS));
            }
        }
    };

    @Nullable
    @Override
    public View onCreateView(@NonNull LayoutInflater inflater,
                             @Nullable ViewGroup container,
                             @Nullable Bundle savedInstanceState) {
        return inflater.inflate(R.layout.fragment_llegadas, container, false);
    }

    @Override
    public void onViewCreated(@NonNull View view, @Nullable Bundle savedInstanceState) {
        super.onViewCreated(view, savedInstanceState);
        Tipografia.aplicar((TextView) view.findViewById(R.id.txt_llegadas_titulo));
        spLinea = view.findViewById(R.id.spinner_linea);
        spEstacion = view.findViewById(R.id.spinner_estacion);
        spSentido = view.findViewById(R.id.spinner_sentido);
        btnAvisar = view.findViewById(R.id.btn_avisar);
        vacio = view.findViewById(R.id.txt_llegadas_vacio);

        RecyclerView rv = view.findViewById(R.id.recycler_llegadas);
        rv.setLayoutManager(new LinearLayoutManager(requireContext()));
        adapter = new LlegadasAdapter();
        rv.setAdapter(adapter);

        // Tabla de estado del servicio (arriba) + panel de elevadores/otras afectaciones (abajo)
        llEstadoMetrobus = view.findViewById(R.id.ll_estado_metrobus);
        llEstadoMexibus = view.findViewById(R.id.ll_estado_mexibus);
        llInfoAdicional = view.findViewById(R.id.ll_info_adicional);
        txtInfoAdicionalTitulo = view.findViewById(R.id.txt_info_adicional_titulo);
        txtMexibusTitulo = view.findViewById(R.id.txt_estado_mexibus_titulo);
        afectTitulo = view.findViewById(R.id.txt_afect_titulo);
        rvAfect = view.findViewById(R.id.recycler_afectaciones);
        rvAfect.setLayoutManager(new LinearLayoutManager(requireContext(),
                RecyclerView.HORIZONTAL, false));
        rvAfect.setAdapter(afectAdapter);
        Bundle args = savedInstanceState == null ? getArguments() : null;
        int lineaAfect = args != null ? args.getInt(ARG_LINEA_AFECT, 0) : 0;
        if (lineaAfect > 0) lineasAbiertas.add(lineaAfect);   // su tarjeta de afectación ya desplegada
        refrescarAfectaciones();

        // Spinner de líneas 1..7
        List<String> lineas = new ArrayList<>();
        for (int i = 1; i <= 7; i++) lineas.add(getString(R.string.linea_formato, i));
        spLinea.setAdapter(simpleSel(lineas));
        spLinea.setOnItemSelectedListener(new Sel() {
            @Override public void onItemSelected(AdapterView<?> p, View v, int pos, long id) {
                lineaSel = pos;   // 0 = "Seleccionar"
                if (pos == 0) limpiarSeleccion();
                else poblarLinea(lineaSel);
                refrescar();
            }
        });

        spEstacion.setOnItemSelectedListener(new Sel() {
            @Override public void onItemSelected(AdapterView<?> p, View v, int pos, long id) {
                filtrarSentidos(estacionSel());
                refrescar(); actualizarBoton();
            }
        });
        spSentido.setOnItemSelectedListener(new Sel() {
            @Override public void onItemSelected(AdapterView<?> p, View v, int pos, long id) {
                refrescar();
            }
        });

        btnAvisar.setOnClickListener(v -> {
            Estacion e = estacionSel();
            if (e != null && e.nombre.equals(LlegadaService.paradaSeguida)) {
                detenerAviso();
            } else {
                intentarAvisar();
            }
        });

        // arranca en "Seleccionar": estación y sentido vacíos hasta elegir línea
        spEstacion.setAdapter(simpleSel(new ArrayList<>()));
        spSentido.setAdapter(simpleSel(new ArrayList<>()));
        handler.removeCallbacks(poll);
        handler.post(poll);
        if (args != null) aplicarDestino(view, args, lineaAfect);
    }

    /** Notificación tocada: elige la estación del aviso de llegada, o lleva la vista a la
     *  afectación (fila de la línea en la tabla de estado, o el panel de elevadores/otras). */
    private void aplicarDestino(View raiz, Bundle args, int lineaAfect) {
        int linea = args.getInt(ARG_LINEA, 0);
        String est = args.getString(ARG_ESTACION);
        // Esta lista solo trae Metrobús (1..7); de otra línea queda en "Seleccionar".
        if (linea >= 1 && linea <= 7 && est != null) {
            estacionPendiente = est;
            spLinea.setSelection(linea);   // posición = línea (la 0 es "Seleccionar"); su listener llena las estaciones
            return;
        }
        final View objetivo;
        if (args.getBoolean(ARG_OTRAS, false)) objetivo = afectTitulo;
        else if (lineaAfect > 0) objetivo = lineaAfect >= 100 ? txtMexibusTitulo : llEstadoMetrobus;
        else objetivo = null;
        if (objetivo == null || !(raiz instanceof androidx.core.widget.NestedScrollView)) return;
        raiz.post(() -> {
            if (!isAdded() || objetivo.getVisibility() != View.VISIBLE) return;
            int y = 0;
            for (View v = objetivo; v != null && v != raiz; v = (View) v.getParent()) {
                y += v.getTop();
                if (!(v.getParent() instanceof View)) break;
            }
            ((androidx.core.widget.NestedScrollView) raiz).smoothScrollTo(0, y);
        });
    }

    private void limpiarSeleccion() {
        rutasLinea.clear();
        estaciones.clear();
        spEstacion.setAdapter(simpleSel(new ArrayList<>()));
        sentidos.clear();
        spSentido.setAdapter(simpleSel(new ArrayList<>()));
        actualizarBoton();
    }

    private void poblarLinea(int linea) {
        Linea l = GtfsRepository.porNumero(requireContext(), linea);
        rutasLinea.clear();
        rutasLinea.addAll(RutasRepository.deLinea(linea));

        estaciones.clear();
        List<String> nombres = new ArrayList<>();
        if (l != null) {
            for (Estacion e : l.estaciones) { estaciones.add(e); nombres.add(e.nombre); }
        }
        spEstacion.setAdapter(simpleSel(nombres));

        filtrarSentidos(null);   // hasta elegir estación, sentido en "Seleccionar"
        if (estacionPendiente != null) {
            int idx = nombres.indexOf(estacionPendiente);
            estacionPendiente = null;
            if (idx >= 0) spEstacion.setSelection(idx + 1);   // +1: la 0 es "Seleccionar"
        }
        actualizarBoton();
    }

    /**
     * Sentidos = destinos alcanzables DESDE la estación {@code e}: solo las rutas
     * cuyo tramo servido (entre su origen y su destino) incluye a la estación.
     * Así, p. ej., en Potrero no aparece un destino como "Buenavista" que solo
     * dan las unidades del tramo sur. Si un origen/destino no se puede ubicar en
     * el trazado, ese destino se incluye (mejor de más que ocultar uno válido).
     */
    private void filtrarSentidos(Estacion e) {
        if (e == null) {   // sin estación elegida: sentido en "Seleccionar"
            sentidos.clear();
            spSentido.setAdapter(simpleSel(new ArrayList<>()));
            return;
        }
        Linea l = GtfsRepository.porNumero(requireContext(), lineaSel);
        Set<String> dst = new LinkedHashSet<>();
        final double TOL = 200; // metros de tolerancia
        if (l != null && e != null) {
            double dE = l.distanciaEn(e.posicion);
            for (Ruta r : rutasLinea) {
                if (r.destino == null || r.destino.isEmpty()) continue;
                Double dO = distanciaDe(l, r.origen);
                Double dD = distanciaDe(l, r.destino);
                if (dO == null || dD == null) { dst.add(r.destino); continue; }
                double lo = Math.min(dO, dD) - TOL, hi = Math.max(dO, dD) + TOL;
                if (dE >= lo && dE <= hi && Math.abs(dE - dD) > TOL) dst.add(r.destino);
            }
        }
        if (dst.isEmpty() && l != null && !l.estaciones.isEmpty()) {
            dst.add(l.estaciones.get(0).nombre);
            dst.add(l.estaciones.get(l.ultimaReal()).nombre);
        }
        sentidos.clear();
        sentidos.addAll(dst);
        spSentido.setAdapter(simpleSel(sentidos));
    }

    /** Distancia (m) de una estación (por nombre) a lo largo del trazado, o null. */
    private Double distanciaDe(Linea l, String nombre) {
        if (nombre == null || nombre.isEmpty()) return null;
        for (Estacion e : l.estaciones) {
            if (e.nombre != null && e.nombre.equalsIgnoreCase(nombre)) {
                return l.distanciaEn(e.posicion);
            }
        }
        return null;
    }

    private void refrescar() {
        if (!isAdded()) return;
        Estacion e = estacionSel();
        String sentido = sentidoSel();
        if (e == null) { mostrarVacio(getString(R.string.llegadas_elige)); return; }

        List<Llegadas.Prox> prox = Llegadas.proximas(requireContext(), lineaSel,
                e.posicion, sentido, RealtimeRepository.get().getUltimo(), false);
        adapter.set(prox);
        if (prox.isEmpty()) mostrarVacio(getString(R.string.llegadas_sin));
        else vacio.setVisibility(View.GONE);
    }

    private void mostrarVacio(String texto) {
        vacio.setText(texto);
        vacio.setVisibility(View.VISIBLE);
        adapter.set(new ArrayList<>());
    }

    /**
     * Refresca AMBAS secciones cuando cambian las afectaciones de AWS:
     * la tabla de estado por línea (arriba) y el panel de elevadores/otras (abajo).
     */
    private void refrescarAfectaciones() {
        if (!isAdded() || rvAfect == null) return;
        if (Manifestaciones.actualizado() == afectVer) return;   // sin cambios
        afectVer = Manifestaciones.actualizado();

        refrescarEstado();   // tabla de estado del servicio

        // Panel inferior: SOLO elevadores y mantenimiento/otras (el estado por línea va en la tabla).
        boolean elevadores = Perfil.muestraElevadores(requireContext());
        List<Manifestaciones.Afectacion> vis = new ArrayList<>();
        for (Manifestaciones.Afectacion a : Manifestaciones.lista()) {
            if (a.categoria == Manifestaciones.C_ESTADO) continue;   // estado → tabla de arriba
            if (a.elevador && !elevadores) continue;
            vis.add(a);
        }
        afectAdapter.set(vis);
        int v = vis.isEmpty() ? View.GONE : View.VISIBLE;
        afectTitulo.setVisibility(v);
        rvAfect.setVisibility(v);
    }

    /** Construye la tabla de estado: una fila por línea (Metrobús 1..7 y Mexibús ordinarias) con su situación. */
    private void refrescarEstado() {
        if (!isAdded() || llEstadoMetrobus == null) return;
        cancelarAnimEstado();   // corta ciclados de la construcción anterior
        // Agrupa las afectaciones de ESTADO por línea, conservando los 3 aspectos (tipo, info, estaciones).
        java.util.Map<Integer, EstadoLinea> estado = new java.util.HashMap<>();
        for (Manifestaciones.Afectacion a : Manifestaciones.lista()) {
            if (a.categoria != Manifestaciones.C_ESTADO || a.lineaNum <= 0) continue;
            EstadoLinea el = estado.get(a.lineaNum);
            if (el == null) { el = new EstadoLinea(); estado.put(a.lineaNum, el); }
            el.afectaciones.add(a);
            el.tipo = juntar(el.tipo, a.estado);
            el.info = juntar(el.info, a.info);
            el.estaciones = juntar(el.estaciones, a.lugar);
        }
        // Metrobús L1..L7
        llEstadoMetrobus.removeAllViews();
        for (int i = 1; i <= 7; i++) {
            Linea l = GtfsRepository.porNumero(requireContext(), i);
            int color = l != null ? l.color : 0xFFC8103E;
            String nombre = l != null ? l.nombre : getString(R.string.linea_formato, i);
            llEstadoMetrobus.addView(filaEstado(String.valueOf(i), color, nombre, estado.get(i), i));
        }
        // Mexibús: troncales (101..104), ramales (111..113) y Mexicable (201..202); no exprés (12x).
        // Cada fila muestra el par de terminales OFICIALES (dirección). Respeta cada ajuste por su cuenta.
        llEstadoMexibus.removeAllViews();
        int mostradas = 0;
        boolean mxb = Modos.mostrarMexibus(requireContext());
        boolean mxc = Modos.mostrarMexicable(requireContext());
        for (Linea l : GtfsRepository.getMexibus(requireContext())) {
            boolean troncal = l.numero >= 101 && l.numero <= 104;
            boolean ramal = l.numero >= 111 && l.numero <= 113;
            boolean cable = l.numero >= 201 && l.numero <= 202;
            if (!troncal && !ramal && !cable) continue;
            if ((troncal || ramal) && !mxb) continue;
            if (cable && !mxc) continue;
            String par = Planificador.terminalesMexibusPar(l.numero);
            String nombre = par != null ? par : l.nombre;
            llEstadoMexibus.addView(filaEstado(Planificador.etiquetaLineaCortaPub(l.numero), l.color, nombre, estado.get(l.numero), l.numero));
            mostradas++;
        }
        int vis = mostradas > 0 ? View.VISIBLE : View.GONE;
        if (txtMexibusTitulo != null) txtMexibusTitulo.setVisibility(vis);
        llEstadoMexibus.setVisibility(vis);
        llenarInfoAdicional();
    }

    /** Sección "Información adicional": notas de servicio que no caben en la tabla de estado
     *  (p. ej. las 3 terminales de la L4 Exprés). Se oculta si el Mexibús está apagado. */
    private void llenarInfoAdicional() {
        if (llInfoAdicional == null) return;
        llInfoAdicional.removeAllViews();
        boolean mxb = Modos.mostrarMexibus(requireContext());
        if (mxb) llInfoAdicional.addView(filaInfo(getString(R.string.info_adicional_l4exp)));
        int vis = llInfoAdicional.getChildCount() > 0 ? View.VISIBLE : View.GONE;
        llInfoAdicional.setVisibility(vis);
        if (txtInfoAdicionalTitulo != null) txtInfoAdicionalTitulo.setVisibility(vis);
    }

    /** Una nota de información adicional: viñeta + texto. */
    private View filaInfo(String texto) {
        float d = getResources().getDisplayMetrics().density;
        TextView t = new TextView(requireContext());
        t.setText("• " + texto);
        t.setTextSize(13f);
        t.setPadding(0, Math.round(3 * d), 0, Math.round(3 * d));
        t.setTextColor(com.google.android.material.color.MaterialColors.getColor(
                t, com.google.android.material.R.attr.colorOnSurfaceVariant));
        return t;
    }

    /** Aspectos de la afectación de una línea (para ciclar en la celda de estado). */
    private static final class EstadoLinea {
        String tipo;        // tipo de afectación (encabezado)
        String info;        // información adicional
        String estaciones;  // estaciones afectadas
        final List<Manifestaciones.Afectacion> afectaciones = new ArrayList<>();   // para las tarjetas
    }

    /** Líneas cuya tarjeta de afectación está desplegada (sobrevive a los refrescos de la tabla). */
    private final java.util.Set<Integer> lineasAbiertas = new java.util.HashSet<>();

    /** Concatena dos textos con " · " omitiendo vacíos/duplicados. La página oficial suele partir
     *  un solo incidente en varias filas casi idénticas (mismo motivo, con o sin punto final,
     *  mayúsculas distintas, etc.), así que el duplicado se detecta NORMALIZADO (sin acentos,
     *  minúsculas, sin puntuación) en vez de comparar el texto literal -- si no, se repetía el
     *  mismo aviso dos veces en el panel de Llegadas (p. ej. "por mantenimiento..." dos veces). */
    private static String juntar(String a, String b) {
        if (b == null || b.trim().isEmpty()) return a;
        b = b.trim();
        if (a == null || a.isEmpty()) return b;
        if (Planificador.norm(a).contains(Planificador.norm(b))) return a;
        return a + " · " + b;
    }

    private final android.os.Handler animHandler = new android.os.Handler(android.os.Looper.getMainLooper());
    private final java.util.List<Runnable> estadoAnims = new java.util.ArrayList<>();

    /** Detiene todos los ciclados de la tabla de estado (al reconstruirla o salir). */
    private void cancelarAnimEstado() {
        for (Runnable r : estadoAnims) animHandler.removeCallbacks(r);
        estadoAnims.clear();
    }

    /** Una fila de la tabla: badge de color con el número, nombre de la línea y su estado a la derecha.
     *  Si hay afectación con varios aspectos (tipo / info / estaciones), la celda cicla entre ellos con
     *  una animación de desvanecer-aparecer. Sin afectación real, se consulta Horarios.java (ya usado por
     *  el Planificador para lo mismo) para marcar la línea como "Servicio regular" o "Fuera de horario",
     *  mostrando además la ventana de hoy cuando se conoce -- una afectación real sigue teniendo
     *  prioridad sobre el horario (si está cerrada por manifestación, eso es lo que importa mostrar). */
    private View filaEstado(String num, int color, String nombre, EstadoLinea el, int linea) {
        float d = getResources().getDisplayMetrics().density;
        android.util.TypedValue tvp = new android.util.TypedValue();
        requireContext().getTheme().resolveAttribute(android.R.attr.textColorPrimary, tvp, true);
        int colTxt = ContextCompat.getColor(requireContext(), tvp.resourceId);

        android.widget.LinearLayout row = new android.widget.LinearLayout(requireContext());
        row.setOrientation(android.widget.LinearLayout.HORIZONTAL);
        row.setGravity(android.view.Gravity.CENTER_VERTICAL);
        int pv = Math.round(6 * d);
        row.setPadding(0, pv, 0, pv);

        TextView badge = new TextView(requireContext());
        int sz = Math.round(26 * d);
        badge.setLayoutParams(new android.widget.LinearLayout.LayoutParams(sz, sz));
        badge.setText(num);
        badge.setGravity(android.view.Gravity.CENTER);
        badge.setTextColor(0xFFFFFFFF);
        badge.setTextSize(13f);
        badge.setTypeface(badge.getTypeface(), android.graphics.Typeface.BOLD);
        android.graphics.drawable.GradientDrawable g = new android.graphics.drawable.GradientDrawable();
        g.setShape(android.graphics.drawable.GradientDrawable.OVAL);
        g.setColor(color);
        badge.setBackground(g);
        row.addView(badge);

        TextView nom = new TextView(requireContext());
        android.widget.LinearLayout.LayoutParams np = new android.widget.LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        np.leftMargin = Math.round(10 * d);
        nom.setLayoutParams(np);
        nom.setText(nombre);
        nom.setTextSize(14f);
        nom.setTextColor(colTxt);
        row.addView(nom);

        TextView est = new TextView(requireContext());
        // Aspectos disponibles de la afectación, con etiqueta corta (para ciclar entre ellos).
        final java.util.List<String> aspectos = new java.util.ArrayList<>();
        if (el != null) {
            if (el.tipo != null && !el.tipo.trim().isEmpty())
                aspectos.add(getString(R.string.estado_lbl_tipo, el.tipo.trim()));
            if (el.info != null && !el.info.trim().isEmpty())
                aspectos.add(getString(R.string.estado_lbl_info, el.info.trim()));
            if (el.estaciones != null && !el.estaciones.trim().isEmpty())
                aspectos.add(getString(R.string.estado_lbl_estaciones, el.estaciones.trim()));
        }
        boolean afect = !aspectos.isEmpty();
        String textoEstado;
        int colorEstado;
        if (afect) {
            textoEstado = aspectos.get(0);
            // Solo avisos informativos (horario extendido/reducido/especial, modificaciones
            // programadas): azul, no el rojo de una afectación real.
            boolean soloInfo = true;
            for (Manifestaciones.Afectacion a : el.afectaciones)
                if (!AfectMexibusFeed.esInformativo(a.estado)) { soloInfo = false; break; }
            colorEstado = soloInfo ? AZUL_INFO : 0xFFC8103E;
        } else {
            // Sin afectación real: ¿esta línea tiene horario documentado y, si sí, sigue circulando
            // ahora mismo? Sin datos de horario (Horarios.tieneLinea == false, p. ej. Mexicable L2 hoy)
            // se queda en "Servicio regular" sin ventana -- igual que el resto de la app, permisivo.
            Calendar ahora = Calendar.getInstance();
            boolean tieneHorario = Horarios.tieneLinea(requireContext(), linea);
            String ventana = tieneHorario ? Horarios.ventanaHoy(requireContext(), linea, ahora) : null;
            boolean operando = !tieneHorario || Horarios.lineaCircula(requireContext(), linea, ahora);
            if (!tieneHorario) {
                textoEstado = getString(R.string.estado_regular);
                colorEstado = VERDE_OK;
            } else if (operando) {
                textoEstado = ventana != null ? getString(R.string.estado_regular_horario, ventana) : getString(R.string.estado_regular);
                colorEstado = VERDE_OK;
            } else {
                textoEstado = ventana != null ? getString(R.string.estado_fuera_horario, ventana) : getString(R.string.estado_fuera_horario_simple);
                colorEstado = AMBAR_HORARIO;
            }
        }
        est.setText(textoEstado);
        est.setTextSize(13f);
        est.setTextColor(colorEstado);
        est.setGravity(android.view.Gravity.END);
        est.setMaxLines(8);                                    // deja que se vea completo (antes se cortaba en 3)
        est.setEllipsize(android.text.TextUtils.TruncateAt.END);
        android.widget.LinearLayout.LayoutParams ep = new android.widget.LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1.5f);   // un poco más de ancho para el texto
        ep.leftMargin = Math.round(8 * d);
        est.setLayoutParams(ep);
        row.addView(est);

        // Cicla entre los aspectos (tipo → info → estaciones) con desvanecer-aparecer. La espera es
        // proporcional al largo del texto QUE SE VA A MOSTRAR (mínimo 4 s): el aspecto "info" puede
        // traer varias oraciones largas y 4 s fijos no alcanzaban a leerlo antes de que cambiara.
        if (aspectos.size() > 1) {
            final int[] idx = {0};
            Runnable ciclo = new Runnable() {
                @Override public void run() {
                    if (!isAdded()) return;
                    est.animate().alpha(0f).setDuration(280).withEndAction(() -> {
                        idx[0] = (idx[0] + 1) % aspectos.size();
                        est.setText(aspectos.get(idx[0]));
                        est.animate().alpha(1f).setDuration(280).start();
                    }).start();
                    int siguiente = (idx[0] + 1) % aspectos.size();
                    long espera = Math.max(4000L, aspectos.get(siguiente).length() * 60L);
                    animHandler.postDelayed(this, espera);
                }
            };
            estadoAnims.add(ciclo);
            animHandler.postDelayed(ciclo, 4000);
        }
        // Tipo Metro SOLO en el badge y el nombre de línea (se aplica aquí para que sobreviva a los
        // refrescos). El texto de estado que cicla ('est') se deja con la tipografía por defecto.
        Tipografia.aplicar(badge, nom);
        // Tocar CUALQUIER línea despliega su tarjeta de "Servicios y horarios"; si está afectada, al
        // lado (carrusel deslizable) van también sus tarjetas de afectación (mismo diseño que elevadores).
        final List<Manifestaciones.Afectacion> afects = afect && el != null ? el.afectaciones : new ArrayList<>();
        android.widget.LinearLayout bloque = new android.widget.LinearLayout(requireContext());
        bloque.setOrientation(android.widget.LinearLayout.VERTICAL);
        TextView flecha = new TextView(requireContext());
        flecha.setTextSize(14f);
        flecha.setTextColor(afects.isEmpty() ? colTxt : 0xFFC8103E);
        android.widget.LinearLayout.LayoutParams fp = new android.widget.LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        fp.leftMargin = Math.round(6 * d);
        flecha.setLayoutParams(fp);
        row.addView(flecha);
        bloque.addView(row);

        android.widget.FrameLayout tarjetas = new android.widget.FrameLayout(requireContext());
        bloque.addView(tarjetas);
        Runnable llenar = () -> {   // se arma al abrir (no para las ~16 líneas de golpe)
            if (tarjetas.getChildCount() > 0) return;
            if (afects.isEmpty()) {
                tarjetas.addView(TarjetaServiciosLinea.crear(tarjetas, linea, ViewGroup.LayoutParams.MATCH_PARENT));
                return;
            }
            int ancho = Math.round(300 * d);
            android.widget.HorizontalScrollView hs = new android.widget.HorizontalScrollView(requireContext());
            hs.setHorizontalScrollBarEnabled(false);
            android.widget.LinearLayout fila = new android.widget.LinearLayout(requireContext());
            for (Manifestaciones.Afectacion a : afects) {
                View t = AfectacionesAdapter.tarjeta(fila, a, ancho);
                ((ViewGroup.MarginLayoutParams) t.getLayoutParams()).rightMargin = Math.round(10 * d);
                fila.addView(t);
            }
            fila.addView(TarjetaServiciosLinea.crear(fila, linea, ancho));
            hs.addView(fila);
            tarjetas.addView(hs);
        };
        boolean abierta = lineasAbiertas.contains(linea);
        if (abierta) llenar.run();
        tarjetas.setVisibility(abierta ? View.VISIBLE : View.GONE);
        flecha.setText(abierta ? "▴" : "▾");
        row.setContentDescription(nombre + ". " + getString(afects.isEmpty()
                ? R.string.estado_ver_servicios : R.string.estado_ver_afectacion));
        android.util.TypedValue fondo = new android.util.TypedValue();
        requireContext().getTheme().resolveAttribute(android.R.attr.selectableItemBackground, fondo, true);
        row.setBackgroundResource(fondo.resourceId);
        row.setOnClickListener(v -> {
            boolean abrir = tarjetas.getVisibility() != View.VISIBLE;
            if (abrir) { lineasAbiertas.add(linea); llenar.run(); } else lineasAbiertas.remove(linea);
            ViewGroup raiz = (ViewGroup) bloque.getParent();
            if (raiz != null) android.transition.TransitionManager.beginDelayedTransition(raiz);
            tarjetas.setVisibility(abrir ? View.VISIBLE : View.GONE);
            flecha.setText(abrir ? "▴" : "▾");
        });
        return bloque;
    }

    // ---- aviso (notificación) ----

    private void intentarAvisar() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU
                && ContextCompat.checkSelfPermission(requireContext(),
                Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
            permisoNotif.launch(Manifest.permission.POST_NOTIFICATIONS);
            return;
        }
        arrancarAviso();
    }

    private void arrancarAviso() {
        Estacion e = estacionSel();
        if (!isAdded() || e == null) return;
        Intent i = new Intent(requireContext(), LlegadaService.class)
                .putExtra(LlegadaService.EXTRA_LINEA, lineaSel)
                .putExtra(LlegadaService.EXTRA_ESTACION, e.nombre)
                .putExtra(LlegadaService.EXTRA_LAT, e.posicion.latitude)
                .putExtra(LlegadaService.EXTRA_LON, e.posicion.longitude)
                .putExtra(LlegadaService.EXTRA_SENTIDO, sentidoSel());
        try {
            ContextCompat.startForegroundService(requireContext(), i);
        } catch (IllegalStateException | SecurityException ex) {
            Telemetria.registrarError(requireContext(), Telemetria.ERR_EXCEPCION, "LlegadasFragment.arrancarAviso", String.valueOf(ex));
        }
        LlegadaService.paradaSeguida = e.nombre;
        actualizarBoton();
    }

    private void detenerAviso() {
        Intent i = new Intent(requireContext(), LlegadaService.class)
                .setAction(LlegadaService.ACCION_DETENER);
        try { requireContext().startService(i); }
        catch (IllegalStateException | SecurityException ignore) {}   // el SO puede negarlo
        LlegadaService.paradaSeguida = null;
        actualizarBoton();
    }

    private void actualizarBoton() {
        if (btnAvisar == null) return;
        Estacion e = estacionSel();
        boolean avisando = e != null && e.nombre.equals(LlegadaService.paradaSeguida);
        btnAvisar.setText(avisando ? R.string.llegada_dejar : R.string.llegada_avisar);
    }

    private Estacion estacionSel() {
        int pos = spEstacion.getSelectedItemPosition();   // 0 = "Seleccionar"
        return (pos >= 1 && pos - 1 < estaciones.size()) ? estaciones.get(pos - 1) : null;
    }

    private String sentidoSel() {
        int pos = spSentido.getSelectedItemPosition();   // 0 = "Seleccionar"
        return (pos >= 1 && pos - 1 < sentidos.size()) ? sentidos.get(pos - 1) : null;
    }

    private ArrayAdapter<String> simple(List<String> datos) {
        ArrayAdapter<String> a = new ArrayAdapter<>(requireContext(),
                android.R.layout.simple_spinner_item, datos);
        a.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item);
        return a;
    }

    /** Adaptador con "Seleccionar" como primer elemento. */
    private ArrayAdapter<String> simpleSel(List<String> datos) {
        List<String> d = new ArrayList<>();
        d.add(getString(R.string.seleccionar));
        d.addAll(datos);
        return simple(d);
    }

    @Override
    public void onResume() {
        super.onResume();
        actualizarBoton();
    }

    @Override
    public void onDestroyView() {
        handler.removeCallbacks(poll);
        cancelarAnimEstado();   // corta los ciclados de la tabla de estado
        super.onDestroyView();
    }

    /** OnItemSelectedListener con onNothingSelected vacío. */
    private abstract static class Sel implements AdapterView.OnItemSelectedListener {
        @Override public void onNothingSelected(AdapterView<?> parent) {}
    }
}
