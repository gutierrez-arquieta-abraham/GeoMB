package com.memegrados.GeoMB;

import android.content.Intent;
import android.os.Bundle;
import android.view.View;

import androidx.activity.EdgeToEdge;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.graphics.Insets;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowInsetsCompat;
import androidx.fragment.app.Fragment;

import com.google.android.gms.ads.AdListener;
import com.google.android.gms.ads.AdRequest;
import com.google.android.gms.ads.AdView;
import com.google.android.gms.ads.LoadAdError;
import com.google.android.gms.ads.MobileAds;
import com.google.android.material.bottomnavigation.BottomNavigationView;
import com.google.android.ump.ConsentInformation;
import com.google.android.ump.ConsentRequestParameters;
import com.google.android.ump.UserMessagingPlatform;

import java.util.concurrent.atomic.AtomicBoolean;

// ============================================================
// CLASE    : MainActivity   (extends AppCompatActivity)
// PROYECTO : GeoMB
// ============================================================
//
// DESCRIPCIÓN:
//
// La pantalla PRINCIPAL de la app: hospeda la barra de navegación inferior
// y va intercambiando los FRAGMENTS (Mapa [con el planificador fusionado],
// Líneas, Servicio [Llegadas + Reportar], Configuración) según lo que toque
// el usuario.
//
// PUNTOS CLAVE:
//   - bottomNav (BottomNavigationView) : barra inferior, ítems en res/menu/bottom_nav_menu.xml.
//   - EXTRA_ABRIR_RUTA : extra para abrir directo el mapa (p. ej. al tocar la
//     notificación de recorrido) -- el planificador ya vive ahí, fusionado.
//   - EdgeToEdge : dibuja detrás de las barras del sistema (pantalla completa).
//
// Una "Activity" es una pantalla de Android; los "Fragments" son piezas
// intercambiables dentro de ella.
// ============================================================
public class MainActivity extends AppCompatActivity {

    /** Extra: abrir directamente el mapa, donde vive el planificador fusionado (p.ej. al tocar la
     *  notificación de recorrido). */
    public static final String EXTRA_ABRIR_RUTA = "abrir_ruta";

    /** Extra: enfocar esta unidad en el mapa (p. ej. al tocar la notificación FCM de
     *  "unidad_cerca", ver MensajesService) -- mismo mecanismo que ya usa "Mis unidades" para
     *  centrar el mapa en una unidad guardada (RealtimeRepository.unidadSeleccionada +
     *  MapFragment.aplicarSeleccionUnidad()), solo que disparado desde un Intent en vez de un
     *  toque en la lista. PENDIENTE (fuera de alcance de esta etapa, ver su informe): esa misma
     *  lógica existente nunca inventa una posición si la unidad ya no está en el feed, pero
     *  tampoco le avisa nada al usuario -- simplemente sigue esperando el próximo refresco en
     *  silencio. Un mensaje explícito de "unidad ya no disponible" requeriría tocar
     *  MapFragment.aplicarSeleccionUnidad(), que esta etapa decidió no ampliar. */
    public static final String EXTRA_ECONOMICO_FOCO = "economico_foco";

    /** Extras del aviso de exceso de velocidad durante un recorrido (ver RecorridoService.
     *  avisarExcesoVelocidad): al tocar la notificación o su acción "Reportar", se abre el cliente
     *  de correo prellenado vía ReporteIrregularidad -- el usuario revisa y decide si lo manda. */
    public static final String EXTRA_REPORTAR_VELOCIDAD = "reportar_velocidad";
    public static final String EXTRA_VEL_LINEA = "vel_linea";
    public static final String EXTRA_VEL_TERMINAL = "vel_terminal";
    public static final String EXTRA_VEL_LAT = "vel_lat";
    public static final String EXTRA_VEL_LON = "vel_lon";
    /** Punto donde TERMINÓ el exceso de velocidad (el mapa del reporte marca inicio y fin). */
    public static final String EXTRA_VEL_LAT_FIN = "vel_lat_fin";
    public static final String EXTRA_VEL_LON_FIN = "vel_lon_fin";
    /** Hora (ms) en que RecorridoService detectó el exceso de velocidad. */
    public static final String EXTRA_VEL_MOMENTO = "vel_momento";
    /** Descripción completa del episodio de exceso (ver EpisodioVelocidad.descripcion()). */
    public static final String EXTRA_VEL_DESC = "vel_desc";
    public static final String EXTRA_VEL_KMH = "vel_kmh";

    private int seleccionadoId = -1;
    private BottomNavigationView bottomNav;
    private AdView banner;
    private ConsentInformation consentInfo;
    private final AtomicBoolean adsInicializado = new AtomicBoolean(false);
    private static boolean avisoPausaMostrado = false;
    private androidx.appcompat.app.AlertDialog dialogActualizacion;   // ver mostrarBloqueoActualizacion()

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        // Los botones de volumen mueven el volumen MULTIMEDIA (el de los avisos de voz), no el del timbre:
        // sin esto, cuando no suena nada muchos teléfonos ajustan el timbre y el aviso sigue fuerte.
        setVolumeControlStream(android.media.AudioManager.STREAM_MUSIC);
        EdgeToEdge.enable(this);
        setContentView(R.layout.activity_main);

        // Interruptor remoto de "Servicio en pausa": primero el último estado guardado (para que
        // lo de abajo ya no arranque el sondeo si el servidor está apagado) y luego la consulta real.
        EstadoServicio.cargar(this);
        FavoritosNube.sincronizar(this);   // unidades y estaciones favoritas de la cuenta
        // Con el estilo CITI activo esta actividad cede la pantalla enseguida: el aviso lo da CitiActivity.
        if (EstadoServicio.enPausa() && !Modos.estiloCiti(this)) mostrarAvisoPausa();
        boolean citiActivo = Modos.estiloCiti(this);
        if (!citiActivo) EstadoServicio.refrescar(this, () -> {
            if (EstadoServicio.enPausa() && !isFinishing()) {
                mostrarAvisoPausa();
                SincronizacionService.detener(this);
            }
        });
        // Actualización obligatoria (versión mínima fijada en /admin/version del backend): mismo
        // patrón que EstadoServicio/"pausa" de arriba, pero esta pantalla NO se puede cerrar.
        // Backend.alRequerirActualizacion cubre además el caso de que CUALQUIER llamada reciba
        // 426 entre un refrescar() y el siguiente (ver Backend.get()).
        // Con el estilo CITI activo esta actividad se cierra enseguida: estos tres avisos se perdían
        // (el bloqueo de actualización nunca se veía). Los da CitiActivity.
        if (!citiActivo) {
            ActualizacionObligatoria.cargar(this);
            if (ActualizacionObligatoria.requerida()) mostrarBloqueoActualizacion();
            ActualizacionObligatoria.refrescar(this, this::mostrarBloqueoActualizacion);
            Backend.alRequerirActualizacion = this::mostrarBloqueoActualizacion;
            // Bloqueo de acceso por dispositivo/red (admin_bloqueos.py): mismo patrón.
            AccesoBloqueado.cargar(this);
            if (AccesoBloqueado.bloqueado()) mostrarAccesoBloqueado();
            AccesoBloqueado.refrescar(this, this::mostrarAccesoBloqueado);
            Backend.alBloquearAcceso = this::mostrarAccesoBloqueado;
            AvisoDonativo.mostrarSiToca(this);
        }

        // Carga el catálogo de marca/modelo (assets/modelos.csv + Sheet) una vez.
        Modelos.init(getApplicationContext());
        // Carga el catálogo de rutas (route_id → línea, origen, destino).
        RutasRepository.init();
        // Reanuda la sincronización en segundo plano si el usuario la dejó activa. iniciar() ya
        // envuelve su propio arranque del foreground service (Android 12+ puede negarlo).
        if (Modos.sincronizacionFondo(this)) SincronizacionService.iniciar(this);
        // Vigila afectaciones del servicio (manifestaciones) cada minuto. iniciar() ya se protege igual.
        ManifestacionesService.iniciar(this);
        // Suscribe a los temas de push (FCM) para recibir afectaciones y avisos de actualización.
        try {
            com.google.firebase.messaging.FirebaseMessaging fm =
                    com.google.firebase.messaging.FirebaseMessaging.getInstance();
            // Respeta lo que el usuario dejó en Acerca (switches de notificaciones).
            if (Modos.notifAfectaciones(this)) fm.subscribeToTopic("afectaciones");
            else fm.unsubscribeFromTopic("afectaciones");
            // Avisos de actualización: SIEMPRE activos (sin control en Acerca). Se fuerza para que
            // todos los reciban en la próxima versión, aunque antes los hubieran apagado.
            Modos.setNotifActualizaciones(this, true);
            fm.subscribeToTopic("actualizaciones");
            // Elevadores: solo si el perfil tiene movilidad reducida (tema aparte).
            if (Perfil.movilidadReducida(this)) fm.subscribeToTopic("elevadores");
            else fm.unsubscribeFromTopic("elevadores");
        } catch (Exception ignore) {}
        // Estilo CITI activo: lo de arriba (catálogos, servicios, avisos push) ya quedó listo, así que
        // CitiActivity hereda todo y aquí solo se le cede la pantalla.
        if (citiActivo) {
            // Con los extras (p. ej. el aviso de exceso de velocidad) para que CitiActivity los atienda.
            Intent citi = new Intent(this, CitiActivity.class)
                    .addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP | Intent.FLAG_ACTIVITY_SINGLE_TOP);
            if (getIntent() != null && getIntent().getExtras() != null) citi.putExtras(getIntent().getExtras());
            startActivity(citi);
            finish();
            return;
        }
        // NUNCA intentar ajustar el layout de esta Activity cuando aparece el teclado (ni con
        // android:windowSoftInputMode="adjustResize" ni con padding manual del inset ime()): se
        // probaron AMBAS variantes por separado y las DOS rompen el redibujado del SurfaceView de
        // Google Maps -- el mapa (que vive de fondo, a pantalla completa, detrás de las tarjetas
        // flotantes de Mapa/Planificador) se queda "congelado" en negro/en blanco cada vez que se
        // reduce el tamaño de su contenedor, sea por resize físico de ventana o por un simple
        // cambio de padding en el layout. Confirmado con capturas reales en ambos casos. Por eso
        // aquí solo se aplican las barras del sistema (edge-to-edge); el teclado puede tapar parte
        // del mapa mientras se escribe, y es preferible a que la pantalla se rompa.
        // El inset INFERIOR (barra de navegación/gestos) NO va aquí como padding del contenedor
        // raíz -- eso dejaba un hueco vacío debajo de bottom_nav (su fondo terminaba antes del
        // borde real de la pantalla, aunque ya combinara de color con windowBackground). Se mueve
        // a padding DENTRO de bottom_nav: su fondo (colorSurface) llega hasta el borde real, y el
        // contenido (íconos/etiquetas) queda despejado del área del sistema. fragment_container
        // (el mapa) está anclado a ad_banner, no al padre, así que no le afecta ninguno de los dos
        // cambios -- sigue sin tocarse su tamaño (ver el comentario de arriba sobre el teclado).
        com.google.android.material.bottomnavigation.BottomNavigationView bottomNavInsets =
                findViewById(R.id.bottom_nav);
        ViewCompat.setOnApplyWindowInsetsListener(findViewById(R.id.main), (v, insets) -> {
            Insets systemBars = insets.getInsets(WindowInsetsCompat.Type.systemBars());
            v.setPadding(systemBars.left, systemBars.top, systemBars.right, 0);
            bottomNavInsets.setPadding(bottomNavInsets.getPaddingLeft(), bottomNavInsets.getPaddingTop(),
                    bottomNavInsets.getPaddingRight(), systemBars.bottom);
            return insets;
        });

        // Tipografía Tipo Metro en textos cortos de TODOS los módulos (fragments).
        // Los textos largos/descripciones se excluyen con android:tag="largo".
        getSupportFragmentManager().registerFragmentLifecycleCallbacks(
                new androidx.fragment.app.FragmentManager.FragmentLifecycleCallbacks() {
                    @Override
                    public void onFragmentViewCreated(@androidx.annotation.NonNull androidx.fragment.app.FragmentManager fm,
                                                      @androidx.annotation.NonNull Fragment f,
                                                      @androidx.annotation.NonNull android.view.View v,
                                                      android.os.Bundle s) {
                        Tipografia.aplicarArbol(v);
                        Traductor.traducirArbol(v);   // traducción automática si hay idioma objetivo
                    }
                }, true);
        Tipografia.aplicarArbol(findViewById(R.id.bottom_nav));   // etiquetas de pestañas
        Traductor.traducirArbol(findViewById(R.id.bottom_nav));

        bottomNav = findViewById(R.id.bottom_nav);
        bottomNav.setOnItemSelectedListener(item -> { seleccionar(item.getItemId()); return true; });
        if (savedInstanceState == null) {
            manejarReporteVelocidad(getIntent());
            String ecoFoco = getIntent() != null ? getIntent().getStringExtra(EXTRA_ECONOMICO_FOCO) : null;
            int inicial;
            if (ecoFoco != null && !ecoFoco.isEmpty()) {
                RealtimeRepository.unidadSeleccionada = ecoFoco;
                inicial = R.id.nav_mapa;
            } else {
                // El planificador ya vive fusionado en el mapa general (ver MapFragment); no hay
                // pestaña aparte a la que mandar este extra.
                inicial = R.id.nav_mapa;
            }
            // setSelectedItemId() no dispara el listener si ese ítem ya está seleccionado por
            // defecto (el primero del menú): seleccionar() de todos modos es idempotente.
            bottomNav.setSelectedItemId(inicial);
            seleccionar(inicial);
            irADestino(getIntent());   // notificación tocada con la app cerrada: su módulo
        }
        gestionarConsentimientoAds();
    }

    /** Aviso de "Servicio en pausa", UNA vez por arranque de la app (no en cada rotación ni cada
     *  vez que se vuelve a esta pantalla). */
    private void mostrarAvisoPausa() {
        if (avisoPausaMostrado || isFinishing() || isDestroyed()) return;
        avisoPausaMostrado = true;
        try {
            new androidx.appcompat.app.AlertDialog.Builder(this)
                    .setTitle(EstadoServicio.titulo(this))
                    .setMessage(EstadoServicio.mensaje(this))
                    .setPositiveButton(R.string.pausa_entendido, null)
                    .show();
        } catch (Exception ignore) {}
    }

    /** Pantalla de "actualización obligatoria": a diferencia de mostrarAvisoPausa(), ESTA no se
     *  cierra sola. No cancelable (ni tocando fuera ni con el botón atrás del sistema) y su único
     *  botón NO cierra el diálogo -- solo abre la ficha en la tienda; si el usuario se regresa sin
     *  actualizar, sigue viendo este bloqueo. Se re-muestra en onResume() por si el diálogo se
     *  perdió al volver de la tienda (la Activity se recreó/el proceso se liberó en segundo plano). */
    private void mostrarBloqueoActualizacion() {
        if (isFinishing() || isDestroyed() || !ActualizacionObligatoria.requerida()) return;
        if (dialogActualizacion != null && dialogActualizacion.isShowing()) return;
        try {
            dialogActualizacion = new androidx.appcompat.app.AlertDialog.Builder(this)
                    .setTitle(R.string.actualizacion_oblig_titulo)
                    .setMessage(R.string.actualizacion_oblig_mensaje)
                    .setCancelable(false)
                    .setPositiveButton(R.string.actualizacion_oblig_boton, null)
                    .show();
            // null arriba a propósito: el listener normal de setPositiveButton SIEMPRE cierra el
            // diálogo al volver; sobreescribiendo el botón YA mostrado se evita ese cierre.
            dialogActualizacion.getButton(android.content.DialogInterface.BUTTON_POSITIVE)
                    .setOnClickListener(v -> abrirFichaTienda());
        } catch (Exception ignore) {}
    }

    private androidx.appcompat.app.AlertDialog dialogAcceso;

    /** Acceso bloqueado (por dispositivo o red, ver AccesoBloqueado): pantalla fija, sin cerrar. Sus
     *  botones abren los Términos (sin cerrar el aviso) o salen de la app. Eliminar la cuenta sigue
     *  disponible en la web (/delete-account), enlazada en el mensaje. */
    private void mostrarAccesoBloqueado() {
        if (isFinishing() || isDestroyed() || !AccesoBloqueado.bloqueado()) return;
        if (dialogAcceso != null && dialogAcceso.isShowing()) return;
        try {
            dialogAcceso = new androidx.appcompat.app.AlertDialog.Builder(this)
                    .setTitle(R.string.acceso_bloqueado_titulo)
                    .setMessage(AccesoBloqueado.mensaje(this))
                    .setCancelable(false)
                    .setPositiveButton(R.string.acceso_bloqueado_terminos, null)
                    .setNegativeButton(R.string.acceso_bloqueado_salir, (d, w) -> finishAffinity())
                    .show();
            dialogAcceso.getButton(android.content.DialogInterface.BUTTON_POSITIVE)
                    .setOnClickListener(v -> AccesoBloqueado.abrirTerminos(this));
        } catch (Exception ignore) {}
    }

    /** Abre la ficha de GeoMB en Play Store (market://, con respaldo a la URL web si no hay
     *  tienda instalada) -- mismo intent que MensajesService.notificarActualizacion(). */
    private void abrirFichaTienda() {
        try {
            startActivity(new Intent(Intent.ACTION_VIEW,
                    android.net.Uri.parse("market://details?id=" + getPackageName())));
        } catch (android.content.ActivityNotFoundException e) {
            try {
                startActivity(new Intent(Intent.ACTION_VIEW,
                        android.net.Uri.parse("https://play.google.com/store/apps/details?id=" + getPackageName())));
            } catch (android.content.ActivityNotFoundException ignore) {}   // sin tienda ni navegador
        }
    }

    /**
     * Antes de pedir anuncios, hay que saber si este usuario necesita dar su consentimiento
     * (GDPR en la UE/Reino Unido, o las leyes de privacidad de EE. UU.) -- lo resuelve el SDK de
     * UMP (User Messaging Platform) de Google, mostrando el mensaje correspondiente SOLO si aplica
     * y SOLO si hay uno configurado en AdMob (Privacidad y mensajes). Si el usuario no está en una
     * región regulada, o ya dio/negó su consentimiento en una sesión anterior, no muestra nada.
     */
    private void gestionarConsentimientoAds() {
        ConsentRequestParameters params = new ConsentRequestParameters.Builder().build();
        consentInfo = UserMessagingPlatform.getConsentInformation(this);
        // Los 3 callbacks de UMP corren asíncronos (fuera de cualquier try/catch de este método);
        // inicializarAds() ya está blindada, pero canRequestAds()/loadAndShowConsentFormIfRequired
        // en sí también podrían tronar, así que cada callback se protege por su cuenta.
        consentInfo.requestConsentInfoUpdate(this, params,
                () -> {
                    try {
                        UserMessagingPlatform.loadAndShowConsentFormIfRequired(MainActivity.this, formError -> {
                            // formError != null: no se pudo cargar/mostrar el formulario (sin red, etc.);
                            // igual se checa canRequestAds() por si ya había consentimiento de antes.
                            try { if (consentInfo.canRequestAds()) inicializarAds(); } catch (Exception ignore) {}
                        });
                    } catch (Exception ignore) {}
                },
                requestError -> { try { if (consentInfo.canRequestAds()) inicializarAds(); } catch (Exception ignore) {} });
        // Mientras se actualiza la info de consentimiento (llamada async de arriba), si YA se puede
        // pedir anuncios (consentimiento obtenido en una sesión previa) no hace falta esperar:
        // se inicializa en paralelo. inicializarAds() está protegido contra doble ejecución.
        if (consentInfo.canRequestAds()) inicializarAds();
    }

    /** Inicializa el SDK de anuncios y carga el banner. Protegido con AtomicBoolean porque
     *  gestionarConsentimientoAds() puede llamarlo desde dos caminos (el chequeo inmediato y el
     *  callback async) y esto NUNCA debe correr dos veces.
     *
     *  El try-catch de cargarBanner() va DENTRO del callback, no envolviendo initialize(): el SDK
     *  entrega ese callback en un Handler.post() posterior (confirmado en el stack trace de los
     *  crashes anteriores), así que un try-catch de afuera ya no está "activo" para cuando corre.
     *  Esto blinda contra cualquier comportamiento inesperado el día que AdMob apruebe la cuenta y
     *  empiece a servir anuncios reales de producción, no solo los errores ya conocidos. */
    private void inicializarAds() {
        if (!adsInicializado.compareAndSet(false, true)) return;
        try {
            MobileAds.initialize(this, initStatus -> {
                try { cargarBanner(); } catch (Exception ignore) {}
            });
        } catch (Exception ignore) {}
    }

    /** Banner de AdMob no invasivo, fijo abajo en todas las pantallas (ver Config.AD_BANNER_UNIT_ID):
     *  ayuda a cubrir el costo de rss.app. Arranca oculto (activity_main.xml) y solo se muestra si
     *  el anuncio realmente carga, para nunca dejar un hueco en blanco sin red o sin relleno. */
    private void cargarBanner() {
        banner = findViewById(R.id.ad_banner);
        // adSize/adUnitId van en el XML (activity_main.xml): fijarlos aquí también revienta con
        // "The ad size/ad unit ID can only be set once on AdView" (AdMob no permite fijarlos 2 veces).
        // AdMob refresca el banner solo (cada 30-120 s, según la consola). Si un refresco falla
        // (sin relleno, sin red) el AdView SIGUE mostrando el anuncio anterior; antes aquí se
        // ocultaba en cada falla y el banner aparecía y desaparecía (y el mapa cambiaba de alto).
        // Ahora solo se queda oculto mientras ningún anuncio ha cargado; si la primera carga
        // falla se reintenta con espera creciente (1, 2, 4… hasta 5 min), porque sin un anuncio
        // cargado AdMob no vuelve a pedir por su cuenta.
        banner.setAdListener(new AdListener() {
            @Override public void onAdLoaded() {
                bannerCargado = true;
                reintentosBanner = 0;
                banner.setVisibility(View.VISIBLE);
            }
            @Override public void onAdFailedToLoad(@androidx.annotation.NonNull LoadAdError error) {
                if (bannerCargado) return;          // refresco fallido: se queda el anuncio anterior
                banner.setVisibility(View.GONE);
                long espera = Math.min(300_000L, 60_000L << Math.min(reintentosBanner++, 3));
                banner.removeCallbacks(reintentarBanner);
                banner.postDelayed(reintentarBanner, espera);
            }
        });
        pedirBanner();
    }

    private boolean bannerCargado;
    private int reintentosBanner;
    private final Runnable reintentarBanner = this::pedirBanner;

    private void pedirBanner() {
        if (banner == null || isFinishing() || isDestroyed()) return;
        try { banner.loadAd(new AdRequest.Builder().build()); } catch (Exception ignore) {}
    }

    @Override
    protected void onPause() {
        if (banner != null) banner.pause();     // AdMob: no refrescar ni contar en segundo plano
        super.onPause();
    }

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        setIntent(intent);
        if (intent == null || bottomNav == null) return;   // bottomNav null = esta instancia cedió la pantalla a CitiActivity
        if (intent.getBooleanExtra(EXTRA_REPORTAR_VELOCIDAD, false)) {
            manejarReporteVelocidad(intent);
            bottomNav.setSelectedItemId(R.id.nav_mapa);
            seleccionar(R.id.nav_mapa);
            return;
        }
        if (irADestino(intent)) return;
        String ecoFoco = intent.getStringExtra(EXTRA_ECONOMICO_FOCO);
        if (ecoFoco != null && !ecoFoco.isEmpty()) {
            RealtimeRepository.unidadSeleccionada = ecoFoco;
            bottomNav.setSelectedItemId(R.id.nav_mapa);
            seleccionar(R.id.nav_mapa);
            return;
        }
        if (intent.getBooleanExtra(EXTRA_ABRIR_RUTA, false)) {
            // El planificador ya vive fusionado en el mapa general (ver MapFragment); no hay
            // pestaña aparte a la que mandar este extra.
            bottomNav.setSelectedItemId(R.id.nav_mapa);
            seleccionar(R.id.nav_mapa);
        }
    }

    /** Abre el módulo que pide una notificación (ver DestinoNotif). False si el Intent no trae destino. */
    private boolean irADestino(Intent intent) {
        DestinoNotif.Pedido p = DestinoNotif.destino(intent);
        if (p == null || bottomNav == null) return false;
        androidx.fragment.app.FragmentManager fm = getSupportFragmentManager();
        // Cierra pantallas apiladas (rutas, estaciones, Mis unidades...) para no abrir debajo de ellas.
        if (!fm.isStateSaved()) fm.popBackStack(null, androidx.fragment.app.FragmentManager.POP_BACK_STACK_INCLUSIVE);
        String eco = intent.getStringExtra(EXTRA_ECONOMICO_FOCO);
        if (eco != null && !eco.isEmpty()) RealtimeRepository.unidadSeleccionada = eco;
        switch (p.destino) {
            case DestinoNotif.SERVICIO:
                // Se reemplaza aunque Servicio ya estuviera abierto: trae lo que hay que mostrar.
                seleccionadoId = R.id.nav_llegadas;   // el listener de la barra no vuelve a cargarla
                bottomNav.setSelectedItemId(R.id.nav_llegadas);
                mostrarPestana(ServicioFragment.nueva(p.argsLlegadas()));
                break;
            case DestinoNotif.MIS_UNIDADES:
                navegarA(R.id.nav_mapa);
                mostrarUnidadesGuardadas();
                break;
            case DestinoNotif.CONFIGURACION:
                navegarA(R.id.nav_acerca);
                break;
            default:
                navegarA(R.id.nav_mapa);
        }
        return true;
    }

    /** Carga el fragmento de la pestaña. El resaltado del ítem activo/inactivo ya lo maneja
     *  BottomNavigationView solo (app:itemIconTint/itemTextColor con bottom_nav_color).
     *  commitAllowingStateLoss(): un listener o notificación puede llamar a esto justo cuando la
     *  Activity ya guardó su estado (p. ej. al volver de segundo plano); commit() normal lanza
     *  IllegalStateException en ese caso. Perder esta transacción puntual es inofensivo. */
    private void seleccionar(int id) {
        if (id == seleccionadoId) return;
        seleccionadoId = id;
        mostrarPestana(id == R.id.nav_mapa ? null : fragmentDe(id));
    }

    /** Etiqueta del mapa general: se crea UNA vez y luego solo se oculta/muestra. */
    private static final String TAG_MAPA = "mapa_general";

    /** Muestra una pestaña. El mapa NO se destruye al ir a otra pestaña: se oculta y conserva todo
     *  lo ya cargado (trazos, estaciones, unidades, zoom); al volver solo se vuelve a mostrar, sin
     *  repetir la carga. Las demás pestañas se crean nuevas cada vez, como antes.
     *  @param otra fragmento de la pestaña a mostrar; null = el mapa. */
    private void mostrarPestana(Fragment otra) {
        androidx.fragment.app.FragmentManager fm = getSupportFragmentManager();
        // Cierra primero las pantallas apiladas (rutas, estaciones, Mis unidades...): quitarlas a
        // mano dejaría su entrada en la pila y el botón atrás intentaría deshacer algo que ya no está.
        if (!fm.isStateSaved() && fm.getBackStackEntryCount() > 0)
            fm.popBackStackImmediate(null, androidx.fragment.app.FragmentManager.POP_BACK_STACK_INCLUSIVE);
        androidx.fragment.app.FragmentTransaction t = fm.beginTransaction();
        Fragment mapa = fm.findFragmentByTag(TAG_MAPA);
        for (Fragment f : fm.getFragments())
            if (f != mapa && f.getId() == R.id.fragment_container) t.remove(f);
        if (otra == null) {
            if (mapa == null) t.add(R.id.fragment_container, new MapFragment(), TAG_MAPA);
            else t.show(mapa);
        } else {
            if (mapa != null) t.hide(mapa);
            t.add(R.id.fragment_container, otra);
        }
        t.commitAllowingStateLoss();
    }

    /** Abre una pantalla apilada (con botón atrás) SIN destruir lo que está abajo: lo oculta. Al
     *  regresar, el mapa (o la pestaña de abajo) reaparece tal como estaba. */
    private void apilar(Fragment f, String nombre) {
        androidx.fragment.app.FragmentManager fm = getSupportFragmentManager();
        androidx.fragment.app.FragmentTransaction t = fm.beginTransaction();
        for (Fragment x : fm.getFragments())
            if (x.getId() == R.id.fragment_container && !x.isHidden()) t.hide(x);
        t.add(R.id.fragment_container, f).addToBackStack(nombre).commitAllowingStateLoss();
    }

    /** Si el Intent trae el aviso de exceso de velocidad (ver RecorridoService.
     *  avisarExcesoVelocidad), abre el cliente de correo prellenado con ReporteIrregularidad -- el
     *  usuario revisa y decide si lo manda, igual que cualquier otro reporte de la app. */
    private void manejarReporteVelocidad(Intent intent) {
        ReporteIrregularidad.desdeAvisoVelocidad(this, intent);
    }

    private Fragment fragmentDe(int id) {
        if (id == R.id.nav_lineas) return new LinesFragment();
        if (id == R.id.nav_llegadas) return new ServicioFragment();
        if (id == R.id.nav_acerca) return new ConfiguracionFragment();
        return new MapFragment();
    }

    /** Cambia de pestaña desde otros fragments. */
    public void navegarA(int itemId) {
        bottomNav.setSelectedItemId(itemId);
        seleccionar(itemId);   // por si ese ítem ya estaba seleccionado (el listener no dispara)
    }

    /** Abre las rutas (servicios de horarios.json) de una línea (con botón atrás). */
    public void mostrarRutas(int linea) {
        apilar(RutasFragment.nueva(linea), "rutas");
    }

    /** Abre las estaciones de un servicio de la línea, en su orden (con botón atrás). */
    public void mostrarEstacionesServicio(int linea, String clave, String titulo) {
        apilar(EstacionesLineaFragment.nuevaServicio(linea, clave, titulo), "estaciones_servicio");
    }

    /** Abre el listado de estaciones de una línea (con botón atrás). */
    public void mostrarEstaciones(int linea) {
        apilar(EstacionesLineaFragment.nueva(linea), "estaciones");
    }

    /** Abre el listado de unidades de un servicio de la línea (con botón atrás). */
    public void mostrarUnidadesServicio(int linea, String clave, String titulo) {
        apilar(UnidadesFragment.nuevaServicio(linea, clave, titulo), "unidades_ruta");
    }

    /** Abre el listado de unidades de una línea (con botón atrás). */
    public void mostrarUnidades(int linea) {
        apilar(UnidadesFragment.nueva(linea), "unidades");
    }

    /** Abre "Mis unidades" (unidades guardadas + alertas de proximidad, con botón atrás). */
    public void mostrarUnidadesGuardadas() {
        apilar(new UnidadesGuardadasFragment(), "unidades_guardadas");
    }

    @Override
    protected void onResume() {
        super.onResume();
        if (banner != null) banner.resume();
        // Por si el usuario se regresó de la tienda sin actualizar y el diálogo se perdió (la
        // Activity se recreó, o Android liberó el proceso en segundo plano): se vuelve a mostrar.
        if (ActualizacionObligatoria.requerida()) mostrarBloqueoActualizacion();
        if (AccesoBloqueado.bloqueado()) mostrarAccesoBloqueado();
        else if (!ActualizacionObligatoria.requerida()) AvisosGeoMB.revisar(this);   // aviso publicado en Instagram (ventana emergente, una vez)
    }

    @Override
    protected void onDestroy() {
        if (banner != null) { banner.removeCallbacks(reintentarBanner); banner.destroy(); }   // libera los recursos del SDK de AdMob
        Backend.alRequerirActualizacion = null;   // no dejar colgada esta referencia a la Activity
        Backend.alBloquearAcceso = null;
        super.onDestroy();
    }
}
