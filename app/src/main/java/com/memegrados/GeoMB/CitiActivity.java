package com.memegrados.GeoMB;

import android.app.Dialog;
import android.content.Intent;
import android.graphics.Color;
import android.graphics.drawable.ColorDrawable;
import android.os.Bundle;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.TextView;

import androidx.activity.OnBackPressedCallback;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.content.ContextCompat;
import androidx.fragment.app.Fragment;
import androidx.fragment.app.FragmentManager;

import java.util.ArrayList;
import java.util.List;

/**
 * Estilo CITI: réplica de la app oficial del Metrobús de Indra (2018) que reutiliza todo GeoMB
 * (datos, tiempo real, mapa, afectaciones, voz). Ver docs/MODO_CITI_referencia.md.
 */
// ============================================================
// CLASE    : CitiActivity
// PROYECTO : GeoMB
// ============================================================
//
// DESCRIPCIÓN:
//
// Como ActivityMain de la app original: franja de logos fija arriba y,
// debajo, una pila de pantallas (fragments) que empieza en el menú de
// inicio de 8 botones. "Menú" en cualquier pantalla regresa al inicio.
//
// Encima de las pantallas hay una capa para los menús (estación / ruta)
// y aquí viven también los diálogos del original (aviso con "Aceptar",
// círculo de descarga, "Mi trayecto").
//
// Hereda las funciones de GeoMB: MainActivity hace toda la inicialización
// (servicios, FCM, catálogos) y después redirige aquí mientras el modo esté
// activo; el mapa es el MapFragment de siempre, dibujado en estilo CITI.
// ============================================================
public class CitiActivity extends AppCompatActivity {

    /** Una opción de menú: texto + acción. */
    public static final class Opcion {
        final String texto; final Runnable accion;
        public Opcion(String texto, Runnable accion) { this.texto = texto; this.accion = accion; }
    }

    // Lo que el mapa debe hacer al abrirse desde otra pantalla (lo consume MapFragment una vez).
    static int rutaPendiente = 0;          // "Ver en mapa" de una ruta
    static Object[] servicioPendiente = null;   // "Ver en mapa" de un servicio: {linea, origen, destino}
    static String busPendiente = null;     // "Seguir mi autobús": económico a seguir
    static boolean trayectoPendiente = false;   // "Mi trayecto" → "Ver en mapa"
    /** Último trayecto trazado en "Mi trayecto" (planificador de GeoMB); sobrevive al cambiar de pantalla. */
    static Planificador.Ruta trayecto = null;

    private LinearLayout capa;
    // Permisos que piden las acciones sobre una unidad (seguir / alerta de cercanía).
    private Runnable trasPermiso;
    private final androidx.activity.result.ActivityResultLauncher<String> permiso =
            registerForActivityResult(new androidx.activity.result.contract.ActivityResultContracts.RequestPermission(), ok -> {
                Runnable r = trasPermiso;
                trasPermiso = null;
                if (ok && r != null) r.run();
                else if (!ok) aviso(getString(R.string.seguir_permiso_ubicacion));
            });
    private boolean capaCentrada, cerrandoCapa;
    private Dialog descargando;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        // Siempre claro, como la app de Indra (el tema hereda el de GeoMB, que es DayNight).
        getDelegate().setLocalNightMode(androidx.appcompat.app.AppCompatDelegate.MODE_NIGHT_NO);
        super.onCreate(savedInstanceState);
        // Los botones de volumen mueven el volumen MULTIMEDIA (el de los avisos de voz), no el del timbre:
        // sin esto, cuando no suena nada muchos teléfonos ajustan el timbre y el aviso sigue fuerte.
        setVolumeControlStream(android.media.AudioManager.STREAM_MUSIC);
        setContentView(R.layout.activity_citi);
        capa = findViewById(R.id.citi_capa);
        // "Servicio en pausa" (ver EstadoServicio): el aviso que daría MainActivity, con el diálogo CITI.
        EstadoServicio.cargar(this);
        if (savedInstanceState == null && EstadoServicio.enPausa()) aviso(EstadoServicio.mensaje(this));
        if (savedInstanceState == null) {
            getSupportFragmentManager().beginTransaction()
                    .replace(R.id.citi_pantallas, new CitiInicioFragment())
                    .commit();
        }
        // Tras muerte del proceso Android recrea esta actividad sin pasar por MainActivity: se
        // vuelven a cargar los catálogos y el vigilante de afectaciones que ella inicializa.
        if (savedInstanceState != null) {
            Modelos.init(getApplicationContext());
            RutasRepository.init();
            ManifestacionesService.iniciar(this);
        }
        // Los filtros de unidades de GeoMB no tienen control en el estilo CITI: se empieza sin ellos.
        if (savedInstanceState == null) RealtimeRepository.filtro.limpiar();
        // Avisos que antes solo daba MainActivity (con el estilo activo se perdían).
        ActualizacionObligatoria.cargar(this);
        if (ActualizacionObligatoria.requerida()) bloqueoActualizacion();
        ActualizacionObligatoria.refrescar(this, this::bloqueoActualizacion);
        Backend.alRequerirActualizacion = () -> runOnUiThread(this::bloqueoActualizacion);
        AccesoBloqueado.cargar(this);
        if (AccesoBloqueado.bloqueado()) bloqueoAcceso();
        AccesoBloqueado.refrescar(this, this::bloqueoAcceso);
        Backend.alBloquearAcceso = () -> runOnUiThread(this::bloqueoAcceso);
        AvisoDonativo.mostrarSiToca(this);
        FavoritosNube.sincronizar(this);   // unidades y estaciones favoritas de la cuenta
        EstadoServicio.refrescar(this, () -> {
            if (EstadoServicio.enPausa() && !isFinishing()) {
                aviso(EstadoServicio.mensaje(this));
                SincronizacionService.detener(this);
            }
        });
        // Aviso de exceso de velocidad del recorrido (llega reenviado desde MainActivity) y
        // notificación "unidad cerca" (abre el mapa siguiendo esa unidad).
        ReporteIrregularidad.desdeAvisoVelocidad(this, getIntent());
        if (!irADestino(getIntent())) focoDeUnidad(getIntent());
        getOnBackPressedDispatcher().addCallback(this, new OnBackPressedCallback(true) {
            @Override public void handleOnBackPressed() {
                if (capaVisible()) { cerrarMenu(); return; }
                FragmentManager fm = getSupportFragmentManager();
                if (fm.getBackStackEntryCount() > 0) fm.popBackStack();
                else finish();   // en el inicio, "atrás" sale de la app como en el original
            }
        });
    }

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        setIntent(intent);
        ReporteIrregularidad.desdeAvisoVelocidad(this, intent);
        if (!irADestino(intent)) focoDeUnidad(intent);
    }

    /** Módulo que pide una notificación tocada (ver DestinoNotif). Con la actividad ya guardada
     *  (llega de segundo plano), se abre al volver, en onPostResume. */
    private DestinoNotif.Pedido destinoPendiente;

    private boolean irADestino(Intent intent) {
        DestinoNotif.Pedido p = DestinoNotif.destino(intent);
        if (p == null) return false;
        if (DestinoNotif.MAPA.equals(p.destino)) {
            String eco = intent.getStringExtra(MainActivity.EXTRA_ECONOMICO_FOCO);
            if (eco != null && !eco.isEmpty()) focoDeUnidad(intent);   // el mapa siguiendo esa unidad
            else abrirMapa();
            return true;
        }
        if (getSupportFragmentManager().isStateSaved()) { destinoPendiente = p; return true; }
        abrirDestino(p);
        return true;
    }

    private void abrirDestino(DestinoNotif.Pedido p) {
        irInicio();
        getSupportFragmentManager().executePendingTransactions();
        switch (p.destino) {
            case DestinoNotif.MIS_UNIDADES:  abrirGeoMB(CitiContenedorFragment.MIS_UNIDADES); break;
            case DestinoNotif.CONFIGURACION: abrirGeoMB(CitiContenedorFragment.CONFIGURACION); break;
            default:
                // Aviso de llegada: las estimaciones de esa estación, como cuando se pidió el aviso.
                CitiDatos.Est est = p.estacion != null ? estacionDe(p.linea, p.estacion) : null;
                if (est != null) abrir(CitiTiemposFragment.de(est));
                else abrir(CitiContenedorFragment.de(CitiContenedorFragment.SERVICIO, p.argsLlegadas()));
        }
    }

    private CitiDatos.Est estacionDe(int linea, String nombre) {
        for (CitiDatos.Est e : CitiDatos.todas(this)) if (e.linea == linea && nombre.equals(e.nombre)) return e;
        return null;
    }

    @Override
    protected void onResume() {
        super.onResume();
        if (ActualizacionObligatoria.requerida()) bloqueoActualizacion();   // por si se perdió al volver de la tienda
        if (AccesoBloqueado.bloqueado()) bloqueoAcceso();
        else if (!ActualizacionObligatoria.requerida()) AvisosGeoMB.revisar(this);
    }

    // Navegación pedida mientras la actividad ya guardó su estado (p. ej. tocar la notificación de
    // "unidad cerca" con la app en segundo plano: onNewIntent llega ANTES de onResume). popBackStack()
    // ahí lanza IllegalStateException y cerraba la app; se hace al volver (onPostResume).
    private boolean mapaPendiente = false;

    @Override
    protected void onPostResume() {
        super.onPostResume();
        if (mapaPendiente) { mapaPendiente = false; abrirMapa(); }
        if (destinoPendiente != null) {
            DestinoNotif.Pedido p = destinoPendiente;
            destinoPendiente = null;
            abrirDestino(p);
        }
    }

    /** EXTRA_ECONOMICO_FOCO (notificación de unidad cerca): el mapa siguiendo esa unidad. */
    private void focoDeUnidad(Intent intent) {
        String eco = intent != null ? intent.getStringExtra(MainActivity.EXTRA_ECONOMICO_FOCO) : null;
        if (eco == null || eco.isEmpty()) return;
        intent.removeExtra(MainActivity.EXTRA_ECONOMICO_FOCO);
        busPendiente = eco;
        getSupportFragmentManager().executePendingTransactions();
        abrirMapa();
    }

    private Dialog dialogoActualizacion;

    /** Actualización obligatoria (como MainActivity.mostrarBloqueoActualizacion), con el diálogo
     *  CITI: no se puede cerrar; "Actualizar" abre la ficha de la tienda. */
    private void bloqueoActualizacion() {
        if (isFinishing() || isDestroyed() || !ActualizacionObligatoria.requerida()) return;
        if (dialogoActualizacion != null && dialogoActualizacion.isShowing()) return;
        Dialog d = nuevoDialogo();
        View v = getLayoutInflater().inflate(R.layout.dialogo_citi, null, false);
        TextView t = v.findViewById(R.id.citi_dialogo_titulo);
        t.setText(R.string.actualizacion_oblig_titulo);
        t.setVisibility(View.VISIBLE);
        ((TextView) v.findViewById(R.id.citi_dialogo_texto)).setText(R.string.actualizacion_oblig_mensaje);
        TextView b = v.findViewById(R.id.citi_dialogo_aceptar);
        b.setText(R.string.actualizacion_oblig_boton);
        b.setOnClickListener(x -> {
            try {
                startActivity(new Intent(Intent.ACTION_VIEW, android.net.Uri.parse("market://details?id=" + getPackageName())));
            } catch (android.content.ActivityNotFoundException e) {
                try {
                    startActivity(new Intent(Intent.ACTION_VIEW,
                            android.net.Uri.parse("https://play.google.com/store/apps/details?id=" + getPackageName())));
                } catch (android.content.ActivityNotFoundException ignore) {}   // sin tienda ni navegador
            }
        });
        d.setContentView(v);
        d.setCancelable(false);
        dialogoActualizacion = d;
        try { d.show(); } catch (Exception ignore) {}
    }

    private Dialog dialogoAcceso;

    /** Acceso bloqueado (como MainActivity.mostrarAccesoBloqueado), con el diálogo CITI: no se puede
     *  cerrar; el botón abre los Términos. */
    private void bloqueoAcceso() {
        if (isFinishing() || isDestroyed() || !AccesoBloqueado.bloqueado()) return;
        if (dialogoAcceso != null && dialogoAcceso.isShowing()) return;
        Dialog d = nuevoDialogo();
        View v = getLayoutInflater().inflate(R.layout.dialogo_citi, null, false);
        TextView t = v.findViewById(R.id.citi_dialogo_titulo);
        t.setText(R.string.acceso_bloqueado_titulo);
        t.setVisibility(View.VISIBLE);
        ((TextView) v.findViewById(R.id.citi_dialogo_texto)).setText(AccesoBloqueado.mensaje(this));
        TextView b = v.findViewById(R.id.citi_dialogo_aceptar);
        b.setText(R.string.acceso_bloqueado_terminos);
        b.setOnClickListener(x -> AccesoBloqueado.abrirTerminos(this));
        d.setContentView(v);
        d.setCancelable(false);
        dialogoAcceso = d;
        try { d.show(); } catch (Exception ignore) {}
    }

    @Override
    protected void onDestroy() {
        mostrarDescargando(false);
        Backend.alBloquearAcceso = null;
        Backend.alRequerirActualizacion = null;   // no dejar colgada la referencia a esta actividad
        super.onDestroy();
    }

    // --- Navegación ---

    /** Abre una pantalla encima de la actual (con "atrás"). */
    public void abrir(Fragment f) {
        cerrarMenuSinAnimar();
        getSupportFragmentManager().beginTransaction()
                .replace(R.id.citi_pantallas, f)
                .addToBackStack(null)
                .commitAllowingStateLoss();
    }

    /** "Menú": vuelve al inicio (muestraMenu() del original, que vaciaba la pila). */
    public void irInicio() {
        cerrarMenuSinAnimar();
        if (getSupportFragmentManager().isStateSaved()) return;   // ver mapaPendiente
        getSupportFragmentManager().popBackStack(null, FragmentManager.POP_BACK_STACK_INCLUSIVE);
    }

    /** El mapa, si es la pantalla visible; null si no. */
    @androidx.annotation.Nullable
    MapFragment mapaVisible() {
        Fragment f = getSupportFragmentManager().findFragmentById(R.id.citi_pantallas);
        return f instanceof MapFragment && f.isAdded() ? (MapFragment) f : null;
    }

    /** Abre el mapa; si ya está debajo en la pila, regresa a él en lugar de crear otro. */
    public void abrirMapa() {
        FragmentManager fm = getSupportFragmentManager();
        Fragment actual = fm.findFragmentById(R.id.citi_pantallas);
        if (actual instanceof MapFragment) { ((MapFragment) actual).aplicarPendientesCiti(); return; }
        if (fm.isStateSaved()) { mapaPendiente = true; return; }   // se abre en onPostResume
        irInicio();
        fm.executePendingTransactions();
        abrir(new MapFragment());
    }

    /** Muestra en el mapa el trayecto trazado en "Mi trayecto" (y lo sigue si hay recorrido). */
    public void verTrayectoEnMapa() {
        if (trayecto == null) return;
        trayectoPendiente = true;
        abrirMapa();
    }

    /** Solo el tramo del servicio (p. ej. Indios Verdes-Insurgentes) en el mapa. */
    public void verServicioEnMapa(int linea, Horarios.Ruta r) {
        servicioPendiente = new Object[]{linea, r.origen, r.destino};
        abrirMapa();
    }

    public void verRutaEnMapa(int linea) {
        rutaPendiente = linea;
        abrirMapa();
    }

    public void verEstacionEnMapa(CitiDatos.Est e) {
        RealtimeRepository.estacionSeleccionadaPos = e.pos;
        RealtimeRepository.estacionSeleccionadaLinea = e.linea;
        abrirMapa();
    }

    /** Sale del estilo CITI y vuelve a la app normal. */
    public void salirDelEstilo() {
        Modos.setEstiloCiti(this, false);
        Intent i = new Intent(this, MainActivity.class);
        i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TASK);
        startActivity(i);
        finish();
    }

    // --- Menús de estación y de ruta ---

    /** Menú de estación tocada en el mapa (fragment_menu_parada_mapa.xml): abajo, sin oscurecer y
     *  deslizándose. */
    public void menuEstacionMapa(CitiDatos.Est e) {
        List<Opcion> op = new ArrayList<>();
        // Tarjeta de GeoMB con los datos de la estación, arriba del mapa (no tapa este menú).
        op.add(new Opcion(getString(R.string.citi_mas_info), () -> {
            cerrarMenu();
            MapFragment m = mapaVisible();
            if (m != null) m.masInfoEstacionCiti(e);
        }));
        op.add(new Opcion(getString(R.string.citi_ver_tiempos), () -> { cerrarMenuSinAnimar(); abrir(CitiTiemposFragment.de(e)); }));
        op.add(new Opcion(getString(R.string.citi_ver_rutas), () -> { cerrarMenuSinAnimar(); abrirRutasDe(e); }));
        // Planificador de GeoMB: trayecto del usuario hasta esta estación.
        op.add(new Opcion(getString(R.string.citi_como_llegar), () -> { cerrarMenuSinAnimar(); abrir(CitiTrayectoFragment.hacia(e)); }));
        if (!EstiloCiti.esFavorita(this, e.linea, e.nombre, e.pos))
            op.add(new Opcion(getString(R.string.citi_anadir_favoritos), () -> { agregarFavorita(e); cerrarMenu(); }));
        abrirMenu(op, false);
    }

    /** Menú de estación elegida en una lista (fragment_menu_parada.xml): centrado y oscurecido. */
    public void menuEstacionLista(CitiDatos.Est e) {
        List<Opcion> op = new ArrayList<>();
        op.add(new Opcion(getString(R.string.citi_ver_tiempos), () -> { cerrarMenuSinAnimar(); abrir(CitiTiemposFragment.de(e)); }));
        op.add(new Opcion(getString(R.string.citi_ver_rutas), () -> { cerrarMenuSinAnimar(); abrirRutasDe(e); }));
        op.add(new Opcion(getString(R.string.citi_ver_en_mapa), () -> { cerrarMenuSinAnimar(); verEstacionEnMapa(e); }));
        op.add(new Opcion(getString(R.string.citi_como_llegar), () -> { cerrarMenuSinAnimar(); abrir(CitiTrayectoFragment.hacia(e)); }));
        abrirMenu(op, true);
    }

    /** Menú de ruta (fragment_menu_linea.xml): "Horario" (si hay horarios de esa línea), las
     *  estaciones de la ruta y "Ver en mapa"; centrado y oscurecido. */
    public void menuRuta(int linea) {
        List<Opcion> op = new ArrayList<>();
        if (Horarios.tieneLinea(this, linea))
            op.add(new Opcion(getString(R.string.citi_horario), () -> { cerrarMenuSinAnimar(); abrir(CitiHorarioFragment.de(linea)); }));
        op.add(new Opcion(getString(R.string.citi_ver_estaciones), () -> { cerrarMenuSinAnimar(); abrir(CitiListaFragment.estaciones(linea)); }));
        op.add(new Opcion(getString(R.string.citi_ver_en_mapa), () -> { cerrarMenuSinAnimar(); verRutaEnMapa(linea); }));
        abrirMenu(op, true);
    }

    /** Autobús tocado en el mapa: el original solo abría su globo; aquí además el menú de abajo con
     *  las funciones de GeoMB sobre esa unidad (seguirla, alerta de cercanía, guardarla). */
    public void menuUnidadMapa(String eco) {
        Telemetria.obtenerFavorito(this, eco, fav -> runOnUiThread(() -> {
            if (isFinishing()) return;
            boolean guardada = fav != null;
            boolean alerta = fav != null && fav.alertaActiva;
            int radio = fav != null ? fav.radioAlertaM : 500;
            UnidadReal u = RealtimeRepository.get().buscar(eco);
            int linea = u != null && u.linea != null ? u.linea : 0;
            List<Opcion> op = new ArrayList<>();
            op.add(new Opcion(getString(R.string.citi_mas_info), () -> {
                cerrarMenu();
                MapFragment m = mapaVisible();
                if (m != null) m.masInfoUnidadCiti(eco);
            }));
            if (SeguimientoService.sigue(eco)) {
                op.add(new Opcion(getString(R.string.citi_dejar_seguir), () -> { SeguimientoService.detener(this, eco); cerrarMenu(); }));
            } else {
                op.add(new Opcion(getString(R.string.citi_seguir_unidad), () -> {
                    cerrarMenu();
                    conPermisos(() -> {
                        SeguimientoService.iniciar(this, eco);
                        android.widget.Toast.makeText(this, getString(R.string.seguir_activado, eco), android.widget.Toast.LENGTH_LONG).show();
                    });
                }));
            }
            op.add(new Opcion(getString(alerta ? R.string.citi_quitar_alerta : R.string.citi_poner_alerta), () -> {
                cerrarMenu();
                Runnable cambiar = () -> Telemetria.actualizarAlertaUnidad(this, eco, linea, !alerta, () ->
                        android.widget.Toast.makeText(this, alerta
                                ? getString(R.string.alerta_desactivada_toast, eco)
                                : getString(R.string.alerta_activada_toast, eco, radio >= 1000 ? (radio / 1000) + " km" : radio + " m"),
                                android.widget.Toast.LENGTH_LONG).show());
                if (alerta) cambiar.run(); else conPermisos(cambiar);
            }));
            op.add(new Opcion(getString(guardada ? R.string.citi_quitar_guardada : R.string.citi_guardar_unidad), () -> {
                cerrarMenu();
                if (guardada) Telemetria.quitarFavorito(this, eco); else Telemetria.guardarFavorito(this, eco, linea);
                android.widget.Toast.makeText(this, getString(guardada ? R.string.favorito_quitado : R.string.favorito_guardado, eco),
                        android.widget.Toast.LENGTH_SHORT).show();
            }));
            abrirMenu(op, false);
        }));
    }

    /** Unidad guardada desde Favoritos: "Ver en mapa" (si está en servicio) o sus opciones de siempre. */
    public void menuUnidadGuardada(String eco) {
        List<Opcion> op = new ArrayList<>();
        op.add(new Opcion(getString(R.string.citi_ver_en_mapa), () -> { cerrarMenuSinAnimar(); buscarBus(eco); }));
        op.add(new Opcion(getString(R.string.citi_fav_opciones), () -> { cerrarMenuSinAnimar(); menuUnidadMapa(eco); }));
        abrirMenu(op, true);
    }

    /** Pide la ubicación (precisa o aproximada) si falta y luego corre {@code accion}. */
    public void conUbicacion(Runnable accion) {
        boolean ok = ContextCompat.checkSelfPermission(this, android.Manifest.permission.ACCESS_FINE_LOCATION)
                == android.content.pm.PackageManager.PERMISSION_GRANTED
                || ContextCompat.checkSelfPermission(this, android.Manifest.permission.ACCESS_COARSE_LOCATION)
                == android.content.pm.PackageManager.PERMISSION_GRANTED;
        if (ok) { accion.run(); return; }
        trasPermiso = accion;
        permiso.launch(android.Manifest.permission.ACCESS_FINE_LOCATION);
    }

    /** Ubicación (y en Android 13+ notificaciones) antes de seguir una unidad o activar su alerta. */
    private void conPermisos(Runnable accion) {
        if (ContextCompat.checkSelfPermission(this, android.Manifest.permission.ACCESS_FINE_LOCATION)
                != android.content.pm.PackageManager.PERMISSION_GRANTED) {
            trasPermiso = () -> conPermisos(accion);
            permiso.launch(android.Manifest.permission.ACCESS_FINE_LOCATION);
            return;
        }
        if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.TIRAMISU
                && ContextCompat.checkSelfPermission(this, android.Manifest.permission.POST_NOTIFICATIONS)
                != android.content.pm.PackageManager.PERMISSION_GRANTED) {
            trasPermiso = accion;
            permiso.launch(android.Manifest.permission.POST_NOTIFICATIONS);
            return;
        }
        accion.run();
    }

    /** Pantallas de GeoMB (estado del servicio, reporte, configuración, mis unidades) dentro de la
     *  barra CITI. */
    public void abrirGeoMB(int tipo) {
        abrir(CitiContenedorFragment.de(tipo));
    }

    /** "Ver rutas" de una estación: la lista "Seleccione ruta" con las rutas que paran ahí. */
    public void abrirRutasDe(CitiDatos.Est e) {
        ArrayList<Integer> lineas = new ArrayList<>();
        ArrayList<String> andenes = new ArrayList<>();
        for (java.util.Map.Entry<Integer, CitiDatos.Est> x : CitiDatos.lineasDe(this, e).entrySet()) {
            lineas.add(x.getKey());
            andenes.add(x.getValue().canon);
        }
        abrir(CitiListaFragment.rutasDe(lineas, andenes));
    }

    /** Menú de un servicio (p. ej. Indios Verdes-Insurgentes): su horario, sus estaciones y la
     *  línea en el mapa. */
    public void menuServicio(int linea, Horarios.Ruta r) {
        List<Opcion> op = new ArrayList<>();
        op.add(new Opcion(getString(R.string.citi_horario), () -> { cerrarMenuSinAnimar(); abrir(CitiHorarioFragment.de(linea, r.origen, r.destino)); }));
        op.add(new Opcion(getString(R.string.citi_ver_estaciones), () -> { cerrarMenuSinAnimar(); abrir(CitiListaFragment.estaciones(linea, r.origen, r.destino)); }));
        op.add(new Opcion(getString(R.string.citi_ver_en_mapa), () -> { cerrarMenuSinAnimar(); verServicioEnMapa(linea, r); }));
        abrirMenu(op, true);
    }

    public void agregarFavorita(CitiDatos.Est e) {
        EstiloCiti.agregarFavorita(this, e.linea, e.nombre, e.pos);
        android.widget.Toast.makeText(this, getString(R.string.citi_favorito_agregado, e.nombre),
                android.widget.Toast.LENGTH_LONG).show();
    }

    /** Llena la capa con {@code opciones} + "Cancelar". {@code centrado}: menú en medio sobre
     *  #88000000 y sin animación; si no, abajo, transparente y subiendo desde la mitad
     *  (slide_in_bottom, config_mediumAnimTime). Tocar fuera de los botones cancela. */
    public void abrirMenu(List<Opcion> opciones, boolean centrado) {
        capa.removeAllViews();
        List<Opcion> op = new ArrayList<>(opciones);
        op.add(new Opcion(getString(R.string.citi_cancelar), this::cerrarMenu));
        for (Opcion o : op) {
            TextView b = (TextView) getLayoutInflater().inflate(R.layout.boton_citi_menu, capa, false);
            b.setText(o.texto);
            b.setOnClickListener(v -> o.accion.run());
            capa.addView(b);
        }
        capa.setOnClickListener(v -> cerrarMenu());
        capaCentrada = centrado;
        cerrandoCapa = false;
        capa.setClickable(true);
        capa.setGravity(centrado ? Gravity.CENTER : (Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL));
        capa.setBackgroundColor(centrado ? ContextCompat.getColor(this, R.color.citi_capa_oscura) : Color.TRANSPARENT);
        capa.animate().cancel();
        capa.setVisibility(View.VISIBLE);
        if (centrado) {
            capa.setTranslationY(0f);
        } else {
            capa.setTranslationY(distanciaMenu());
            capa.animate().translationY(0f).setDuration(duracion()).setListener(null).start();
        }
    }

    public boolean capaVisible() {
        return capa.getVisibility() == View.VISIBLE && !cerrandoCapa;
    }

    /** Cierra el menú (slide_out_bottom si era el de abajo; el centrado se quitaba sin animar). */
    public void cerrarMenu() {
        if (capa.getVisibility() != View.VISIBLE || cerrandoCapa) return;
        if (capaCentrada) { cerrarMenuSinAnimar(); return; }
        cerrandoCapa = true;
        capa.setClickable(false);
        capa.animate().translationY(distanciaMenu()).setDuration(duracion())
                .withEndAction(this::cerrarMenuSinAnimar).start();
    }

    private void cerrarMenuSinAnimar() {
        capa.animate().cancel();
        capa.setVisibility(View.GONE);
        capa.setTranslationY(0f);
        cerrandoCapa = false;
    }

    private float distanciaMenu() {
        View contenido = findViewById(R.id.citi_contenido);
        return contenido.getHeight() * 0.5f;
    }

    private long duracion() {
        return getResources().getInteger(android.R.integer.config_mediumAnimTime);
    }

    // --- Diálogos del original ---

    /** DialogInfo (showError): texto 16sp y "Aceptar" sobre caja blanca. */
    public void aviso(String texto) {
        aviso(null, texto);
    }

    /** Con {@code titulo} (p. ej. "Aviso" para las afectaciones), en negrita arriba del texto. */
    public void aviso(String titulo, String texto) {
        if (isFinishing()) return;
        Dialog d = nuevoDialogo();
        View v = getLayoutInflater().inflate(R.layout.dialogo_citi, null, false);
        if (titulo != null) {
            TextView t = v.findViewById(R.id.citi_dialogo_titulo);
            t.setText(titulo);
            t.setVisibility(View.VISIBLE);
        }
        ((TextView) v.findViewById(R.id.citi_dialogo_texto)).setText(texto);
        v.findViewById(R.id.citi_dialogo_aceptar).setOnClickListener(x -> d.dismiss());
        d.setContentView(v);
        try { d.show(); } catch (Exception ignore) {}
    }

    /** dialogDownloading: el círculo de progreso de 60dp, sin fondo y sin poder cancelarse. */
    public void mostrarDescargando(boolean mostrar) {
        if (!mostrar) {
            if (descargando != null) { try { descargando.dismiss(); } catch (Exception ignore) {} descargando = null; }
            return;
        }
        if (descargando != null || isFinishing()) return;
        Dialog d = nuevoDialogo();
        int px = (int) (60 * getResources().getDisplayMetrics().density);
        d.setContentView(new ProgressBar(this), new ViewGroup.LayoutParams(px, px));
        d.setCancelable(true);   // el feed y su respaldo pueden tardar: "atrás" lo quita
        d.setOnCancelListener(x -> descargando = null);
        descargando = d;
        try { d.show(); } catch (Exception ignore) { descargando = null; }
    }

    /** "Mi trayecto" (DialogSelecBus): pide el número económico y sigue esa unidad en el mapa. */
    public void dialogoMiTrayecto() {
        Dialog d = nuevoDialogo();
        View v = getLayoutInflater().inflate(R.layout.dialogo_bus_citi, null, false);
        EditText codigo = v.findViewById(R.id.citi_bus_codigo);
        v.findViewById(R.id.citi_bus_cancelar).setOnClickListener(x -> d.dismiss());
        v.findViewById(R.id.citi_bus_aceptar).setOnClickListener(x -> {
            String eco = codigo.getText().toString().trim();
            d.dismiss();
            if (!eco.isEmpty()) buscarBus(eco);
        });
        d.setContentView(v);
        if (d.getWindow() != null)
            d.getWindow().setSoftInputMode(android.view.WindowManager.LayoutParams.SOFT_INPUT_STATE_VISIBLE);
        try { d.show(); } catch (Exception ignore) {}
    }

    private void buscarBus(String eco) {
        mostrarDescargando(true);
        RealtimeRepository.get().fetch(new RealtimeRepository.Callback() {
            @Override public void onData(List<UnidadReal> unidades) {
                mostrarDescargando(false);
                if (isFinishing() || isDestroyed() || getSupportFragmentManager().isStateSaved()) return;
                UnidadReal u = RealtimeRepository.get().buscar(eco);
                if (u == null) { aviso(getString(R.string.citi_bus_no_encontrado)); return; }
                busPendiente = u.numero;
                abrirMapa();
            }
            @Override public void onError(String mensaje) {
                mostrarDescargando(false);
                if (isFinishing() || isDestroyed()) return;
                aviso(getString(R.string.citi_error_conexion));
            }
        });
    }

    private Dialog nuevoDialogo() {
        Dialog d = new Dialog(this);
        d.requestWindowFeature(Window.FEATURE_NO_TITLE);
        if (d.getWindow() != null) d.getWindow().setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
        return d;
    }
}
